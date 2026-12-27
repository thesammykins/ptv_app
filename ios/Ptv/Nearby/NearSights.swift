import SwiftUI

/// Puts every line near the rider on the map, with the next vehicle on each.
struct NearSights: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    @Binding var sights: Sights?

    private struct Drawn: Hashable {
        let here: Here?
        let lines: [NearbyLine]?
        let ways: [String: Int]
    }

    var body: some View { Color.clear.task(id: Drawn(here: parts.whereabouts.here, lines: screens.nearby, ways: screens.ways)) { await draw() } }

    private func draw() async {
        guard let here = parts.whereabouts.here else { return sights = nil }
        // The map goes there at once, and the lines follow.
        if sights?.about != "near" { sights = Sights(about: "near", rider: here, look: [here], least: 1_600) }
        var routes: [Sights.Route] = []
        for near in screens.nearby ?? [] where !near.ways.isEmpty {
            guard let ride = near.ways[min(screens.ways[near.line.id] ?? 0, near.ways.count - 1)].best(parts.now())?.ride, let track = try? await parts.timetables.ask(planner, { try await $0.track([ride]) }) else { continue }
            let seen = try? await parts.timetables.ask(planner) { try await $0.seen([ride]) }
            if Task.isCancelled { return }
            routes.append(Sights.Route(line: near.line, path: track.whole, seen: seen.flatMap { $0.isFresh(parts.now()) ? $0 : nil }))
        }
        if !Task.isCancelled { sights = Sights(about: "near", routes: routes, rider: here, look: [here], least: 1_600) }
    }
}
