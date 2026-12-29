import CoreLocation

/// Asks PTV what leaves near the phone. iOS lets a widget do that some 40 to 70 times a day, and a tap on its button doesn't count.
@MainActor enum NearDesk {
    struct Told {
        let now: Int
        var news: NearNews?
        /// Why there's nothing to show.
        var why: String?
        /// Whether there are live times to be had.
        let hasLiveTimes: Bool
    }

    private static var last: Task<Told, Never>?

    /// Several widgets ask at once, and two answers at a time would take twice the memory, so this waits for the last one. A widget
    /// that the rider is only thinking of adding, in a `gallery`, can't wait for where they are.
    static func ask(inGallery gallery: Bool) async -> Told {
        let before = last
        let next = Task {
            _ = await before?.value
            return await answer(inGallery: gallery)
        }
        last = next
        return await next.value
    }

    private static func answer(inGallery gallery: Bool) async -> Told {
        // The app may have changed any of these since the last time.
        let now = now(), kept = NearNews.kept, keys = Keys(), server = Server(), feeds = LiveFeeds(keys, server), (pack, origin) = Shelf.own.newest
        var told = Told(now: now, news: kept, hasLiveTimes: keys.live != nil || server.joined?.live == true)
        // PTV has nothing newer than what the app or another widget has just heard.
        if let kept, gallery || kept.age(now) < 35 { return told }
        let finder = Finder(), here = gallery ? Here(lat: -37.8183, lon: 144.9671) : await finder.find() ?? kept?.here
        if origin.lastDay < day(of: now) { told.why = "The timetable has ended" } else if let here {
            let glance = Glance(pack: pack, hear: feeds.latest)
            if let near = try? await glance.near(Near(lat: here.lat, lon: here.lon, now: now)) {
                let news = NearNews(at: now, here: here, near: near, live: near.lines.isEmpty || feeds.isAnswering)
                told.news = gallery ? news : news.keep()
            }
        } else { told.why = finder.isAllowed ? "Your phone can’t find where you are" : "Show lines near me" }
        return told
    }

    nonisolated static let now: @Sendable () -> Int = { Int(Date().timeIntervalSince1970) }
}

/// Where the phone is, once.
@MainActor private final class Finder: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var asked: CheckedContinuation<Here?, Never>?

    /// The rider can let the app know and not the widget.
    var isAllowed: Bool { manager.isAuthorizedForWidgetUpdates }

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
