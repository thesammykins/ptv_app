import Foundation
import Observation
import Synchronization

/// The server that this phone has joined, with a `key` of its own.
struct Joined: Codable, Hashable, Sendable {
    enum Standing: String, Codable {
        case answers, silent
        /// Whoever runs it has taken this phone off its list.
        case removed
    }

    let host: String
    let key: String
    /// Whether it has a key for live times.
    var live = false
    /// Whether it has one for notices about buses and V/Line.
    var notices = false
    /// Whether it sends alerts.
    var alerts = false
    var standing = Standing.answers
}

/// One more phone can join with this `link`, which `qr` also holds: the squares of a QR code, row by row, 1 for dark.
struct Invited: Decodable, Hashable {
    let link: String
    let qr: String
    let seconds: Int
}

/// Asks PTV for this phone, once the rider has joined one. The app works without a server, so whatever this one can't answer
/// is nil, and then the phone asks PTV itself. `site` is the address of a host.
@Observable final class Server: Sendable {
    enum Answer { case joined, spent, unreachable }

    private struct Offer: Decodable {
        let live: Bool
        let notices: Bool
        let alerts: Bool?
    }

    private struct Said {
        let status: Int
        let body: Data
    }

    @ObservationIgnored private let site: @Sendable (String) -> String
    @ObservationIgnored private let kept: Mutex<Joined?>
    /// After it says nothing, answers shouldn't wait for it again at once.
    @ObservationIgnored private let quiet = Mutex<ContinuousClock.Instant?>(nil)
    @ObservationIgnored private let session: URLSession = {
        let setup = URLSessionConfiguration.ephemeral
        setup.timeoutIntervalForRequest = 4
        setup.timeoutIntervalForResource = 10
        setup.urlCache = nil
        return URLSession(configuration: setup, delegate: Straight(), delegateQueue: nil)
    }()

    init(_ site: @escaping @Sendable (String) -> String = { "https://\($0)" }) {
        self.site = site
        kept = Mutex(Keychain.read(.server).flatMap { try? JSONDecoder().decode(Joined.self, from: $0) })
    }

    var joined: Joined? {
        access(keyPath: \.joined)
        return kept.withLock { $0 }
    }

    /// The server while it answers.
    var answering: Joined? { joined.flatMap { $0.standing == .answers ? $0 : nil } }

    /// What PTV said about this path, such as `/v1/notices`. Waits for the internet, so only the planner's thread may ask.
    func latest(_ path: String) -> Data? {
        guard let me = joined, me.standing != .removed else { return nil }
        let began = ContinuousClock.now
        if let until = quiet.withLock({ $0 }), began < until { return nil }
        while true {
            let said = wait(request("GET", me, path))
            switch said?.status {
            case 200: change(me) { $0.standing = .answers }
            // It's asking PTV.
            case 202:
                if .now - began > .seconds(5) { return nil }
                Thread.sleep(forTimeInterval: 0.25)
                continue
            case 401: change(me) { $0.standing = .removed }
            case nil: isSilent(me)
            default: break
            }
            return said?.status == 200 ? said?.body : nil
        }
    }

    /// Asks what the server has, and whether it still knows this phone.
    func check() async {
        guard let me = joined else { return }
        let said = await send(request("GET", me, "/v1/server"))
        if said?.status == 200, let offer = said.flatMap({ try? JSONDecoder().decode(Offer.self, from: $0.body) }) {
            quiet.withLock { $0 = nil }
            change(me) { ($0.live, $0.notices, $0.alerts, $0.standing) = (offer.live, offer.notices, offer.alerts ?? false, .answers) }
        } else if said?.status == 401 { change(me) { $0.standing = .removed } } else if !Task.isCancelled { isSilent(me) }
    }

    /// Joins with the name of this phone, and leaves the server that it had. An invitation works once, so this always finishes.
    func join(_ invitation: Invitation, name: String) async -> Answer {
        await Task {
            let said = await send(request("POST", invitation.host, "/v1/phones", body: ["code": invitation.code, "name": name]))
            if said?.status == 200, let key = said.flatMap({ try? JSONDecoder().decode([String: String].self, from: $0.body) })?["key"] {
                let before = joined
                keep(Joined(host: invitation.host, key: key))
                await check()
                if let before { _ = await send(request("DELETE", before, "/v1/phones/me")) }
                return .joined
            }
            return said?.status == 410 || said?.status == 400 ? .spent : .unreachable
        }.value
    }

    func invite() async -> Invited? {
        guard let me = joined, let said = await send(request("POST", me, "/v1/invitations")), said.status == 200 else { return nil }
        return try? JSONDecoder().decode(Invited.self, from: said.body)
    }

    /// Asks for alerts, or for no more of them, and says whether the server will do that. Nil when nobody can say.
    func alert(_ alerts: Alerts?) async -> Bool? {
        guard let me = joined else { return nil }
        var question = request(alerts == nil ? "DELETE" : "PUT", me, "/v1/phones/me/alerts")
        question.httpBody = alerts.flatMap { try? JSONEncoder().encode($0) }
        return await send(question).flatMap { $0.status == 204 ? true : $0.status == 400 ? false : nil }
    }

    /// Leaves even when the server can't be told.
    func leave() async {
        guard let me = joined else { return }
        keep(nil)
        await Task { _ = await send(request("DELETE", me, "/v1/phones/me")) }.value
    }

    /// Puts the timetable that the server made in `file`, and gives the `ETag` of the file of PTV's that it came from. When
    /// that's one of those `known`, it fetches nothing. On the rider's mobile data it stops with `MobileDataError` unless they
    /// `allowed` it.
    func timetable(format: Int, known: [String], over connection: Connection, allowed: Loaded?, to file: URL, progress: @escaping @MainActor (Loaded) -> Void) async throws -> String? {
        guard let me = joined, me.standing != .removed else { return nil }
        var question = request("GET", me, "/v1/timetable/\(format)")
        question.keep(to: connection)
        if let etag = known.first { question.setValue(etag, forHTTPHeaderField: "If-None-Match") }
        let borrowed = Borrowed(known: known, mayPay: connection != .paid, allowed: allowed, file: file, progress: progress)
        return try await borrowed.fetch(question)
    }

    private func isSilent(_ me: Joined) {
        quiet.withLock { $0 = .now + .seconds(30) }
        change(me) { $0.standing = .silent }
    }

    /// Changes what's known of the server, unless the rider has left it since.
    private func change(_ me: Joined, _ how: (inout Joined) -> Void) {
        var changed = me
        how(&changed)
        if changed != joined { keep(changed, inPlaceOf: me) }
    }

    /// `before` is the one that it goes in place of, or nil for whichever there is.
    private func keep(_ joined: Joined?, inPlaceOf before: Joined? = nil) {
        withMutation(keyPath: \.joined) {
            kept.withLock {
                if let before, $0?.key != before.key { return }
                $0 = joined
                Keychain.write(.server, joined.flatMap { try? JSONEncoder().encode($0) })
            }
        }
    }

    private func request(_ method: String, _ me: Joined, _ path: String) -> URLRequest {
        var request = request(method, me.host, path, body: nil)
        request.setValue("Bearer \(me.key)", forHTTPHeaderField: "Authorization")
        return request
    }

    private func request(_ method: String, _ host: String, _ path: String, body: [String: String]?) -> URLRequest {
        var request = URLRequest(url: URL(string: site(host) + path)!)
        request.httpMethod = method
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try? JSONEncoder().encode(body)
        }
        return request
    }

    private func send(_ request: URLRequest) async -> Said? {
        await withCheckedContinuation { next in send(request) { next.resume(returning: $0) } }
    }

    private func wait(_ request: URLRequest) -> Said? {
        let done = DispatchSemaphore(value: 0), got = Mutex<Said?>(nil)
        send(request) { said in
            got.withLock { $0 = said }
            done.signal()
        }
        done.wait()
        return got.withLock { $0 }
    }

    /// Gives nil when there's no answer, or something in the way gives its own.
    private func send(_ request: URLRequest, then: @escaping @Sendable (Said?) -> Void) {
        session.dataTask(with: request) { data, answer, _ in
            guard let answer = answer as? HTTPURLResponse, !answer.isForeign else { return then(nil) }
            then(Said(status: answer.statusCode, body: data ?? Data()))
        }.resume()
    }
}

private extension HTTPURLResponse {
    /// Whether a proxy that wants a password said this. Those show people a page of their own.
    var isForeign: Bool { 300...399 ~= statusCode && statusCode != 304 || value(forHTTPHeaderField: "WWW-Authenticate") != nil || mimeType == "text/html" }
}

/// Goes nowhere that a server sends it.
private class Straight: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    func urlSession(_: URLSession, task _: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse, newRequest _: URLRequest, completionHandler done: @escaping (URLRequest?) -> Void) { done(nil) }
}

/// A timetable on its way from a server into `file`.
private final class Borrowed: Straight, @unchecked Sendable {
    /// iOS unzips by itself and only counts what comes out, which is about this many times what came.
    private static let growth = 4.5
    private let known: [String]
    private let mayPay: Bool
    private let allowed: Loaded?
    private let file: URL
    private let progress: @MainActor (Loaded) -> Void
    // Only the session's own queue touches these, one at a time.
    private var next: CheckedContinuation<String?, any Error>?
    private var etag: String?
    private var out: FileHandle?
    private var whole: Loaded?
    private var why: (any Error)?
    private var written = 0

    init(known: [String], mayPay: Bool, allowed: Loaded?, file: URL, progress: @escaping @MainActor (Loaded) -> Void) {
        (self.known, self.mayPay, self.allowed, self.file, self.progress) = (known, mayPay, allowed, file, progress)
    }

    /// Nil when the server has no use for this phone, or stops halfway.
    func fetch(_ request: URLRequest) async throws -> String? {
        let setup = URLSessionConfiguration.ephemeral
        setup.timeoutIntervalForRequest = 15
        setup.urlCache = nil
        let session = URLSession(configuration: setup, delegate: self, delegateQueue: nil), task = session.dataTask(with: request)
        defer { session.finishTasksAndInvalidate() }
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation {
                next = $0
                task.resume()
            }
        } onCancel: { task.cancel() }
    }

    func urlSession(_: URLSession, dataTask _: URLSessionDataTask, didReceive answer: URLResponse, completionHandler done: @escaping (URLSession.ResponseDisposition) -> Void) {
        done(isWanted(answer) ? .allow : .cancel)
    }

    private func isWanted(_ answer: URLResponse) -> Bool {
        guard let answer = answer as? HTTPURLResponse, !answer.isForeign else { return false }
        if answer.statusCode == 304 { etag = known.first }
        guard answer.statusCode == 200, let said = answer.value(forHTTPHeaderField: "ETag"), let bytes = answer.value(forHTTPHeaderField: "Content-Length").flatMap({ Int($0) }), bytes > 0 else { return false }
        // A proxy may say that it has zipped the timetable another way.
        let tag = said.hasPrefix("W/") ? String(said.dropFirst(2)) : said
        if known.contains(tag) {
            etag = tag
            return false
        }
        let loaded = Loaded(version: Published.Version(etag: tag, bytes: bytes), have: 0, most: (bytes + 999_999) / 1_000_000 * 1_000_000)
        if !mayPay, allowed?.version != loaded.version {
            why = MobileDataError(loaded: loaded)
            return false
        }
        FileManager.default.createFile(atPath: file.path, contents: nil)
        (out, whole) = (try? FileHandle(forWritingTo: file), loaded)
        return out != nil
    }

    func urlSession(_: URLSession, dataTask task: URLSessionDataTask, didReceive data: Data) {
        guard let whole, let out, (try? out.write(contentsOf: data)) != nil else { return task.cancel() }
        written += data.count
        let have = min(whole.version.bytes, Int(Double(written) / Self.growth)), progress = progress
        Task { @MainActor in progress(Loaded(version: whole.version, have: have, most: whole.most)) }
    }

    func urlSession(_: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?) {
        try? out?.close()
        if let why { next?.resume(throwing: why) } else { next?.resume(returning: error == nil ? whole?.version.etag ?? etag : etag) }
        next = nil
    }
}
