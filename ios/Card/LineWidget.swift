import AppIntents
import SwiftUI
import WidgetKit

/// When the next few of one line leave, on the home screen.
struct LineWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "line", intent: PickLine.self, provider: LineProvider()) { LineLook(moment: $0).containerBackground(Color.item, for: .widget) }
            .configurationDisplayName("Your line").supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

private struct LineProvider: AppIntentTimelineProvider {
    func placeholder(in _: Context) -> Moment<PickedNews, LineChoice?> { Told(now: Asking.now(), about: nil, hasLiveTimes: false).moments[0] }

    func snapshot(for picked: PickLine, in context: Context) async -> Moment<PickedNews, LineChoice?> { await LineDesk.ask(picked.line, inGallery: context.isPreview).moments[0] }

    func timeline(for picked: PickLine, in _: Context) async -> Timeline<Moment<PickedNews, LineChoice?>> { await LineDesk.ask(picked.line).timeline }
}

private struct LineLook: View {
    let moment: Moment<PickedNews, LineChoice?>
    @Environment(\.widgetFamily) private var family
    private let clock = Clock()

    /// The way that the rider picked or turned to, and the other below it when there's room.
    private var shown: [Shown] {
        guard let near = moment.news?.near, let choice = moment.told.about, let picked = near.way(choice.direction) else { return [] }
        let isTall = family == .systemLarge, other = near.turned(picked)
        let ways = !isTall ? [Taps.isTurned(choice.id) ? other : picked] : near.ways.count > 1 ? [picked, other] : [picked]
        return ways.map { Shown(near: near, way: $0) }.map { moment.isOld ? $0.timetabled : $0 }
    }

    var body: some View {
        let shown = shown, isSmall = family == .systemSmall
        Group {
            if let first = shown.first, let choice = moment.told.about {
                let link = { (shown: Shown) in shown.link(from: choice.line.spot) }
                if isSmall { OneLine(shown: first, link: link(first), now: moment.now, clock: clock, isDue: moment.isDue) } else {
                    VStack(spacing: 18) {
                        ForEach(shown, id: \.way.direction) { shown in
                            // The buttons lie over the link, because one inside it would open the app.
                            Link(destination: link(shown)) { OneWay(shown: shown, now: moment.now, clock: clock, tools: shown != first ? 0 : canTurn ? 2 : 1, strip: family == .systemLarge ? 24 : 20).contentShape(.rect) }
                                .overlay(alignment: .topTrailing) {
                                    if shown == first {
                                        HStack(spacing: OneWay.gap) {
                                            if canTurn { Tool(intent: Turn(choice.id)) { ToolMark(.turn) }.accessibilityLabel("Turn around") }
                                            UpdateButton(isDue: moment.isDue)
                                        }
                                    }
                                }
                        }
                    }
                }
            } else {
                Alone(words: moment.news == nil ? moment.words(clock) : "Nothing leaves here soon", isDue: moment.isDue)
            }
        }
        .dynamicTypeSize(...(family == .systemMedium ? DynamicTypeSize.xxLarge : .xxxLarge))
    }

    private var canTurn: Bool { family == .systemMedium && moment.news?.near.ways.count ?? 0 > 1 }
}

/// One way of a line, with a huge number and the three after that.
private struct OneWay: View {
    let shown: Shown
    let now: Int
    let clock: Clock
    /// How many buttons its first row leaves room for.
    let tools: Int
    /// How high its strip is.
    let strip: CGFloat

    static let gap: CGFloat = 8

    var body: some View {
        let way = shown.way, due = way.best(now)
        VStack(alignment: .leading, spacing: 0) {
            SignAndName(line: shown.near.line, name: shown.toward(due)).padding(.trailing, CGFloat(tools) * (24 + Self.gap)).frame(height: 26)
            if way.bus.isEmpty {
                HStack(spacing: 14) {
                    if let due { Countdown(due: due, now: now, clock: clock, fonts: .huge) }
                    Spacer(minLength: 0)
                    ForEach(later(due), id: \.at) { Text(clock.time($0.at)).foregroundStyle($0.counts(now) ? .primary : .secondary) }.font(.plex(.body, .semibold)).lineLimit(1).minimumScaleFactor(0.7)
                }
                .frame(maxHeight: .infinity).invalidatableContent()
                Ahead(shown: shown, now: now, clock: clock, side: strip)
            } else {
                Text(Bused.words).font(.plex(.headline, .semibold)).foregroundStyle(Color.warning).frame(maxHeight: .infinity)
            }
        }
        .foregroundStyle(.primary)
    }

    /// The next three times, once each when several leave together.
    private func later(_ due: Due?) -> [Due] {
        var times: Set<String> = []
        return Array(shown.way.ahead(now).filter { $0.gone == .no && $0.at > due?.at ?? .max && times.insert(clock.time($0.at)).inserted }.prefix(3))
    }
}
