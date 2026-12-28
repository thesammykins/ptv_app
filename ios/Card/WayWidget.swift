import SwiftUI
import WidgetKit

@main struct Cards: WidgetBundle {
    var body: some Widget { WayWidget() }
}

/// The trip under way on the lock screen, and in the Dynamic Island. A tap opens the trip in the app.
struct WayWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: WayCard.self) { LockCard(way: $0.state, isOld: $0.isStale).widgetURL(WayCard.link) } dynamicIsland: { card in
            let way = card.state, isOld = card.isStale
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Mark(line: way.line).frame(width: 30, height: 30).padding(.leading, 6) }
                DynamicIslandExpandedRegion(.trailing) { Left(way: way, isOld: isOld, style: .title2).padding(.trailing, 6).staysLow(.large) }
                DynamicIslandExpandedRegion(.bottom) {
                    ViewThatFits(in: .horizontal) {
                        ForEach([Font.TextStyle.title3, .headline, .subheadline], id: \.self) { OpenIsland(way: way, isOld: isOld, style: $0, isWhole: true) }
                        OpenIsland(way: way, isOld: isOld, style: .title3, isWhole: false)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 6).staysLow(.large)
                }
            } compactLeading: {
                Mark(line: way.line).frame(width: 24, height: 24)
            } compactTrailing: {
                Left(way: way, isOld: isOld, style: .subheadline)
            } minimal: {
                if let left = way.left, !isOld { Text("\(left)").font(.plex(.subheadline, .bold)) } else { Mark(line: way.line).frame(width: 22, height: 22) }
            }
            .widgetURL(WayCard.link)
        }
    }
}

/// What an open Dynamic Island says below its first row. A long name gets smaller before it takes two lines.
private struct OpenIsland: View {
    let way: WayCard.ContentState
    let isOld: Bool
    let style: Font.TextStyle
    let isWhole: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Todo(way: way, style: style, isWhole: isWhole)
            if way.warning != nil { Warning(way: way) } else if isWhole || !way.isSettled { Detail(way: way) }
            // With what to do now over two lines, there's only room for one more thing.
            if let rail = way.rail, isWhole || way.warning == nil && (way.isSettled || way.detail.isEmpty) { RailView(rail: rail, line: way.line, isOld: isOld).padding(.top, 4) }
        }
    }
}

private struct LockCard: View {
    let way: WayCard.ContentState
    let isOld: Bool

    var body: some View {
        ViewThatFits(in: .horizontal) {
            card(isWhole: true)
            card(isWhole: false)
        }
        .padding(.horizontal, 18).padding(.vertical, 14).staysLow(.xLarge)
    }

    /// There are only 160 points, so what to do now over two lines leaves less room for the rest.
    private func card(isWhole: Bool) -> some View {
        let saysDetail = !way.isSettled && (isWhole || way.warning == nil), namesStops = isWhole ? way.isSettled || way.warning == nil : way.isSettled && way.warning == nil
        return VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Todo(way: way, isWhole: isWhole).frame(maxWidth: .infinity, alignment: .leading)
                Left(way: way, isOld: isOld, style: .title2)
            }
            if saysDetail { Detail(way: way) }
            Warning(way: way)
            if let rail = way.rail {
                VStack(spacing: 4) {
                    RailView(rail: rail, line: way.line, isOld: isOld)
                    if namesStops {
                        HStack(spacing: 12) {
                            Name(text: isOld && rail.at != nil ? "" : rail.next, style: .footnote, weight: .medium).foregroundStyle(.secondary)
                            Spacer(minLength: 0)
                            Name(text: rail.end, style: .footnote, weight: .medium)
                        }
                        .lineLimit(1).minimumScaleFactor(0.85).yields()
                    }
                }
                .padding(.top, 4)
            }
        }
    }
}

private extension View {
    /// iOS cuts off a card that's taller than 160 points, however large the rider's text is.
    func staysLow(_ most: DynamicTypeSize) -> some View { dynamicTypeSize(...most) }

    /// Leaves it to the words above to say how wide the card has to be.
    func yields() -> some View { frame(minWidth: 0, idealWidth: 0, maxWidth: .infinity, alignment: .leading) }
}

private struct Todo: View {
    let way: WayCard.ContentState
    var style = Font.TextStyle.title3
    /// Whether it has to fit on one line at its full size.
    let isWhole: Bool

    var body: some View { Text(way.todo).font(.plex(style, .bold)).lineLimit(isWhole ? 1 : 2).minimumScaleFactor(isWhole ? 1 : 0.75).fixedSize(horizontal: isWhole, vertical: false) }
}

/// The line, and what to know about it or about what comes after it.
private struct Detail: View {
    let way: WayCard.ContentState

    var body: some View {
        if !way.detail.isEmpty {
            HStack(spacing: 8) {
                if let line = way.line, !way.isNext { LineChip(line: line).layoutPriority(1) }
                Name(text: way.detail, style: .subheadline, weight: .medium).lineLimit(1).minimumScaleFactor(0.85).foregroundStyle(.secondary)
            }
            .yields()
        }
    }
}

private struct Warning: View {
    let way: WayCard.ContentState

    var body: some View { if let warning = way.warning { Name(text: warning, style: .subheadline, weight: .semibold).lineLimit(1).minimumScaleFactor(0.85).foregroundStyle(Color.warning).yields() } }
}

/// How long until what the card says is over, or when it is. When the app has stopped, only the time is still right.
private struct Left: View {
    let way: WayCard.ContentState
    let isOld: Bool
    let style: Font.TextStyle

    var body: some View {
        Group {
            if let left = way.left, !isOld { Text(left == 0 ? "Now" : "\(left) min").contentTransition(.numericText(countsDown: true)) } else if let time = way.time { Text(time) }
        }
        .font(.plex(style, .bold)).lineLimit(1).fixedSize()
    }
}

/// The ride from where the rider gets on to where they get off, with the vehicle where it is now. A walk is the same without stops.
private struct RailView: View {
    let rail: WayCard.Rail
    let line: Line?
    let isOld: Bool

    var body: some View {
        let ride = rail.stops.isEmpty ? nil : line, colour = ride?.stroke ?? Color(.systemGray)
        GeometryReader { space in
            let edge: CGFloat = 14, wide = space.size.width - 2 * edge, small = min(9, max(4, wide / CGFloat(rail.stops.count + 1) * 0.6)), last = rail.stops.count - 1
            ZStack {
                Capsule().fill(colour).frame(height: 6)
                ForEach(rail.stops.indices, id: \.self) { i in
                    Circle().fill(Color(.systemBackground)).strokeBorder(colour, lineWidth: i == last ? 4 : small / 3.5)
                        .frame(width: i == last ? 15 : small, height: i == last ? 15 : small).position(x: edge + wide * rail.stops[i], y: 14)
                }
                // Nobody knows where a vehicle is once the app has stopped.
                if !isOld || rail.at == nil {
                    Mark(line: rail.at == nil ? nil : ride).frame(width: 28, height: 28).background(Color(.systemBackground), in: .circle.inset(by: -3)).position(x: edge + wide * (rail.at ?? 0), y: 14)
                }
            }
        }
        .frame(height: 28).accessibilityHidden(true)
    }
}

/// The vehicle, or someone on foot.
private struct Mark: View {
    let line: Line?

    var body: some View {
        GeometryReader { space in
            let side = space.size.width
            Group {
                if let line { line.glyph.resizable().scaledToFit().padding(side * 0.175).foregroundStyle(line.coatInk) } else { Image(systemName: "figure.walk").font(.system(size: side * 0.6, weight: .semibold)).foregroundStyle(Color(.systemBackground)) }
            }
            .frame(width: side, height: side).background(line?.coat ?? Color(.label), in: .circle)
        }
        .accessibilityLabel(line.map { "\($0.name) \($0.kind.word)" } ?? "On foot")
    }
}
