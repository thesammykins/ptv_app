import SwiftUI

extension Font {
    /// IBM Plex Sans, the closest free type to what's on PTV's signs. It has the size of Apple's own styles and grows as they do. Its digits are all one width, so times line up.
    static func plex(_ style: TextStyle, _ weight: Weight = .regular) -> Font { .custom("IBM Plex Sans", size: style.apple.size, relativeTo: style).weight(weight) }

    /// The same letters with a `width` of their own, from 100 down to 75. SwiftUI can't ask for one, so this doesn't grow by itself.
    static func plex(_ style: TextStyle, _ weight: Weight, width: CGFloat, at size: DynamicTypeSize) -> Font {
        let (apple, points) = style.apple, heavy: CGFloat = weight == .bold ? 700 : weight == .semibold ? 600 : weight == .medium ? 500 : 400
        let font = UIFont.plex(UIFontMetrics(forTextStyle: apple).scaledValue(for: points, compatibleWith: UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(size))), heavy, width: width)
        // SwiftUI makes fonts again from their names when it stores a card or a widget, and keeps them all in one dictionary. Made from `font` itself, this would equal the one from its name but hash differently, which can crash it.
        return .custom(font.fontName, fixedSize: font.pointSize)
    }
}

extension UIFont {
    /// For what UIKit draws. It doesn't grow by itself.
    static func plex(_ size: CGFloat, _ weight: CGFloat, width: CGFloat = 100) -> UIFont {
        UIFont(descriptor: UIFontDescriptor(fontAttributes: [.name: "IBMPlexSans-Regular", .init(rawValue: kCTFontVariationAttribute as String): [axis("wght"): weight, axis("wdth"): width]]), size: size)
    }

    /// The four letters that a font calls an axis, as the number that Apple wants.
    private static func axis(_ name: String) -> Int { name.utf8.reduce(0) { $0 << 8 | Int($1) } }
}

private extension Font.TextStyle {
    /// Its name in UIKit, and its size when the text is as large as Apple ships it.
    var apple: (UIFont.TextStyle, size: CGFloat) {
        switch self {
        case .largeTitle: (.largeTitle, 34)
        case .title2: (.title2, 22)
        case .title3: (.title3, 20)
        case .headline: (.headline, 17)
        case .callout: (.callout, 16)
        case .subheadline: (.subheadline, 15)
        case .footnote: (.footnote, 13)
        case .caption: (.caption1, 12)
        default: (.body, 17)
        }
    }
}

extension View {
    /// The name of a screen, in its bar. The bar's own title only comes in Apple's font.
    func barTitle(_ text: String) -> some View { navigationTitle(text).navigationBarTitleDisplayMode(.inline).toolbar { ToolbarItem(placement: .principal) { Text(text).font(.plex(.headline, .semibold)) } } }
}

/// Where a line goes, or a stop. Its letters get narrower when it's a little too long for its line, as on signs, and one that's longer still wraps.
struct Name: View {
    let text: String
    var style = Font.TextStyle.body
    var weight = Font.Weight.semibold
    @Environment(\.dynamicTypeSize) private var size
    @Environment(\.lineLimit) private var lines

    var body: some View {
        ViewThatFits(in: .horizontal) {
            Text(text).font(.plex(style, weight)).lineLimit(1)
            ForEach([95, 90, 85, 80, 75], id: \.self) { Text(text).font(.plex(style, weight, width: $0, at: size)).lineLimit(1) }
            Text(text).font(lines == 1 ? .plex(style, weight, width: 75, at: size) : .plex(style, weight))
        }
    }
}
