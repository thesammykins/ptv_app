import SwiftUI

/// Asks when the rider travels. Closing it keeps what it shows.
struct TravelSheet: View {
    let follows: Follows
    @State private var travel: Travel
    /// The time that the wheel is open for.
    @State private var open: WritableKeyPath<Travel, Int>?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.isLarge) private var isLarge
    private let clock = Clock()

    init(follows: Follows) {
        self.follows = follows
        _travel = State(initialValue: follows.travel)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section { days }.listRowBackground(Color.clear).listRowInsets(.init())
                Section {
                    part("Morning", \.morning, 6...26)
                    part("Evening", \.evening, 24...48)
                }
            }
            .listSectionSpacing(16).contentMargins(.top, 8, for: .scrollContent).barTitle("When do you travel?")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done", image: .done) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .onDisappear { follows.travel = travel }
    }

    private var days: some View {
        HStack(spacing: 6) {
            ForEach(week.indices, id: \.self) { day in
                let isOn = travel.days.contains(day)
                Button { if isOn { travel.days.remove(day) } else { travel.days.insert(day) } } label: {
                    Circle().fill(isOn ? AnyShapeStyle(.tint) : AnyShapeStyle(.fill.tertiary)).frame(maxWidth: 46, maxHeight: 46)
                        .overlay { Text(week[day].prefix(1)).fontWeight(isOn ? .semibold : .regular).foregroundStyle(isOn ? AnyShapeStyle(.white) : AnyShapeStyle(.primary)) }
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.plain).accessibilityLabel(week[day]).accessibilityAddTraits(.isToggle).accessibilityValue(isOn ? "On" : "Off")
            }
        }
        .staysCompact().sensoryFeedback(.selection, trigger: travel.days)
    }

    /// Part of the day, between two times that open a wheel of half hours.
    @ViewBuilder private func part(_ name: String, _ span: WritableKeyPath<Travel, Span>, _ range: ClosedRange<Int>) -> some View {
        let from = span.appending(path: \.from), to = span.appending(path: \.to)
        let layout = isLarge ? AnyLayout(VStackLayout(alignment: .leading)) : AnyLayout(HStackLayout())
        layout {
            Text(name).frame(maxWidth: .infinity, alignment: .leading)
            let times = ForEach([from, to], id: \.self) { at in time(at, "\(name) \(at == from ? "start" : "end")") }
            ViewThatFits(in: .horizontal) {
                HStack { times }
                VStack(alignment: .leading) { times }
            }
            .layoutPriority(1)
        }
        if let open, open == from || open == to {
            Picker(name, selection: Binding { travel[keyPath: open] } set: { set(span, open == from, $0) }) { ForEach(range, id: \.self) { Text(clock.half($0)) } }.pickerStyle(.wheel).labelsHidden().frame(height: 150)
        }
    }

    private func time(_ at: WritableKeyPath<Travel, Int>, _ name: String) -> some View {
        Button { withAnimation(.move) { open = open == at ? nil : at } } label: { Text(clock.half(travel[keyPath: at])).lineLimit(1).fixedSize() }
            .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(open == at ? .accentColor : .secondary).foregroundStyle(open == at ? AnyShapeStyle(.tint) : AnyShapeStyle(.primary)).accessibilityLabel(name).accessibilityValue(clock.half(travel[keyPath: at]))
    }

    /// Moves one end, and the other out of its way.
    private func set(_ span: WritableKeyPath<Travel, Span>, _ isStart: Bool, _ half: Int) {
        let now = travel[keyPath: span]
        travel[keyPath: span] = isStart ? Span(from: half, to: max(half, now.to)) : Span(from: min(half, now.from), to: half)
    }
}
