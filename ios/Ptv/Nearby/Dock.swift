import SwiftUI

/// Where to go, at the thumb's end of the screen. Home and work are one tap away once the rider has said where they are.
struct Dock: View {
    let saved: Saved
    let screens: Screens
    let onSettings: () -> Void
    @Environment(\.isLarge) private var isLarge

    var body: some View {
        HStack(spacing: 0) {
            Button { withAnimation(.move) { screens.open(.search(Search())) } } label: {
                HStack(spacing: 12) {
                    // Large words need its room.
                    if !isLarge { Image(systemName: "magnifyingglass").font(.title3.weight(.medium)) }
                    Text("Where to?").font(.body.weight(.medium)).lineLimit(1)
                }
                .padding(.horizontal, 16).frame(maxWidth: .infinity, minHeight: 60, alignment: .leading).contentShape(.rect)
            }
            ForEach(Tag.allCases, id: \.self) { tag in
                side(tag.name, tag.symbol) {
                    let place = saved.places.first { $0.tag == tag }?.place
                    withAnimation(.move) { screens.open(place.map { .trips(Journey(to: $0)) } ?? .search(Search(save: tag))) }
                }
            }
            side("Settings", "gearshape", onSettings)
        }
        .buttonStyle(.plain).padding(.horizontal, 6).glassEffect(.regular.interactive(), in: .capsule)
    }

    private func side(_ name: String, _ symbol: String, _ act: @escaping () -> Void) -> some View {
        Button(name, systemImage: symbol, action: act).labelStyle(.iconOnly).font(.title3).dynamicTypeSize(...DynamicTypeSize.xxLarge).frame(width: 48, height: 60).contentShape(.rect)
    }
}
