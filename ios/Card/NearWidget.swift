import AppIntents
import SwiftUI
import WidgetKit

/// What leaves close by, on the home screen.
struct NearWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: NearNews.widget, provider: NearProvider()) { NearLook(moment: $0).containerBackground(Color.item, for: .widget) }
            .configurationDisplayName("Near you").supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

/// How the widget looks for a minute or a few.
struct NearMoment: TimelineEntry {
    let date: Date
    let now: Int
    var news: NearNews?
    var why: String?
    var hasLiveTimes = false

    /// The lines there's room for. Without fresh news they have only clock times, because minutes would go on counting down to a time that nobody has checked.
    func shown(_ most: Int) -> [Shown] {
        guard let news, why == nil, news.age(now) < NearNews.life else { return [] }
        let shown = news.near.lines.closest(most, now)
        return news.isOld(now) ? shown.map(\.timetabled) : shown
    }

    /// What it says when no line shows.
    func words(_ clock: Clock) -> String {
        guard let news, why == nil else { return why ?? "" }
        return news.near.lines.isEmpty && news.age(now) < NearNews.life ? "Nothing leaves here soon" : "Last updated at \(clock.on(news.at, now: now))"
    }

    /// Whether a tap on the button would bring something better.
    var isDue: Bool { news.map { hasLiveTimes && ($0.isOld(now) || !$0.live) || $0.age(now) >= NearNews.life } ?? false }
}

private extension Shown {
    /// There's no room for the way there, such as `via Altona Loop`.
    func toward(_ due: Due?) -> String { near.toward(way, due).replacing(/\ via .+$/.ignoresCase(), with: "") }

    var timetabled: Shown {
        var way = way
        for i in way.next.indices { way.next[i].late = nil }
        return Shown(near: near, way: way)
    }
}

struct NearProvider: TimelineProvider {
    func placeholder(in _: Context) -> NearMoment { NearMoment(date: .now, now: NearDesk.now(), news: NearNews.kept) }

    func getSnapshot(in context: Context, completion: @escaping @Sendable (NearMoment) -> Void) {
        let gallery = context.isPreview
        Task { completion(await NearDesk.ask(inGallery: gallery).moments[0]) }
    }

    /// iOS asks for the next ones when it likes after half an hour.
    func getTimeline(in _: Context, completion: @escaping @Sendable (Timeline<NearMoment>) -> Void) {
        Task { completion(Timeline(entries: await NearDesk.ask(inGallery: false).moments, policy: .after(.now + 1_800))) }
    }
}

private extension NearDesk.Told {
    /// One for each minute until iOS should have asked again, and then fewer until this says too little.
    var moments: [NearMoment] {
        let left = news.map { max(0, $0.at + NearNews.life - now) } ?? 0, next = 60 - now % 60
        let times = [0] + Array(stride(from: next, to: min(left, 1_860), by: 60)) + Array(stride(from: next + 1_860, to: left, by: 300)) + (left > 0 ? [left] : [])
        return times.map { NearMoment(date: .now + Double($0), now: now + $0, news: news, why: why, hasLiveTimes: hasLiveTimes) }
    }
}

private struct NearLook: View {
    let moment: NearMoment
    @Environment(\.widgetFamily) private var family
    private let clock = Clock()
    private var now: Int { moment.now }

    var body: some View {
        if family == .systemSmall { small } else { wide }
    }

    /// The closest line on its own.
    private var small: some View {
        let shown = moment.shown(1).first, due = shown?.way.best(now)
        return VStack(alignment: .leading, spacing: 0) {
            if let shown {
                LineChip(line: shown.near.line)
                Name(text: shown.toward(due), style: .subheadline).lineLimit(2).minimumScaleFactor(0.8).padding(.top, 3).layoutPriority(1)
            }
            Spacer(minLength: 0)
            HStack(spacing: 0) {
                if let due { Countdown(due: due, now: now, clock: clock, fonts: .huge).minimumScaleFactor(0.7).invalidatableContent() }
                Spacer(minLength: 4)
                UpdateButton(isDue: moment.isDue)
            }
            // A name on two lines takes some of the room above and below the number.
            .frame(minHeight: 34, maxHeight: 44)
            Spacer(minLength: 0)
            if let shown { Ahead(shown: shown, now: now, clock: clock, side: 24) } else { Words(moment.words(clock)).frame(maxHeight: .infinity, alignment: .bottomLeading) }
        }
        .dynamicTypeSize(...DynamicTypeSize.xxxLarge).widgetURL(shown.map { NearLink($0).url })
    }

    private var wide: some View {
        let isTall = family == .systemLarge
        return VStack(spacing: 0) {
            HStack {
                Text(moment.news?.near.suburb ?? "").font(.plex(.footnote, .medium)).foregroundStyle(.secondary).lineLimit(1)
                Spacer()
                UpdateButton(isDue: moment.isDue)
            }
            .frame(height: 18)
            if moment.shown(1).isEmpty { Words(moment.words(clock)).frame(maxWidth: .infinity, maxHeight: .infinity) } else { NearRows(moment: moment, clock: clock, isTall: isTall) }
        }
        // A widget has no more room for larger text.
        .dynamicTypeSize(...(isTall ? DynamicTypeSize.xxxLarge : .xxLarge))
    }
}

/// As many lines as there's room for, which is fewer with large text. All of this works out what fits by itself, because
/// `ViewThatFits` makes every view that it tries, and iOS stops a widget that takes more than about 30 MB.
private struct NearRows: View {
    let moment: NearMoment
    let clock: Clock
    let isTall: Bool
    /// How much larger the rider has text than most people.
    @ScaledMetric private var larger = 1.0

    var body: some View {
        let text = (isTall ? 26 : 24) * larger, strip: CGFloat = isTall ? 24 : 20, gap: CGFloat = isTall ? 3 : 1
        GeometryReader { room in
            VStack(spacing: 0) {
                ForEach(moment.shown(max(1, min(isTall ? 5 : 2, Int(room.size.height / (text + gap + strip + 1))))), id: \.near.line.id) { shown in
                    Spacer(minLength: 0)
                    Link(destination: NearLink(shown).url) { NearRow(shown: shown, now: moment.now, clock: clock, text: text, strip: strip, gap: gap).contentShape(.rect) }
                }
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

/// The next half hour, or whatever stands in for it when that has nothing to draw.
private struct Ahead: View {
    let shown: Shown
    let now: Int
    let clock: Clock
    let side: CGFloat

    var body: some View {
        let way = shown.way, soon = way.ahead(now)
        Group {
            if !way.bus.isEmpty { Text("Buses are replacing trains").foregroundStyle(Color.warning) } else if soon.contains(where: { $0.at - now < 1_680 }) {
                Strip(line: shown.near.line, way: way, now: now, clock: clock, side: side, isOnWidget: true)
            } else {
                let later = soon.filter { $0.gone == .no }.dropFirst().prefix(3).map { clock.time($0.at) }
                if !later.isEmpty { Text("Then \(later.joined(separator: ", "))").foregroundStyle(.secondary) }
            }
        }
        .font(.plex(.footnote)).lineLimit(1).minimumScaleFactor(0.8).frame(maxWidth: .infinity, minHeight: side, alignment: .leading)
    }
}

/// A line's sign and where it goes, in narrower letters when they're a little too long. Then the sign leaves out its vehicle, which
/// is on the strip below it too, and at last everything gets smaller.
private struct SignAndName: View {
    let line: Line
    let name: String
    @Environment(\.dynamicTypeSize) private var size
    @Environment(\.widgetRenderingMode) private var mode
    @ScaledMetric(relativeTo: .subheadline) private var points = 15.0

    var body: some View {
        GeometryReader { room in
            let wide = { (text: String, weight: CGFloat, width: CGFloat) in (text as NSString).size(withAttributes: [.font: UIFont.plex(points, weight, width: width)]).width }
            // The sign has a circle, and its name has room around it where that's on its own colour.
            let sign = wide(line.name, 700, 100) + (mode == .fullColor ? 16 : 0), circle = points * 25 / 15 + 4, widths: [CGFloat] = [100, 92, 84, 75]
            let left = room.size.width - sign - 7, fits = { (width: CGFloat, left: CGFloat) in wide(name, 600, width) + 1 < left }
            let isBare = !fits(widths.last!, left - circle), width = widths.first { fits($0, isBare ? left : left - circle) }
            HStack(spacing: 7) {
                // It keeps its size unless where it goes would have too little room.
                LineChip(line: line, isBare: isBare).frame(maxWidth: min(sign + (isBare ? 0 : circle), room.size.width * 0.68)).fixedSize(horizontal: false, vertical: true)
                Text(name).font(.plex(.subheadline, .semibold, width: width ?? 75, at: size)).lineLimit(1).minimumScaleFactor(width == nil ? 0.8 : 1)
            }
            .frame(width: room.size.width, height: room.size.height, alignment: .leading)
        }
    }
}

/// Said in place of the lines.
private struct Words: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View { Text(text).font(.plex(.subheadline)).foregroundStyle(.secondary).multilineTextAlignment(.leading) }
}

/// Has iOS ask for new moments.
private struct UpdateButton: View {
    let isDue: Bool

    var body: some View {
        Button(intent: Update()) {
            Group {
                if isDue { Coin(picture: Image(.again), fill: .blue, ink: .white, side: 24) } else { Image(.again).font(.system(size: 14, weight: .medium)).foregroundStyle(.secondary).frame(width: 24, height: 24) }
            }
            .contentShape(.rect.inset(by: -10))
        }
        .buttonStyle(.plain).accessibilityLabel("Update")
    }
}

struct Update: AppIntent {
    static let title: LocalizedStringResource = "Update"
    static let isDiscoverable = false

    /// iOS asks a widget for new moments after each tap, and that does the rest.
    func perform() async throws -> some IntentResult { .result() }
}

private extension Countdown.Fonts {
    static let row = Countdown.Fonts(minutes: .plex(26, .bold), time: .plex(19, .semibold), unit: .plex(12, .medium))
    /// Large enough for anyone, so these stay as they are.
    static let huge = Countdown.Fonts(minutes: fixed(46, .bold), time: fixed(36, .semibold), unit: fixed(16, .medium))

    private static func fixed(_ size: CGFloat, _ weight: Font.Weight) -> Font { .custom("IBM Plex Sans", fixedSize: size).weight(weight) }
}

private extension Font {
    /// For a widget's numbers, which have a size between Apple's styles.
    static func plex(_ size: CGFloat, _ weight: Weight) -> Font { .custom("IBM Plex Sans", size: size, relativeTo: .body).weight(weight) }
}
