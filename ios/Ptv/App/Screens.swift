import Observation
import SwiftUI

/// What's open in the sheet, over the first screen.
enum Screen: Hashable {
    case line(NearbyLine)
    /// A line that the rider follows, and what an alert about it said.
    case followed(FollowedLine, Said?)
    /// The trip of a vehicle that the rider tapped.
    case service(Service)
    /// The vehicles under a finger that covered several.
    case services([Service])
    /// Everything that's running on a line.
    case running(Line)
    case search(Search)
    case trips
    case way
}

/// What the rider is looking for a place for.
enum Search: Hashable {
    /// Where they're going, for the trips on the screen.
    case to
    /// Where those start.
    case from
    /// Their home or their work.
    case save(Tag)

    var question: String {
        switch self {
        case .to: "Where to?"
        case .from: "Where from?"
        case .save(let tag): "Where’s \(tag.name.lowercased())?"
        }
    }
}

/// Trips to look for. Nil is where the rider is, and only one of the two can be.
struct Journey: Hashable {
    var from: Place?
    var to: Place?
    var time = Time.now
    /// The `Itinerary.name` of the one to open, when a widget showed it.
    var shown: String?
    /// Even a new search with the same ends needs its own consent.
    private let searchID = UUID()
}

enum Time: Hashable {
    case now
    case leave(Int)
    case arrive(Int)
}

/// How high the sheet is.
enum Height: CaseIterable { case low, half, full }

/// The way back, how high the sheet is, and what the first screen keeps while another is on top.
@MainActor @Observable final class Screens {
    /// What's open, with the last on top. The first screen is below them all.
    var path: [Screen] = [] {
        didSet {
            if path == oldValue { return }
            // Someone who's typing needs the room, and on everything else the map matters as much.
            if case .search = path.last { height = .full } else { height = .half }
        }
    }
    var height = Height.half
    /// How much room the open screen needs for what matters most on it, which shows even when the sheet is low.
    var head: CGFloat = 0
    var nearby: [NearbyLine]?
    /// The direction that each line was last turned to, by the line's ID.
    var directions: [String: Int] = [:]
    /// The trips that `.trips` shows.
    var journey: Journey?
    /// The trip that the rider ended, for as long as they can still bring it back.
    var ended: Following?

    var top: Screen? { path.last }

    /// The same line as the first screen has it now, which still looks every 30 seconds.
    func latest(_ near: NearbyLine) -> NearbyLine { nearby?.first { $0.line.id == near.line.id && !$0.ways.isEmpty } ?? near }

    /// Shows the trips to a place, with the first screen behind them.
    func go(to place: Place) {
        journey = Journey(to: place)
        path = [.trips]
    }

    /// Shows a screen that has only the first one behind it. What's under it has to stay until it's there, because an iPhone
    /// Duo leaves out the buttons of a screen that takes another's place.
    func show(_ screen: Screen) {
        if path == [screen] { return }
        path.append(screen)
        Task {
            try? await Task.sleep(for: .seconds(0.7))
            if path.count > 1, path.last == screen { withTransaction(\.disablesAnimations, true) { path = [screen] } }
        }
    }

    func turn(_ near: NearbyLine) { directions[near.line.id] = near.turned(near.way(directions[near.line.id])).direction }
}
