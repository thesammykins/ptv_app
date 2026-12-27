import SwiftUI

extension Color {
    /// Behind everything.
    static let ground = Color(.systemGroupedBackground)
    /// Something in a group, such as a line or a stop.
    static let item = Color(.secondarySystemGroupedBackground)
    /// Less important than what it sits beside.
    static let quiet = Color.secondary
    /// Late, tight, or otherwise worth a second look. Apple's own orange is too light to read on white.
    static let warning = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(rgb: 0xFFB340) : UIColor(rgb: 0xA05A00) })
}

/// The app's springs, so that everything on its way somewhere moves alike.
extension Animation {
    static let move = snappy(duration: 0.4)
    static let quick = snappy(duration: 0.3)
    static let slow = snappy(duration: 0.55)
}

/// How round a group of things is.
let corner: CGFloat = 26

/// The space between what floats and the edge of the screen.
let edge: CGFloat = 12

private extension UIColor {
    convenience init(rgb: Int) { self.init(red: CGFloat(rgb >> 16 & 255) / 255, green: CGFloat(rgb >> 8 & 255) / 255, blue: CGFloat(rgb & 255) / 255, alpha: 1) }

    var luminance: CGFloat {
        var (r, g, b): (CGFloat, CGFloat, CGFloat) = (0, 0, 0)
        getRed(&r, green: &g, blue: &b, alpha: nil)
        let light = [r, g, b].map { $0 <= 0.03928 ? $0 / 12.92 : pow(($0 + 0.055) / 1.055, 2.4) }
        return 0.2126 * light[0] + 0.7152 * light[1] + 0.0722 * light[2]
    }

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

    /// PTV's own colour, for its signs and cards.
    var fill: Color { Color(own) }

    /// Black or white, whichever is easier to read on `fill`.
    var ink: Color { 1.05 / (own.luminance + 0.05) > (own.luminance + 0.05) / 0.05 ? .white : .black }

    /// Its colour for a thin stroke, such as the Lilydale line's navy on a dark screen.
    var stroke: Color {
        let own = own
        return Color(UIColor { $0.userInterfaceStyle == .dark ? own.onDark : own })
    }
}

extension Kind {
    /// The vehicle, from the front or the side.
    var glyph: Image { Image(self == .coach ? "bus" : rawValue) }
}

extension EnvironmentValues {
    /// Whether the text is too large for two things side by side.
    var isLarge: Bool { dynamicTypeSize.isAccessibilitySize }

    /// Whether a number and a name can't share a line either.
    var isHuge: Bool { dynamicTypeSize >= .accessibility3 }
}

/// A line's name in its own colour, with what kind of vehicle it is.
struct LineChip: View {
    let line: Line
    /// Whether it's on the line's own colour.
    var turned = false
    @ScaledMetric(relativeTo: .subheadline) private var side = 14

    var body: some View {
        HStack(spacing: 5) {
            line.kind.glyph.resizable().scaledToFit().frame(width: side, height: side)
            Text(line.name).font(.subheadline.weight(.medium)).lineLimit(1).minimumScaleFactor(0.6)
        }
        .padding(.horizontal, 7).padding(.vertical, 3)
        .foregroundStyle(turned ? line.fill : line.ink)
        .background(turned ? line.ink : line.fill, in: .rect(cornerRadius: 9))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(line.name) \(line.kind.word)")
    }
}

/// A line and where it goes, which is below when the text is large.
struct LineAnd<Sign: View>: View {
    let line: Line
    var turned = false
    let passage: Passage?
    @ViewBuilder let sign: Sign
    @Environment(\.isLarge) private var isLarge
    @Environment(\.isHuge) private var isHuge

    var body: some View {
        let layout = isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 8))
        layout {
            // The words beside it have a second line to go on to.
            LineChip(line: line, turned: turned).layoutPriority(1).travels("chip", passage)
            sign.lineLimit(isHuge ? nil : 2).travels("sign", passage)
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
    /// Keeps what floats over a screen, or has a shape to fit in, from growing until it hides the rest.
    func staysCompact() -> some View { dynamicTypeSize(...DynamicTypeSize.accessibility2) }
}

/// How long until something leaves, or when it does. It's struck out when it won't.
struct Countdown: View {
    let due: Due
    let now: Int
    let clock: Clock
    var huge = false
    @ScaledMetric(relativeTo: .largeTitle) private var hugeMinutes = 68
    @ScaledMetric(relativeTo: .largeTitle) private var hugeTime = 52

    var body: some View {
        let left = minutes(to: due.at, from: now), counts = due.counts(now)
        HStack(alignment: .firstTextBaseline, spacing: 3) {
            Text(!counts ? clock.time(due.at) : left == 0 ? "Now" : "\(left)")
                .font(huge ? .system(size: counts && left > 0 ? hugeMinutes : hugeTime, weight: .bold) : counts ? .largeTitle.bold() : .title2.weight(.semibold))
                .strikethrough(due.gone != .no)
                .contentTransition(.numericText(countsDown: true))
            if counts, left > 0 { Text("min").font(huge ? .title3 : .footnote).fontWeight(.medium) }
        }
        .monospacedDigit().lineLimit(1).fixedSize()
        .animation(.quick, value: counts ? left : due.at)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(!counts ? clock.time(due.at) : left == 0 ? "Now" : "\(left) min")
    }
}

extension Due {
    /// Whether to count down to it. Only live times are sure enough, and past an hour a clock is easier.
    func counts(_ now: Int) -> Bool { gone == .no && late != nil && at - now < 3_600 }
}

extension EnvironmentValues {
    /// Whether there's room for something to stay in sight while the rest scrolls below it.
    @Entry var isTall = true
    /// Whether the map is beside the screens, and always shows.
    @Entry var isWide = false
}

/// What matters most, which stays in sight when there's room, and the rest below it.
struct HeadAndRest<Head: View, Rest: View>: View {
    @ViewBuilder let head: Head
    @ViewBuilder let rest: Rest
    @Environment(\.isTall) private var isTall

    var body: some View {
        if isTall {
            VStack(spacing: 10) {
                // A list below it would squeeze it when the screen is short.
                head.fixedSize(horizontal: false, vertical: true)
                ScrollView { rest.padding(.bottom, 12) }.scrollIndicators(.hidden).clipShape(Below())
            }
            .padding(.horizontal, edge)
        } else {
            ScrollView {
                VStack(spacing: 10) {
                    head
                    rest
                }
                .padding(.horizontal, edge).padding(.bottom, 12)
            }
            .scrollIndicators(.hidden)
        }
    }

    /// Round at the top, and past the bottom, where things scroll on behind what floats there.
    private struct Below: Shape {
        func path(in rect: CGRect) -> Path { Path(roundedRect: rect.union(rect.offsetBy(dx: 0, dy: 400)), cornerRadius: corner) }
    }
}

/// Sets off on what the rider picked.
struct GoButton: View {
    let act: () -> Void

    var body: some View {
        Button(action: act) { Text("Go").font(.title3.bold()).frame(maxWidth: .infinity, minHeight: 40) }
            .buttonStyle(.glassProminent).buttonBorderShape(.capsule).transition(.move(edge: .bottom).combined(with: .opacity))
    }
}
