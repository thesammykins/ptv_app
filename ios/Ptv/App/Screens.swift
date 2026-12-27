import CoreGraphics
import Observation

/// What the app shows. The first screen is at the bottom, and going back takes one off.
enum Screen: Hashable {
    case near
    case line(NearbyLine, way: Int)
    case search(Search)
    case trips(Journey)
    case way

    /// How much of the map shows above it.
    var map: CGFloat { switch self { case .line: 214; case .way: 268; default: 0 } }
}

/// Finds where to go, or where `trips` should start. With `save`, the place that the rider picks is their home or their work.
struct Search: Hashable {
    var trips: Journey?
    var save: Tag?

    /// What to ask the rider.
    var question: String { trips != nil ? "Where from?" : save.map { "Where’s \($0.name.lowercased())?" } ?? "Where to?" }
}

/// Trips to look for. They start where the rider is when `from` is nil.
struct Journey: Hashable {
    var from: Place?
    let to: Place
    var time = Time.now
}

enum Time: Hashable {
    case now
    case leave(Int)
    case arrive(Int)
}

/// The way back, and what the first screen keeps while another is on top.
@MainActor @Observable final class Screens {
    private(set) var all: [Screen] = [.near] { didSet { if all.last != oldValue.last { before = oldValue.last } } }
    /// What was on top before.
    private(set) var before: Screen?
    var nearby: [NearbyLine]?
    /// Which way each line faces, by the line's ID.
    var ways: [String: Int] = [:]
    /// The line that was opened last, or that the trip under way is on.
    private var line: String?
    /// The line whose row becomes the screen on top, or takes its place again. Other screens have nothing in common with a row.
    var pivot: String? { switch top == .near ? before : top { case .line, .way: line; default: nil } }
    /// What the rider is looking for.
    var typed = ""
    /// Whether a trip or a stop is picked. Its button then takes the place of the bar for the trip under way.
    var isChoosing = false
    /// The trip that the rider ended, for as long as they can still bring it back.
    var ended: Following?

    var top: Screen { all.last! }

    /// How big the count was on the last screen, beside the ones on the first screen. Nil when it had none.
    var lastCount: CGFloat? { switch before { case .line: 2; case .way: 0.8; case .near: 1; default: nil } }

    /// The same line as the first screen has it now, which still looks every 30 seconds.
    func latest(_ near: NearbyLine) -> NearbyLine { nearby?.first { $0.line.id == near.line.id && !$0.ways.isEmpty } ?? near }

    func open(_ screen: Screen) {
        if case .line(let near, _) = screen { line = near.line.id }
        if case .search = screen { typed = "" }
        all.append(screen)
    }

    /// Opens a screen in place of the one on top.
    func replace(_ screen: Screen) { all[all.count - 1] = screen }

    /// Shows the trip that the rider has just started, with the first screen behind it.
    func setOff(on line: Line?) {
        self.line = line?.id
        all = [.near, .way]
    }

    /// Shows the trip under way, on top of whatever is open. It's on this line now.
    func openWay(on line: Line?) {
        self.line = line?.id
        all.append(.way)
    }

    func turn(_ near: NearbyLine, to way: Int) {
        ways[near.line.id] = way
        replace(.line(near, way: way))
    }

    func back() { if all.count > 1 { all.removeLast() } }
}
