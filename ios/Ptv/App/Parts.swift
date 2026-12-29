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
    let now: () -> Int

    init(feedsFrom: String? = nil, server: Server = Server(), inside: URL = Bundle.main.resourceURL!, published: URL = Published.ptv, whereabouts: Whereabouts = Whereabouts(), saved: Saved = Saved(.standard), shared: UserDefaults = .shared, relay: String = Push.relay, now: @escaping () -> Int = { Int(Date().timeIntervalSince1970) }) {
        let feeds = LiveFeeds(keys, server, from: feedsFrom)
        self.server = server
        self.feeds = feeds
        self.whereabouts = whereabouts
        self.saved = saved
        follows = Follows(shared)
        self.now = now
        timetables = Timetables(inside: inside, folder: .applicationSupportDirectory.appending(path: "timetable"), published: Published(published, folder: .cachesDirectory.appending(path: "timetable")), server: server, now: now) { Planner(pack: $0, hear: feeds.latest, shared: { server.joined != nil }) }
        streets = Streets(internet)
        follower = Follower(timetables, streets, now: now)
        keeper = WayKeeper(follower, whereabouts, now: now)
        watcher = Watcher(follows, timetables, now: now)
        push = Push(shared, server, watcher, relay: relay)
    }

    var hasLiveTimes: Bool { keys.live != nil || server.answering?.live == true }
    /// About buses and V/Line. The others come with the live times.
    var hasNotices: Bool { keys.timetable != nil || server.answering?.notices == true }

    /// The trip for someone at `here` who picked this ride from a line or a vehicle.
    func board(_ ride: RideKey, from here: Here?, _ planner: Planner) async throws -> Following {
        let boarded = try await streets.settled(within: 2, feet: { (said: Boarded) in said.trip.feet }) { walked in
            try await timetables.ask(planner) { try await $0.board(ride, here: here, now: now(), walked: walked.first?.seconds) }
        }
        return Following(itinerary: Itinerary(boarded.trip), to: boarded.to, planner: planner)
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
