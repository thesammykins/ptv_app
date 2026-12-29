import CryptoKit
import Foundation
import Synchronization

/// Transport Victoria's live feeds and PTV's Timetable API. The rider's `server` asks for them if there is one, and otherwise
/// the phone asks with the rider's own keys. Each feed changes every 30 seconds and allows about 24 questions a minute.
final class LiveFeeds: Sendable {
    private struct Heard {
        let feed: Data?
        let until: ContinuousClock.Instant
    }

    private static let site = "https://api.opendata.transport.vic.gov.au/opendata/public-transport/gtfs/realtime/v1"
    private static let timetableSite = "https://timetableapi.ptv.vic.gov.au"
    private let keys: Keys
    private let server: Server
    private let from: String
    /// Several widgets ask one after another, each with its own `LiveFeeds`, and the times of every bus are 2 MB each time.
    private static let heard = Mutex<[String: Heard]>([:])
    /// Until when to leave a site alone, because it said nothing. An answer takes several feeds, and would wait for each.
    private static let silent = Mutex<[String: ContinuousClock.Instant]>([:])
    private let session: URLSession = {
        let setup = URLSessionConfiguration.ephemeral
        setup.timeoutIntervalForRequest = 4
        setup.timeoutIntervalForResource = 10
        setup.urlCache = nil
        return URLSession(configuration: setup)
    }()

    init(_ keys: Keys, _ server: Server, from: String? = nil) {
        self.keys = keys
        self.server = server
        self.from = from ?? Self.site
    }

    /// The latest from this address, or nil when it can't be had or the rider has no key for it. An address can end with
    /// `?lines=` and the bus lines to hear about, but only a server can leave the others out. Waits for the internet, so
    /// only the planner's thread may ask.
    func latest(_ url: String) -> Data? {
        let isTimetable = url.hasPrefix(Self.timetableSite)
        if let joined = server.joined {
            let path = isTimetable ? "/v1/notices" : "/v1/live/" + url.dropFirst(Self.site.count + 1).replacing("/", with: "-", maxReplacements: 1)
            if let said = kept("\(joined.key) \(path)", for: isTimetable ? .seconds(300) : .seconds(25), ask: { server.latest(path) }) { return said }
        }
        if isTimetable {
            guard let key = keys.timetable else { return nil }
            return kept("\(key.id) \(url)", for: .seconds(300)) { answer(of: Self.timetableSite, Self.signed(String(url.dropFirst(Self.timetableSite.count)), key)) }
        }
        guard let key = keys.live else { return nil }
        let whole = url.components(separatedBy: "?lines=")[0]
        // The whole feed of bus times is 14 times the size of the others.
        return kept("\(key) \(whole)", for: .seconds(whole.hasSuffix("/bus/trip-updates") ? 85 : 25)) { answer(of: Self.site, request(whole, key)) }
    }

    /// Whether any live times came the last time that they were asked for.
    var isAnswering: Bool { Self.heard.withLock { $0.contains { $0.key.contains("trip-updates") && $0.value.feed != nil } } }

    enum Check { case works, refused, offline }

    /// Whether Transport Victoria takes this key.
    func check(_ key: String) async -> Check { await check(request("\(Self.site)/metro/trip-updates", key)) }

    /// Whether the Timetable API takes this ID and key.
    func check(_ key: TimetableKey) async -> Check { await check(Self.signed("/v3/route_types", key)) }

    private func check(_ request: URLRequest) async -> Check {
        guard let (_, answer) = try? await session.data(for: request), let status = (answer as? HTTPURLResponse)?.statusCode else { return .offline }
        return status == 200 ? .works : status == 401 || status == 403 ? .refused : .offline
    }

    /// What it said the last time, or what `ask` gives now. After a failure, answers shouldn't wait for it again at once.
    private func kept(_ name: String, for lasts: Duration, ask: () -> Data?) -> Data? {
        let now = ContinuousClock.now
        let before = Self.heard.withLock { all in
            all = all.filter { $0.value.until > now }
            return all[name]
        }
        if let before { return before.feed }
        let feed = ask()
        Self.heard.withLock { $0[name] = Heard(feed: feed, until: .now + (feed == nil ? .seconds(15) : lasts)) }
        return feed
    }

    private func answer(of site: String, _ request: URLRequest) -> Data? {
        if let until = Self.silent.withLock({ $0[site] }), until > .now { return nil }
        let (status, feed) = wait(request)
        if status == 0 { Self.silent.withLock { $0[site] = .now + .seconds(15) } }
        return feed
    }

    /// The gateway refuses the names for the key that its own documents give.
    private func request(_ url: String, _ key: String) -> URLRequest {
        var request = URLRequest(url: URL(string: url.replacing(Self.site, with: from))!)
        request.setValue(key, forHTTPHeaderField: "KeyID")
        return request
    }

    /// Anyone who sees a signed address can ask the same thing again, so it's never kept or logged.
    private static func signed(_ path: String, _ key: TimetableKey) -> URLRequest {
        let id = key.id.addingPercentEncoding(withAllowedCharacters: .alphanumerics)!
        let asked = "\(path)\(path.contains("?") ? "&" : "?")devid=\(id)"
        let code = HMAC<Insecure.SHA1>.authenticationCode(for: Data(asked.utf8), using: SymmetricKey(data: Data(key.secret.utf8)))
        return URLRequest(url: URL(string: "\(timetableSite)\(asked)&signature=\(code.map { String(format: "%02X", $0) }.joined())")!)
    }

    /// The status is 0 when nothing answered. A refusal repeats the key in its headers, so nothing from one is kept or logged.
    /// The answer goes to a file that is gone once nobody reads it, because iOS doesn't count that as a widget's memory.
    private func wait(_ request: URLRequest) -> (Int, Data?) {
        let done = DispatchSemaphore(value: 0), got = Mutex<(Int, Data?)>((0, nil))
        session.downloadTask(with: request) { file, answer, _ in
            let status = (answer as? HTTPURLResponse)?.statusCode ?? 0
            got.withLock { $0 = (status, status == 200 ? file.flatMap { try? Data(contentsOf: $0, options: .alwaysMapped) } : nil) }
            done.signal()
        }.resume()
        done.wait()
        return got.withLock { $0 }
    }
}
