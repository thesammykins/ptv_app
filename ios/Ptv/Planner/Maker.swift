import Foundation

/// This phone couldn't read or write a file, which is no fault of PTV's.
struct StuckError: LocalizedError {
    let errorDescription: String?
}

/// Makes a timetable from the parts of PTV's that are on this phone, on a thread of its own, and nothing stops it halfway. It throws `RefusedError` when PTV's file is broken, `PlannerError` when the planner is, and `StuckError` when there's no room.
enum Maker {
    /// What to fetch next of PTV's `file`, which is `bytes` long, or nothing once there's enough.
    static func wanted(_ file: URL, bytes: Int, have: [Piece]) async throws -> [Piece] {
        try await (take(MakerStep(wanted: Wanted(file: file.path, bytes: bytes, have: have))) as Pieces).pieces
    }

    /// Saves the timetable `to` a file. The lines on a map stay with PTV, so they come from `lines`, which are other
    /// timetables with the one that counts most first.
    static func make(_ file: URL, have: [Piece], to: URL, lines: [URL], now: Int) async throws -> Opened {
        try await take(MakerStep(make: Make(file: file.path, have: have, to: to.path, lines: lines.map(\.path), now: now)))
    }

    private static func take<Answer: Decodable>(_ step: MakerStep) async throws -> Answer {
        let step = try JSONEncoder().encode(step)
        let answer = try await withCheckedThrowingContinuation { said in
            let thread = Thread {
                said.resume(with: Result {
                    let desk = Desk(step)
                    try Bridge.make(for: desk)
                    guard let answer = desk.said else { throw PlannerError("the planner said nothing") }
                    return answer
                })
            }
            thread.name = "timetable"
            thread.qualityOfService = .userInitiated
            // A second thread gets only 512 KB from iOS.
            thread.stackSize = 4 << 20
            thread.start()
        }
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
