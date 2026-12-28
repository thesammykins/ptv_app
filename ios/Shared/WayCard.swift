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

    /// A ride or a walk, from its start to its end. What's along it is between 0 and 1.
    struct Rail: Codable, Hashable {
        /// Where a ride stops. A walk has none.
        var stops: [Double] = []
        /// Where the rider is, or nil until they're on their way.
        var at: Double?
        /// What the rider goes past next, or where they get on.
        var next: String
        var end: String
    }
}
