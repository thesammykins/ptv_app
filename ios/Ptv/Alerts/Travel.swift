/// Part of a day, in half hours after midnight. There's none of it when both ends are the same.
struct Span: Codable, Hashable {
    var from: Int
    var to: Int
}

/// When the rider travels: some days of the week, each with a morning and an evening.
struct Travel: Codable, Hashable {
    /// From 0 for Monday to 6 for Sunday.
    var days: Set<Int> = [0, 1, 2, 3, 4]
    var morning = Span(from: 14, to: 18)
    var evening = Span(from: 32, to: 38)

    private var spans: [Span] { [morning, evening].filter { $0.from < $0.to } }

    /// Their travel times that start on this day, in Unix time.
    func on(_ day: Int) -> [Range<Int>] { days.contains(weekday(day)) ? spans.map { time($0.from, on: day)..<time($0.to, on: day) } : [] }

    /// The travel time that `at` is in, or else the next one.
    func next(_ at: Int) -> Range<Int>? { (0...7).lazy.flatMap { on(day(of: at) + $0) }.first { at < $0.upperBound } }

    func contains(_ at: Int) -> Bool { next(at)?.contains(at) ?? false }

    /// Such as `Mon to Fri` or `Mon, Wed, Fri`.
    var names: String {
        let sorted = days.sorted(), name = { (day: Int) in String(week[day].prefix(3)) }
        guard let first = sorted.first, let last = sorted.last else { return "No days" }
        if sorted.count == week.count { return "Every day" }
        return sorted.count > 2 && last - first == sorted.count - 1 ? "\(name(first)) to \(name(last))" : sorted.map(name).joined(separator: ", ")
    }

    /// Such as `7 to 9 am`, a line for each.
    func times(_ clock: Clock) -> String { spans.isEmpty ? "Never" : spans.map { clock.between($0.from, $0.to) }.joined(separator: "\n") }
}
