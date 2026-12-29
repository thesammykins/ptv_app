import Foundation
import PtvBridge

/// Where the planner's thread gets its questions and leaves its answers.
protocol Questions: AnyObject {
    /// Waits for the next question. Nil means that there won't be another.
    func next() -> Data?

    /// Fetches a live feed. Nil means that there are no live times to be had.
    func hear(_ url: String) -> Data?

    func answer(_ text: Data)
}

/// The Blood planner in `blood/bridge`. It works on the thread that calls it, and asks `Questions` for what to do.
enum Bridge {
    /// Opens a timetable and answers questions until there are none left. Returns false when the file isn't a timetable
    /// that this version can read. When the planner breaks, what it had in memory is never given back.
    static func open(_ pack: Data, for questions: Questions) throws(PlannerError) -> Bool {
        try serve(questions) {
            pack.withUnsafeBytes { ptvbridge_run($0.bindMemory(to: UInt8.self).baseAddress!, $0.count) }
        } == 1
    }

    /// Answers one question from a part of a timetable. Returns false as `open` does.
    static func glance(_ pack: Data, for questions: Questions) throws(PlannerError) -> Bool {
        try serve(questions) { pack.withUnsafeBytes { ptvbridge_glance($0.bindMemory(to: UInt8.self).baseAddress!, $0.count) } } == 1
    }

    /// Takes the steps of making a timetable, as `open` answers questions about one.
    static func make(for questions: Questions) throws(PlannerError) {
        _ = try serve(questions) { ptvbridge_prepare() }
    }

    private static func serve(_ questions: Questions, _ work: () -> Int32) throws(PlannerError) -> Int32 {
        Thread.current.threadDictionary[Desk.key] = Desk(questions)
        defer { Thread.current.threadDictionary.removeObject(forKey: Desk.key) }
        guard blood_thread_enter() == 0 else { throw PlannerError("the planner can't start") }
        defer { blood_thread_leave() }
        let ended = work()
        if ended == 0 {
            let why = blood_last_trap_msg().map { String(cString: $0) } ?? "no reason"
            throw PlannerError("the planner stopped: \(why) (\(blood_last_trap_code()))")
        }
        return ended
    }
}

/// Runs something that takes a while, or a lot of stack, on a thread of its own. A second thread gets only 512 KB from iOS.
func onThread<Answer: Sendable>(_ name: String, _ work: @escaping @Sendable () throws -> Answer) async throws -> Answer {
    try await withCheckedThrowingContinuation { said in
        let thread = Thread { said.resume(with: Result(catching: work)) }
        (thread.name, thread.qualityOfService, thread.stackSize) = (name, .userInitiated, 4 << 20)
        thread.start()
    }
}

/// What this thread is working on.
private final class Desk {
    static let key = "com.sammykins.ptv.planner"
    static var here: Desk { Thread.current.threadDictionary[key] as! Desk }

    let questions: Questions
    var held = Data()

    init(_ questions: Questions) { self.questions = questions }

    func hold(_ bytes: Data?) -> Int64 {
        held = bytes ?? Data()
        return bytes.map { Int64($0.count) } ?? -1
    }
}

// The four calls that Blood makes. It lends its bytes for one call at a time, so these copy them.

@c(ptvbridge_next)
func bridgeNext() -> Int64 {
    let desk = Desk.here
    return desk.hold(desk.questions.next())
}

@c(ptvbridge_hear)
func bridgeHear(_ url: UnsafePointer<UInt8>?, _ size: Int) -> Int64 {
    let desk = Desk.here
    return desk.hold(desk.questions.hear(String(decoding: UnsafeBufferPointer(start: url, count: size), as: UTF8.self)))
}

@c(ptvbridge_take)
func bridgeTake(_ into: UnsafeMutablePointer<UInt8>?, _ size: Int) {
    let desk = Desk.here
    if let into { desk.held.copyBytes(to: into, count: size) }
    desk.held = Data()
}

@c(ptvbridge_answer)
func bridgeAnswer(_ text: UnsafePointer<UInt8>?, _ size: Int) -> Int32 {
    Desk.here.questions.answer(Data(UnsafeBufferPointer(start: text, count: size)))
    return 0
}
