import ActivityKit
import UIKit
import UserNotifications

/// Keeps the trip up to date, on the lock screen and in the app, until it ends. iOS stops an app soon after the rider leaves
/// it, unless it's using their location. Without that the card keeps its last times, and so does the buzz.
@MainActor final class WayKeeper {
    private let follower: Follower
    private let whereabouts: Whereabouts
    private let streets: Streets
    private let choice: SpeechChoice
    private let voice: Voice
    private let now: () -> Int
    private let clock = Clock()
    /// What iOS calls the card, once there is one.
    private var card: String?
    private var shown: WayCard.ContentState?
    /// When iOS should stop trusting what the card says.
    private var goodUntil = Date.distantPast
    private var bell = Bell()
    private var narrator = Narrator()
    /// Whether it has said something since it last went quiet. What a choice sounds like isn't for it to stop.
    private var isTalking = false
    /// The trip that iOS has buzzes of its own for.
    private var caught: Itinerary?
    private var wasBlocked = false
    /// What the app had leave for when it last asked for more.
    private var asked: Whereabouts.Leave?

    init(_ follower: Follower, _ whereabouts: Whereabouts, _ streets: Streets, _ choice: SpeechChoice, _ voice: Voice, now: @escaping () -> Int) {
        self.follower = follower
        self.whereabouts = whereabouts
        self.streets = streets
        self.choice = choice
        self.voice = voice
        self.now = now
        // The trip goes when the rider swipes the app away, and a card that stayed would be wrong within a minute.
        NotificationCenter.default.addObserver(forName: UIApplication.willTerminateNotification, object: nil, queue: nil) { _ in
            let done = DispatchSemaphore(value: 0)
            Task.detached {
                await Self.clear()
                done.signal()
            }
            _ = done.wait(timeout: .now() + 2)
        }
    }

    /// Goes on until the trip ends or the task is cancelled. Without a trip, it takes away what an earlier one left behind.
    func run() async {
        async let _: Void = ask()
        async let _: Void = listen()
        (card, shown, bell, narrator, asked) = (nil, nil, Bell(), Narrator(), nil)
        while let following = follower.current, !Task.isCancelled {
            await show(following)
            talk()
            try? await Task.sleep(for: .seconds(5))
        }
        whereabouts.goesOn = false
        hush()
        caught = nil
        await Self.clear()
    }

    private func ask() async {
        while follower.current != nil, !Task.isCancelled {
            await follower.refresh()
            try? await Task.sleep(for: .seconds(30))
        }
    }

    /// Whoever changes what they hear, or pulls out their headphones, hears the difference straight away.
    private func listen() async {
        for await _ in Observations({ @MainActor [follower, choice, voice] in [follower.current?.speech.hashValue, choice.said.hashValue, voice.hasHeadphones.hashValue] }) { talk() }
    }

    /// Says what the rider needs to hear now and hasn't heard yet.
    private func talk() {
        guard let following = follower.current, case let speech = following.speech ?? choice.usual, speech.isHeard(voice.hasHeadphones) else { return hush() }
        guard !following.noStepFreeAlternative else { return hush() }
        let now = now(), walk = following.itinerary.stages.first { now < $0.arrive }.flatMap { $0.foot != nil && now > $0.depart - Self.early ? $0 : nil }
        whereabouts.isExact = speech.detail == .turns && walk != nil
        let on = whereabouts.isExact ? walk?.foot.flatMap(progress) : nil, turns = on.map { $0.path.cues($0.metres, on: walk!) } ?? []
        // The phone's own buzz has a sound too, and comes first.
        for cue in narrator.next(following.cues(at: now, clock: clock, isOut: (on?.metres ?? 0) >= Footpath.out) + turns, now, speech.detail) {
            voice.say(cue.text, after: 1)
            isTalking = true
        }
    }

    private func hush() {
        whereabouts.isExact = false
        if isTalking { voice.stop() }
        isTalking = false
    }

    /// How far along a walk the rider is, in metres. A guess from the time would send them the wrong way at a turn, so this goes by where they are.
    private func progress(_ foot: Foot) -> (path: Footpath, metres: Double)? {
        guard let (here, at) = whereabouts.exact, at > .now - 15 else { return nil }
        guard let path = streets.path(foot) else {
            Task { _ = await streets.paths([foot], by: .now + 5) }
            return nil
        }
        return path.place(of: here).map { (path, $0.metres) }
    }

    /// How long before it's time to leave someone may set out, in seconds.
    private static let early = 300

    private func show(_ following: Following) async {
        let now = now(), way = following.card(at: now, clock: clock), rings = bell.rings(following, now)
        // A late feed can still say that they aren't there yet. After a minute nothing more will change.
        let isOver = now >= following.itinerary.arrive + 60
        whereabouts.goesOn = !isOver
        if !isOver {
            catches(following)
            askForLeave()
        }
        let isOpen = UIApplication.shared.applicationState == .active
        if rings, isOpen { UINotificationFeedbackGenerator().notificationOccurred(.warning) }
        if card == nil, isOpen, !isOver { card = try? Activity.request(attributes: WayCard(), content: ActivityContent(state: way, staleDate: .now + 90)).id }
        if isOver { return await Self.end(card, way, after: Double(following.lasts - 60)) }
        guard way != shown || rings || goodUntil < .now + 45 else { return }
        (shown, goodUntil) = (way, .now + 90)
        let news = rings && !isOpen ? words(following, way, now) : nil
        let isShown = await Self.update(card, way, until: goodUntil, news)
        guard rings else { return }
        // It has been said now, so iOS shouldn't say it again.
        if let ride = following.ending(now), let i = following.itinerary.rides.firstIndex(of: ride) { UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [Self.name(i)]) }
        if let news, !isShown { try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.name(0), content: news.notice, trigger: nil)) }
    }

    /// What to say out loud. The card itself opens in the Dynamic Island, so these are for a watch, or for a rider who has no card.
    private func words(_ following: Following, _ way: WayCard.ContentState, _ now: Int) -> News {
        let step = following.step(at: now, clock: clock)
        if let ride = following.ending(now) { return News(off: ride, now, step) }
        return News(title: way.warning ?? step.todo, body: step.todo)
    }

    /// Asks for what it takes to buzz while the app is out of sight. iOS shows each question once.
    private func askForLeave() {
        guard asked != whereabouts.leave else { return }
        asked = whereabouts.leave
        if whereabouts.leave == .unasked { return whereabouts.ask() }
        if whereabouts.leave == .given, ActivityAuthorizationInfo().areActivitiesEnabled { return }
        Task {
            // iOS takes no buzzes until the rider says yes, so the ones it was given before have to go again.
            if (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) == true { caught = nil }
        }
    }

    /// Has iOS buzz by itself before each stop, going by the times that the app has now. That's only heard when the app has
    /// stopped or has no card, because the app is 20 seconds ahead of it.
    private func catches(_ following: Following) {
        guard caught != following.itinerary || wasBlocked != following.noStepFreeAlternative else { return }
        caught = following.itinerary
        wasBlocked = following.noStepFreeAlternative
        let center = UNUserNotificationCenter.current(), now = now()
        center.removePendingNotificationRequests(withIdentifiers: (0..<Self.most).map(Self.name))
        guard !wasBlocked else { return }
        for (i, ride) in following.itinerary.rides.enumerated() where ride.isWorthABuzz && ride.arrive - ready > now {
            let then = ride.arrive - ready
            center.add(UNNotificationRequest(identifier: Self.name(i), content: News(off: ride, then, following.step(at: then, clock: clock)).notice, trigger: UNTimeIntervalNotificationTrigger(timeInterval: Double(ride.arrive - ready - now + 20), repeats: false)))
        }
    }

    nonisolated private static func name(_ ride: Int) -> String { "get-off-\(ride)" }

    /// More rides than any trip has.
    nonisolated private static let most = 20

    /// The card, unless the rider never let it show or has taken it away.
    nonisolated private static func live(_ card: String?) -> Activity<WayCard>? { Activity<WayCard>.activities.first { $0.id == card && ($0.activityState == .active || $0.activityState == .stale) } }

    /// Gives false when there's no card to show it on.
    nonisolated private static func update(_ card: String?, _ way: WayCard.ContentState, until: Date, _ news: News?) async -> Bool {
        guard let card = live(card) else { return false }
        await card.update(ActivityContent(state: way, staleDate: until), alertConfiguration: news.map { AlertConfiguration(title: "\($0.title)", body: "\($0.body)", sound: .default) })
        return true
    }

    nonisolated private static func end(_ card: String?, _ way: WayCard.ContentState, after wait: TimeInterval) async {
        guard let card = live(card) else { return }
        await card.end(ActivityContent(state: way, staleDate: nil), dismissalPolicy: .after(.now + wait))
    }

    /// Takes away every card and buzz, also those of an app that iOS has ended since.
    nonisolated private static func clear() async {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: (0..<most).map(name))
        for card in Activity<WayCard>.activities { await card.end(nil, dismissalPolicy: .immediate) }
    }
}

/// What to tell a rider who isn't looking at the app.
private struct News: Sendable {
    let title: String
    let body: String

    init(title: String, body: String) { (self.title, self.body) = (title, body) }

    /// A title has room for little more than when, so where to get off comes below it.
    init(off ride: Riding, _ now: Int, _ step: Step) {
        self.init(title: "Get off in \((ride.arrive - now + 59) / 60) min", body: [shortName(ride.to.name), step.then, step.thenWarning].compactMap(\.self).joined(separator: ". "))
    }

    var notice: UNNotificationContent {
        let notice = UNMutableNotificationContent()
        (notice.title, notice.body, notice.sound) = (title, body, .default)
        return notice
    }
}

/// Knows what the rider has heard, so that each change of trip and each stop where they get off is said once.
private struct Bell {
    private var change: Rescue?
    private var stop: RideKey?
    private var wasBlocked = false

    mutating func rings(_ following: Following, _ now: Int) -> Bool {
        let change = following.change?.rescue, stop = following.ending(now)?.keys.last
        defer {
            wasBlocked = following.noStepFreeAlternative
            self.change = change
            // PTV can guess wrong about a bus. When the stop turns out to be 4 minutes away or more, it's worth saying again.
            self.stop = stop ?? self.stop.flatMap { last in following.itinerary.rides.contains { $0.keys.last == last && $0.arrive > now && $0.arrive - now < 240 } ? last : nil }
        }
        if following.noStepFreeAlternative { return !wasBlocked }
        return change != nil && change != self.change || stop != nil && stop != self.stop
    }
}
