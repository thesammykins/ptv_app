import AppIntents
import SwiftUI
import WidgetKit

/// What PTV last said about one line, for the widget that shows it.
struct PickedNews: Reply {
    let at: Int
    let near: NearbyLine
    let live: Bool

    /// By the lines' IDs.
    private static let file = Kept<[String: PickedNews]>(name: "lines.json")

    static func kept(_ id: String) -> PickedNews? { file.read()?[id] }

    func isSame(_ other: PickedNews) -> Bool { near.line.id == other.near.line.id }

    func keep() -> PickedNews {
        // Those that no widget shows any more go after a day.
        var all = (Self.file.read() ?? [:]).filter { $0.value.age(at) < 86_400 }
        let best = orBetter(all[near.line.id])
        all[near.line.id] = best
        Self.file.write(all)
        return best
    }
}

/// Asks PTV about one line.
@MainActor enum LineDesk {
    static func ask(_ picked: LineChoice?, inGallery gallery: Bool = false) async -> Told<PickedNews, LineChoice?> {
        if picked == nil {
            // Whatever is closest shows what it looks like.
            let told = await NearDesk.ask(inGallery: true)
            guard gallery, let news = told.news, let shown = news.near.lines.closest(1, told.now).first else { return Told(now: told.now, about: nil, why: "Touch and hold to pick a line", hasLiveTimes: false) }
            return Told(now: told.now, about: LineChoice(shown, spot: news.here, now: told.now), news: PickedNews(at: news.at, near: shown.near, live: news.live), until: told.until, hasLiveTimes: told.hasLiveTimes)
        }
        return await Asking.inTurn { await answer(picked!, gallery) }
    }

    private static func answer(_ choice: LineChoice, _ gallery: Bool) async -> Told<PickedNews, LineChoice?> {
        let means = Means(), now = means.now, line = choice.line.line, kept = PickedNews.kept(line.id)
        var told = Told<PickedNews, LineChoice?>(now: now, about: choice, news: kept, until: (kept?.at ?? 0) + Shown.life, hasLiveTimes: means.hasLiveTimes)
        if let kept, gallery || kept.age(now) < 35 || Taps.isNew && !kept.isOld(now) { return told }
        guard let glance = means.glance else {
            told.why = Means.ended
            return told
        }
        do {
            let near = try await glance.line(line.id, from: choice.line.spot, now: now), best = PickedNews(at: now, near: near, live: near.ways.isEmpty || means.feeds.isAnswering).keep()
            (told.news, told.until) = (best, best.at + Shown.life)
        } catch is RefusedError {
            // PTV has taken it out of the timetable.
            told.why = "Nothing leaves here soon"
        } catch {}
        return told
    }
}

/// What the rider last tapped on a widget. iOS asks for new moments after each tap, and one that only shows something else
/// doesn't need PTV.
enum Taps {
    private static var kept: UserDefaults { .shared }

    static var isNew: Bool { Date().timeIntervalSince1970 - kept.double(forKey: "tapped") < 5 }

    static func tapped() { kept.set(Date().timeIntervalSince1970, forKey: "tapped") }

    /// Whether a line shows its other way. iOS doesn't say which widget the rider tapped, so all with the same line turn.
    static func isTurned(_ choice: String) -> Bool { (kept.stringArray(forKey: "turned") ?? []).contains(choice) }

    static func turn(_ choice: String) {
        let all = kept.stringArray(forKey: "turned") ?? []
        kept.set(all.contains(choice) ? all.filter { $0 != choice } : all.suffix(20) + [choice], forKey: "turned")
        tapped()
    }
}

/// A line and the way that it goes, for the rider to pick.
struct LineChoice: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Line"
    static let defaultQuery = LineQuery()

    /// All that iOS keeps of it, so it says everything.
    private struct Whole: Codable {
        let line: FollowedLine
        let direction: Int
        let toward: String
    }

    let line: FollowedLine
    let direction: Int
    let toward: String
    /// iOS asks for this on any thread, and only the main one can draw it, so it's drawn before.
    private var picture: Data?

    var id: String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        return (try? encoder.encode(Whole(line: line, direction: direction, toward: toward))).map { String(decoding: $0, as: UTF8.self) } ?? ""
    }

    init(_ shown: Shown, spot: Here, now: Int) {
        line = FollowedLine(line: shown.near.line, spot: spot)
        direction = shown.way.direction
        toward = shown.toward(shown.way.best(now))
    }

    init?(id: String) {
        guard let kept = try? JSONDecoder().decode(Whole.self, from: Data(id.utf8)) else { return nil }
        (line, direction, toward) = (kept.line, kept.direction, kept.toward)
    }

    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(line.line.name) to \(toward)", image: picture.map { DisplayRepresentation.Image(data: $0) }) }

    /// With the vehicle in its circle, as on the line's sign.
    @MainActor var pictured: LineChoice {
        let coin = ImageRenderer(content: Coin(picture: line.line.glyph, fill: line.line.coat, ink: line.line.coatInk, side: 32))
        coin.scale = 3
        var pictured = self
        pictured.picture = coin.uiImage?.pngData()
        return pictured
    }
}

/// Each way of the lines that the rider follows, and then of those close by.
struct LineQuery: EntityQuery {
    func entities(for ids: [String]) async throws -> [LineChoice] { await pictured(ids.compactMap(LineChoice.init)) }

    func suggestedEntities() async throws -> [LineChoice] {
        let near = await NearDesk.ask()
        var all: [(near: NearbyLine, spot: Here)] = []
        for line in await Follows(.shared).lines {
            let said = await Asking.inTurn { try? await Means().glance?.line(line.line.id, from: line.spot, now: near.now) }
            if let said { all.append((said, line.spot)) }
        }
        if let news = near.news, near.why == nil { all += news.near.lines.map { ($0, news.here) } }
        var seen: Set<String> = []
        // The buses that stand in for trains come and go, and the trains' own row has them when they do.
        return await pictured(all.filter { !$0.near.line.replaces && seen.insert($0.near.line.id).inserted }.flatMap { line in line.near.ways.map { LineChoice(Shown(near: line.near, way: $0), spot: line.spot, now: near.now) } })
    }

    @MainActor private func pictured(_ choices: [LineChoice]) -> [LineChoice] { choices.map(\.pictured) }

    /// A new widget shows this until the rider picks another.
    func defaultResult() async -> LineChoice? { try? await suggestedEntities().first }
}

struct PickLine: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Your line"

    @Parameter(title: "Line") var line: LineChoice?
}

/// Shows a line's other way.
struct Turn: AppIntent {
    static let title: LocalizedStringResource = "Turn around"
    static let isDiscoverable = false

    @Parameter(title: "Line") private var line: String

    init() {}
    init(_ line: String) { self.line = line }

    func perform() async throws -> some IntentResult {
        Taps.turn(line)
        return .result()
    }
}
