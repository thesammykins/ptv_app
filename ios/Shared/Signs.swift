import SwiftUI
import WidgetKit

extension Color {
    /// Between things that would otherwise touch, such as a vehicle and its line. The system's own styles would let glass show through.
    static let item = Color(.secondarySystemGroupedBackground)
    /// Late, tight, or otherwise worth a second look. Apple's own orange is too light to read on white.
    static let warning = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(rgb: 0xFFB340) : UIColor(rgb: 0xA05A00) })
}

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
    var picture: ImageResource { kind == .train && !live ? .vline : ImageResource(name: kind.rawValue, bundle: .main) }
    var glyph: Image { Image(picture) }
}

/// A picture in a circle. A clear or tinted home screen keeps only how solid each part is, so there the picture is a hole in it.
struct Coin: View {
    let picture: Image
    let fill: Color
    let ink: Color
    let side: CGFloat
    @Environment(\.widgetRenderingMode) private var mode

    var body: some View {
        let isHole = mode != .fullColor
        ZStack {
            Circle().fill(fill)
            picture.resizable().scaledToFit().padding(side * 0.175).foregroundStyle(ink).blendMode(isHole ? .destinationOut : .normal)
        }
        .frame(width: side, height: side).compositingGroup(isHole)
    }
}

extension View {
    /// Whether something in it cuts away what's behind, which should stop at its own edge.
    @ViewBuilder func compositingGroup(_ cuts: Bool) -> some View { if cuts { compositingGroup() } else { self } }
}

/// A line as PTV's signs have it: what kind of service it is, in a circle, and then its name in its own colour.
struct LineChip: View {
    let line: Line
    /// Whether to leave out the vehicle, where one beside it says the same.
    var isBare = false
    @Environment(\.widgetRenderingMode) private var mode
    @ScaledMetric(relativeTo: .subheadline) private var side = 25

    var body: some View {
        HStack(spacing: 4) {
            if !isBare { Coin(picture: line.glyph, fill: line.coat, ink: line.coatInk, side: side) }
            let name = Text(line.name).font(.plex(.subheadline, .bold)).lineLimit(1).minimumScaleFactor(0.5)
            // A box around it would be as white as the name on a clear or tinted home screen.
            if mode == .fullColor { name.padding(.horizontal, 8).frame(minHeight: side).foregroundStyle(line.ink).background(line.fill, in: .rect(cornerRadius: 6)) } else { name }
        }
        // A dark bar of glass would lighten what's in it, and PTV's colours have to stay as they are.
        .environment(\.backgroundMaterial, nil)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(line.name) \(line.kind.word)")
    }
}

/// A vehicle on a map or a list of stops.
struct VehicleMark: View {
    let line: Line

    var body: some View {
        Circle().fill(line.coat).stroke(Color.item, lineWidth: 3).overlay { line.glyph.resizable().scaledToFit().padding(6).foregroundStyle(line.coatInk) }.accessibilityHidden(true)
    }
}
