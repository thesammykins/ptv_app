import Foundation
import Observation

/// The timetable on this phone. For now that's the one that comes with the app.
@MainActor @Observable final class Timetables {
    enum State {
        case opening
        /// Trips from one planner mean nothing to another.
        case ready(Planner, Opened)
        /// The last day that it covers has gone.
        case ended(Opened)
        /// It didn't open, or the planner stopped.
        case broken
    }

    private(set) var state = State.opening
    private let pack: URL
    private let now: () -> Int
    private let open: (URL) -> Planner

    init(_ pack: URL, now: @escaping () -> Int, open: @escaping (URL) -> Planner) {
        self.pack = pack
        self.now = now
        self.open = open
    }

    func refresh() async {
        if case .ready(_, let opened) = state, opened.lastDay >= day(of: now()) { return }
        let planner = open(pack)
        guard let opened = try? await planner.opened() else { return state = .broken }
        if opened.lastDay < day(of: now()) {
            planner.close()
            state = .ended(opened)
        } else {
            state = .ready(planner, opened)
        }
    }

    /// Asks a question. When the planner stops on it, the rider has to open the timetable again.
    func ask<Answer: Sendable>(_ planner: Planner, _ question: (Planner) async throws -> Answer) async throws -> Answer {
        do {
            return try await question(planner)
        } catch let why as PlannerError {
            if case .ready(let current, _) = state, current === planner { state = .broken }
            throw why
        }
    }
}
