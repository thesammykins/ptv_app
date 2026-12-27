import SwiftUI

/// The trip under way, below the screens that the rider looks at in the meantime.
struct WayBar: View {
    let following: Following
    let now: Int
    let clock: Clock
    let onOpen: (Line?) -> Void

    var body: some View {
        let step = following.step(at: now, clock: clock)
        Button { onOpen(step.line) } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(step.todo).font(.body.weight(.semibold)).lineLimit(2)
                    if !step.brief.isEmpty { Text(step.brief).font(.footnote).monospacedDigit().lineLimit(1) }
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                if let line = step.line { VehicleMark(line: line).frame(width: 34, height: 34) }
            }
            .padding(.leading, 20).padding(.trailing, 14).padding(.vertical, 8).frame(minHeight: 60).contentShape(.rect)
        }
        .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .rect(cornerRadius: 30)).accessibilityHint("Goes back to your trip")
    }
}
