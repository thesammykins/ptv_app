import SwiftUI

/// What to do now, and every stop still to come. The trip carries on when the rider goes back.
struct WayScreen: View {
    let parts: Parts
    let following: Following
    let space: Namespace.ID?
    let lastCount: CGFloat?
    let now: Int
    let clock: Clock
    @Binding var sights: Sights?
    @Environment(\.isLarge) private var isLarge
    @Environment(\.isTall) private var isTall
    @State private var track: Track?
    @State private var seen: Seen?

    private var trip: Itinerary { following.itinerary }
    private var ride: Riding? { trip.rides.first { now < $0.arrive } }

    var body: some View {
        let step = following.step(at: now, clock: clock)
        ScrollViewReader { list in
            HeadAndRest {
                card(step)
            } rest: {
                VStack(spacing: 12) {
                    if let ride { stops(ride) }
                    if let ride, let next = trip.stages.firstIndex(of: .ride(ride)).map({ $0 + 1 }), next < trip.stages.count || trip.bused != nil {
                        StageList(trip: trip, from: next, clock: clock).padding(.vertical, 8).background(Color.item, in: .rect(cornerRadius: corner))
                    } else if ride == nil, let then = step.then {
                        Text(then).font(.subheadline).padding(16).frame(maxWidth: .infinity, alignment: .leading).background(Color.item, in: .rect(cornerRadius: corner))
                    }
                }
                .arrives()
            }
            // Keeps the vehicle in sight, with the stop that it has just left. Without room for both, what to do now matters more.
            .onChange(of: ride?.along(now).map(Int.init), initial: true) { _, at in if isTall, let at { withAnimation(.slow) { list.scrollTo(StopRow.stop(max(0, at - 1)), anchor: .top) } } }
        }
        .task(id: ride?.keys) { await look() }
        .onChange(of: now) { see() }
    }

    /// What to do now, in the colour of the line that it's about.
    private func card(_ step: Step) -> some View {
        let line = step.line ?? (step.arrived ? trip.rides.last?.line : nil), passage = line.map { Passage(line: $0.id, space: space, isHere: true) }
        let words = VStack(alignment: .leading, spacing: 4) {
            Text(step.todo).font(.title2.bold()).contentTransition(.opacity)
            if let beside = step.beside, !beside.isEmpty { Text(beside).font(.body.weight(.medium)) }
            ForEach([step.warning, step.thenWarning].compactMap(\.self), id: \.self) { Text($0).font(.subheadline.weight(.semibold)) }
        }
        let shown = line ?? Line(id: "walk", name: "", kind: .bus, replaces: false, trains: "", live: false, colour: 0x0064D2)
        return Hero(line: shown, passage: passage) {
            if let line = step.line { LineAnd(line: line, turned: true, passage: passage) { Text(sign(step.toward)).font(.callout) } }
            let layout = isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 10))
            layout {
                words.fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading).arrives(from: 0, after: 0.16)
                if let count { Badge(count: count, paper: shown.ink, ink: shown.fill, passage: passage, grown: (lastCount ?? 0.8) / 0.8).staysCompact() }
            }
            .frame(minHeight: 92).padding(.top, 6)
        }
        .animation(.move, value: step)
    }

    /// What matters most to someone at this point of a trip, or nil when nobody has a number for it.
    private var count: Count? {
        if let ride { return now >= ride.depart ? .stops(ride.calls.count { $0.at > now }) : ride.counts(now) ? .minutes(minutes(to: ride.depart, from: now)) : .at(clock.time(ride.depart)) }
        if case .walk(let from, let to)? = trip.stages.last, now < to { return .minutes(walkMinutes(to - max(now, from))) }
        return trip.bused == nil ? .done : nil
    }

    private func stops(_ ride: Riding) -> some View {
        let along = ride.along(now), line = ride.part(at: now).line
        return StopList(calls: ride.calls, colour: line.stroke, from: along ?? 0, to: Double(ride.calls.count - 1), off: ride.calls.count - 1, passed: along, clock: clock, stays: ride.stays.map(\.at)) { VehicleMark(line: line) }
            .animation(.move, value: along)
    }

    private func look() async {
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
        guard let ride, let track, !track.stops.isEmpty else {
            // Nobody says where the buses that suddenly replace trains leave from.
            let to = trip.bused == nil ? Here(lat: following.to.lat, lon: following.to.lon) : nil
            if let line = trip.rides.last?.line ?? trip.bused?.line { sights = Sights(line: line, rider: rider, look: [to, rider].compactMap(\.self)) }
            return
        }
        let line = ride.part(at: now).line
        guard let along = ride.along(now) else {
            let near = [rider, fresh?.spot].compactMap(\.self).filter { abs($0.lat - track.stops[0].lat) < 0.02 && abs($0.lon - track.stops[0].lon) < 0.025 }
            return sights = Sights(line: line, track: track, ends: true, seen: fresh, rider: rider, look: [track.stops[0]] + near)
        }
        let next = min(Int(along) + 1, track.stops.count - 1)
        sights = Sights(line: line, track: track, ends: true, seen: fresh, rider: fresh == nil ? rider : nil, look: [fresh?.spot ?? track.stops[Int(along)], track.stops[next]])
    }
}
