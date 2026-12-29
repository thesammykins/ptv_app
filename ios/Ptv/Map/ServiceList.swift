import SwiftUI

/// Several vehicles to choose from, and where each stops next.
struct ServiceList: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    /// The line that they're all on, unless they're just what a finger covered.
    var line: Line?
    let services: [Service]
    let now: Int
    let clock: Clock
    @Binding var sights: Sights?
    let onKeys: () -> Void
    @State private var next: [Run: NextStop] = [:]
    @Environment(\.isLarge) private var isLarge

    var body: some View {
        List {
            if !parts.hasLiveTimes { Button("Add live times", action: onKeys).fontWeight(.medium).foregroundStyle(.tint).plainRow() } else if services.isEmpty {
                // PTV never says where coaches are, and nobody hears it with no internet, so this can't say that none are running.
                Text("Can’t see any \(line?.kind.words ?? "vehicles") right now").foregroundStyle(.secondary).plainRow()
            }
            ForEach(services, id: \.ride.run) { service in
                Button { screens.path.append(.service(service)) } label: { row(service) }.tint(.primary).plainRow()
            }
        }
        .listStyle(.plain).environment(\.defaultMinListRowHeight, 10).fadesWhenLow()
        .barTitle(line == nil ? "\(services.count) here" : "")
        .toolbar { if let line { ToolbarItem(placement: .principal) { LineTitle(line: line, toward: services.isEmpty || isLarge || line.isLong ? nil : some(services.count, line.kind)) } } }
        .onAppear { screens.head = 0 }
        .task(id: services.map(\.ride.run)) {
            see()
            while !Task.isCancelled {
                let rides = services.map(\.ride)
                if !rides.isEmpty, let said = try? await parts.timetables.ask(planner, { try await $0.next(for: rides, now: parts.now()) }), !Task.isCancelled { next = Dictionary(zip(rides, said).compactMap { ride, stop in stop.map { (ride.run, $0) } }) { $1 } }
                try? await Task.sleep(for: .seconds(30))
            }
        }
    }

    private func row(_ service: Service) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            LineAnd(line: service.line) { Name(text: service.line.replaces ? "Replacement bus" : sign(service.toward)).multilineTextAlignment(.leading) }.frame(minHeight: 32)
            HStack {
                if let age = parts.city.spotted[service.ride.run]?.age(now) { Text(age) } else if let stop = next[service.ride.run] {
                    Text(stopName(stop.stop)).lineLimit(isLarge ? 2 : 1)
                    Spacer(minLength: 8)
                    Text(minutes(to: stop.at, from: now) == 0 ? "Now" : "\(minutes(to: stop.at, from: now)) min").contentTransition(.numericText(countsDown: true))
                } else { Text(" ") }
            }
            .font(.plex(.subheadline)).foregroundStyle(.secondary)
        }
        .padding(.vertical, 4).frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
    }

    private func some(_ n: Int, _ kind: Kind) -> String { "\(n) \(n == 1 ? kind.word : kind.words)" }

    /// Shows all of the line's vehicles. The map stays as close as it is when they're only what was under a finger.
    private func see() {
        guard screens.top == line.map(Screen.running) ?? .services(services) else { return }
        sights = Sights(about: line.map { "running \($0.id)" } ?? "here \(services.map(\.ride.run))", only: line, rider: parts.whereabouts.here, look: services.compactMap { parts.city.spotted[$0.ride.run]?.at }, least: line == nil ? nil : 1_600)
    }
}
