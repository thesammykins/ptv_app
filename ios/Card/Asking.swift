import CoreLocation
import WidgetKit

/// What widgets ask PTV for. iOS lets them do that some 40 to 70 times a day, and a tap on one doesn't count.
@MainActor enum Asking {
    private static var last: Task<Void, Never>?

    /// Several widgets ask at once, and two answers at a time would take twice the memory, so each waits for the one before.
    static func inTurn<Answer: Sendable>(_ answer: @escaping @MainActor () async -> Answer) async -> Answer {
        let before = last
        let next = Task {
            await before?.value
            return await answer()
        }
        last = Task { _ = await next.value }
        return await next.value
    }

    nonisolated static let now: @Sendable () -> Int = { Int(Date().timeIntervalSince1970) }

    /// Where someone is who is only looking at widgets to add.
    static let gallery = Here(lat: -37.8183, lon: 144.9671)
}

/// What there is to answer with. The app may have changed any of it since the last time.
@MainActor struct Means {
    let now = Asking.now()
    /// Nil when the timetable has ended.
    let glance: Glance?
    let feeds: LiveFeeds
    /// Whether there are live times to be had.
    let hasLiveTimes: Bool

    init() {
        let keys = Keys(), server = Server(), feeds = LiveFeeds(keys, server), (pack, origin) = Shelf.own.newest
        glance = origin.lastDay < day(of: now) ? nil : Glance(pack: pack, hear: feeds.latest)
        self.feeds = feeds
        hasLiveTimes = keys.live != nil || server.joined?.live == true
    }

    static let ended = "The timetable has ended"
}

/// What a widget was told, and `about` what.
struct Told<Said: Reply, About: Sendable>: Sendable {
    let now: Int
    var about: About
    var news: Said?
    /// Why there's nothing to show.
    var why: String?
    /// When everything in the news is over.
    var until = 0
    let hasLiveTimes: Bool

    /// One for each minute until iOS should have asked again, and then fewer until this says too little.
    var moments: [Moment<Said, About>] {
        let left = news == nil ? 0 : max(0, until - now), next = 60 - now % 60
        let times = [0] + Array(stride(from: next, to: min(left, 1_860), by: 60)) + Array(stride(from: next + 1_860, to: left, by: 300)) + (left > 0 ? [left] : [])
        return times.map { Moment(date: .now + Double($0), now: now + $0, told: self) }
    }

    /// iOS asks for the next ones when it likes after half an hour, or after everything here is over.
    var timeline: Timeline<Moment<Said, About>> { Timeline(entries: moments, policy: .after(.now + Double(news == nil ? 1_800 : min(1_800, max(300, until - now))))) }
}

/// How a widget looks for a minute or a few.
struct Moment<Said: Reply, About: Sendable>: TimelineEntry {
    let date: Date
    let now: Int
    let told: Told<Said, About>

    /// Nil once it says too little.
    var news: Said? { told.why == nil && now < told.until ? told.news : nil }
    /// Whether it's time to stop counting down.
    var isOld: Bool { told.news?.isOld(now) ?? true }
    /// Whether a tap on the button would bring something better.
    var isDue: Bool { told.why == nil && told.news.map { told.hasLiveTimes && ($0.isOld(now) || !$0.live) || now >= told.until } ?? false }

    /// What it says when there's nothing to show.
    func words(_ clock: Clock) -> String { told.why ?? told.news.map { "Last updated at \(clock.on($0.at, now: now))" } ?? "" }
}

/// Has iOS show what `ask` finds out. `kept` is what the widget looks like until then.
struct Provider<Said: Reply, About: Sendable>: TimelineProvider {
    let kept: @Sendable () -> Told<Said, About>
    let ask: @MainActor @Sendable (_ inGallery: Bool) async -> Told<Said, About>

    func placeholder(in _: Context) -> Moment<Said, About> { kept().moments[0] }

    func getSnapshot(in context: Context, completion: @escaping @Sendable (Moment<Said, About>) -> Void) {
        let isGallery = context.isPreview
        Task { completion(await ask(isGallery).moments[0]) }
    }

    func getTimeline(in _: Context, completion: @escaping @Sendable (Timeline<Moment<Said, About>>) -> Void) { Task { completion(await ask(false).timeline) } }
}

/// Where the phone is, once.
@MainActor final class Finder: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var asked: CheckedContinuation<Here?, Never>?

    /// The rider can let the app know and not the widget.
    var isAllowed: Bool { manager.isAuthorizedForWidgetUpdates }
    var why: String { isAllowed ? "Your phone can’t find where you are" : "Show lines near me" }

    func find() async -> Here? {
        guard isAllowed else { return nil }
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
        return await withCheckedContinuation {
            asked = $0
            manager.requestLocation()
        }
    }

    private func found(_ place: CLLocationCoordinate2D?) {
        asked?.resume(returning: place.map { Here(lat: $0.latitude, lon: $0.longitude) })
        asked = nil
    }

    nonisolated func locationManager(_: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let place = locations.last?.coordinate
        MainActor.assumeIsolated { found(place) }
    }

    /// iOS says so after about 10 seconds without one, and then where the phone was last has to do.
    nonisolated func locationManager(_: CLLocationManager, didFailWithError _: any Error) { MainActor.assumeIsolated { found(manager.location?.coordinate) } }
}
