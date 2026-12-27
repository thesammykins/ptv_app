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
    let feeds: LiveFeeds
    let now: () -> Int

    init(feedsFrom: String? = nil, inside: URL = Bundle.main.resourceURL!, published: URL = Published.ptv, whereabouts: Whereabouts = Whereabouts(), saved: Saved = Saved(.standard), now: @escaping () -> Int = { Int(Date().timeIntervalSince1970) }) {
        let feeds = LiveFeeds(keys, from: feedsFrom)
        self.feeds = feeds
        self.whereabouts = whereabouts
        self.saved = saved
        self.now = now
        timetables = Timetables(inside: inside, folder: .applicationSupportDirectory.appending(path: "timetable"), published: Published(published, folder: .cachesDirectory.appending(path: "timetable")), now: now) { Planner(pack: $0, hear: feeds.latest, shared: { false }) }
        follower = Follower(timetables, now: now)
    }
}
