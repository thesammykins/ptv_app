import MapKit
import SwiftUI

/// Puts the walk or the ride that the rider is on or waiting for on the map, and the walks still to come.
struct RideSights: View {
    let parts: Parts
    let following: Following
    let now: Int
    @Binding var sights: Sights?
    @State private var track: Track?
    @State private var seen: Seen?
    /// The ride that those two are about.
    @State private var looked: [RideKey]?
    @Environment(\.scenePhase) private var phase

    /// Where the vehicle was last seen. The map asks about every vehicle at other times than this does, and draws this one where it was seen last.
    private var latest: Seen? { ([seen] + (ride?.keys ?? []).map { parts.city.spotted[$0.run].map { Seen(lat: $0.at.lat, lon: $0.at.lon, at: $0.seen) } }).compactMap(\.self).max { $0.at < $1.at } }

    private var trip: Itinerary { following.itinerary }
    private var ride: Riding? { trip.rides.first { now < $0.arrive } }
    /// The walk that the rider is on, or will set out on.
    private var foot: Foot? { trip.stages.first { now < $0.arrive }?.foot }
    /// The walks that aren't over.
    private var feet: [Foot] { trip.stages.filter { now < $0.arrive }.compactMap(\.foot) }

    var body: some View {
        Color.clear
            .task(id: Watched(ride: ride?.keys, isShown: phase != .background)) { if phase != .background { await look() } }
            .task(id: feet) { await walk() }
            // The tasks keep the time and the trip that they started with, so they leave this to the view.
            .onChange(of: Known(now: now, rider: parts.whereabouts.close, track: track, seen: latest, paths: feet.map(parts.streets.path)), initial: true) { see() }
    }

    private func look() async {
        if looked != ride?.keys || track == nil { (track, seen, looked) = (nil, nil, ride?.keys) }
        guard let ride else { return }
        if track == nil { track = try? await parts.timetables.ask(following.planner) { try await $0.track(ride.keys) } }
        while !Task.isCancelled {
            if let found = try? await parts.timetables.ask(following.planner, { try await $0.seen(ride.keys) }), !Task.isCancelled { seen = found }
            try? await Task.sleep(for: .seconds(30))
        }
    }

    /// Asks where the walks go, until there's an answer for each.
    private func walk() async {
        while !Task.isCancelled, await parts.streets.paths(feet, by: .now + 10).count < feet.count { try? await Task.sleep(for: .seconds(30)) }
    }

    /// Where a walk goes. Without the street, it's a straight line.
    private func path(_ foot: Foot) -> [Here] { parts.streets.path(foot)?.path ?? [foot.start, foot.end] }

    /// The rider, unless they look at a walk from somewhere else. Then the map shows all of it.
    private func lead(_ foot: Foot?, _ rider: Here?) -> Lead? {
        guard let foot, let rider, path(foot).contains(where: { $0.metres(to: rider) < 500 }) else { return nil }
        return Lead(at: rider, scale: Lead.walking)
    }

    private func see() {
        let rider = parts.whereabouts.close, fresh = latest.flatMap { $0.isFresh(now) ? $0 : nil }, walks = feet.map(path)
        // Nobody says where the buses that suddenly replace trains leave from.
        let goal = trip.bused == nil && (ride == nil || trip.stages.last?.foot != nil) ? following.to : nil
        guard let ride else {
            let look = foot.map(path) ?? [goal?.at, rider].compactMap(\.self)
            if !look.isEmpty { sights = Sights(about: "end", walks: walks, rider: rider, goal: goal, look: look, going: .onFoot, lead: lead(foot, rider)) }
            return
        }
        guard let track, looked == ride.keys, !track.stops.isEmpty else { return }
        let line = ride.part(at: now).line
        guard let along = ride.along(now) else {
            if let foot { return sights = Sights(about: "walk \(ride.keys)", walks: walks, line: line, track: track, ends: true, names: ride.ends, rides: ride.keys, seen: fresh, rider: rider, goal: goal, look: path(foot), going: .onFoot, lead: lead(foot, rider)) }
            // A vehicle that's still a long way off would leave nothing else to see.
            let near = [rider, fresh?.spot].compactMap(\.self).filter { $0.isBeside(track.stops[0]) }
            return sights = Sights(about: "wait \(ride.keys)", walks: walks, line: line, track: track, ends: true, names: ride.ends, rides: ride.keys, seen: fresh, rider: rider, goal: goal, look: [track.stops[0]] + near, going: .onFoot)
        }
        // When nobody sees the vehicle, the rider says where it is, unless they look at the ride from somewhere else.
        let next = min(Int(along) + 1, track.stops.count - 1), at = fresh?.spot ?? rider.flatMap { $0.isAlong(track.ride) ? $0 : nil } ?? track.stops[Int(along)]
        sights = Sights(about: "ride \(ride.keys)", walks: walks, line: line, track: track, ends: true, names: ride.ends, rides: ride.keys, seen: fresh, rider: fresh == nil ? rider : nil, goal: goal, look: [at, track.stops[next]], going: .onBoard, lead: Lead(at: at, scale: Lead.riding(line)))
    }
}

private extension Riding {
    /// Where the rider gets on and off, for the map.
    var ends: [String] { [stopName(from.name), stopName(to.name)] }
}

/// What the map of a trip goes by.
private struct Known: Equatable {
    let now: Int
    let rider: Here?
    let track: Track?
    let seen: Seen?
    let paths: [Footpath?]
}

/// What the map looks for a vehicle by. Nobody sees it while the app is out of sight.
private struct Watched: Hashable {
    let ride: [RideKey]?
    let isShown: Bool
}

private extension Here {
    /// Whether it's within 2 km of this path.
    func isAlong(_ path: [Here]) -> Bool { path.map { MKMapPoint($0.spot) }.away(from: MKMapPoint(spot)) < 2_000 * MKMapPointsPerMeterAtLatitude(lat) }
}

extension Here {
    /// Whether both fit on a map that still shows the streets.
    func isBeside(_ other: Here) -> Bool { abs(lat - other.lat) < 0.02 && abs(lon - other.lon) < 0.025 }
}
