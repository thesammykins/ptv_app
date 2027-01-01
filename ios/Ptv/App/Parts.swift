import Foundation
import Observation

/// Everything that outlives a screen.
@MainActor @Observable final class Parts {
    let keys = Keys()
    let server: Server
    let saved: Saved
    let whereabouts: Whereabouts
    let internet = Internet()
    let timetables: Timetables
    let follower: Follower
    let keeper: WayKeeper
    let follows: Follows
    let watcher: Watcher
    let push: Push
    let feeds: LiveFeeds
    let streets: Streets
    let city = City()
    let speech: SpeechChoice
    let voice = Voice()
    let compass: Compass
    let now: () -> Int
    private let shared: UserDefaults
    var stepFree: Bool {
        didSet {
            shared.stepFreeTrips = stepFree
            follower.useStepFree(stepFree)
        }
    }

    init(feedsFrom: String? = nil, server: Server = Server(), shelf: Shelf = .own, published: URL = Published.ptv, whereabouts: Whereabouts = Whereabouts(), saved: Saved = Saved(.shared), shared: UserDefaults = .shared, relay: String = Push.relay, now: @escaping () -> Int = { Int(Date().timeIntervalSince1970) }) {
        self.shared = shared
        stepFree = shared.stepFreeTrips
        let feeds = LiveFeeds(keys, server, from: feedsFrom)
        self.server = server
        self.feeds = feeds
        self.whereabouts = whereabouts
        self.saved = saved
        follows = Follows(shared)
        self.now = now
        timetables = Timetables(shelf, published: Published(published, folder: .cachesDirectory.appending(path: "timetable")), server: server, now: now) { Planner(pack: $0, hear: feeds.latest, shared: { server.joined != nil }) }
        streets = Streets(internet)
        follower = Follower(timetables, streets, now: now)
        speech = SpeechChoice(shared)
        compass = Compass(shared)
        keeper = WayKeeper(follower, whereabouts, streets, speech, voice, now: now)
        watcher = Watcher(follows, timetables, now: now)
        push = Push(shared, server, watcher, relay: relay)
    }

    var hasLiveTimes: Bool { keys.live != nil || server.answering?.live == true }
    /// About buses and V/Line. The others come with the live times.
    var hasNotices: Bool { keys.timetable != nil || server.answering?.notices == true }

    /// The trip for someone at `here` who picked this ride from a line or a vehicle.
    func board(_ ride: RideKey, from here: Here?, _ planner: Planner, stepFree: Bool) async throws -> Following {
        let boarded = try await streets.settled(within: 2, feet: { (said: Boarded) in said.trip.feet }) { walked in
            try await timetables.ask(planner) { try await $0.board(ride, here: here, now: now(), walked: walked.first?.seconds, stepFree: stepFree) }
        }
        guard !stepFree || boarded.unknown != nil else { throw RefusedError(errorDescription: "Connie couldn’t check step-free access for this trip.") }
        return Following(itinerary: Itinerary(boarded.trip, unknown: stepFree ? boarded.unknown ?? "" : ""), to: boarded.to, planner: planner, stepFree: stepFree)
    }

    /// Finds out which buses go between home and work, both ways on a weekday and on a day of the weekend, unless that's known for this timetable.
    func learn(_ planner: Planner, _ opened: Opened) async {
        guard let home = saved.place(.home), let work = saved.place(.work), Commute.between(home, work)?.builtAt != opened.builtAt else { return }
        let today = day(of: now()), days = [0...4, 5...6].compactMap { kind in (today + 1...today + 7).first { kind.contains(weekday($0)) } }
        var buses: Set<String> = []
        // 7 am, 9 am, 1 pm, 5:30 pm and 9:30 pm.
        for at in days.flatMap({ day in [14, 18, 26, 35, 43].map { time($0, on: day) } }) {
            for (from, to) in [(home, work), (work, home)] {
                let plan = Plan(from: from.id, here: from.spot, to: to.id, there: to.spot, leave: at, now: now())
                do {
                    let trips = try await timetables.ask(planner) { try await $0.plan(plan) }.trips
                    buses.formUnion(trips.flatMap(\.legs).compactMap(\.ride?.line).filter { $0.kind == .bus && !$0.replaces }.map(\.name))
                } catch is RefusedError {
                    // The timetable ends before that day.
                } catch { return }
            }
        }
        Commute(home: home, work: work, builtAt: opened.builtAt, buses: buses.sorted()).keep()
    }

    /// Trips whose walks take as long as Apple's maps say.
    func plan(_ plan: Plan, _ planner: Planner) async throws -> Trips {
        try await streets.settled(within: 4, feet: \.feet) { walked in
            var plan = plan
            plan.walked = walked
            return try await timetables.ask(planner) { try await $0.plan(plan) }
        }
    }
}
