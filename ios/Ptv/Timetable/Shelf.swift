import Foundation

/// What `about.json` says of the timetable beside it. `blood/pack` writes the one that comes with the app.
struct Origin: Codable, Hashable {
    /// Which of PTV's files it came from.
    var etag = ""
    var madeAt = 0
    /// Counted from 1 January 1970.
    var lastDay = 0
    var places = 0
}

/// Where the timetables on this phone are. One came with the app, `inside` it, and the phone keeps the one it got later in `folder`.
struct Shelf: Sendable {
    private struct Format: Decodable { let format: Int }

    let inside: URL
    let folder: URL

    /// The app's, which its widgets open too.
    static let own = {
        let bundle = Bundle.main.bundleURL, isWidget = bundle.pathExtension == "appex"
        return Shelf(inside: isWidget ? bundle.deletingLastPathComponent().deletingLastPathComponent() : bundle, folder: .shared.appending(path: "Library/Application Support/timetable"))
    }()

    var within: URL { inside.appending(path: "victoria.pack") }
    var pack: URL { folder.appending(path: "victoria.pack") }
    var about: URL { folder.appending(path: "about.json") }

    /// The one that this phone got later, or the one inside the app when that's newer.
    var newest: (file: URL, origin: Origin) {
        let within = Self.read(inside.appending(path: "about.json"), as: Origin.self) ?? Origin()
        // Unknown when the phone died while writing it.
        let made = FileManager.default.fileExists(atPath: pack.path) ? Self.read(about, as: Origin.self) ?? Origin() : Origin()
        return made.madeAt > within.madeAt ? (pack, made) : (self.within, within)
    }

    /// The one format that this version of the app can open, which is what the timetable inside it has.
    var format: Int? { Self.read(inside.appending(path: "about.json"), as: Format.self)?.format }

    private static func read<About: Decodable>(_ about: URL, as _: About.Type) -> About? { (try? Data(contentsOf: about)).flatMap { try? decoder.decode(About.self, from: $0) } }

    private static let decoder = {
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        return decoder
    }()

    static let encoder = {
        let encoder = JSONEncoder()
        encoder.keyEncodingStrategy = .convertToSnakeCase
        return encoder
    }()
}
