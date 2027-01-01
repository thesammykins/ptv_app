import Foundation
import Synchronization

/// The planner has no answer to a question, such as one about a day that the timetable doesn't cover.
struct RefusedError: LocalizedError {
    let errorDescription: String?
}

/// The planner has stopped, and answers nothing more.
struct PlannerError: LocalizedError {
    let errorDescription: String?

    init(_ why: String) { errorDescription = why }
}

/// Finds places and plans trips in one timetable. The planner has a thread of its own and answers one question at a time.
/// It skips a question that nobody is waiting for any more.
///
/// `hear` gives the latest from a live feed at this address, or nil. It's called on the planner's thread, so the answer
/// waits for it. `shared` says whether someone else asks for the feeds, and sends only the bus lines they're asked for.
final class Planner: Sendable {
    private let desk: Desk
    private let shared: @Sendable () -> Bool

    init(pack: URL, hear: @escaping @Sendable (String) -> Data?, shared: @escaping @Sendable () -> Bool) {
        let desk = Desk(hear)
        self.desk = desk
        self.shared = shared
        let thread = Thread {
            do {
                let bytes = try Data(contentsOf: pack, options: .alwaysMapped)
                desk.stopped(PlannerError(try !bytes.isEmpty && Bridge.open(bytes, for: desk) ? "the planner is closed" : "the timetable is damaged, or from another version"))
            } catch {
                desk.stopped(error as? PlannerError ?? PlannerError("the timetable can't be opened"))
            }
        }
        thread.name = "planner"
        thread.qualityOfService = .userInitiated
        // A second thread gets only 512 KB from iOS.
        thread.stackSize = 4 << 20
        thread.start()
    }

    deinit { close() }

    /// What the timetable covers, once it's open.
    func opened() async throws -> Opened { try read(await desk.opening.value()) }

    /// The places `text` could mean. Of those that fit equally well, stations come first and then the nearest to `here`.
    func find(_ text: String, here: Here? = nil) async throws -> Matches { try await ask(Question(find: Find(text: text, here: here))) }

    /// The middle of each of these suburbs, or nil for one that has no stops.
    func middles(of suburbs: [String]) async throws -> [Here?] { try await (ask(Question(suburbs: Suburbs(names: suburbs))) as Middles).at }

    func near(_ near: Near) async throws -> Nearby { try await ask(Question(near: near)) }

    /// A line that the rider follows, however far away it is. It has no ways when nothing leaves in the next day.
    func line(_ id: String, from spot: Here, now: Int) async throws -> NearbyLine {
        try await ask(Question(line: LineAt(id: id, lat: spot.lat, lon: spot.lon, now: now)))
    }

    /// What is wrong now on the lines with these IDs.
    func watch(_ lines: [String], now: Int) async throws -> [Trouble] { try await (ask(Question(watch: Watch(lines: lines, now: now))) as Troubles).troubles }

    /// The days from `first` on when buses replace trains on each of these lines, in order.
    func works(_ lines: [String], from first: Int) async throws -> [Replaced] {
        try await (ask(Question(works: Works(lines: lines, first: first))) as AllReplaced).days
    }

    /// Where a service calls from here on.
    func calls(_ ride: RideKey) async throws -> [Call] { try await (ask(Question(calls: ride)) as Calls).calls }

    /// The trip for someone at `here` who picked this service and where to get off it.
    func board(_ ride: RideKey, here: Here?, now: Int, walked: Int?, stepFree: Bool = false) async throws -> Boarded { try await ask(Question(board: Board(ride: ride, here: here, now: now, walked: walked, stepFree: stepFree))) }

    func plan(_ plan: Plan) async throws -> Trips {
        var plan = plan
        plan.shared = shared()
        return try await ask(Question(plan: plan))
    }

    /// How the trip that the rider is on to `place` is running, and `others` that they could change to.
    func follow(_ trip: Trip, to place: Place, now: Int, others: [Trip], walked: [Walked], stepFree: Bool = false) async throws -> Followed {
        try await ask(Question(follow: Follow(legs: trip.sent, to: place.id, there: place.spot, now: now, others: others.map(\.sent), shared: shared(), walked: walked, stepFree: stepFree)))
    }

    /// Where rides go on a map.
    func track(_ rides: [RideKey]) async throws -> Track { try await ask(Question(track: Rides(rides: rides))) }

    /// Where the vehicle for these rides was last seen, or nil when nobody has said.
    func seen(_ rides: [RideKey]) async throws -> Seen? { try await (ask(Question(seen: Rides(rides: rides))) as Sighting).seen }

    /// Every train and tram line on a map, or the bus lines in an area.
    func lines(in area: Area? = nil) async throws -> [Drawn] { try await (ask(Question(lines: Lines(area: area))) as AllDrawn).lines }

    /// The trains and trams on their way, with the buses in an area and those on the lines with these IDs.
    func moving(now: Int, area: Area?, lines: [String]) async throws -> Vehicles { try await ask(Question(moving: Moving(now: now, area: area, lines: lines))) }

    /// Where each of these vehicles stops next, or nil for one that has finished.
    func next(for rides: [RideKey], now: Int) async throws -> [NextStop?] { try await (ask(Question(doing: Doing(rides: rides, now: now))) as Done).next }

    /// The trip that a vehicle is on, for someone at `here` who might get on.
    func boarding(_ ride: RideKey, here: Here?, now: Int) async throws -> Boardable { try await ask(Question(boarding: Boarding(ride: ride, here: here, now: now))) }

    /// Finishes the question in hand and gives back the memory.
    func close() { desk.end(PlannerError("the planner is closed")) }

    private func ask<Answer: Decodable>(_ question: Question) async throws -> Answer {
        let asked = Asked(try JSONEncoder().encode(question))
        try desk.put(asked)
        return try read(await withTaskCancellationHandler { try await asked.value() } onCancel: { asked.finish(.failure(CancellationError())) })
    }
}

/// Reads an answer, or throws what the planner says is wrong with the question.
func read<Answer: Decodable>(_ answer: Data) throws -> Answer {
    let decoder = JSONDecoder()
    decoder.keyDecodingStrategy = .convertFromSnakeCase
    if answer.starts(with: Data(#"{"error":"#.utf8)) { throw RefusedError(errorDescription: try decoder.decode(Refused.self, from: answer).error) }
    return try decoder.decode(Answer.self, from: answer)
}

/// Something that the planner will answer once, for everyone who waits for it.
private final class Asked: Sendable {
    private enum State {
        case waiting([CheckedContinuation<Data, any Error>])
        case done(Result<Data, any Error>)
    }

    let question: Data
    private let state = Mutex(State.waiting([]))

    init(_ question: Data = Data()) { self.question = question }

    var isWaiting: Bool { state.withLock { if case .waiting = $0 { true } else { false } } }

    func value() async throws -> Data {
        try await withCheckedThrowingContinuation { next in
            let ready: Result<Data, any Error>? = state.withLock {
                switch $0 {
                case .waiting(let others):
                    $0 = .waiting(others + [next])
                    return nil
                case .done(let result): return result
                }
            }
            if let ready { next.resume(with: ready) }
        }
    }

    /// Only the first counts.
    func finish(_ result: Result<Data, any Error>) {
        let waiting: [CheckedContinuation<Data, any Error>] = state.withLock {
            guard case .waiting(let all) = $0 else { return [] }
            $0 = .done(result)
            return all
        }
        waiting.forEach { $0.resume(with: result) }
    }
}

/// The queue between the app and the planner's thread.
private final class Desk: Questions, Sendable {
    private struct Line {
        var waiting: [Asked] = []
        /// The last question handed over. It has no answer yet if the planner broke on it.
        var current: Asked?
        var ended: PlannerError?
    }

    let opening = Asked()
    private let heard: @Sendable (String) -> Data?
    private let line = Mutex(Line())
    private let bell = DispatchSemaphore(value: 0)

    init(_ hear: @escaping @Sendable (String) -> Data?) { heard = hear }

    func put(_ asked: Asked) throws {
        try line.withLock {
            if let ended = $0.ended { throw ended }
            $0.waiting.append(asked)
        }
        bell.signal()
    }

    /// Stops the planner after the question in hand. The first reason is the one that counts.
    func end(_ why: PlannerError) {
        let left = line.withLock {
            let left = $0.waiting
            $0.waiting = []
            $0.ended = $0.ended ?? why
            return left
        }
        bell.signal()
        (left + [opening]).forEach { $0.finish(.failure(why)) }
    }

    /// The planner's thread is over, so the question in hand has no answer unless it got one.
    func stopped(_ why: PlannerError) {
        end(why)
        line.withLock { $0.current }?.finish(.failure(why))
    }

    func next() -> Data? {
        while true {
            bell.wait()
            let asked: Asked? = line.withLock {
                guard !$0.waiting.isEmpty else { return nil }
                $0.current = $0.waiting.removeFirst()
                return $0.current
            }
            guard let asked else { return nil }
            if asked.isWaiting { return asked.question }
        }
    }

    func hear(_ url: String) -> Data? { heard(url) }

    func answer(_ text: Data) { (line.withLock { $0.current } ?? opening).finish(.success(text)) }
}
