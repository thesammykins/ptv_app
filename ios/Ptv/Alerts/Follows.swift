import Foundation
import Observation

/// A line that the rider follows, and where they were when they first did.
struct FollowedLine: Codable, Hashable {
    let line: Line
    let spot: Here
}

extension Line {
    /// The line that a rider means when they follow this one, which can be the buses that stand in for its trains.
    var asTrain: Line { replaces ? Line(id: trains, name: name, kind: .train, replaces: false, trains: trains, live: live, colour: colour) : self }
}

/// The lines that the rider follows, when they travel, and what they have heard about.
@MainActor @Observable final class Follows {
    private(set) var lines: [FollowedLine]
    /// Nil until they have said, and the usual times count until then.
    private(set) var said: Travel?
    /// When iOS will tell them about works that PTV planned, by the works' IDs.
    @ObservationIgnored var planned: [String: Int] { didSet { write(planned, "planned") } }
    /// Newest last.
    @ObservationIgnored private var heard: [String]
    private let kept: UserDefaults

    init(_ kept: UserDefaults) {
        self.kept = kept
        lines = Self.read(kept, "lines") ?? []
        said = Self.read(kept, "travel")
        planned = Self.read(kept, "planned") ?? [:]
        heard = Self.read(kept, "heard") ?? []
    }

    var travel: Travel {
        get { said ?? Travel() }
        set {
            said = newValue
            write(newValue, "travel")
        }
    }

    func has(_ line: Line) -> Bool { lines.contains { $0.line.id == line.asTrain.id } }

    /// `seen` are the notices that are on the screen already.
    func follow(_ line: Line, from spot: Here, seen: [String]) {
        hear(seen)
        let kinds = [Kind.train, .tram, .bus, .coach], order = { (line: Line) in (kinds.firstIndex(of: line.kind)!, Int(line.name) ?? 0, line.name) }
        keep((lines.filter { $0.line.id != line.asTrain.id } + [FollowedLine(line: line.asTrain, spot: spot)]).sorted { order($0.line) < order($1.line) })
    }

    func unfollow(_ line: Line) { keep(lines.filter { $0.line.id != line.asTrain.id }) }

    func isNew(_ id: String) -> Bool { !heard.contains(id) }

    /// The rider knows about these now.
    func hear(_ ids: [String]) {
        if ids.allSatisfy(heard.contains) { return }
        // PTV has about 260 notices at once in all of Victoria.
        heard = Array((heard.filter { !ids.contains($0) } + ids).suffix(300))
        write(heard, "heard")
    }

    private func keep(_ all: [FollowedLine]) {
        lines = all
        write(all, "lines")
    }

    private func write(_ value: some Encodable, _ name: String) { kept.set(try? JSONEncoder().encode(value), forKey: "follows.\(name)") }

    /// Nil when another version of the app wrote it.
    private static func read<Value: Decodable>(_ kept: UserDefaults, _ name: String) -> Value? { kept.data(forKey: "follows.\(name)").flatMap { try? JSONDecoder().decode(Value.self, from: $0) } }
}
