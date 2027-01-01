/// Why the app changed the rider's trip, and the other ways there.
struct Switch: Hashable {
    let rescue: Rescue
    /// When the trip that they set out on would have got there, or nil when nobody knew.
    let was: Int?
    /// The ride they were on, and where they meant to get off it, or nil when they weren't on one.
    let ride: Ride?
    /// Which ride of the trip they were on or waiting for, counted from 0.
    let at: Int
    /// Every way there that the planner found, and the trip they had.
    var ways: [Itinerary]

    /// The ways that a rider on `current` can still take. Live times can bring the old trip back.
    func open(_ current: Itinerary, now: Int) -> [Itinerary] { ways.filter { $0 == current || ($0.works(now) && now < current.leaves($0)) } }

    /// What to tell a rider who takes this way, for as long as it's news.
    func says(_ way: Itinerary, clock: Clock) -> String {
        let kind = rescue.line.kind.word
        let service = rescue.last ? "last \(kind)" : clock.time(rescue.at)
        switch rescue.why {
        case .cancelled: return "The \(service) is cancelled"
        case .passes: return "The \(service) won’t stop where you need it"
        case .suspended: return way.bused?.notice.title ?? "Buses are replacing the \(service)"
        case .missed, .tooLate:
            if isSooner(way) { return "Staying on misses the \(service)" }
            return rescue.last ? "No more \(rescue.line.name) \(rescue.line.kind.words) \(tonight(rescue.at))" : "You’ll miss the \(service)"
        }
    }

    /// Whether this way has the rider do something else before their ride ends, or they aren't on one.
    func isUrgent(_ way: Itinerary) -> Bool { ride == nil || rescue.last || isSooner(way) }

    /// Whether this way has the rider get off before they meant to.
    func isSooner(_ way: Itinerary) -> Bool { ride.flatMap { mine in way.trip.ride(like: mine).map { $0.key.off < mine.key.off } } ?? false }

    /// What to call a way in a list, and what else there is to it.
    func name(_ way: Itinerary, among all: [Itinerary], now: Int) -> (String, String) {
        let mine = ride.flatMap { way.trip.ride(like: $0) }
        let next = Array(way.rides.dropFirst(at + (mine == nil ? 0 : 1)))
        var then = next.enumerated().map { i, it in
            let service = it.line.label + (it.line.replaces ? "" : " \(it.line.kind.word)")
            guard i == 0, it.line.id == rescue.line.id, it.due > rescue.at else { return service }
            return !isSameDay(it.depart, now) || it.depart - now > Self.long ? "first \(service) in the morning" : "next \(service)"
        }
        if let bused = way.bused { then.append("replacement bus from \(shortName(bused.from))") }
        let rest = (then.isEmpty ? walk(way) : then.joined(separator: ", then ")).upperFirst
        if let mine, let ride, all.contains(where: { $0.trip.ride(like: ride)?.key.off != mine.key.off }) {
            return ("\(mine.key.off < ride.key.off ? "Get off at" : "Stay on to") \(shortName(mine.calls.last!.name))", rest)
        }
        guard let first = next.first, let i = way.stages.firstIndex(of: .ride(first)) else { return (rest, "") }
        if i > 0, case .walk(let from, let to, _, let via) = way.stages[i - 1] { return (rest, via.isEmpty ? "\(walkMinutes(to - from)) min walk" : via) }
        return (rest, "From the same stop")
    }

    /// A gap this long, in seconds, is until the next morning.
    private static let long = 3 * 3_600

    /// Changes to the best of the other ways, or gives nil when there isn't one.
    static func of(_ before: Following, _ rescue: Rescue, now: Int) -> (Itinerary, Switch)? {
        let old = before.itinerary, legs = old.trip.legs
        let aboard = (rescue.ways.first ?? rescue.bused?.first)?.legs.first?.ride
        let on = legs.firstIndex { $0.ride?.isSame(as: aboard) ?? false }
        // The other ways start from where the rider is, and the screen shows the trip from its start.
        let behind = Array(legs.prefix(on ?? (legs.lastIndex { $0.ride != nil && $0.arrive <= now }.map { $0 + 1 } ?? 0)))
        let ways = (rescue.bused.map { [Itinerary($0.after(behind, now: now), now: now)] } ?? []) + rescue.ways.map { Itinerary($0.after(behind)) }
        guard let best = ways.first else { return nil }
        let at = best.rides.firstIndex { $0.arrive > now } ?? best.rides.count
        // While looking for step-free routes, only the new rescue candidates have been checked for this search.
        return (best, Switch(rescue: rescue, was: before.change?.was ?? (old.bused == nil ? old.arrive : nil), ride: on.flatMap { legs[$0].ride }, at: at, ways: before.stepFree ? ways : ways + [old]))
    }
}

private func walk(_ way: Itinerary) -> String { "Walk \(way.stages.last.map { walkMinutes($0.arrive - $0.depart) } ?? 1) min" }

private extension Ride {
    func isSame(as other: Ride?) -> Bool { other.map { key.trip == $0.key.trip && key.day == $0.key.day } ?? false }
}

private extension Trip {
    func ride(like other: Ride) -> Ride? { legs.lazy.compactMap(\.ride).first { $0.isSame(as: other) } }

    func after(_ behind: [Leg]) -> Trip { behind.isEmpty ? self : Trip(depart: behind[0].depart, arrive: arrive, legs: behind + legs, trouble: trouble) }
}

private extension Bused {
    func after(_ behind: [Leg], now: Int) -> Bused {
        let way = (first ?? Trip(depart: now, arrive: now, legs: [], trouble: [])).after(behind)
        return Bused(first: way.legs.isEmpty ? nil : way, line: line, from: from, to: to, notice: notice, after: after)
    }
}

private extension Itinerary {
    /// Whether everything that is still ahead runs and can be caught.
    func works(_ now: Int) -> Bool { !rides.contains { $0.depart > now && ($0.gone != .no || $0.missed) } }

    /// The last moment that someone on this trip can still take the other one.
    func leaves(_ other: Itinerary) -> Int {
        let mine = trip.legs.compactMap(\.ride), legs = other.trip.legs
        for (n, leg) in legs.indices.filter({ legs[$0].ride != nil }).enumerated() {
            if n < mine.count, mine[n].isSame(as: legs[leg].ride) {
                if mine[n].key.off == legs[leg].ride?.key.off { continue }
                return min(mine[n].calls.last!.at, legs[leg].arrive)
            }
            return legs[leg].depart - legs[..<leg].reversed().prefix { $0.ride == nil }.reduce(0) { $0 + $1.arrive - $1.depart }
        }
        return .max
    }
}
