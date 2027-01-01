import SwiftUI

/// Every step of a trip from one of its stages on. Nobody has times for a bus that suddenly replaces a train, or for what comes after it.
struct StageList: View {
    let trip: Itinerary
    var from = 0
    /// What to call where it ends.
    let goal: String
    let clock: Clock
    @ScaledMetric(relativeTo: .footnote) private var time = 40

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(trip.stages.enumerated()).dropFirst(from), id: \.offset) { i, stage in
                switch stage {
                case .walk(let from, let to, _, let via): walk(from, to, via, i + 1 < trip.stages.count ? trip.stages[i + 1].ride : nil)
                case .ride(let ride): self.ride(ride, isAfterWalk: i > 0 && trip.stages[i - 1].ride == nil)
                }
            }
            if let bused = trip.bused {
                loose(bused.line, shortName(bused.to), "Replacement bus from \(shortName(bused.from)), no set times")
                ForEach(Array((bused.after.map { Itinerary($0).stages } ?? []).enumerated()), id: \.offset) { _, stage in
                    switch stage {
                    case .ride(let ride): loose(ride.line, sign(ride.toward), "From \(shortName(ride.from.name)), off at \(shortName(ride.to.name))")
                    case .walk(_, _, _, let via) where !via.isEmpty:
                        Text(via).font(.plex(.footnote)).foregroundStyle(.secondary).padding(.horizontal, edge).padding(.bottom, 10)
                    case .walk: EmptyView()
                    }
                }
            }
        }
    }

    private func walk(_ from: Int, _ to: Int, _ via: String, _ next: Riding?) -> some View {
        let place = next.map { [trip.elsewhere($0), $0.place.replacing("the bus on", with: "the replacement bus on")].compactMap(\.self).joined(separator: ", ") } ?? (trip.bused == nil ? goal : "the replacement bus")
        return row(from, isQuiet: true) {
            Path { $0.move(to: .init(x: 4, y: 4)); $0.addLine(to: .init(x: 4, y: 400)) }.stroke(.secondary, style: .init(lineWidth: 2.5, lineCap: .round, dash: [0, 6]))
        } words: {
            Text(via.isEmpty ? "Walk \(walkMinutes(to - from)) min to \(place)" : "\(via) · \(walkMinutes(to - from)) min").foregroundStyle(.secondary)
            if let trouble = next?.trouble(clock) { Text(trouble).foregroundStyle(Color.warning) }
        }
    }

    private func ride(_ ride: Riding, isAfterWalk: Bool) -> some View {
        let start = ride.line.replaces ? isAfterWalk ? "" : "Replacement bus, " : !ride.platform.isEmpty ? "\(ride.place.upperFirst), " : isAfterWalk ? "" : "\(lastStreet(ride.from.name)), "
        return row(ride.depart) { RoundedRectangle(cornerRadius: 4).fill(ride.line.stroke) } words: {
            LineAnd(line: ride.line) { Name(text: sign(ride.toward), style: .subheadline) }
            Text("\(start)\(some(ride.calls.count - 1, "stop")), off at \(shortName(ride.to.name)) \(clock.time(ride.arrive))").foregroundStyle(.secondary)
            ForEach(ride.stays, id: \.at) { stay in Text("Stay on at \(shortName(stay.at))" + (stay.becomes.map { ", where it becomes the \($0.name) \($0.kind.word)" } ?? "")) }
            // A walk before the ride has already said so.
            if !isAfterWalk, let trouble = ride.trouble(clock) { Text(trouble).foregroundStyle(Color.warning) }
            if let late = late(ride.late) { Text(late).foregroundStyle(Color.warning) }
        }
    }

    private func loose(_ line: Line, _ toward: String, _ how: String) -> some View {
        row(nil) { RoundedRectangle(cornerRadius: 4).fill(line.stroke) } words: {
            LineAnd(line: line) { Name(text: toward, style: .subheadline) }
            Text(how).foregroundStyle(.secondary)
        }
    }

    private func row(_ at: Int?, isQuiet: Bool = false, @ViewBuilder rail: () -> some View, @ViewBuilder words: () -> some View) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Text(at.map(clock.time) ?? "").foregroundStyle(isQuiet ? .secondary : .primary).frame(width: time, alignment: .leading).padding(.top, 3)
            Color.clear.frame(width: 8).overlay(alignment: .top) { rail() }.clipped()
            VStack(alignment: .leading, spacing: 3) { words() }.multilineTextAlignment(.leading).padding(.top, 3).padding(.bottom, 10)
            Spacer(minLength: 0)
        }
        .font(.plex(.footnote)).frame(minHeight: 44, alignment: .top).fixedSize(horizontal: false, vertical: true).padding(.horizontal, edge).accessibilityElement(children: .combine)
    }
}
