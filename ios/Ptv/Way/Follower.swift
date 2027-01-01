import Observation

/// The trip that the rider is on.
struct Following: Equatable {
    var itinerary: Itinerary
    let to: Place
    /// The planner that made the trip. No other knows what its rides are.
    let planner: Planner
    /// Set once the trip that they set out on no longer works.
    var change: Switch?
    /// What they changed about what the app says on this trip, or nil while it goes by what they want on every trip.
    var speech: Speech?
    var stepFree = false
    var noStepFreeAlternative = false

    var destination: String { stopName(to.name) }

    /// How long it stays after it has ended, in seconds. Nobody knows how long a replacement bus takes.
    var lasts: Int { itinerary.bused == nil ? 300 : 3 * 3_600 }

    static func == (a: Following, b: Following) -> Bool { a.itinerary == b.itinerary && a.to == b.to && a.planner === b.planner && a.change == b.change && a.speech == b.speech && a.stepFree == b.stepFree && a.noStepFreeAlternative == b.noStepFreeAlternative }

    /// The other ways that they can still take, and this one.
    func ways(_ now: Int) -> [Itinerary] { change?.open(itinerary, now: now) ?? [] }

    /// The trips that `followed` has to ask about besides this one.
    fileprivate var others: [Trip] { (change?.ways ?? []).filter { $0 != itinerary && !$0.rides.isEmpty }.map(\.trip) }

    /// This trip with new times, or another one when it no longer works.
    fileprivate func after(_ said: Followed, now: Int) -> Following {
        var timed = self, others = said.others.makeIterator()
        timed.itinerary = Itinerary(said.trip.after(itinerary.trip, now: now), bused: itinerary.bused, unknown: itinerary.unknown)
        timed.change?.ways = (change?.ways ?? []).compactMap { way in
            if way == itinerary { return timed.itinerary }
            if way.rides.isEmpty { return way }
            return others.next().map { Itinerary($0.keepingVia(way.trip), bused: way.bused, unknown: way.unknown) }
        }
        timed.noStepFreeAlternative = false
        guard let rescue = said.rescue else { return timed }
        guard let (best, next) = Switch.of(timed, rescue, now: now) else {
            if stepFree {
                timed.change = nil
                timed.noStepFreeAlternative = true
            }
            return timed
        }
        timed.itinerary = best
        timed.change = next
        return timed
    }
}

private extension Trip {
    /// Live retiming can rebuild the walk without its station instruction.
    func keepingVia(_ before: Trip) -> Trip {
        var result = self
        for i in result.legs.indices where before.legs.indices.contains(i) && result.legs[i].ride == nil && before.legs[i].ride == nil {
            result.legs[i].via = before.legs[i].via
        }
        return result
    }

    /// This trip with what `before` had for the part that's behind the rider. A feed forgets a stop once the vehicle has
    /// passed it, and what it said last is better than what can be worked out later.
    func after(_ before: Trip, now: Int) -> Trip {
        Trip(depart: depart, arrive: arrive, legs: zip(keepingVia(before).legs, before.legs).map { leg, old in
            if leg.arrive <= now && old.arrive <= now { return old }
            guard let ride = leg.ride, let was = old.ride, leg.depart <= now, old.depart <= now else { return leg }
            let calls = zip(ride.calls, was.calls).map { $0.at <= now && $1.at <= now ? $1 : $0 }
            return Leg(depart: old.depart, arrive: leg.arrive, walk: nil, foot: nil, ride: Ride(key: ride.key, line: ride.line, toward: ride.toward, platform: ride.platform, street: ride.street, late: was.late, spare: ride.spare, gone: ride.gone, calls: calls))
        }, trouble: trouble)
    }
}

/// Keeps the trip that the rider is on up to date.
@MainActor @Observable final class Follower {
    private(set) var current: Following?
    private let timetables: Timetables
    private let streets: Streets
    private let now: () -> Int

    init(_ timetables: Timetables, _ streets: Streets, now: @escaping () -> Int) {
        self.timetables = timetables
        self.streets = streets
        self.now = now
    }

    func start(_ following: Following) { current = following }

    func stop() { current = nil }

    /// The rider would rather go this way.
    func take(_ way: Itinerary) {
        guard let current, current.ways(now()).contains(way) else { return }
        self.current?.itinerary = way
    }

    func useStepFree(_ stepFree: Bool) {
        guard var following = current, following.stepFree != stepFree else { return }
        if stepFree, following.itinerary.unknown.isEmpty {
            let way = following.itinerary
            // Keep giving directions, but a trip started with the switch off hasn't been checked.
            following.itinerary = Itinerary(way.trip, bused: way.bused, unknown: "Step-free access hasn’t been confirmed for this trip.")
        }
        following.stepFree = stepFree
        following.change = nil
        following.noStepFreeAlternative = false
        current = following
    }

    /// The rider wants to hear more or less of this trip.
    func hear(_ speech: Speech) { current?.speech = speech }

    /// Asks how the trip is running, and stops a while after it ends.
    func refresh() async {
        guard let before = current else { return }
        let way = before.itinerary
        if now() > way.arrive + before.lasts { return stop() }
        // Someone who only has a replacement bus to take has nothing with a time.
        if way.rides.isEmpty { return }
        // Another way there can end with a walk that this one didn't have.
        let said = try? await streets.settled(within: 4, feet: { (said: Followed) in (said.rescue?.ways ?? []).flatMap(\.feet).filter { $0.to == nil } }) { walked in
            try await timetables.ask(before.planner) { try await $0.follow(way.trip, to: before.to, now: self.now(), others: before.others, walked: walked, stepFree: before.stepFree) }
        }
        guard let said else {
            if !Task.isCancelled, current == before { stop() }
            return
        }
        // The rider may have ended it or changed it since, which is something else than changing what they hear.
        var same = before
        same.speech = current?.speech
        if current == same { current = same.after(said, now: now()) }
    }
}
