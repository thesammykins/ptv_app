import SwiftUI

extension Color {
    /// Behind everything.
    static let ground = Color(.systemGroupedBackground)
}

/// The space between what's on the sheet and its edge.
let edge: CGFloat = 20

extension EnvironmentValues {
    /// Whether the text is too large for two things side by side.
    var isLarge: Bool { dynamicTypeSize.isAccessibilitySize }

    /// Whether a number and a name can't share a line either.
    var isHuge: Bool { dynamicTypeSize >= .accessibility3 }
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
    /// Whether `toward` is left out for want of room, on a screen that then shows it below.
    var isCut: Binding<Bool>?
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        if let toward, let isCut {
            ViewThatFits(in: .horizontal) {
                ForEach([100, 90, 80], id: \.self) { width in both { Text(toward).font(.plex(.body, .semibold, width: width, at: size)).lineLimit(1) }.onAppear { isCut.wrappedValue = false } }
                LineChip(line: line).onAppear { isCut.wrappedValue = true }
            }
        } else { both { if let toward { Name(text: toward).lineLimit(1).minimumScaleFactor(0.75) } } }
    }

    private func both(@ViewBuilder _ sign: () -> some View) -> some View {
        HStack(spacing: 8) {
            LineChip(line: line).layoutPriority(1)
            sign()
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
