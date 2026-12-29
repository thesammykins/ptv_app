import AppIntents
import SwiftUI
import WidgetKit

/// A line, where it goes and how long until it leaves, in the smallest widget.
struct OneLine: View {
    let shown: Shown
    /// What a tap opens.
    let link: URL
    let now: Int
    let clock: Clock
    let isDue: Bool

    var body: some View {
        let due = shown.way.best(now)
        VStack(alignment: .leading, spacing: 0) {
            LineChip(line: shown.near.line)
            Name(text: shown.toward(due), style: .subheadline).lineLimit(2).minimumScaleFactor(0.8).padding(.top, 3).layoutPriority(1)
            Spacer(minLength: 0)
            HStack(spacing: 0) {
                if let due { Countdown(due: due, now: now, clock: clock, fonts: .huge).minimumScaleFactor(0.7).invalidatableContent() }
                Spacer(minLength: 4)
                UpdateButton(isDue: isDue)
            }
            // A name on two lines takes some of the room above and below the number.
            .frame(minHeight: 34, maxHeight: 44)
            Spacer(minLength: 0)
            Ahead(shown: shown, now: now, clock: clock, side: 24)
        }
        .widgetURL(link)
    }
}

/// What a widget says when it has nothing to show, which is at the bottom of a small one.
struct Alone: View {
    let words: String
    let isDue: Bool
    @Environment(\.widgetFamily) private var family

    var body: some View {
        Words(words).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: family == .systemSmall ? .bottomLeading : .center).overlay(alignment: .topTrailing) { UpdateButton(isDue: isDue) }
    }
}

/// The next half hour, or whatever stands in for it when that has nothing to draw.
struct Ahead: View {
    let shown: Shown
    let now: Int
    let clock: Clock
    let side: CGFloat

    var body: some View {
        let way = shown.way, soon = way.ahead(now)
        Group {
            if !way.bus.isEmpty { Text(Bused.words).foregroundStyle(Color.warning) } else if soon.contains(where: { $0.at - now < 1_680 }) {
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
/// something below it says too, and at last everything gets smaller.
struct SignAndName: View {
    let line: Line
    let name: String
    @Environment(\.dynamicTypeSize) private var size
    @Environment(\.widgetRenderingMode) private var mode
    @ScaledMetric(relativeTo: .subheadline) private var points = 15.0

    var body: some View {
        GeometryReader { room in
            // The sign has a circle, and its name has room around it where that's on its own colour.
            let sign = width(of: line.name, points, 700) + (mode == .fullColor ? 16 : 0), circle = points * 25 / 15 + 4, widths: [CGFloat] = [100, 92, 84, 75]
            let left = room.size.width - sign - 7, fits = { (narrow: CGFloat, left: CGFloat) in width(of: name, points, 600, narrow) + 1 < left }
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

/// How wide some text will be, for what has to know before it draws. `ViewThatFits` makes every view that it tries, and iOS stops a
/// widget that takes more than about 30 MB.
func width(of text: String, _ points: CGFloat, _ weight: CGFloat, _ narrow: CGFloat = 100) -> CGFloat { (text as NSString).size(withAttributes: [.font: UIFont.plex(points, weight, width: narrow)]).width }

/// Said in place of what a widget usually shows.
struct Words: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View { Text(text).font(.plex(.subheadline)).foregroundStyle(.secondary).multilineTextAlignment(.leading) }
}

/// Has iOS ask for new moments.
struct UpdateButton: View {
    let isDue: Bool

    var body: some View {
        Tool(intent: Update()) { if isDue { Coin(picture: Image(.again), fill: .blue, ink: .white, side: 24) } else { ToolMark(.again) } }.accessibilityLabel("Update")
    }
}

/// A button that's easier to hit than it is large.
struct Tool<Does: AppIntent, Face: View>: View {
    let intent: Does
    @ViewBuilder let face: Face

    var body: some View { Button(intent: intent) { face.contentShape(.rect.inset(by: -10)) }.buttonStyle(.plain) }
}

struct ToolMark: View {
    let picture: ImageResource

    init(_ picture: ImageResource) { self.picture = picture }

    var body: some View { Image(picture).font(.system(size: 14, weight: .medium)).foregroundStyle(.secondary).frame(width: 24, height: 24) }
}

struct Update: AppIntent {
    static let title: LocalizedStringResource = "Update"
    static let isDiscoverable = false

    /// iOS asks a widget for new moments after each tap, and that does the rest.
    func perform() async throws -> some IntentResult { .result() }
}

extension Shown {
    /// Opens it in the app, from the stop closest to `spot`.
    func link(from spot: Here) -> URL { WidgetLink.line(FollowedLine(line: near.line, spot: spot), way.direction).url }
}

extension Bused {
    static let words = "Buses are replacing trains"
}

extension Countdown.Fonts {
    static let row = Countdown.Fonts(minutes: .plex(26, .bold), time: .plex(19, .semibold), unit: .plex(12, .medium))
    /// Large enough for anyone, so these stay as they are.
    static let large = Countdown.Fonts(minutes: fixed(38, .bold), time: fixed(30, .semibold), unit: fixed(14, .medium))
    static let huge = Countdown.Fonts(minutes: fixed(46, .bold), time: fixed(36, .semibold), unit: fixed(16, .medium))

    private static func fixed(_ size: CGFloat, _ weight: Font.Weight) -> Font { .custom("IBM Plex Sans", fixedSize: size).weight(weight) }
}

extension Font {
    /// For a widget's own sizes, which are between Apple's styles.
    static func plex(_ size: CGFloat, _ weight: Weight) -> Font { .custom("IBM Plex Sans", size: size, relativeTo: .body).weight(weight) }
}
