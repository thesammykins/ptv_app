import SwiftUI

/// Asks when to leave, or when to be there.
struct WhenSheet: View {
    let now: Int
    let opened: Opened
    let onDone: (Time) -> Void
    @State private var kind: Kind
    @State private var at: Date
    @Environment(\.dismiss) private var dismiss

    private enum Kind: String, CaseIterable {
        case now = "Now"
        case leave = "Leave"
        case arrive = "Arrive by"
    }

    init(time: Time, now: Int, opened: Opened, onDone: @escaping (Time) -> Void) {
        (self.now, self.opened, self.onDone) = (now, opened, onDone)
        let (kind, at): (Kind, Int) = switch time { case .now: (.now, (now + 1_799) / 300 * 300); case .leave(let at): (.leave, at); case .arrive(let at): (.arrive, at) }
        _kind = State(initialValue: kind)
        _at = State(initialValue: Date(timeIntervalSince1970: TimeInterval(at)))
    }

    var body: some View {
        VStack(spacing: 12) {
            Picker("When", selection: $kind.animation(.move)) { ForEach(Kind.allCases, id: \.self) { Text($0.rawValue) } }.pickerStyle(.segmented).controlSize(.large)
            DatePicker("Time", selection: $at, in: Date(timeIntervalSince1970: TimeInterval(now))...last).datePickerStyle(.wheel).labelsHidden().environment(\.timeZone, melbourne.timeZone).environment(\.calendar, melbourne)
                .disabled(kind == .now).opacity(kind == .now ? 0.3 : 1)
            Button {
                let time = Int(at.timeIntervalSince1970) / 60 * 60
                onDone(kind == .now ? .now : kind == .leave ? .leave(time) : .arrive(time))
                dismiss()
            } label: { Text("Done").fontWeight(.semibold).frame(maxWidth: .infinity) }
                .buttonStyle(.glassProminent).controlSize(.extraLarge)
        }
        .padding(.horizontal, 20).padding(.top, 28).presentationDetents([.height(400), .large]).presentationBackground(Color.ground)
    }

    /// The end of the last day that the timetable covers.
    private var last: Date {
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = .gmt
        let day = utc.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: TimeInterval(opened.lastDay * 86_400)))
        return melbourne.date(bySettingHour: 23, minute: 59, second: 0, of: melbourne.date(from: day)!)!
    }
}
