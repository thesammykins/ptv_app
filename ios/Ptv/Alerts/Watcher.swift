import Observation
import UserNotifications

/// Tells the rider what's wrong on the lines that they follow, and what PTV has planned for them. Someone has to look for
/// trouble, and iOS lets the app do that when it likes. Planned works are in the timetable, so iOS holds those alerts itself.
@MainActor @Observable final class Watcher: NSObject, UNUserNotificationCenterDelegate {
    let follows: Follows
    /// Whether iOS lets the app alert the rider.
    private(set) var isAllowed = false
    /// The line that the rider tapped in an alert or a widget, until the app shows it.
    var tapped: Screen?
    /// Whether the rider reads trouble somewhere else, which gets it from the server.
    @ObservationIgnored var isCovered: () -> Bool = { false }
    private let timetables: Timetables
    let now: () -> Int
    private let clock = Clock()

    init(_ follows: Follows, _ timetables: Timetables, now: @escaping () -> Int) {
        (self.follows, self.timetables, self.now) = (follows, timetables, now)
        super.init()
        UNUserNotificationCenter.current().delegate = self
    }

    /// The rider can change this in iOS's own settings at any time.
    func check() async { isAllowed = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus == .authorized }

    /// Asks whether the app may alert the rider. iOS shows the question only once. Gives nil when they have just said no.
    func ask() async -> Bool? {
        let center = UNUserNotificationCenter.current(), wasAsked = await center.notificationSettings().authorizationStatus != .notDetermined
        isAllowed = (try? await center.requestAuthorization(options: [.alert, .sound])) ?? false
        return isAllowed ? true : wasAsked ? false : nil
    }

    /// When there could next be trouble to find, or nil while nobody is waiting to hear.
    var next: Int? {
        let now = now()
        guard isAllowed, !follows.lines.isEmpty, let times = follows.travel.next(now) else { return nil }
        if !times.contains(now) { return times.lowerBound }
        return times.contains(now + 900) ? now + 900 : follows.travel.next(times.upperBound)?.lowerBound
    }

    /// Looks for trouble on their lines, when they're travelling.
    func look() async {
        guard !follows.lines.isEmpty, follows.travel.contains(now()), !isCovered(), let found = await timetables.glance({ [ids = follows.lines.map(\.line.id), now = now()] in try await $0.watch(ids, now: now) }) else { return }
        for news in LineNews.about(found.filter { follows.heard.isNew($0.notice.id) }, on: follows.lines.map(\.line)) {
            try? await UNUserNotificationCenter.current().add(news.request())
            follows.heard.add(news.ids)
        }
    }

    /// Has iOS say by itself which trains buses will replace, at 6 pm the evening before that first touches the rider's travel times.
    func plan() async {
        let now = now(), trains = follows.lines.map(\.line).filter { $0.kind == .train }, center = UNUserNotificationCenter.current()
        follows.heard.add(follows.planned.filter { $0.value <= now }.map(\.key))
        guard let days = isAllowed && !trains.isEmpty ? await timetables.glance({ try await $0.works(trains.map(\.id), from: day(of: now) - 1) }) : [] else { return }
        center.removePendingNotificationRequests(withIdentifiers: Array(follows.planned.keys))
        follows.planned = [:]
        struct Told: Hashable {
            let at: Int
            let said: Said
        }
        let told = Dictionary(grouping: days.stretches.filter { follows.heard.isNew($0.id) }) { works in
            works.touches(follows.travel, from: now).map { first in
                let at = max(now, time(36, on: first - 1))
                return Told(at: at, said: Said(title: "Buses replace trains", text: works.words(at: at, clock)))
            }
        }
        for case (let told?, let same) in told {
            // The rider has changed something since, and whoever stopped this starts it again.
            if Task.isCancelled { return }
            let news = LineNews(ids: same.map(\.id), lines: trains.filter { line in same.contains { $0.line == line.id } }, said: told.said)
            if told.at > now { news.ids.forEach { follows.planned[$0] = told.at } } else { follows.heard.add(news.ids) }
            try? await center.add(news.request(isPlanned: true, after: told.at > now ? UNTimeIntervalNotificationTrigger(timeInterval: Double(told.at - now), repeats: false) : nil))
        }
    }

    /// The app can be open when one arrives. The buzz before a stop is for when it isn't.
    nonisolated func userNotificationCenter(_: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        done(notification.request.content.userInfo["line"] == nil ? [] : [.banner, .list, .sound])
    }

    nonisolated func userNotificationCenter(_: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler done: @escaping () -> Void) {
        let info = response.notification.request.content.userInfo, id = info["line"] as? String, said = (info["title"] as? String).map { Said(title: $0, text: info["text"] as? String ?? "") }
        Task { @MainActor in if let line = follows.lines.first(where: { $0.line.id == id }) { tapped = .followed(line, said) } }
        done()
    }
}
