import SwiftUI

/// A line that the rider follows. Someone a long way from it sees the stop where they followed it.
struct FollowedScreen: View {
    let parts: Parts
    let planner: Planner
    let screens: Screens
    let followed: FollowedLine
    /// What an alert about it said, when the line itself says nothing about that yet.
    let said: Said?
    let now: Int
    let clock: Clock
    @Binding var sights: Sights?
    let onKeys: () -> Void
    @State private var near: NearbyLine?
    @State private var isAway = false

    private struct Asked: Hashable {
        let here: Here?
        let planner: ObjectIdentifier
    }

    var body: some View {
        ZStack {
            if let near { LineScreen(parts: parts, planner: planner, screens: screens, near: near, away: isAway ? followed.spot : nil, said: said, direction: screens.directions[near.line.id], now: now, clock: clock, sights: $sights, onKeys: onKeys) } else {
                Color.clear.toolbar { ToolbarItem(placement: .principal) { LineTitle(line: followed.line, toward: nil) } }
            }
        }
        .task(id: Asked(here: parts.whereabouts.here, planner: ObjectIdentifier(planner))) {
            // An app that has just started doesn't know yet where it is.
            if near == nil, parts.whereabouts.here == nil, parts.whereabouts.leave == .given, (try? await Task.sleep(for: .seconds(2))) == nil { return }
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(30))
            }
        }
    }

    private func load() async {
        let from = { (spot: Here) in try await parts.timetables.ask(planner) { try await $0.line(followed.line.id, from: spot, now: parts.now()) } }
        do {
            var found: NearbyLine?
            if let here = parts.whereabouts.here { found = try await from(here) }
            let isAway = !(found?.ways.contains { $0.metres < far } ?? false)
            if isAway { found = try await from(followed.spot) }
            (near, self.isAway) = (found, isAway)
        } catch is RefusedError {
            // PTV has taken it out of the timetable.
            near = NearbyLine(line: followed.line, ways: [], notices: [])
        } catch {}
    }
}
