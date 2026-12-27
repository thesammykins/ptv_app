import SwiftUI

/// Puts the ride that the rider is on or waiting for on the map, and then where they walk to from it.
struct RideSights: View {
    let parts: Parts
    let following: Following
    let now: Int
    @Binding var sights: Sights?
    @State private var track: Track?
    @State private var seen: Seen?

    private var trip: Itinerary { following.itinerary }
    private var ride: Riding? { trip.rides.first { now < $0.arrive } }

    var body: some View {
        Color.clear
            .task(id: ride?.keys) { await look() }
            .onChange(of: now) { see() }
            .onChange(of: parts.whereabouts.here) { see() }
    }

    private func look() async {
        (track, seen) = (nil, nil)
        guard let ride else { return see() }
        track = try? await parts.timetables.ask(following.planner) { try await $0.track(ride.keys) }
        while !Task.isCancelled {
            if let found = try? await parts.timetables.ask(following.planner, { try await $0.seen(ride.keys) }), !Task.isCancelled { seen = found }
            see()
            try? await Task.sleep(for: .seconds(30))
        }
    }

    private func see() {
        let rider = parts.whereabouts.here, fresh = seen.flatMap { $0.isFresh(now) ? $0 : nil }
        guard let ride else {
            // Nobody says where the buses that suddenly replace trains leave from.
            let goal = trip.bused == nil ? following.to : nil, look = [goal?.at, rider].compactMap(\.self)
            if !look.isEmpty { sights = Sights(about: "end", rider: rider, goal: goal, look: look) }
            return
        }
        guard let track, !track.stops.isEmpty else { return }
        let line = ride.part(at: now).line
        guard let along = ride.along(now) else {
            // A vehicle that's still a long way off would leave nothing else to see.
            let near = [rider, fresh?.spot].compactMap(\.self).filter { $0.isBeside(track.stops[0]) }
            return sights = Sights(about: "wait \(ride.keys)", line: line, track: track, ends: true, seen: fresh, rider: rider, look: [track.stops[0]] + near)
        }
        let next = min(Int(along) + 1, track.stops.count - 1)
        sights = Sights(about: "ride \(ride.keys)", line: line, track: track, ends: true, seen: fresh, rider: fresh == nil ? rider : nil, look: [fresh?.spot ?? track.stops[Int(along)], track.stops[next]])
    }
}

extension Here {
    /// Whether both fit on a map that still shows the streets.
    func isBeside(_ other: Here) -> Bool { abs(lat - other.lat) < 0.02 && abs(lon - other.lon) < 0.025 }
}
