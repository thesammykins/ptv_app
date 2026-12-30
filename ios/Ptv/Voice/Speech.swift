import Foundation
import Observation

/// How much the app says out loud. Each one says what those before it do, and more.
enum Detail: Int, Codable, CaseIterable {
    case nothing, getOff, steps, turns

    var label: String {
        switch self {
        case .nothing: "Nothing"
        case .getOff: "When to get off"
        case .steps: "Each step"
        case .turns: "Every turn"
        }
    }

    /// As they're listed, from the least to the most, and then none.
    static let choices: [Detail] = [.getOff, .steps, .turns, .nothing]
}

/// What the rider wants to hear, on every trip or on one of them.
struct Speech: Hashable, Codable {
    /// What they last chose, which comes back when they hold the speaker again.
    private var chosen = Detail.getOff
    var headphonesOnly = true
    /// Whether they held the speaker to stop it, which lasts for one trip.
    private var isMuted = false

    init() {}

    var detail: Detail {
        get { isMuted ? .nothing : chosen }
        set { (chosen, isMuted) = (newValue, false) }
    }

    func isHeard(_ headphones: Bool) -> Bool { detail != .nothing && (headphones || !headphonesOnly) }

    /// Stops it, or has it talk when it was silent, also when that's only because there are no headphones.
    mutating func hold(usual: Speech, headphones: Bool) {
        if isHeard(headphones) { return isMuted = true }
        detail = [chosen, usual.chosen, .getOff].first { $0 != .nothing }!
        headphonesOnly = headphonesOnly && headphones
    }
}

/// What the rider wants to hear on every trip.
@MainActor @Observable final class SpeechChoice {
    /// Nil until they have said, and then the app asks on their first trip.
    var said: Speech? { didSet { kept.set(try? JSONEncoder().encode(said), forKey: Self.key) } }
    @ObservationIgnored private let kept: UserDefaults
    static let key = "speech"

    init(_ kept: UserDefaults) {
        self.kept = kept
        said = kept.data(forKey: Self.key).flatMap { try? JSONDecoder().decode(Speech?.self, from: $0) }
    }

    var usual: Speech { said ?? Speech() }
}
