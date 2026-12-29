import SwiftUI
import WidgetKit

/// What leaves close by, on the home screen.
struct NearWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "near", provider: Provider(kept: { NearDesk.kept }, ask: NearDesk.ask)) { NearLook(moment: $0).containerBackground(Color.item, for: .widget) }
            .configurationDisplayName("Near you").supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

private struct NearLook: View {
    let moment: Moment<NearNews, Void>
    @Environment(\.widgetFamily) private var family
    private let clock = Clock()

    var body: some View {
        let isTall = family == .systemLarge
        Group {
            if let news = moment.news, !news.near.lines.isEmpty {
                if family != .systemSmall { page { NearRows(news: news, moment: moment, clock: clock, isTall: isTall) } } else if let shown = moment.shown(news, 1).first {
                    // The closest line on its own.
                    OneLine(shown: shown, link: shown.link(from: news.here), now: moment.now, clock: clock, isDue: moment.isDue)
                }
            } else {
                let words = moment.news == nil ? moment.words(clock) : "Nothing leaves here soon"
                if family == .systemSmall { Alone(words: words, isDue: moment.isDue) } else { page { Words(words).frame(maxWidth: .infinity, maxHeight: .infinity) } }
            }
        }
        // A widget has no more room for larger text.
        .dynamicTypeSize(...(family == .systemMedium ? DynamicTypeSize.xxLarge : .xxxLarge))
    }

    private func page(@ViewBuilder _ rows: () -> some View) -> some View {
        VStack(spacing: 0) {
            HStack {
                Text(moment.told.news?.near.suburb ?? "").font(.plex(.footnote, .medium)).foregroundStyle(.secondary).lineLimit(1)
                Spacer()
                UpdateButton(isDue: moment.isDue)
            }
            .frame(height: 18)
            rows()
        }
    }
}

private extension Moment where Said == NearNews {
    /// The lines there's room for.
    func shown(_ news: NearNews, _ most: Int) -> [Shown] {
        let shown = news.near.lines.closest(most, now)
        return isOld ? shown.map(\.timetabled) : shown
    }
}

/// As many lines as there's room for, which is fewer with large text.
private struct NearRows: View {
    let news: NearNews
    let moment: Moment<NearNews, Void>
    let clock: Clock
    let isTall: Bool
    /// How large the rider has text, against 100 for most people. iOS rounds it to whole pixels, so 1 came out as 1.175 on an iPad.
    @ScaledMetric private var percent = 100.0

    var body: some View {
        GeometryReader { room in
            // The smallest iPads only have room for two when each is a little thinner.
            let most = isTall ? 5 : 2, gap: CGFloat = isTall ? 3 : 1, each = room.size.height / CGFloat(most) - gap - 1
            let text = (isTall ? 26 : min(24, max(22, each - 18))) * percent / 100, strip = isTall ? 24 : min(20, max(18, each - text))
            let lines = moment.shown(news, max(1, min(most, Int((room.size.height + 0.5) / (text + gap + strip + 1)))))
            VStack(spacing: 0) {
                ForEach(lines, id: \.near.line.id) { shown in
                    Spacer(minLength: 0)
                    Link(destination: shown.link(from: news.here)) { NearRow(shown: shown, now: moment.now, clock: clock, text: text, strip: strip, gap: gap).contentShape(.rect) }
                }
                if lines.count == 1 { Spacer(minLength: 0) }
            }
        }
        .invalidatableContent()
    }
}

/// A line, where it goes and how long until it leaves, with its next half hour below that. `text`, `strip` and `gap` are how high those are.
private struct NearRow: View {
    let shown: Shown
    let now: Int
    let clock: Clock
    let text: CGFloat
    let strip: CGFloat
    let gap: CGFloat

    var body: some View {
        let due = shown.way.best(now)
        VStack(alignment: .leading, spacing: gap) {
            HStack(spacing: 7) {
                SignAndName(line: shown.near.line, name: shown.toward(due))
                if let due { Countdown(due: due, now: now, clock: clock, fonts: .row) }
            }
            // The numbers have more room above and below them than they need.
            .frame(height: text)
            Ahead(shown: shown, now: now, clock: clock, side: strip)
        }
        .foregroundStyle(.primary)
    }
}
