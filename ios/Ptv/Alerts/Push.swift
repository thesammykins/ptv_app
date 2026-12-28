import Observation
import UIKit

/// What a server needs to alert this phone. It goes to the app, sealed, or to a topic that the rider reads in ntfy.
struct Alerts: Codable, Hashable {
    /// As Web Push has it.
    struct Address: Codable, Hashable {
        let endpoint: String
        let p256dh: String
        let auth: String
    }

    /// The rider's travel times, in minutes after midnight.
    struct When: Codable, Hashable {
        let days: [Int]
        let times: [Span]
    }

    var to: Address?
    var ntfy: String?
    let lines: [String]
    let when: When
}

/// Has the server tell this phone about trouble, within a minute or so. iOS lets no app stay awake to listen, and Apple takes
/// alerts for this one only from us, so the server sends them through our `relay`. A rider can read them in ntfy instead.
@MainActor @Observable final class Push {
    enum Reader: String, Codable { case app, ntfy }

    static let relay = "https://ptv-relay--sammykins.onamp.dev"

    private struct State: Codable {
        var reader = Reader.app
        /// What Apple calls this iPhone.
        var token: String?
        /// Anyone who knows its name can read what's sent there.
        var topic: String?
        var told: Told?
    }

    /// What a server has heard. It hears again the next day, in case it has stopped sending.
    private struct Told: Codable, Hashable {
        let phone: String
        let alerts: Alerts
        let day: Int
    }

    /// What `tell` goes by.
    struct Reason: Hashable {
        fileprivate let joined: Joined?
        fileprivate let lines: [String]
        fileprivate let travel: Travel
        fileprivate let reader: Reader
        fileprivate let token: String?
        fileprivate let isAllowed: Bool
        fileprivate let day: Int
    }

    private var state: State { didSet { kept.set(try? JSONEncoder().encode(state), forKey: "push") } }
    /// Whether an alert has come from this server.
    private(set) var hasArrived = false
    /// Whether the server said no to what it was told.
    private(set) var isRefused = false
    @ObservationIgnored private var hasAsked = false
    private let kept: UserDefaults
    private let server: Server
    private let watcher: Watcher
    private let relay: String
    private var follows: Follows { watcher.follows }

    init(_ kept: UserDefaults, _ server: Server, _ watcher: Watcher, relay: String) {
        (self.kept, self.server, self.watcher, self.relay) = (kept, server, watcher, relay)
        state = kept.data(forKey: "push").flatMap { try? JSONDecoder().decode(State.self, from: $0) } ?? State()
        check()
        watcher.isCovered = { [weak self] in self?.reader == .ntfy && self?.state.told?.alerts.ntfy != nil && server.answering != nil }
    }

    /// Where the rider reads alerts from the server.
    var reader: Reader {
        get { state.reader }
        set {
            if newValue == .ntfy, state.topic == nil { state.topic = "ptv-" + String((0..<16).map { _ in "abcdefghjkmnpqrstuvwxyz23456789".randomElement()! }) }
            (state.reader, isRefused) = (newValue, false)
        }
    }

    var topic: String { state.topic ?? "" }

    /// Whether trouble arrives within a minute.
    var isOn: Bool { hasArrived && reader == .app && state.told != nil && state.told?.phone == server.answering?.key }

    var reason: Reason { Reason(joined: server.joined, lines: follows.lines.map(\.line.id), travel: follows.travel, reader: reader, token: state.token, isAllowed: watcher.isAllowed, day: day(of: watcher.now())) }

    /// `Alert` notes that one has come.
    func check() { hasArrived = follows.heard.hasArrived }

    /// iOS says what Apple calls this iPhone, which can change.
    func arrive(_ token: Data) { state.token = token.map { String(format: "%02x", $0) }.joined() }

    /// Tells the server what has changed since it last heard.
    func tell() async {
        await watcher.check()
        guard let joined = server.joined, joined.standing != .removed else { return state.told = nil }
        if joined.alerts, !follows.lines.isEmpty, reader == .ntfy || watcher.isAllowed {
            if reader == .app, !hasAsked {
                hasAsked = true
                UIApplication.shared.registerForRemoteNotifications()
            }
            guard let alerts else { return }
            let news = Told(phone: joined.key, alerts: alerts, day: day(of: watcher.now()))
            if news == state.told { return }
            if news.phone != state.told?.phone || alerts.to != state.told?.alerts.to {
                follows.heard.hasArrived = false
                check()
            }
            let said = await server.alert(alerts)
            if Task.isCancelled { return }
            isRefused = said == false
            if said == true { state.told = news }
        } else if let told = state.told, told.phone != joined.key { state.told = nil } else if state.told != nil, await server.alert(nil) != nil { state.told = nil }
    }

    /// Nil until iOS says what Apple calls this iPhone.
    private var alerts: Alerts? {
        let travel = follows.travel, times = [travel.morning, travel.evening].filter { $0.from < $0.to }.map { Span(from: $0.from * 30, to: $0.to * 30) }
        var alerts = Alerts(lines: follows.lines.map(\.line.id), when: Alerts.When(days: travel.days.sorted(), times: times))
        switch reader {
        case .ntfy: alerts.ntfy = "https://ntfy.sh/\(topic)"
        case .app:
            guard let token = state.token else { return nil }
            let own = Letterbox.own()
            alerts.to = Alerts.Address(endpoint: "\(relay)/\(Self.kind)/\(token)", p256dh: own.publicKey.base64URL, auth: own.secret.base64URL)
        }
        return alerts
    }

    /// Apple has another place for apps that Xcode put on an iPhone.
    private static var kind: String {
        #if DEBUG
        "iphone-test"
        #else
        "iphone"
        #endif
    }
}

private extension Data {
    var base64URL: String { base64EncodedString().replacing("+", with: "-").replacing("/", with: "_").replacing("=", with: "") }
}

/// Hears what Apple calls this iPhone, which iOS tells only this.
final class AppDelegate: NSObject, UIApplicationDelegate {
    static var onToken: (Data) -> Void = { _ in }

    func application(_: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken token: Data) { Self.onToken(token) }
}
