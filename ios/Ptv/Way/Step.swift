/// What a rider should do at one moment, and what comes after it.
struct Step: Hashable {
    var todo: String
    var line: Line?
    var toward = ""
    var detail = ""
    var warning: String?
    var then: String?
    /// The same in as few words as a lock screen needs.
    var thenBrief: String?
    var thenWarning: String?
    var arrived = false
    /// The same for the lock screen, where the minutes stand beside the words.
    var card: WayCard.ContentState
}

/// How long before their stop a rider hears about it, in seconds. PTV's live times are too rough for less, and trams often stop every minute.
let ready = 120

extension Following {
    /// What the lock screen shows at one moment.
    func card(at now: Int, clock: Clock) -> WayCard.ContentState {
        var card = step(at: now, clock: clock).card
        if !noStepFreeAlternative { card.rail = itinerary.rail(at: now, to: destination) }
        return card
    }

    /// The ride that is about to end for the rider, or nil. One this short from the start says nothing they don't know.
    func ending(_ now: Int) -> Riding? { noStepFreeAlternative ? nil : itinerary.rides.first { $0.depart <= now && now < $0.arrive && $0.arrive - now <= ready && $0.isWorthABuzz } }

    /// The step at one moment, and why the app changed the trip for as long as that is news.
    func step(at now: Int, clock: Clock) -> Step {
        var step = direction(at: now, clock: clock)
        if !itinerary.unknown.isEmpty {
            let access = "Step-free access unknown"
            step.warning = [step.warning, access].compactMap(\.self).joined(separator: " · ")
            step.card.warning = [step.card.warning, access].compactMap(\.self).joined(separator: " · ")
        }
        return step
    }

    private func direction(at now: Int, clock: Clock) -> Step {
        if noStepFreeAlternative {
            let todo = "No confirmed step-free alternative"
            return Step(todo: todo, card: .init(todo: todo))
        }
        guard let change, change.at < itinerary.rides.count else { return itinerary.step(at: now, to: destination, clock: clock) }
        let ride = itinerary.rides[change.at]
        if now >= (change.ride == nil ? ride.depart : ride.arrive) { return itinerary.step(at: now, to: destination, clock: clock) }
        var step = itinerary.step(at: now, to: destination, clock: clock, sooner: change.isSooner(itinerary))
        let why = change.says(itinerary, clock: clock)
        if change.isUrgent(itinerary) { step.warning = why } else { step.thenWarning = why }
        step.card.warning = why
        // Someone on board has to know what they'll catch instead.
        if change.ride != nil, step.card.isSettled, let next = itinerary.rides.dropFirst(change.at + 1).first {
            if next.line.id == change.rescue.line.id { step.card.warning = "\(why), next is \(clock.time(next.due))" } else { step.card.say(next: step.thenBrief) }
        }
        return step
    }
}

private extension Itinerary {
    /// With `sooner`, the rider has to get off before the stop that they had in mind.
    func step(at now: Int, to destination: String, clock: Clock, sooner: Bool = false) -> Step {
        guard let i = stages.firstIndex(where: { now < $0.arrive }) else { return bused.map(boarding) ?? Step(todo: "You’re at \(destination)", arrived: true, card: .init(todo: "You’re at \(destination)")) }
        switch stages[i] {
        case .walk(let from, let to, _, let via):
            guard i + 1 < stages.count, let next = stages[i + 1].ride else {
                let todo = bused == nil ? "Walk to \(destination)" : "Walk to the replacement bus", left = walkMinutes(to - max(now, from)), time = bused == nil ? clock.time(to) : nil
                return Step(todo: via.isEmpty ? todo : via, detail: ["\(left) min", time].compactMap(\.self).joined(separator: ", "), card: .init(todo: via.isEmpty ? todo : via, detail: time ?? "", isSettled: true, left: left, time: time))
            }
            if now < from {
                var step = waiting(next, "Leave at \(clock.time(from))", now, clock, from: true)
                if !via.isEmpty { step.detail = "\(via) · \(step.detail)"; step.card.detail = step.detail }
                (step.card.left, step.card.time) = (from - now < 3_600 ? minutes(to: from, from: now) : nil, nil)
                return step
            }
            return waiting(next, via.isEmpty ? "Walk to \([elsewhere(next), next.place].compactMap(\.self).joined(separator: ", "))" : via, now, clock)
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
        return Step(todo: "Take the replacement bus", line: bused.line, toward: shortName(bused.to), detail: "No set times", warning: bused.notice.allow, then: then,
                    card: .init(todo: "Take the replacement bus", line: bused.line, detail: "No set times", warning: bused.notice.allow))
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
        // Someone who hasn't set out yet needs to know where to.
        let place = !from || ride.line.replaces && ride.street.isEmpty ? "" : " from \(ride.line.replaces ? ride.street : ride.place)"
        let warning = ride.trouble(clock) ?? Ptv.late(ride.late), isShort = warning?.first?.isNumber == true
        let brief = "Leaves at \(clock.time(ride.depart))\(place)"
        return Step(todo: todo, line: ride.line, toward: ride.toward, detail: leaves + place, warning: warning,
                    then: "Then \(some(ride.calls.count - 1, "stop")) to \(shortName(ride.to.name)), \(clock.time(ride.arrive))",
                    card: .init(todo: todo, line: ride.line, detail: isShort && place.isEmpty ? "\(brief), \(warning!)" : brief, warning: isShort ? nil : warning, left: ride.counts(now) ? left : nil, time: clock.time(ride.depart)))
    }

    func riding(_ ride: Riding, _ i: Int, _ now: Int, _ clock: Clock, _ sooner: Bool) -> Step {
        let left = ride.calls.filter { $0.at > now }
        let part = ride.part(at: now), to = shortName(ride.to.name)
        let (then, thenBrief, thenWarning) = after(i, clock)
        let warning = Ptv.late(ride.late).map { "The \(clock.time(ride.due)) left \($0)" }
        let ending = ride.arrive - now <= ready
        var step = Step(todo: "", line: part.line, toward: part.toward, warning: warning, then: then, thenBrief: thenBrief, thenWarning: thenWarning, card: .init(todo: "", line: part.line))
        if let stay = ride.stays.first(where: { $0.at == left.first?.name }), left.count > 1, !ending {
            let becomes = stay.becomes.map { "It becomes the \($0.name) \($0.kind.word)" }
            step.todo = "Stay on at \(shortName(stay.at))"
            step.detail = [becomes, "\(some(left.count, "stop")) to \(to)"].compactMap(\.self).joined(separator: ", ")
            (step.card.todo, step.card.detail) = (step.todo, becomes ?? step.detail)
            return step
        }
        let next = left.count < 2
        step.todo = ending ? "Get off in \((ride.arrive - now + 59) / 60) min at \(to)" : next ? "Get off next at \(to)" : sooner ? "Get off at \(to)" : "Stay on to \(to)"
        step.detail = "\(some(left.count, "stop")), \(clock.time(ride.arrive))"
        step.card.todo = ending ? "Get off at \(to)" : step.todo
        (step.card.detail, step.card.isSettled) = (step.detail, true)
        if ending { step.card.say(next: thenBrief) }
        step.card.warning = next || ending ? thenWarning : nil
        // Only live times are sure enough to count to.
        step.card.left = ride.late != nil && ride.arrive - now < 3_600 ? (ride.arrive - now + 59) / 60 : nil
        step.card.time = clock.time(ride.arrive)
        return step
    }

    /// What follows the ride at `i`, and what could go wrong with it.
    func after(_ i: Int, _ clock: Clock) -> (String?, brief: String?, String?) {
        var walk: String?, away = "", n = i + 1
        if n < stages.count, case .walk(let from, let to, _, _) = stages[n] {
            walk = "walk \(walkMinutes(to - from)) min"
            away = ", \(walkMinutes(to - from)) min walk"
            n += 1
        }
        guard n < stages.count, let next = stages[n].ride else {
            let then = bused != nil ? "Then take the replacement bus" : walk.map { "Then \($0)" }
            return (then, then, nil)
        }
        let platform = next.platform.first?.isNumber == true ? ", platform \(next.platform)" : ""
        return ("Then \(walk.map { "\($0) to " } ?? "")the \(next.line.name) \(next.line.kind.word) at \(clock.time(next.depart))\(platform)",
                "Then the \(next.line.label) at \(clock.time(next.depart))\(platform.isEmpty ? away : platform)", next.trouble(clock))
    }
}

private extension WayCard.ContentState {
    /// What comes after the ride matters more than how far it still is.
    mutating func say(next: String?) { (detail, isNext, isSettled) = (next ?? "", true, false) }
}

private extension Itinerary {
    /// The ride or the walk that the rider is on, or the ride that they wait for.
    func rail(at now: Int, to destination: String) -> WayCard.Rail? {
        guard let i = stages.firstIndex(where: { now < $0.arrive }) else { return nil }
        let next = i + 1 < stages.count ? stages[i + 1].ride : nil
        if case .walk(let from, let to, _, _) = stages[i], now >= from || next == nil {
            return .init(leg: .walk(share(now, from, to)), next: "Walk", end: next.map { shortName($0.from.name) } ?? bused.map { shortName($0.from) } ?? destination)
        }
        guard let ride = stages[i].ride ?? next else { return nil }
        let calls = ride.calls.filter { !$0.passes }, isOn = now >= ride.depart, ahead = isOn ? calls.filter { $0.at > now } : Array(calls.dropFirst())
        let coming = isOn ? ahead.dropLast().first : calls.first
        return .init(leg: .ride(left: max(1, ahead.count), isOn: isOn), next: coming.map { shortName($0.name) } ?? "", end: shortName(ride.to.name))
    }
}

/// How far `at` is from one time to another, between 0 and 1. It's only as exact as a screen can show, so that nothing is sent twice.
private func share(_ at: Int, _ from: Int, _ to: Int) -> Double { min(1, max(0, (Double(at - from) / Double(max(1, to - from)) * 200).rounded() / 200)) }

extension Riding {
    /// Whether to say out loud that it's about to end.
    var isWorthABuzz: Bool { arrive - depart > ready }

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
