/// A trip as the rider sees it. A train that carries on as another is one ride, with a part for each line. With `bused`,
/// `trip` only goes to where the replacement bus leaves, and nobody knows the times after that.
struct Itinerary: Hashable {
    let trip: Trip
    let bused: Bused?
    let stages: [Stage]
    let unknown: String

    init(_ trip: Trip, bused: Bused? = nil, unknown: String = "") {
        self.trip = trip
        self.bused = bused
        self.unknown = unknown
        stages = Self.stages(trip)
    }

    init(_ bused: Bused, now: Int, unknown: String = "") { self.init(bused.first ?? Trip(depart: now, arrive: now, legs: [], trouble: []), bused: bused, unknown: unknown) }

    var rides: [Riding] { stages.compactMap(\.ride) }
    var depart: Int { stages.first?.depart ?? trip.depart }
    var arrive: Int { stages.last?.arrive ?? trip.arrive }

    /// What it rides and when each is due, by which `among` finds it again in a later answer.
    var name: String { rides.map { "\($0.line.id) \($0.due)" }.joined(separator: ", ") }

    /// Which of `trips` is the one with this name, or else starts with the same ride.
    static func among(_ trips: [Itinerary], _ name: String) -> Int? {
        let first = { (name: String) in name.components(separatedBy: ", ")[0] }
        return trips.firstIndex { $0.name == name } ?? trips.firstIndex { first($0.name) == first(name) }
    }

    /// A change with less than this to spare could be missed, in seconds. The planner goes by the same number.
    static let tight = 120

    /// What to say about the tightest change, when it's one to worry about.
    var tight: String? { rides.compactMap(\.spare).min().flatMap { $0 < Self.tight ? $0 < 60 ? "under 1 min to change" : "1 min to change" : nil } }

    /// What could go wrong with it, on one line.
    var warning: String? {
        let all = [rides.lazy.compactMap { late($0.late) }.first, tight].compactMap(\.self)
        return all.isEmpty ? nil : all.joined(separator: ", ").upperFirst
    }

    /// The station to walk to when the next ride leaves from another one.
    func elsewhere(_ ride: Riding) -> String? {
        guard let i = rides.firstIndex(of: ride), i > 0, !ride.platform.isEmpty else { return nil }
        let there = shortName(ride.from.name)
        return shortName(rides[i - 1].to.name) == there ? nil : there
    }

    /// Walks shorter than this, in seconds, only join the street to the platform.
    private static let shortestWalk = 15

    private static func stages(_ trip: Trip) -> [Stage] {
        var out: [Stage] = []
        for leg in trip.legs {
            guard let ride = leg.ride else {
                let via = leg.via ?? ""
                if leg.arrive - leg.depart >= shortestWalk || !via.isEmpty { out.append(.walk(from: leg.depart, to: leg.arrive, foot: leg.foot, via: via)) }
                continue
            }
            if ride.key.stay, case .ride(let last)? = out.last {
                out[out.count - 1] = .ride(last.goOn(ride))
            } else {
                let part = Riding.Part(line: ride.line, toward: ride.toward, depart: leg.depart, arrive: leg.arrive)
                out.append(.ride(Riding(keys: [ride.key], parts: [part], calls: ride.calls, stays: [], platform: ride.platform, street: ride.street, late: ride.late, spare: ride.spare, gone: ride.gone)))
            }
        }
        return out
    }
}

enum Stage: Hashable {
    case walk(from: Int, to: Int, foot: Foot?, via: String)
    case ride(Riding)

    var depart: Int { switch self { case .walk(let from, _, _, _): from; case .ride(let ride): ride.depart } }
    var arrive: Int { switch self { case .walk(_, let to, _, _): to; case .ride(let ride): ride.arrive } }
    var ride: Riding? { if case .ride(let ride) = self { ride } else { nil } }
    var foot: Foot? { if case .walk(_, _, let foot, _) = self { foot } else { nil } }
}

/// One ride, for as long as the rider stays on board.
struct Riding: Hashable {
    /// What the planner calls each service that the rider is on.
    var keys: [RideKey]
    var parts: [Part]
    var calls: [Call]
    /// Where the rider stays on board as one service becomes another.
    var stays: [Stay]
    let platform: String
    let street: String
    let late: Int?
    let spare: Int?
    let gone: Gone

    struct Part: Hashable {
        let line: Line
        let toward: String
        let depart: Int
        var arrive: Int
    }

    struct Stay: Hashable {
        let at: String
        /// Nil when it goes on as the same line.
        let becomes: Line?
    }

    var depart: Int { parts.first!.depart }
    var arrive: Int { parts.last!.arrive }
    /// When the timetable has it leaving, which is what riders call it by.
    var due: Int { depart - (late ?? 0) }
    var line: Line { parts.first!.line }
    var toward: String { parts.first!.toward }
    var from: Call { calls.first! }
    var to: Call { calls.last! }
    var missed: Bool { (spare ?? 0) < 0 }

    /// Where to wait, such as `platform 2`, `Bourke St, stop 6` or `the bus on Hoddle St`.
    var place: String {
        if line.replaces { return street.isEmpty ? "the replacement bus" : "the bus on \(street)" }
        if platform.isEmpty { return lastStreet(from.name) + (stopNumber(from.name).map { ", stop \($0)" } ?? "") }
        return platform.first!.isNumber ? "platform \(platform)" : platform
    }

    func part(at now: Int) -> Part { parts.first { now < $0.arrive } ?? parts.last! }

    /// Whether to count down to it. Only live times are sure enough, and past an hour a clock is easier.
    func counts(_ now: Int) -> Bool { late != nil && depart - now < 3_600 }

    /// Where it is along its stops, such as 2.5 for halfway from the third to the fourth, or nil before it leaves.
    func along(_ now: Int) -> Double? { now >= depart ? calls.along(now) : nil }

    fileprivate func goOn(_ next: Ride) -> Riding {
        var whole = self
        let same = parts.last!.line.id == next.line.id
        whole.keys.append(next.key)
        whole.stays.append(Stay(at: to.name, becomes: same ? nil : next.line))
        whole.parts[parts.count - 1].arrive = same ? next.calls.last!.at : next.calls.first!.at
        if !same { whole.parts.append(Part(line: next.line, toward: next.toward, depart: next.calls.first!.at, arrive: next.calls.last!.at)) }
        whole.calls += next.calls.dropFirst()
        return whole
    }
}

extension [Call] {
    /// Where a service is along its stops, such as 2.5 for halfway from the third to the fourth.
    func along(_ now: Int) -> Double {
        guard let next = firstIndex(where: { $0.at > now }) else { return Double(count - 1) }
        guard next > 0 else { return 0 }
        let (from, to) = (self[next - 1].at, self[next].at)
        return Double(next - 1) + Double(now - from) / Double(Swift.max(1, to - from))
    }
}
