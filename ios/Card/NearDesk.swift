/// Asks PTV what leaves near the phone.
@MainActor enum NearDesk {
    /// A widget that the rider is only thinking of adding, in a `gallery`, can't wait for where they are.
    static func ask(inGallery gallery: Bool = false) async -> Told<NearNews, Void> { await Asking.inTurn { await answer(gallery) } }

    /// What the last answer was, until there's another.
    nonisolated static var kept: Told<NearNews, Void> {
        let kept = NearNews.kept
        return Told(now: Asking.now(), about: (), news: kept, until: (kept?.at ?? 0) + Shown.life, hasLiveTimes: false)
    }

    private static func answer(_ gallery: Bool) async -> Told<NearNews, Void> {
        let means = Means(), now = means.now, kept = NearNews.kept
        var told = Told(now: now, about: (), news: kept, until: (kept?.at ?? 0) + Shown.life, hasLiveTimes: means.hasLiveTimes)
        // PTV has nothing newer than what the app or another widget has just heard.
        if let kept, gallery || kept.age(now) < 35 { return told }
        let finder = Finder(), here = gallery ? Asking.gallery : await finder.find() ?? kept?.here
        guard let here else {
            told.why = finder.why
            return told
        }
        guard let glance = means.glance else {
            told.why = Means.ended
            return told
        }
        if let near = try? await glance.near(Near(lat: here.lat, lon: here.lon, now: now)) {
            let news = NearNews(at: now, here: here, near: near, live: near.lines.isEmpty || means.feeds.isAnswering), best = gallery ? news : news.keep()
            (told.news, told.until) = (best, best.at + Shown.life)
        }
        return told
    }
}
