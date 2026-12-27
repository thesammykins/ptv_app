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
                            if way.bused == nil { Text(clock.on(way.arrive, now: now)).font(.title3.bold()).monospacedDigit().frame(minWidth: time, alignment: .leading) }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(name)
                                if !more.isEmpty { Text(more).font(.footnote).foregroundStyle(.secondary) }
                                if let tight = way.tight { Text(tight.upperFirst).font(.footnote).foregroundStyle(Color.warning) }
                            }
                            Spacer(minLength: 0)
                            if on { Image(systemName: "checkmark").fontWeight(.semibold) }
                        }
                        .multilineTextAlignment(.leading).padding(.horizontal, 18).padding(.vertical, 14).frame(minHeight: 72).contentShape(.rect)
                    }
                    .buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .background(Color.item, in: .rect(cornerRadius: corner)).padding(.horizontal, 16).padding(.top, 24)
        }
        .presentationDetents([.medium, .large]).presentationBackground(Color.ground)
    }
}
