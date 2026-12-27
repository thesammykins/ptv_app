import Foundation

/// How much of a `version` is on this phone, and the `most` that it can come to, in bytes.
struct Loaded: Hashable, Sendable {
    let version: Published.Version
    let have: Int
    let most: Int
}

/// The rest would take the rider's mobile data, and they haven't said that it may.
struct MobileDataError: Error {
    let loaded: Loaded
}

/// PTV's own timetable, at `address`. It's about 290 MB, and a phone needs a third of that. What has come so far stays in
/// `folder`, so that a download that stops can carry on another day.
actor Published {
    /// A file that PTV has published. Each has an `etag` of its own.
    struct Version: Codable, Hashable, Sendable {
        let etag: String
        let bytes: Int
    }

    private struct Notes: Codable {
        let version: Version
        let have: [Piece]
    }

    /// PTV sent something else.
    private struct Unanswered: LocalizedError {
        let errorDescription: String?
    }

    static let ptv = URL(string: "https://data.ptv.vic.gov.au/downloads/gtfs.zip")!

    /// Each piece is at its own place in this file, and the rest takes no room.
    let file: URL
    private let notes: URL
    private let folder: URL
    private let address: URL
    private let session: URLSession = {
        let setup = URLSessionConfiguration.ephemeral
        setup.timeoutIntervalForRequest = 15
        setup.urlCache = nil
        return URLSession(configuration: setup)
    }()

    init(_ address: URL, folder: URL) {
        self.address = address
        self.folder = folder
        file = folder.appending(path: "gtfs.part")
        notes = folder.appending(path: "gtfs.json")
    }

    func newest(over connection: Connection) async throws -> Version {
        var question = request(over: connection)
        question.httpMethod = "HEAD"
        let (_, answer) = try await ask(question)
        guard answer.statusCode == 200, let etag = answer.value(forHTTPHeaderField: "ETag"), let bytes = answer.value(forHTTPHeaderField: "Content-Length").flatMap({ Int($0) }), bytes > 0 else { throw Unanswered(errorDescription: "PTV answered \(answer.statusCode)") }
        return Version(etag: etag, bytes: bytes)
    }

    /// What came the last time, or nil when there's nothing.
    var loaded: Loaded? { saved.map { $0.version.loaded($0.have.length, wanting: 0) } }

    /// Fetches what a timetable needs, and gives the pieces of `file` that are there. On the rider's mobile data it stops
    /// with `MobileDataError` rather than go past what they `allowed`.
    func fetch(_ version: Version, over connection: Connection, allowed: Loaded?, progress: @MainActor (Loaded) -> Void) async throws -> [Piece] {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var have: [Piece] = []
        if let saved, saved.version == version, FileManager.default.fileExists(atPath: file.path) { have = saved.have } else { FileManager.default.createFile(atPath: file.path, contents: nil) }
        let out = try FileHandle(forWritingTo: file)
        defer { try? out.close() }
        try out.truncate(atOffset: UInt64(version.bytes))
        while true {
            let wanted = try await Maker.wanted(file, bytes: version.bytes, have: have)
            if wanted.isEmpty {
                await progress(Loaded(version: version, have: have.length, most: have.length))
                return have
            }
            let loaded = version.loaded(have.length, wanting: wanted.length)
            if connection == .paid, allowed?.version != version || loaded.most > allowed!.most { throw MobileDataError(loaded: loaded) }
            for piece in wanted.flatMap(\.split) {
                try out.seek(toOffset: UInt64(piece.from))
                try out.write(contentsOf: try await read(piece, of: version, over: connection))
                have = have.with(piece)
                try JSONEncoder().encode(Notes(version: version, have: have)).write(to: notes, options: .atomic)
                await progress(Loaded(version: version, have: have.length, most: loaded.most))
            }
        }
    }

    func clear() {
        try? FileManager.default.removeItem(at: file)
        try? FileManager.default.removeItem(at: notes)
    }

    private var saved: Notes? { (try? Data(contentsOf: notes)).flatMap { try? JSONDecoder().decode(Notes.self, from: $0) } }

    private func read(_ piece: Piece, of version: Version, over connection: Connection) async throws -> Data {
        var question = request(over: connection)
        question.setValue("bytes=\(piece.from)-\(piece.to - 1)", forHTTPHeaderField: "Range")
        question.setValue(version.etag, forHTTPHeaderField: "If-Match")
        let (data, answer) = try await ask(question)
        if answer.statusCode == 412 { throw Unanswered(errorDescription: "PTV has a newer timetable") }
        guard answer.statusCode == 206 else { throw Unanswered(errorDescription: "PTV answered \(answer.statusCode)") }
        guard answer.value(forHTTPHeaderField: "Content-Range") == "bytes \(piece.from)-\(piece.to - 1)/\(version.bytes)", data.count == piece.to - piece.from else { throw Unanswered(errorDescription: "PTV sent another piece") }
        return data
    }

    private func ask(_ question: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let (data, answer) = try await session.data(for: question)
        return (data, answer as! HTTPURLResponse)
    }

    /// iOS keeps to this even when the phone changes to another connection halfway.
    private func request(over connection: Connection) -> URLRequest {
        var request = URLRequest(url: address)
        request.allowsExpensiveNetworkAccess = connection == .paid
        request.allowsConstrainedNetworkAccess = connection != .quiet
        // iOS asks for gzip by itself, and then a piece isn't the bytes it asked for.
        request.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        return request
    }
}

private extension Published.Version {
    /// What it wants first says what it wants next, so nobody knows how much a version takes until it's here. Two fifths of
    /// the file is a little more than any has needed, and `wanting` is what's known so far.
    func loaded(_ have: Int, wanting: Int) -> Loaded {
        let step = 10_000_000
        return Loaded(version: self, have: have, most: (max(have + wanting, bytes * 2 / 5) + step - 1) / step * step)
    }
}

private extension Piece {
    /// Each is lost when the connection goes before all of it has come.
    var split: [Piece] { stride(from: from, to: to, by: 2_097_152).map { Piece(from: $0, to: min($0 + 2_097_152, to)) } }
}

private extension [Piece] {
    var length: Int { reduce(0) { $0 + $1.to - $1.from } }

    /// The same pieces and one more, with those that meet made into one.
    func with(_ piece: Piece) -> [Piece] {
        let near = filter { $0.from <= piece.to && $0.to >= piece.from } + [piece]
        return filter { !near.contains($0) } + [Piece(from: near.map(\.from).min()!, to: near.map(\.to).max()!)]
    }
}
