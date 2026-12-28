import Foundation
import Observation

/// Everything that outlives a screen.
@MainActor @Observable final class Parts {
    let keys = Keys()
    let saved: Saved
    let whereabouts: Whereabouts
    let internet = Internet()
    let timetables: Timetables
    let follower: Follower
    let keeper: WayKeeper
    let follows: Follows
    let watcher: Watcher
    let feeds: LiveFeeds
    let streets: Streets
    let now: () -> Int

    init(feedsFrom: String? = nil, inside: URL = Bundle.main.resourceURL!, published: URL = Published.ptv, whereabouts: Whereabouts = Whereabouts(), saved: Saved = Saved(.standard), follows: Follows = Follows(.standard), now: @escaping () -> Int = { Int(Date().timeIntervalSince1970) }) {
        let feeds = LiveFeeds(keys, from: feedsFrom)
        self.feeds = feeds
        self.whereabouts = whereabouts
        self.saved = saved
        self.follows = follows
        self.now = now
        timetables = Timetables(inside: inside, folder: .applicationSupportDirectory.appending(path: "timetable"), published: Published(published, folder: .cachesDirectory.appending(path: "timetable")), now: now) { Planner(pack: $0, hear: feeds.latest, shared: { false }) }
        streets = Streets(internet)
        follower = Follower(timetables, streets, now: now)
        keeper = WayKeeper(follower, whereabouts, now: now)
        watcher = Watcher(follows, timetables, now: now)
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
