import SwiftUI

extension Color {
    /// Behind everything.
    static let ground = Color(.systemGroupedBackground)
    /// Between things that would otherwise touch, such as a vehicle and its line. The system's own styles would let glass show through.
    static let item = Color(.secondarySystemGroupedBackground)
    /// Late, tight, or otherwise worth a second look. Apple's own orange is too light to read on white.
    static let warning = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(rgb: 0xFFB340) : UIColor(rgb: 0xA05A00) })
}

/// The app's own spring, for what the system doesn't move.
extension Animation {
    static let move = snappy(duration: 0.4)
}

/// The space between what's on the sheet and its edge.
let edge: CGFloat = 20

private extension UIColor {
    convenience init(rgb: Int) { self.init(red: CGFloat(rgb >> 16 & 255) / 255, green: CGFloat(rgb >> 8 & 255) / 255, blue: CGFloat(rgb & 255) / 255, alpha: 1) }

    var luminance: CGFloat {
        var (r, g, b): (CGFloat, CGFloat, CGFloat) = (0, 0, 0)
        getRed(&r, green: &g, blue: &b, alpha: nil)
        let light = [r, g, b].map { $0 <= 0.03928 ? $0 / 12.92 : pow(($0 + 0.055) / 1.055, 2.4) }
        return 0.2126 * light[0] + 0.7152 * light[1] + 0.0722 * light[2]
    }

    /// Black or white, whichever is easier to read on it.
    var ink: Color { 1.05 / (luminance + 0.05) > (luminance + 0.05) / 0.05 ? .white : .black }

    var stroke: Color { Color(UIColor { $0.userInterfaceStyle == .dark ? self.onDark : self }) }

    /// Lighter where the ground is dark and it would get lost, and as vivid as before.
    var onDark: UIColor {
        // Three times as bright as a dark item, which is what a thin stroke needs.
        let enough = 3 * (UIColor(rgb: 0x2C2C2E).luminance + 0.05)
        guard luminance + 0.05 < enough else { return self }
        var (h, s, b): (CGFloat, CGFloat, CGFloat) = (0, 0, 0)
        getHue(&h, saturation: &s, brightness: &b, alpha: nil)
        var colour = self
        while colour.luminance + 0.05 < enough, b < 1 || s > 0.05 {
            if b < 1 { b = min(1, b + 0.04) } else { s -= 0.04 }
            colour = UIColor(hue: h, saturation: s, brightness: b, alpha: 1)
        }
        return colour
    }
}

extension Line {
    private var own: UIColor { UIColor(rgb: colour ?? 0x5F6570) }

    /// PTV's own colour, for its signs.
    var fill: Color { Color(own) }

    /// Black or white, whichever is easier to read on `fill`.
    var ink: Color { own.ink }

    /// Its colour for a thin stroke, such as the Lilydale line's navy on a dark screen.
    var stroke: Color { own.stroke }

    /// PTV's colour for this kind of service, as on its signs. V/Line and its coaches have theirs as their own already.
    private var service: UIColor {
        switch kind {
        case .train where live: UIColor(rgb: 0x0072CE)
        case .tram: UIColor(rgb: 0x78BE20)
        case .bus: UIColor(rgb: 0xFF8200)
        case .train, .coach: own
        }
    }

    /// For the vehicle, wherever it's drawn.
    var coat: Color { Color(service) }
    var coatInk: Color { service.ink }
    var coatStroke: Color { service.stroke }

    /// Whether its name leaves no room beside it for where it goes, such as "Skybus - Melbourne Airport - Melbourne City".
    var isLong: Bool { name.count > 14 }

    /// The vehicle, from the front. V/Line's trains have one of their own.
    var glyph: Image { Image(kind == .train && !live ? .vline : ImageResource(name: kind.rawValue, bundle: .main)) }
}

extension EnvironmentValues {
    /// Whether the text is too large for two things side by side.
    var isLarge: Bool { dynamicTypeSize.isAccessibilitySize }

    /// Whether a number and a name can't share a line either.
    var isHuge: Bool { dynamicTypeSize >= .accessibility3 }
}

/// A line as PTV's signs have it: what kind of service it is, in a circle, and then its name in its own colour.
struct LineChip: View {
    let line: Line
    @ScaledMetric(relativeTo: .subheadline) private var side = 25

    var body: some View {
        HStack(spacing: 4) {
            line.glyph.resizable().scaledToFit().padding(side * 0.175).frame(width: side, height: side).foregroundStyle(line.coatInk).background(line.coat, in: .circle)
            Text(line.name).font(.plex(.subheadline, .bold)).lineLimit(1).minimumScaleFactor(0.6).padding(.horizontal, 8).frame(minHeight: side).foregroundStyle(line.ink).background(line.fill, in: .rect(cornerRadius: 6))
        }
        // A dark bar of glass would lighten what's in it, and PTV's colours have to stay as they are.
        .environment(\.backgroundMaterial, nil)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(line.name) \(line.kind.word)")
    }
}

/// A line and where it goes, which is below when the text is large or the line's name is long.
struct LineAnd<Sign: View>: View {
    let line: Line
    @ViewBuilder let sign: Sign
    @Environment(\.isLarge) private var isLarge
    @Environment(\.isHuge) private var isHuge

    var body: some View {
        let layout = isLarge || line.isLong ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 8))
        layout {
            // The words beside it have a second line to go on to.
            LineChip(line: line).layoutPriority(1)
            sign.lineLimit(isHuge ? nil : 2)
        }
    }
}

/// A line and where it goes, at the top of its own screen. The bar there doesn't grow with the text, so large words go below it.
struct LineTitle: View {
    let line: Line
    /// Nil when it's below.
    let toward: String?

    var body: some View {
        HStack(spacing: 8) {
            LineChip(line: line).layoutPriority(1)
            if let toward { Name(text: toward).lineLimit(1).minimumScaleFactor(0.75) }
        }
    }
}

/// Words with a number at their end, which goes below them when the text is huge.
struct WordsAndCount<Words: View, Count: View>: View {
    var alignment = VerticalAlignment.center
    @ViewBuilder let words: Words
    @ViewBuilder let count: Count
    @Environment(\.isHuge) private var isHuge

    var body: some View {
        let layout = isHuge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(alignment: alignment, spacing: 10))
        layout {
            words.frame(maxWidth: .infinity, alignment: .leading)
            count
        }
    }
}

extension View {
    /// Keeps what has a shape to fit in from growing until it hides the rest.
    func staysCompact() -> some View { dynamicTypeSize(...DynamicTypeSize.accessibility2) }
}

/// How long until something leaves, or when it does. It's struck out when it won't.
struct Countdown: View {
    let due: Due
    let now: Int
    let clock: Clock

    var body: some View {
        let left = minutes(to: due.at, from: now), counts = due.counts(now)
        HStack(alignment: .firstTextBaseline, spacing: 3) {
            Text(!counts ? clock.time(due.at) : left == 0 ? "Now" : "\(left)")
                .font(counts ? .plex(.largeTitle, .bold) : .plex(.title2, .semibold))
                .strikethrough(due.gone != .no)
                .contentTransition(.numericText(countsDown: true))
            if counts, left > 0 { Text("min").font(.plex(.footnote, .medium)) }
        }
        .lineLimit(1).fixedSize()
        .animation(.move, value: counts ? left : due.at)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(!counts ? clock.time(due.at) : left == 0 ? "Now" : "\(left) min")
    }
}

extension Due {
    /// Whether to count down to it. Only live times are sure enough, and past an hour a clock is easier.
    func counts(_ now: Int) -> Bool { gone == .no && late != nil && at - now < 3_600 }
}

/// What matters most, which stays in sight while the rest scrolls below it. Large text needs all of the room.
struct HeadAndRest<Head: View, Rest: View>: View {
    let screens: Screens
    @ViewBuilder let head: Head
    @ViewBuilder let rest: Rest
    @State private var height: CGFloat = 0
    @Environment(\.isLarge) private var isLarge

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if isLarge { head }
                rest
            }
            .frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 16)
        }
        .scrollIndicators(.hidden).fadesWhenLow()
        .safeAreaBar(edge: .top) { if !isLarge { head.padding(.bottom, 10).onGeometryChange(for: CGFloat.self, of: \.size.height) { height = $0 } } }
        .onChange(of: isLarge ? 0 : height) { screens.head = $1 }
        // The screen that was on top of it had its own.
        .onAppear { screens.head = isLarge ? 0 : height }
    }
}

/// Sets off on what the rider picked, at the bottom of the sheet.
struct GoButton: View {
    let act: () -> Void

    var body: some View {
        Button(action: act) { Text("Go").font(.plex(.headline, .semibold)).frame(maxWidth: .infinity, minHeight: 34) }
            .buttonStyle(.glassProminent).buttonBorderShape(.capsule).padding(.horizontal, edge).padding(.bottom, 8).transition(.blurReplace)
    }
}

extension View {
    /// Hides what scrolls as the sheet goes down, because a sliver of it says nothing.
    func fadesWhenLow() -> some View { visualEffect { $0.opacity(min(1, max(0, ($1.size.height - 24) / 72))) } }

    /// For a screen in the sheet, which shows the sheet's own glass.
    func onSheet() -> some View { scrollContentBackground(.hidden).containerBackground(.clear, for: .navigation).navigationBarTitleDisplayMode(.inline) }

    /// For a row of a list, which has no colour or lines of its own.
    func plainRow() -> some View { listRowBackground(Color.clear).listRowSeparator(.hidden).listRowInsets(.init(top: 6, leading: edge, bottom: 6, trailing: edge)) }
}
