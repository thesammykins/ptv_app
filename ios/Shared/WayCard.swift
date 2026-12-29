import ActivityKit
import Foundation

/// The trip under way, for the lock screen and the Dynamic Island. The app writes the words, so the card only has to draw them.
struct WayCard: ActivityAttributes {
    /// What a tap on it has the app open.
    static let link = URL(string: "ptv://way")!

    struct ContentState: Codable, Hashable {
        /// What to do now.
        var todo: String
        /// What the rider is on or waits for. Nil on foot, with nothing to catch.
        var line: Line?
        var detail = ""
        /// Whether `detail` is about what comes after `line`.
        var isNext = false
        var warning: String?
        /// Whether `rail` says enough without `detail`, where there's only room for one of them.
        var isSettled = false
        /// How many whole minutes are left of it. Nil when only a clock is sure enough.
        var left: Int?
        /// When it's over, for when nobody counts the minutes.
        var time: String?
        var rail: Rail?
    }

    /// What's left of a ride or a walk.
    struct Rail: Codable, Hashable {
        enum Leg: Codable, Hashable {
            /// How far along it the rider is, between 0 and 1.
            case walk(Double)
            /// How many stops are ahead, with the one where the rider gets off, and whether they're on board yet.
            case ride(left: Int, isOn: Bool)
        }

        let leg: Leg
        /// What the rider goes past next, or where they get on.
        let next: String
        let end: String

        /// Whether it's wrong soon after the app stops.
        var isMoving: Bool { if case .ride(_, isOn: false) = leg { false } else { true } }
    }
}
