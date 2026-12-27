/// What a rider should do at one moment, and what comes after it.
struct Step: Hashable {
    var todo: String
    var line: Line?
    var toward = ""
    var detail = ""
    /// What goes under `todo` on the screen, where a count beside it says the rest.
    var beside: String?
    var warning: String?
    var then: String?
    var thenWarning: String?
    /// Whether `then` is close enough to need on a lock screen.
    var soon = false
    var arrived = false

    /// `detail` and `warning` on one line, such as `The 4:24 leaves at 4:34, 10 min late`.
    var brief: String { [detail.isEmpty ? nil : detail, warning].compactMap(\.self).joined(separator: warning?.first?.isNumber == true ? ", " : ". ") }
}

/// How long before their stop a rider hears about it, in seconds. PTV's live times are too rough for less, and trams often stop every minute.
private let ready = 120

extension Following {
    /// The step at one moment, and why the app changed the trip for as long as that is news.
    func step(at now: Int, clock: Clock) -> Step {
        guard let change, change.at < itinerary.rides.count else { return itinerary.step(at: now, to: destination, clock: clock) }
        let ride = itinerary.rides[change.at]
        if now >= (change.ride == nil ? ride.depart : ride.arrive) { return itinerary.step(at: now, to: destination, clock: clock) }
        var step = itinerary.step(at: now, to: destination, clock: clock, sooner: change.isSooner(itinerary))
        let why = change.says(itinerary, clock: clock)
        if change.isUrgent(itinerary) { step.warning = why } else { step.thenWarning = why }
        // A lock screen should say it however far off the change is.
        step.soon = true
        return step
    }
}

private extension Itinerary {
    /// With `sooner`, the rider has to get off before the stop that they had in mind.
    func step(at now: Int, to destination: String, clock: Clock, sooner: Bool = false) -> Step {
        guard let i = stages.firstIndex(where: { now < $0.arrive }) else { return bused.map(boarding) ?? Step(todo: "You’re at \(destination)", arrived: true) }
        switch stages[i] {
        case .walk(let from, let to):
            guard i + 1 < stages.count, let next = stages[i + 1].ride else {
                return Step(todo: bused == nil ? "Walk to \(destination)" : "Walk to the replacement bus", detail: "\(walkMinutes(to - max(now, from))) min")
            }
            if now < from { return waiting(next, "Leave at \(clock.time(from))", now, clock, from: true) }
            return waiting(next, "Walk to \([elsewhere(next), next.place].compactMap(\.self).joined(separator: ", "))", now, clock)
        case .ride(let ride):
            if now >= ride.depart { return riding(ride, i, now, clock, sooner) }
            let wait = ride.line.replaces ? "for" : ride.platform.first?.isNumber == true ? "on" : "at"
            return waiting(ride, "Wait \(wait) \(ride.place)", now, clock)
        }
    }

    /// Nobody knows when the bus leaves or how long it takes.
    func boarding(_ bused: Bused) -> Step {
        let next = bused.after.flatMap { Itinerary($0).rides.first }
        let then = next.map { "Then the \($0.line.name) \($0.line.kind.word) from \(shortName(bused.to))" } ?? bused.notice.advice
        return Step(todo: "Take the replacement bus", line: bused.line, toward: shortName(bused.to), detail: "No set times", beside: "No set times", warning: bused.notice.allow, then: then)
    }

    /// Before a ride, wherever the rider is.
    func waiting(_ ride: Riding, _ todo: String, _ now: Int, _ clock: Clock, from: Bool = false) -> Step {
        let left = minutes(to: ride.depart, from: now)
        let leaves = switch ride.late {
        case nil: "\(ride.line.replaces ? "Replacement bus leaves" : "Leaves") at \(clock.time(ride.depart))"
        case _? where left == 0: "The \(clock.time(ride.due)) leaves now"
        case let late? where abs(late) >= 60: "The \(clock.time(ride.due)) leaves at \(clock.time(ride.depart))"
        case _?: "The \(clock.time(ride.due)) leaves in \(left) min"
        }
        let place = ride.line.replaces ? ride.place.replacing(/^the\ /, with: "") : "from \(ride.place)"
        let beside = [ride.counts(now) ? clock.time(ride.depart) : nil, from ? place : nil].compactMap(\.self).joined(separator: " ").upperFirst
        return Step(todo: todo, line: ride.line, toward: ride.toward, detail: leaves, beside: beside, warning: ride.trouble(clock) ?? Ptv.late(ride.late),
                    then: "Then \(some(ride.calls.count - 1, "stop")) to \(shortName(ride.to.name)), \(clock.time(ride.arrive))")
    }

    func riding(_ ride: Riding, _ i: Int, _ now: Int, _ clock: Clock, _ sooner: Bool) -> Step {
        let left = ride.calls.filter { $0.at > now }
        let part = ride.part(at: now), to = shortName(ride.to.name)
        let (then, thenWarning) = after(i, clock)
        let warning = Ptv.late(ride.late).map { "The \(clock.time(ride.due)) left \($0)" }
        let ending = ride.arrive - now <= ready
        var step = Step(todo: "", line: part.line, toward: part.toward, beside: clock.time(ride.arrive), warning: warning, then: then, thenWarning: thenWarning)
        if let stay = ride.stays.first(where: { $0.at == left.first?.name }), left.count > 1, !ending {
            let becomes = stay.becomes.map { "It becomes the \($0.name) \($0.kind.word)" }
            step.todo = "Stay on at \(shortName(stay.at))"
            step.detail = [becomes, "\(some(left.count, "stop")) to \(to)"].compactMap(\.self).joined(separator: ", ")
            step.beside = becomes ?? step.beside
            return step
        }
        let next = left.count < 2
        step.todo = ending ? "Get off in \((ride.arrive - now + 59) / 60) min at \(to)" : next ? "Get off next at \(to)" : sooner ? "Get off at \(to)" : "Stay on to \(to)"
        step.detail = "\(some(left.count, "stop")), \(clock.time(ride.arrive))"
        step.soon = next || ending
        return step
    }

    /// What follows the ride at `i`, and what could go wrong with it.
    func after(_ i: Int, _ clock: Clock) -> (String?, String?) {
        var walk: String?, n = i + 1
        if n < stages.count, case .walk(let from, let to) = stages[n] {
            walk = "walk \(walkMinutes(to - from)) min"
            n += 1
        }
        guard n < stages.count, let next = stages[n].ride else { return (bused != nil ? "Then take the replacement bus" : walk.map { "Then \($0)" }, nil) }
        let platform = next.platform.first?.isNumber == true ? ", platform \(next.platform)" : ""
        return ("Then \(walk.map { "\($0) to " } ?? "")the \(next.line.name) \(next.line.kind.word) at \(clock.time(next.depart))\(platform)", next.trouble(clock))
    }
}

extension Riding {
    /// Why the rider may not catch it, or nil.
    func trouble(_ clock: Clock) -> String? {
        switch gone {
        case .cancelled: return "The \(clock.time(due)) is cancelled"
        case .suspended: return "Buses are replacing the \(clock.time(due))"
        case .passes, .ends: return "The \(clock.time(due)) won’t stop here"
        case .no: break
        }
        guard let spare, spare < Itinerary.tight else { return nil }
        return spare < 0 ? "You’ll miss the \(clock.time(due))" : spare < 60 ? "Under 1 min to spare" : "1 min to spare"
    }
}
