/// Something to say between two times. After `until` it's too late to be of use.
struct Cue {
    /// The same for the same news, however its times and words change.
    let id: String
    let detail: Detail
    let from: Int
    let until: Int
    let text: String

    init(_ id: String, _ detail: Detail, _ from: Int, _ until: Int, _ text: String) { (self.id, self.detail, self.from, self.until, self.text) = (id, detail, from, until, aloud(text)) }
}

/// How long after something begins it's still worth saying, in seconds.
private let fresh = 45

/// Knows what the rider has heard, so that everything is said once.
struct Narrator {
    private var told: Set<String> = []

    /// How much later than it seemed a cue has to come before it's worth saying again, in seconds. PTV can guess wrong about a bus.
    private static let again = 120

    /// What to say now, in order. Nothing counts as heard while the rider wants less than its detail.
    mutating func next(_ cues: [Cue], _ now: Int, _ detail: Detail) -> [Cue] {
        for cue in cues where cue.from - now >= Self.again { told.remove(cue.id) }
        return cues.filter { $0.detail.rawValue <= detail.rawValue && $0.from <= now && now < $0.until && told.insert($0.id).inserted }.sorted { $0.from < $1.from }
    }
}

extension Following {
    /// Everything there is to say on this trip, in the words for this moment. `isOut` is whether they've set out already.
    func cues(at now: Int, clock: Clock, isOut: Bool) -> [Cue] {
        let stages = itinerary.stages, end = destination.replacing("/", with: ", ")
        var all: [Cue] = []
        for (i, stage) in stages.enumerated() {
            let next = i + 1 < stages.count ? stages[i + 1].ride : nil
            switch stage {
            case .walk(let from, let to, let foot, let via) where i > 0 || !isOut:
                let leaves = next.map { " The \($0.called) leaves at \(clock.time($0.depart))." } ?? ""
                let instruction = via.isEmpty ? "Walk \(some(walkMinutes(to - from), "minute")) to \(next?.start ?? end)." : via + (via.hasSuffix(".") ? "" : ".")
                all.append(Cue("walk \(String(describing: foot)) \(next?.keys ?? [])", .steps, from, from + fresh, "\(i == 0 ? "Leave now. " : "")\(instruction)\(leaves)"))
            case .walk: break
            case .ride(let ride): all += itinerary.cues(i, ride, from: i > 0 ? stages[i - 1].arrive : nil, now)
            }
        }
        if let news = news(clock) { all.append(news) }
        if itinerary.bused == nil { all.append(Cue("there \(itinerary.rides.last?.keys ?? [])", .steps, itinerary.arrive, itinerary.arrive + fresh, "You’re at \(end).")) }
        return all
    }

    /// Why the trip changed, and what to do instead.
    private func news(_ clock: Clock) -> Cue? {
        guard let change else { return nil }
        let rides = itinerary.rides, at = change.at + (change.ride == nil ? 0 : 1)
        let on = change.ride != nil && change.at < rides.count ? rides[change.at] : nil, next = at < rides.count ? rides[at] : nil
        let off = change.isSooner(itinerary) ? on.map { "Get off at \($0.names($0.to.name))." } : nil
        let then: String? = if let next {
            next.line.id == change.rescue.line.id && !next.line.replaces ? "The next one is at \(clock.time(next.depart))." : "Take the \(next.called) at \(clock.time(next.depart))."
        } else { itinerary.bused.map { "Take the replacement bus from \(shortName($0.from).replacing("/", with: ", "))." } }
        // A time alone could be anything's when it's only heard.
        let time = clock.time(change.rescue.at), why = change.says(itinerary, clock: clock).replacing(time, with: "\(time) \(change.rescue.line.kind.word)")
        return Cue("change \(change.rescue.hashValue)", .getOff, 0, on?.arrive ?? next?.depart ?? itinerary.arrive, ["\(why.hasSuffix(".") ? String(why.dropLast()) : why).", off, then].compactMap(\.self).joined(separator: " "))
    }
}

private extension Itinerary {
    /// What to say about the ride at `i`. `from` is when the rider gets to the stop, or nil when they start there.
    func cues(_ i: Int, _ ride: Riding, from: Int?, _ now: Int) -> [Cue] {
        let key = "\(ride.keys.last!)", stop = ride.names(ride.to.name)
        var all: [Cue] = []
        if ride.depart - (from ?? 0) > ready { all.append(Cue("soon \(key)", .steps, ride.depart - ready, ride.depart - fresh, "The \(ride.called)\(ride.line.kind == .train ? "" : " to \(sign(ride.toward))") leaves in \(left(to: ride.depart, now)).")) }
        all.append(Cue("on \(key)", .steps, ride.depart + 15, ride.depart + 15 + fresh, "Stay on for \(some(ride.calls.count - 1, "stop")), to \(stop)."))
        for stay in ride.stays {
            guard let at = ride.calls.firstIndex(where: { $0.name == stay.at }), at > 0 else { continue }
            all.append(Cue("stay \(at) \(key)", .steps, ride.calls[at - 1].at, ride.calls[at].at + fresh, "Stay on at \(ride.names(stay.at)).\(stay.becomes.map { " This becomes the \($0.name) \($0.kind.word)." } ?? "")"))
        }
        // A ride this short says so as it starts.
        guard ride.isWorthABuzz else { return all }
        all.append(Cue("off \(key)", .getOff, ride.arrive - ready, ride.arrive, "Get off in \(left(to: ride.arrive, now)) at \(stop).\(after(i))"))
        // Straight after the one above it would only say the same again.
        let last = ride.calls[ride.calls.count - 2].at + 15
        if abs(last - (ride.arrive - ready)) > fresh { all.append(Cue("next \(key)", .steps, last, ride.arrive, "\(stop) is next.")) }
        return all
    }

    /// The minutes until `at` for something said within the last two of them.
    func left(to at: Int, _ now: Int) -> String { some(min(2, max(1, (at - now + 59) / 60)), "minute") }

    /// What follows the ride at `i`.
    func after(_ i: Int) -> String {
        var walk: String?, n = i + 1
        if n < stages.count, case .walk(let from, let to, _, _) = stages[n] {
            walk = "walk \(some(walkMinutes(to - from), "minute"))"
            n += 1
        }
        if n < stages.count, let next = stages[n].ride { return " Then \(walk.map { "\($0) to " } ?? "")the \(next.called)." }
        return bused != nil ? " Then take the replacement bus." : walk.map { " Then \($0)." } ?? ""
    }
}

extension Footpath {
    /// From how far before a turn until how far after it the app says it, in metres. A phone can be that far off.
    private static let near = -20.0...25
    /// How far along a walk someone has surely set out, in metres. A phone that lies still can seem to move a little.
    static let out = 15.0

    /// The turns that the rider is about to come to, `gone` metres into this walk. Two can be close enough to say together.
    func cues(_ gone: Double, on walk: Stage) -> [Cue] {
        turns.enumerated().filter { Self.near.contains($1.at - gone) && !$1.isEnd }.map { i, turn in
            // Someone who hasn't set out yet is close to the first ones all along, and those come after how far the walk is.
            Cue("turn \(String(describing: walk.foot)) \(i)", .turns, gone < Self.out && turn.at <= Self.near.upperBound ? walk.depart + 10 : 0, walk.arrive, "\(turn.aloud).")
        }
    }
}

private extension Turn {
    /// The app says for itself when someone is there.
    var isEnd: Bool { said.hasPrefix("Arrive") || said.hasPrefix("The destination") }

    /// Such as `Turn left onto Gold St` for `Take a left onto Gold St`.
    var aloud: String {
        let text = said.replacing("the sidewalk", with: "the footpath").replacing(/^Bear (left|right)/) { "Take a slight \($0.1)" }
        if let start = text.firstMatch(of: /^Start on (.+)/) { return "Start along \(start.1)" }
        if let turn = text.firstMatch(of: /^(?:Take|Make) a (slight |sharp )?(left|right)(?: turn)?(.*)/) { return "\(turn.1 == "slight " ? "Go slightly" : turn.1 == nil ? "Turn" : "Turn sharp") \(turn.2)\(turn.3)" }
        return text.replacing("Proceed to the route", with: "Walk to the street").replacing("Continue onto", with: "Keep going, onto").replacing(" and continue straight", with: ", then keep going")
    }
}

private extension Riding {
    /// Such as `86 tram`, or `Flinders Street train` by where it goes, which is what a platform's screens say.
    var called: String { line.replaces ? "replacement bus" : line.kind == .train ? "\(sign(toward)) train" : "\(line.name) \(line.kind.word)" }

    /// Where a walk to it ends.
    var start: String { platform.first?.isNumber == true ? "\(names(from.name)), platform \(platform)" : names(from.name) }

    /// A stop without the street that the whole ride goes along, so `Gold St/Queens Pde` is `Gold St` on Queens Pde.
    func names(_ stop: String) -> String {
        let parts = shortName(stop).components(separatedBy: "/"), all = calls.map { shortName($0.name).components(separatedBy: "/") }
        let own = parts.filter { part in all.count { $0.contains(part) } == 1 }
        return (own.isEmpty ? parts : own).joined(separator: ", ")
    }
}

private let full = ["St": "Street", "Rd": "Road", "Pde": "Parade", "Ave": "Avenue", "Av": "Avenue", "Gr": "Grove", "Hwy": "Highway", "Dr": "Drive", "Ct": "Court", "Cres": "Crescent", "Bvd": "Boulevard", "Tce": "Terrace", "Pl": "Place", "Sq": "Square", "Ln": "Lane"]

/// Voices read `Pde` as it's written, and `St` can be a saint.
private func aloud(_ text: String) -> String { text.replacing(/(\w) (St|Rd|Pde|Ave|Av|Gr|Hwy|Dr|Ct|Cres|Bvd|Tce|Pl|Sq|Ln)\b(?! [A-Z])/) { "\($0.1) \(full[String($0.2)]!)" } }
