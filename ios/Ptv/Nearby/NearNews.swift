import Foundation

/// What PTV last said to a question that widgets ask.
protocol Reply: Codable, Sendable {
    /// When it said so, as Unix time.
    var at: Int { get }
    /// Whether the live feeds answered, or had nothing to say because nothing leaves soon.
    var live: Bool { get }

    /// Whether both are about the same thing.
    func isSame(_ other: Self) -> Bool
}

extension Reply {
    /// In seconds. The phone's clock may have been put back since.
    func age(_ now: Int) -> Int { abs(now - at) }

    /// Whether it's too long ago to count down on. After that only the clock times are sure enough.
    func isOld(_ now: Int) -> Bool { age(now) >= 900 }

    /// Without the internet, what PTV said a few minutes ago is better than the timetable, so this may give the `last` one instead.
    func orBetter(_ last: Self?) -> Self { if !live, let last, last.live, !last.isOld(at), last.isSame(self) { last } else { self } }
}

/// Something in a file that the app shares with its widgets.
struct Kept<Value: Codable>: Sendable {
    let name: String

    private var file: URL { .shared.appending(path: name) }

    /// Nil when another version of the app wrote it.
    func read() -> Value? { (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(Value.self, from: $0) } }

    func write(_ value: Value) { try? JSONEncoder().encode(value).write(to: file, options: .atomic) }
}

/// What PTV last said about the lines near the rider, for the widget. The app writes it too, so that the widget knows as much
/// as the rider has just seen.
struct NearNews: Reply {
    let at: Int
    let here: Here
    let near: Nearby
    let live: Bool

    private static let file = Kept<NearNews>(name: "near.json")
    static var kept: NearNews? { file.read() }

    func isSame(_ other: NearNews) -> Bool { here.metres(to: other.here) < 300 }

    @discardableResult func keep() -> NearNews {
        let best = orBetter(Self.kept)
        if best.at == at { Self.file.write(self) }
        return best
    }
}

/// A line on a widget, and the way of it that shows.
struct Shown: Hashable {
    let near: NearbyLine
    let way: Way

    /// How long the departures in it last, in seconds. A line has 8 of them at most.
    static let life = 3_600

    /// Where one goes that is `due`. There's no room for the way there, such as `via Altona Loop`.
    func toward(_ due: Due?) -> String { near.toward(way, due).replacing(/\ via .+$/.ignoresCase(), with: "") }

    /// With only clock times. Minutes would go on counting down to a time that nobody has checked.
    var timetabled: Shown {
        var way = way
        for i in way.next.indices { way.next[i].late = nil }
        return Shown(near: near, way: way)
    }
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

/// What a tap on a widget opens.
enum WidgetLink {
    /// A line and the direction that it showed. The app looks the line up again, because a ride from the widget means nothing there.
    case line(FollowedLine, Int)
    /// Trips to home or work, from the rider or from the other of the two, with the one that has this name open.
    case trips(to: Tag, fromOther: Bool, name: String?)

    init?(_ link: URL) {
        guard link.scheme == "ptv", let asked = URLComponents(url: link, resolvingAgainstBaseURL: false)?.queryItems else { return nil }
        let said = { (name: String) in asked.first { $0.name == name }?.value }
        switch link.host() {
        case "nearby":
            guard let line = said("line").flatMap({ try? JSONDecoder().decode(FollowedLine.self, from: Data($0.utf8)) }), let direction = said("direction").flatMap({ Int($0) }) else { return nil }
            self = .line(line, direction)
        case "trips":
            guard let to = said("to").flatMap(Tag.init) else { return nil }
            self = .trips(to: to, fromOther: said("from") != nil, name: said("trip"))
        default: return nil
        }
    }

    var url: URL {
        switch self {
        case .line(let line, let direction): URL(string: "ptv://nearby")!.appending(queryItems: [URLQueryItem(name: "line", value: (try? JSONEncoder().encode(line)).map { String(decoding: $0, as: UTF8.self) }), URLQueryItem(name: "direction", value: "\(direction)")])
        case .trips(let to, let fromOther, let name): URL(string: "ptv://trips")!.appending(queryItems: [URLQueryItem(name: "to", value: to.rawValue)] + (fromOther ? [URLQueryItem(name: "from", value: to.other.rawValue)] : []) + (name.map { [URLQueryItem(name: "trip", value: $0)] } ?? []))
        }
    }
}
