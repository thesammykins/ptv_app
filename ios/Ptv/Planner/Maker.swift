import Foundation

/// This phone couldn't read or write a file, which is no fault of PTV's.
struct StuckError: LocalizedError {
    let errorDescription: String?
}

/// Makes a timetable from the parts of PTV's that are on this phone. Everything here waits for the disk and the processor.
/// It throws `RefusedError` when PTV's file is broken, `PlannerError` when the planner is, and `StuckError` when there's no room.
enum Maker {
    /// What to fetch next of PTV's `file`, which is `bytes` long, or nothing once there's enough.
    static func wanted(_ file: URL, bytes: Int, have: [Piece]) throws -> [Piece] {
        try (take(MakerStep(wanted: Wanted(file: file.path, bytes: bytes, have: have))) as Pieces).pieces
    }

    /// Saves the timetable `to` a file. The lines on a map stay with PTV, so they come from `lines`, which are other
    /// timetables with the one that counts most first.
    static func make(_ file: URL, have: [Piece], to: URL, lines: [URL], now: Int) throws -> Opened {
        try take(MakerStep(make: Make(file: file.path, have: have, to: to.path, lines: lines.map(\.path), now: now)))
    }

    private static func take<Answer: Decodable>(_ step: MakerStep) throws -> Answer {
        let desk = Desk(try JSONEncoder().encode(step))
        try Bridge.make(for: desk)
        guard let answer = desk.said else { throw PlannerError("the planner said nothing") }
        if answer.starts(with: Data(#"{"stuck":"#.utf8)) { throw StuckError(errorDescription: try JSONDecoder().decode(Stuck.self, from: answer).stuck) }
        return try read(answer)
    }

    private final class Desk: Questions {
        private var step: Data?
        private(set) var said: Data?

        init(_ step: Data) { self.step = step }

        func next() -> Data? {
            defer { step = nil }
            return step
        }

        func hear(_ url: String) -> Data? { nil }

        func answer(_ text: Data) { said = text }
    }
}
