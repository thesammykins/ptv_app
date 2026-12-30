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

    var destination: String { stopName(to.name) }

    /// How long it stays after it has ended, in seconds. Nobody knows how long a replacement bus takes.
    var lasts: Int { itinerary.bused == nil ? 300 : 3 * 3_600 }

    static func == (a: Following, b: Following) -> Bool { a.itinerary == b.itinerary && a.to == b.to && a.planner === b.planner && a.change == b.change && a.speech == b.speech }

    /// The other ways that they can still take, and this one.
    func ways(_ now: Int) -> [Itinerary] { change?.open(itinerary, now: now) ?? [] }

    /// The trips that `followed` has to ask about besides this one.
    fileprivate var others: [Trip] { (change?.ways ?? []).filter { $0 != itinerary && !$0.rides.isEmpty }.map(\.trip) }

    /// This trip with new times, or another one when it no longer works.
    fileprivate func after(_ said: Followed, now: Int) -> Following {
        var timed = self, others = said.others.makeIterator()
        timed.itinerary = Itinerary(said.trip.after(itinerary.trip, now: now), bused: itinerary.bused)
        timed.change?.ways = (change?.ways ?? []).map { $0 == itinerary ? timed.itinerary : $0.rides.isEmpty ? $0 : Itinerary(others.next()!, bused: $0.bused) }
        guard let (best, next) = said.rescue.flatMap({ Switch.of(timed, $0, now: now) }) else { return timed }
        timed.itinerary = best
        timed.change = next
        return timed
    }
}

private extension Trip {
    /// This trip with what `before` had for the part that's behind the rider. A feed forgets a stop once the vehicle has
    /// passed it, and what it said last is better than what can be worked out later.
    func after(_ before: Trip, now: Int) -> Trip {
        Trip(depart: depart, arrive: arrive, legs: zip(legs, before.legs).map { leg, old in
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
    func take(_ way: Itinerary) { current?.itinerary = way }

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
            try await timetables.ask(before.planner) { try await $0.follow(way.trip, to: before.to, now: self.now(), others: before.others, walked: walked) }
        }
        guard let said else {
            if !Task.isCancelled { stop() }
            return
        }
        // The rider may have ended it or changed it since, which is something else than changing what they hear.
        var same = before
        same.speech = current?.speech
        if current == same { current = same.after(said, now: now()) }
    }
}
