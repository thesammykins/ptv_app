import SwiftUI

/// The ways that the rider can still go, for one who'd rather not go the way the app chose.
struct OtherWays: View {
    let following: Following
    let now: Int
    let clock: Clock
    let onTake: (Itinerary) -> Void
    @Environment(\.dismiss) private var dismiss
    @ScaledMetric(relativeTo: .title3) private var time = 86

    var body: some View {
        let ways = following.ways(now)
        ScrollView {
            VStack(spacing: 0) {
                ForEach(ways, id: \.self) { way in
                    let on = way == following.itinerary, (name, more) = following.change?.name(way, among: ways, now: now) ?? ("", "")
                    Button {
                        onTake(way)
                        dismiss()
                    } label: {
                        HStack(spacing: 12) {
                            if way.bused == nil { Text(clock.on(way.arrive, now: now)).font(.plex(.title3, .bold)).frame(minWidth: time, alignment: .leading) }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(name)
                                if !more.isEmpty { Text(more).font(.plex(.footnote)).foregroundStyle(.secondary) }
                                if let tight = way.tight { Text(tight.upperFirst).font(.plex(.footnote)).foregroundStyle(Color.warning) }
                                if !way.unknown.isEmpty { Text("Step-free access unknown").font(.plex(.footnote)).foregroundStyle(Color.warning) }
                            }
                            Spacer(minLength: 0)
                            if on { Image(.done) }
                        }
                        .multilineTextAlignment(.leading).padding(.horizontal, edge).padding(.vertical, 14).frame(minHeight: 72).contentShape(.rect)
                    }
                    .buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .padding(.top, 20)
        }
        .presentationDetents([.medium, .large])
    }
}
