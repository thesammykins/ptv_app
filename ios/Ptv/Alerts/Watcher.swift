import Observation
import UserNotifications

/// What an alert says.
struct Said: Codable, Hashable {
    let title: String
    let text: String
}

/// Something to tell the rider about `lines` that they follow.
private struct News {
    /// What they'll have heard about then.
    let ids: [String]
    let lines: [Line]
    let said: Said

    /// Work that PTV planned can wait until they look. They won't find it on the line's screen yet, so the alert takes its words there.
    func notice(isPlanned: Bool) -> UNNotificationContent {
        let notice = UNMutableNotificationContent()
        // iOS cuts a subtitle off after one line of about this many letters.
        let fits = said.title.count <= 36
        notice.title = list(lines.map(\.spoken))
        if fits { notice.subtitle = said.title }
        notice.body = fits ? said.text : [said.title, said.text].filter { !$0.isEmpty }.joined(separator: said.title.hasSuffix(".") ? " " : ". ")
        notice.userInfo = isPlanned ? ["line": lines[0].id, "title": said.title, "text": said.text] : ["line": lines[0].id]
        if isPlanned { notice.interruptionLevel = .passive } else { notice.sound = .default }
        return notice
    }
}

/// Tells the rider what's wrong on the lines that they follow, and what PTV has planned for them. Someone has to look for
/// trouble, and iOS lets the app do that when it likes. Planned works are in the timetable, so iOS holds those alerts itself.
@MainActor @Observable final class Watcher: NSObject, UNUserNotificationCenterDelegate {
    let follows: Follows
    /// Whether iOS lets the app alert the rider.
    private(set) var isAllowed = false
    /// A followed line that the rider tapped an alert about, until the app shows it.
    var tapped: Screen?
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
        guard !follows.lines.isEmpty, follows.travel.contains(now()), let found = await timetables.glance({ [ids = follows.lines.map(\.line.id), now = now()] in try await $0.watch(ids, now: now) }) else { return }
        // One fault can be a notice for each line that it's on.
        for (said, same) in Dictionary(grouping: found.filter { follows.isNew($0.notice.id) }, by: { Said(title: $0.notice.title, text: $0.notice.rest) }) {
            let about = same.flatMap(\.lines), news = News(ids: same.map(\.notice.id), lines: follows.lines.map(\.line).filter { about.contains($0.id) }, said: said)
            try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: news.ids[0], content: news.notice(isPlanned: false), trigger: nil))
            follows.hear(news.ids)
        }
    }

    /// Has iOS say by itself which trains buses will replace, at 6 pm the evening before that first touches the rider's travel times.
    func plan() async {
        let now = now(), trains = follows.lines.map(\.line).filter { $0.kind == .train }, center = UNUserNotificationCenter.current()
        follows.hear(follows.planned.filter { $0.value <= now }.map(\.key))
        guard let days = isAllowed && !trains.isEmpty ? await timetables.glance({ try await $0.works(trains.map(\.id), from: day(of: now) - 1) }) : [] else { return }
        center.removePendingNotificationRequests(withIdentifiers: Array(follows.planned.keys))
        follows.planned = [:]
        struct Told: Hashable {
            let at: Int
            let said: Said
        }
        let told = Dictionary(grouping: days.stretches.filter { follows.isNew($0.id) }) { works in
            works.touches(follows.travel, from: now).map { first in
                let at = max(now, time(36, on: first - 1))
                return Told(at: at, said: Said(title: "Buses replace trains", text: works.words(at: at, clock)))
            }
        }
        for case (let told?, let same) in told {
            // The rider has changed something since, and whoever stopped this starts it again.
            if Task.isCancelled { return }
            let news = News(ids: same.map(\.id), lines: trains.filter { line in same.contains { $0.line == line.id } }, said: told.said)
            if told.at > now { news.ids.forEach { follows.planned[$0] = told.at } } else { follows.hear(news.ids) }
            try? await center.add(UNNotificationRequest(identifier: news.ids[0], content: news.notice(isPlanned: true), trigger: told.at > now ? UNTimeIntervalNotificationTrigger(timeInterval: Double(told.at - now), repeats: false) : nil))
        }
    }

    /// The app can be open when one arrives. The buzz before a stop is for when it isn't.
    nonisolated func userNotificationCenter(_: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        done(notification.request.content.userInfo["line"] == nil ? [] : [.banner, .list, .sound])
    }

    nonisolated func userNotificationCenter(_: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler done: @escaping () -> Void) {
        let info = response.notification.request.content.userInfo as? [String: String] ?? [:]
        Task { @MainActor in if let line = follows.lines.first(where: { $0.line.id == info["line"] }) { tapped = .followed(line, info["title"].map { Said(title: $0, text: info["text"] ?? "") }) } }
        done()
    }
}

private extension Line {
    /// Such as `Belgrave`, or `Tram 86` where a number says too little by itself.
    var spoken: String { kind == .train || !(name.first?.isNumber ?? false) ? name : "\(kind.word.upperFirst) \(name)" }
}
