/// Days in a row when the same part of a line has no trains.
struct Stretch {
    let line: String
    var days: [Replaced]

    private var last: Int { days.last!.day }

    /// Goes by the last day, because a new timetable can leave out the ones that have passed.
    var id: String { "works \(line) \(last) \(days.last!.ends.joined(separator: "-"))" }

    /// The first day from `at` on that has buses in the rider's travel times.
    func touches(_ travel: Travel, from at: Int) -> Int? {
        days.lazy.compactMap { works in (day(of: works.from)...day(of: works.until)).first { travel.on($0).contains { $0.lowerBound < works.until && $0.upperBound > max(works.from, at) } } }.first
    }

    /// Such as `Parliament to Camberwell, from Wednesday night until Sunday 10 January`.
    func words(at: Int, _ clock: Clock) -> String {
        let first = days[0], end = fullDay(last), times: String
        if days.allSatisfy(\.isNight) {
            // The earliest of them, where a bus after midnight still belongs to the evening before.
            let start = days.min { $0.from - time(0, on: $0.day) < $1.from - time(0, on: $1.day) }!
            times = "from \(clock.full(start.from)) \(days.count == 1 ? "on" : "each night until") \(end)"
        } else if days.count == 1 { times = "on \(end)" } else { times = first.from > at ? "from \(week[weekday(first.day)])\(first.isNight ? " night" : "") until \(end)" : "until \(end)" }
        return first.ends.isEmpty ? times.upperFirst : "\(first.ends.map(shortName).joined(separator: " to ")), \(times)"
    }
}

private extension Replaced {
    /// Whether the first bus leaves in the evening, or after midnight at the end of the day.
    var isNight: Bool { hour(from) >= 18 || Ptv.day(of: from) > day }
}

extension [Replaced] {
    /// These come in order, a line at a time.
    var stretches: [Stretch] {
        reduce(into: []) { all, next in
            if let last = all.last?.days.last, last.line == next.line, last.day + 1 == next.day, last.ends == next.ends { all[all.count - 1].days.append(next) } else { all.append(Stretch(line: next.line, days: [next])) }
        }
    }
}
