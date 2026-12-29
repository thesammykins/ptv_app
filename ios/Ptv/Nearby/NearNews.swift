import CoreLocation

/// What PTV last said about the lines near the rider, for the widget. The app writes it too, so that the widget knows as much
/// as the rider has just seen.
struct NearNews: Codable {
    /// The widget that shows it.
    static let widget = "near"
    /// How long to count down on what PTV said, in seconds. After that only the clock times are sure enough.
    static let hold = 900
    /// How long the departures in it last, in seconds. A line has 8 of them at most.
    static let life = 3_600

    /// When PTV said so, as Unix time.
    let at: Int
    let here: Here
    let near: Nearby
    /// Whether the live feeds answered, or had nothing to say because no line is close.
    let live: Bool

    /// In seconds. The phone's clock may have been put back since.
    func age(_ now: Int) -> Int { abs(now - at) }

    func isOld(_ now: Int) -> Bool { age(now) >= Self.hold }

    private static let file = URL.shared.appending(path: "near.json")

    /// What was kept last, or nil when that was another version of the app's.
    static var kept: NearNews? { (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(NearNews.self, from: $0) } }

    /// Without the internet, what PTV said a few minutes ago is better than the timetable, so this may give that instead.
    func keep() -> NearNews {
        if !live, let last = Self.kept, last.live, !last.isOld(at), CLLocation(last.here).distance(from: CLLocation(here)) < 300 { return last }
        try? JSONEncoder().encode(self).write(to: Self.file, options: .atomic)
        return self
    }
}

private extension CLLocation {
    convenience init(_ here: Here) { self.init(latitude: here.lat, longitude: here.lon) }
}

/// A line on a widget, and the way of it that shows.
struct Shown: Hashable {
    let near: NearbyLine
    let way: Way
}

extension [NearbyLine] {
    /// The `most` to show. The closest line of each kind comes before a second of any, so two trains to the city never push out the tram.
    func closest(_ most: Int, _ now: Int) -> [Shown] {
        let isCloser = { (a: Shown, b: Shown) in (a.way.walk, a.way.best(now)?.at ?? now, a.near.line.id) < (b.way.walk, b.way.best(now)?.at ?? now, b.near.line.id) }
        let running = compactMap { near in near.ways.first { $0.best(now) != nil || !$0.bus.isEmpty }.map { Shown(near: near, way: $0) } }
        let kinds = Dictionary(grouping: running, by: \.group).mapValues { $0.sorted(by: isCloser) }
        let ranked = kinds.values.flatMap { $0.enumerated() }.sorted { $0.offset == $1.offset ? isCloser($0.element, $1.element) : $0.offset < $1.offset }
        let picked = Set(ranked.prefix(most).map(\.element))
        return kinds.sorted { $0.key < $1.key }.flatMap(\.value).filter(picked.contains)
    }
}

private extension Shown {
    /// Trains and the buses that stand in for them, then trams, then every other bus.
    var group: Int { near.line.replaces || near.line.kind == .train ? 0 : near.line.kind == .tram ? 1 : 2 }
}

/// What a tap on a line in a widget opens. The app looks the line up again, because a ride from the widget means nothing there.
struct NearLink: Equatable {
    let id: String
    let direction: Int

    init(_ shown: Shown) { (id, direction) = (shown.near.line.id, shown.way.direction) }

    init?(_ link: URL) {
        guard link.scheme == "ptv", link.host() == "nearby", let asked = URLComponents(url: link, resolvingAgainstBaseURL: false)?.queryItems, let id = asked.first(where: { $0.name == "id" })?.value, let direction = asked.first(where: { $0.name == "direction" })?.value.flatMap({ Int($0) }) else { return nil }
        (self.id, self.direction) = (id, direction)
    }

    var url: URL { URL(string: "ptv://nearby")!.appending(queryItems: [URLQueryItem(name: "id", value: id), URLQueryItem(name: "direction", value: "\(direction)")]) }
}
