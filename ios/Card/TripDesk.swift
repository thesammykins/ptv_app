import AppIntents
import Foundation

/// What PTV last said about trips to home and to work, so that a tap can change from one to the other at once.
struct TripNews: Reply {
    /// Trips `to` a place, `from` another or from where the rider was.
    struct Way: Codable {
        let to: Place
        let from: Place?
        let trips: Trips

        /// Those that the rider can still set out for. Without `fresh` news they have only clock times.
        func ahead(_ now: Int, fresh: Bool) -> [Itinerary] {
            var timed = trips.trips
            if !fresh { for i in timed.indices { for j in timed[i].legs.indices { timed[i].legs[j].ride?.late = nil } } }
            return (trips.bused.map { [Itinerary($0, now: now)] } ?? []) + timed.map { Itinerary($0) }.filter { $0.depart > now - 30 }
        }
    }

    let at: Int
    /// Where the rider was, when anyone knew.
    let here: Here?
    let home: Way?
    let work: Way?
    let live: Bool
    // Nil on old cache entries, which were requested with step-free trips off.
    var stepFree: Bool? = nil

    private static let file = Kept<TripNews>(name: "trips.json")
    static func kept(stepFree: Bool) -> TripNews? { file.read().flatMap { ($0.stepFree ?? false) == stepFree ? $0 : nil } }

    func way(_ to: Tag) -> Way? { to == .home ? home : work }

    func isSame(_ other: TripNews) -> Bool { isAbout(other.home?.to, other.work?.to) && (here == nil || other.here == nil || here!.metres(to: other.here!) < 300) }

    /// Whether these are still the rider's home and work.
    func isAbout(_ home: Place?, _ work: Place?) -> Bool { [(self.home?.to, home), (self.work?.to, work)].allSatisfy { $0 == nil && $1 == nil || $0?.isSame($1) == true } }

    func keep() -> TripNews {
        // A new access decision takes precedence over previously cached live times.
        let best = stepFree == true ? self : orBetter(Self.kept(stepFree: false))
        if best.at == at { Self.file.write(self) }
        return best
    }
}

/// Asks PTV when to leave for home and for work.
@MainActor enum TripDesk {
    /// What the widget is about.
    struct About {
        let to: Tag
        /// The place that has to be saved first.
        var missing: Tag?
        /// Unconfirmed timings stay hidden. The rider can ask again in the app.
        var reviewFromOther: Bool?
        var stepFree = false
    }

    /// Where the rider said to go, and where they were.
    private struct Chosen: Codable {
        let to: Tag
        let spot: Here?
    }

    /// What someone sees who is only looking at widgets to add, and has saved neither.
    private static let example: [Tag: Place] = [.home: Place(id: "", name: "", suburb: "", railway: false, lat: -37.7886, lon: 144.9954), .work: Place(id: "", name: "", suburb: "", railway: false, lat: Asking.gallery.lat, lon: Asking.gallery.lon)]

    private static let chosen = Kept<Chosen>(name: "chosen.json")
    /// As good as there, in metres.
    private static let there = 500.0

    static func ask(inGallery gallery: Bool = false) async -> Told<TripNews, About> { await Asking.inTurn { await answer(gallery) } }

    /// What the last answer was, until there's another.
    nonisolated static var kept: Told<TripNews, About> {
        let stepFree = UserDefaults.shared.stepFreeTrips, news = TripNews.kept(stepFree: stepFree)
        let way = news?.home, review = stepFree && way?.trips.unknown?.isEmpty == false
        return Told(now: Asking.now(), about: About(to: .home, reviewFromOther: review ? way?.from != nil : nil, stepFree: stepFree), news: news, why: review ? "Step-free access unknown" : nil, until: (news?.at ?? 0) + Shown.life, hasLiveTimes: false)
    }

    static func choose(_ to: Tag) {
        chosen.write(Chosen(to: to, spot: TripNews.kept(stepFree: UserDefaults.shared.stepFreeTrips)?.here))
        Taps.tapped()
    }

    private static func answer(_ gallery: Bool) async -> Told<TripNews, About> {
        let means = Means(), now = means.now, saved = Saved(.shared), stepFree = UserDefaults.shared.stepFreeTrips
        var places: [Tag: Place] = [:]
        for tag in Tag.allCases { places[tag] = saved.place(tag) }
        if gallery, places.isEmpty { places = example }
        let home = places[.home], work = places[.work], kept = TripNews.kept(stepFree: stepFree).flatMap { $0.isAbout(home, work) ? $0 : nil }
        let told = { (news: TripNews?, here: Here?, why: String?) in
            let to = goal(from: here, places), finder = Finder()
            // Without the rider's location, trips can only start at the other place.
            let missing = places[to] == nil ? to : here == nil && !finder.isAllowed && places[to.other] == nil ? to.other : nil
            let way = news?.way(to), until = way.map { $0.trips.bused == nil ? ($0.trips.trips.map { Itinerary($0).depart }.max() ?? news!.at + 1_800) + 30 : news!.at + 3_600 } ?? 0
            let review = missing == nil && stepFree && way?.trips.unknown?.isEmpty == false
            let nothing = way.flatMap { !$0.trips.far.isEmpty ? "No stop is within a 30 minute walk" : $0.trips.trips.isEmpty && $0.trips.bused == nil ? (stepFree ? "No step-free trips found" : "Nothing goes there soon") : nil }
            return Told(now: now, about: About(to: to, missing: missing, reviewFromOther: review ? way?.from != nil : nil, stepFree: stepFree), news: news, why: missing.map { "Set \($0.name.lowercased())" } ?? why ?? (review ? "Step-free access unknown" : nothing) ?? (news == nil ? finder.why : nil), until: until, hasLiveTimes: means.hasLiveTimes)
        }
        if let kept, gallery || kept.age(now) < 35 || Taps.isNew && !kept.isOld(now) { return told(kept, kept.here, nil) }
        if home == nil && work == nil { return told(nil, nil, nil) }
        let here = gallery ? Asking.gallery : await Finder().find() ?? kept?.here
        guard let glance = means.glance else { return told(kept, here, Means.ended) }
        let also = Commute.between(home, work)?.buses ?? []
        /// From where the rider is, or from the other place when they're as good as there already or nobody knows where they are.
        func way(_ to: Place?, _ other: Place?) async -> TripNews.Way? {
            guard let to else { return nil }
            var from: Place?
            if here == nil || here!.metres(to: to.at) < there {
                guard let other else { return TripNews.Way(to: to, from: nil, trips: Trips(trips: [], bused: nil, lost: [], far: "", unknown: "")) }
                from = other
            }
            guard let trips = try? await glance.plan(Plan(from: from?.id ?? "", here: from == nil ? here : from?.spot, to: to.id, there: to.spot, leave: now, now: now, also: also, stepFree: stepFree)), !stepFree || trips.unknown != nil else { return nil }
            return TripNews.Way(to: to, from: from, trips: trips)
        }
        let ways = (await way(home, work), await way(work, home))
        if ways.0 == nil && ways.1 == nil {
            return stepFree ? told(nil, here, "Couldn’t check step-free access") : told(kept, here, nil)
        }
        let isEmpty = [ways.0, ways.1].allSatisfy { $0?.trips.trips.isEmpty ?? true }
        let news = TripNews(at: now, here: here, home: ways.0, work: ways.1, live: isEmpty || means.feeds.isAnswering, stepFree: stepFree)
        return told(gallery ? news : news.keep(), here, nil)
    }

    /// Someone at home is going to work, and someone at work is going home, until they say otherwise. In between it's wherever they last went.
    private static func goal(from here: Here?, _ places: [Tag: Place]) -> Tag {
        let said = chosen.read()
        if let said, here == nil || said.spot == nil || here!.metres(to: said.spot!) < there { return said.to }
        let at = Tag.allCases.first { tag in here.flatMap { here in places[tag].map { here.metres(to: $0.at) < there } } ?? false }
        return at?.other ?? said?.to ?? Tag.allCases.first { places[$0] != nil } ?? .home
    }
}

/// Shows trips to the other place.
struct Go: AppIntent {
    static let title: LocalizedStringResource = "Change where to"
    static let isDiscoverable = false

    @Parameter(title: "Place") private var to: String

    init() {}
    init(_ to: Tag) { self.to = to.rawValue }

    func perform() async throws -> some IntentResult {
        if let to = Tag(rawValue: to) { await TripDesk.choose(to) }
        return .result()
    }
}
