import SwiftUI

/// Where each minute goes across the screen, the same for every trip on the list.
struct Scale {
    let from: Int
    let till: Int

    init(over trips: [Itinerary]) {
        let step = 300
        from = trips.map(\.depart).min()! / step * step
        till = max(from + step, (trips.map(\.arrive).max()! + step - 1) / step * step)
    }

    func x(_ at: Int, _ wide: CGFloat) -> CGFloat { CGFloat(at - from) * wide / CGFloat(till - from) }

    /// The times to mark, few enough to read.
    var marks: [Int] {
        let every = [15, 30, 60, 120, 240].map { $0 * 60 }.first { (till - from) / $0 <= 4 } ?? 28_800
        return Array(stride(from: (from + every - 1) / every * every, through: till, by: every))
    }
}

struct TimeAxis: View {
    let scale: Scale
    let clock: Clock
    @ScaledMetric(relativeTo: .caption) private var tall = 16

    var body: some View {
        Canvas { canvas, room in
            for at in scale.marks {
                let text = canvas.resolve(Text(clock.time(at)).font(.plex(.caption)).foregroundStyle(.secondary)), wide = text.measure(in: room).width, x = scale.x(at, room.width)
                if x - wide / 2 >= 0, x + wide / 2 <= room.width { canvas.draw(text, at: .init(x: x, y: room.height / 2)) }
            }
        }
        .frame(height: tall).accessibilityHidden(true)
    }
}

/// A trip drawn to scale: a bar for each ride with its line's name under it, and dots for walks.
struct TripBar: View {
    let trip: Itinerary
    let scale: Scale
    @ScaledMetric(relativeTo: .caption) private var tall = 16

    var body: some View {
        let rides = trip.rides.flatMap(\.parts)
        Canvas { canvas, room in
            for case .walk(let from, let to, _, _) in trip.stages {
                let path = Path { $0.move(to: .init(x: scale.x(from, room.width) + 2, y: 15)); $0.addLine(to: .init(x: scale.x(to, room.width) - 2, y: 15)) }
                canvas.stroke(path, with: .style(.secondary), style: .init(lineWidth: 2.5, lineCap: .round, dash: [0, 6]))
            }
            for part in rides {
                let x = scale.x(part.depart, room.width), wide = max(3, scale.x(part.arrive, room.width) - x - 1)
                canvas.fill(Path(roundedRect: .init(x: x, y: 0, width: wide, height: 30), cornerRadius: min(9, wide / 2)), with: .color(part.line.fill))
                if wide > 19 {
                    var glyph = canvas.resolve(part.line.glyph)
                    glyph.shading = .color(part.line.ink)
                    canvas.draw(glyph, in: .init(x: x + (wide - 16) / 2, y: 7, width: 16, height: 16))
                }
            }
            for (name, x) in names(rides, canvas, room) { canvas.draw(name, at: .init(x: x, y: 32), anchor: .topLeading) }
        }
        .frame(height: 32 + tall).accessibilityElement().accessibilityLabel(rides.map { "\($0.line.name) \($0.line.kind.word)" }.joined(separator: ", then "))
    }

    /// Puts each name under its bar, and moves it over when the next one needs the room.
    private func names(_ rides: [Riding.Part], _ canvas: GraphicsContext, _ room: CGSize) -> [(GraphicsContext.ResolvedText, CGFloat)] {
        let names = rides.map { canvas.resolve(Text($0.line.label).font(.plex(.caption))) }, wide = names.map { $0.measure(in: .init(width: 400, height: 100)).width }
        var at: [CGFloat] = []
        for i in rides.indices { at.append(max(scale.x(rides[i].depart, room.width), i == 0 ? 0 : at[i - 1] + wide[i - 1] + 8)) }
        var end = room.width
        for i in rides.indices.reversed() {
            at[i] = max(0, min(at[i], end - wide[i]))
            end = at[i] - 8
        }
        return Array(zip(names, at))
    }
}
