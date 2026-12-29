import Foundation

/// Answers one question at a time for a widget. It opens only the part of the timetable in `pack` that the answer needs, which takes
/// about a tenth of a `Planner`'s memory. A `RideKey` from here means nothing to a `Planner`. `hear` is as it is there.
struct Glance: Sendable {
    let pack: URL
    let hear: @Sendable (String) -> Data?

    func near(_ near: Near) async throws -> Nearby { try await ask(Question(near: near)) }

    private func ask<Answer: Decodable>(_ question: Question) async throws -> Answer {
        let desk = Desk(try JSONEncoder().encode(question), hear)
        return try read(await onThread("glance") {
            let bytes = try Data(contentsOf: pack, options: .alwaysMapped)
            guard try !bytes.isEmpty && Bridge.glance(bytes, for: desk), let said = desk.said else { throw PlannerError("the timetable is damaged, or from another version") }
            return said
        })
    }

    private final class Desk: Questions, @unchecked Sendable {
        private let question: Data
        private let heard: @Sendable (String) -> Data?
        private(set) var said: Data?

        init(_ question: Data, _ hear: @escaping @Sendable (String) -> Data?) { (self.question, heard) = (question, hear) }

        func next() -> Data? { question }

        func hear(_ url: String) -> Data? { heard(url) }

        func answer(_ text: Data) { said = text }
    }
}
