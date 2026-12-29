import SwiftUI
import WidgetKit

/// How much of the future a strip shows, in minutes.
private let span = 30

extension Way {
    /// How long the walk to the stop takes, in minutes, or 0 when the rider is as good as there. The streets make it a third
    /// longer than a straight line, which is what the planner goes by too until a map says.
    var walk: Int { metres > 100 ? (metres + 62) / 63 : 0 }

    /// What hasn't left yet, however it's running.
    func ahead(_ now: Int) -> [Due] { next.filter { $0.at > now - 30 } }

    /// The first one that the rider can still walk to.
    func best(_ now: Int) -> Due? {
        let running = ahead(now).filter { $0.gone == .no }
        return running.first { $0.at - now >= walk * 60 } ?? running.first
    }
}

extension NearbyLine {
    /// Where one goes that is `due`, or whatever stands in for it.
    func toward(_ way: Way, _ due: Due?) -> String { !way.bus.isEmpty ? shortName(way.bus) : line.replaces ? list(way.ends.map(sign)) : due.map { sign($0.toward) } ?? "" }
}

/// The times that every strip below shares.
struct Axis: View {
    @ScaledMetric(relativeTo: .footnote) private var height = 18

    var body: some View {
        GeometryReader { room in
            ForEach([10, 20, span], id: \.self) { minutes in
                let text = Text(minutes == 10 ? "10 min" : "\(minutes)").fixedSize()
                // The last one ends where the strips do, and the others are over their minute.
                if minutes == span { text.frame(width: room.size.width, height: room.size.height, alignment: .trailing) } else { text.position(x: room.size.width * CGFloat(minutes) / CGFloat(span), y: room.size.height / 2) }
            }
        }
        .frame(height: height).font(.plex(.footnote)).foregroundStyle(.secondary).accessibilityHidden(true)
    }
}

/// The next half hour at the rider's stop. The dots are the walk there, so whatever is over them has gone before the
/// rider arrives. The first one that they can catch is bigger, and one that only the timetable knows is an outline.
struct Strip: View {
    let line: Line
    let way: Way
    let now: Int
    let clock: Clock
    /// Of the first one that they can catch, which is as high as the strip.
    var side: CGFloat = 28
    /// Nothing on a widget moves until the next minute, so one on its way in from the edge would stay cut in half. iOS picks what's
    /// behind it all, so a vehicle cuts away the line instead of painting over it.
    var isOnWidget = false
    @Environment(\.widgetRenderingMode) private var mode

    var body: some View {
        let best = way.best(now)
        GeometryReader { room in
            let wide = room.size.width, middle = side / 2, far = wide * CGFloat(way.walk) / CGFloat(span), x = { (at: Int) in max(0, wide * CGFloat(at - now) / CGFloat(span * 60)) }
            let soon = way.ahead(now).filter { $0.at - now < span * 60 && (!isOnWidget || x($0.at) + side <= wide) }
            ZStack(alignment: .leading) {
                if way.walk > 0 {
                    Path { $0.move(to: .init(x: 10, y: middle)); $0.addLine(to: .init(x: far - 5, y: middle)) }
                        .stroke(.secondary, style: .init(lineWidth: 3, lineCap: .round, dash: [0, 6]))
                }
                if far < wide { Capsule().fill(line.stroke.opacity(0.34)).frame(width: wide - far, height: 4).offset(x: far) }
                if !isOnWidget || soon.allSatisfy({ x($0.at) > 7 }) { Capsule().fill(.primary).frame(width: 4, height: side * 5 / 7) }
                // The next one is on top of those behind it.
                ForEach(soon.reversed(), id: \.ride) { due in
                    mark(due, isBest: due == best).offset(x: x(due.at)).animation(.move, value: due.at - now)
                }
            }
            .frame(height: side).compositingGroup(isOnWidget)
        }
        .frame(height: side)
        .clipShape(Rectangle().inset(by: -6).offset(x: -6))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(words(best))
    }

    private func mark(_ due: Due, isBest: Bool) -> some View {
        let missed = due.at - now < way.walk * 60, off = due.gone != .no, side = isBest ? self.side : self.side * 6 / 7, plain = off || missed, isLive = due.late != nil && !plain
        return Circle()
            .fill(plain ? AnyShapeStyle(.fill) : isLive ? AnyShapeStyle(line.coat) : AnyShapeStyle(isOnWidget ? .clear : Color.item))
            .strokeBorder(isLive || plain ? .clear : line.coatStroke, lineWidth: 2)
            .overlay {
                (off ? Image(.remove) : line.glyph).resizable().scaledToFit().frame(width: side * 0.63, height: side * 0.63)
                    .foregroundStyle(off ? AnyShapeStyle(.red) : missed ? AnyShapeStyle(.secondary) : isLive ? AnyShapeStyle(line.coatInk) : AnyShapeStyle(.primary))
                    .blendMode(isLive && mode != .fullColor ? .destinationOut : .normal)
            }
            .frame(width: side, height: side)
            // A gap keeps it apart from the one behind.
            .background { Circle().fill(Color.item).padding(-3).blendMode(isOnWidget ? .destinationOut : .normal) }
    }

    /// What comes after the best one, for someone who can't see the strip.
    private func words(_ best: Due?) -> String {
        let say = { (due: Due) in due.counts(now) ? "\(minutes(to: due.at, from: now)) min" : clock.time(due.at) }
        let running = way.ahead(now).filter { $0.gone == .no && $0.at - now < span * 60 }
        let soon = running.filter { $0.at >= now && $0.at < best?.at ?? 0 }.map(say), later = running.filter { $0.at > best?.at ?? .max }.map(say)
        return [way.walk > 0 ? "\(way.walk) min walk" : nil, soon.isEmpty ? nil : "too soon to walk to: \(list(soon))", later.isEmpty ? nil : "then \(list(later))"].compactMap(\.self).joined(separator: ", ")
    }
}
