import Foundation
import Observation

/// The timetable on this phone. One comes with the app, and `update` gets a newer one from the rider's `server`, or makes it
/// from what PTV publishes. `now` is the time, and `open` makes a planner.
@MainActor @Observable final class Timetables {
    enum State {
        case opening
        /// Trips from one planner mean nothing to another.
        case ready(Planner, Opened)
        /// `Loaded` is nil until the phone knows what there is to fetch. When it isn't free, the rider said yes.
        case downloading(Loaded?, isFree: Bool)
        /// The one on this phone went up to `day`, and only the rider's mobile data can fetch another.
        case ended(day: Int, Loaded?)
        /// It ended, and there's no internet.
        case offline(Loaded?)
        /// There is no timetable to answer from, and only trying again can help.
        case missing(Why)
    }

    enum Why { case unanswered, unusable }

    private(set) var state = State.opening
    /// What the rider said may come with their mobile data. Whoever changes it has to `refresh` again.
    var allowed: Loaded?
    private let shelf: Shelf
    private let published: Published
    private let server: Server
    private let now: () -> Int
    private let open: (URL) -> Planner
    /// The one that was opened last, whether or not it had ended.
    @ObservationIgnored private var current: Origin?
    @ObservationIgnored private var opening: Task<Void, Never>?
    @ObservationIgnored private var making: Task<Void, any Error>?

    init(_ shelf: Shelf, published: Published, server: Server, now: @escaping () -> Int, open: @escaping (URL) -> Planner) {
        (self.shelf, self.published, self.server, self.now, self.open) = (shelf, published, server, now, open)
    }

    private var today: Int { day(of: now()) }

    /// Opens the timetable, and changes to a newer one that `update` has made unless the rider `isBusy` with this one. When
    /// the one on this phone has ended, it fetches another over what the phone is connected to. Call it again when that changes.
    func refresh(_ internet: Internet, isBusy: Bool) async {
        if case .ready = state, isBusy { return }
        await openNewest()
        if case .ready = state { return }
        if internet.changes > 0 { await replace(over: internet.connection) }
    }

    /// Asks a question. When the planner stops on it, the rider has to open the timetable again.
    func ask<Answer: Sendable>(_ planner: Planner, _ question: (Planner) async throws -> Answer) async throws -> Answer {
        do {
            return try await question(planner)
        } catch let why as PlannerError {
            if case .ready(let ours, _) = state, ours === planner { (state, current) = (.missing(.unusable), nil) }
            throw why
        }
    }

    /// Asks a question with nothing on the screen, or gives nil when there's no timetable for today.
    func glance<Answer: Sendable>(_ question: (Planner) async throws -> Answer) async -> Answer? {
        if case .ready(let planner, _) = state { return try? await ask(planner, question) }
        let planner = open(shelf.newest.file)
        defer { planner.close() }
        guard let opened = try? await planner.opened(), opened.lastDay >= today else { return nil }
        return try? await question(planner)
    }

    /// Whether the timetable ends within two weeks, which is no time to wait for a charger.
    var endsSoon: Bool { shelf.newest.origin.lastDay <= today + 14 }

    /// Gets a newer timetable if there is one, and never with mobile data. Without a server, that fetches about 100 MB.
    /// `refresh` opens it the next time that nobody is using the old one.
    func update() async throws { try await update(over: .quiet) { _ in } }

    /// Fetches a timetable in place of one that has ended.
    private func replace(over connection: Connection?) async {
        let day = shelf.newest.origin.lastDay, before = await published.loaded
        guard let connection else { return state = .offline(before) }
        state = connection == .free || allowed != nil ? .downloading(before, isFree: connection == .free) : .ended(day: day, before)
        do {
            try await update(over: connection) { [weak self] in self?.state = .downloading($0, isFree: connection == .free) }
            await openNewest()
            if case .ready = state { return }
            state = .missing(.unusable)
        } catch {
            // Something has changed, and whoever stopped this starts it again.
            if Task.isCancelled { return }
            switch error {
            case let asks as MobileDataError: state = .ended(day: day, asks.loaded)
            case is PlannerError: state = .missing(.unusable)
            default:
                // When the connection has just gone, iOS says so in a moment.
                if (try? await Task.sleep(for: .seconds(2))) != nil { state = .missing(.unanswered) }
            }
        }
    }

    /// Two at once would write over each other, so this waits for the last one.
    private func update(over connection: Connection, progress: @escaping @MainActor (Loaded) -> Void) async throws {
        let before = making
        let work = Task {
            _ = await before?.result
            try Task.checkCancellation()
            try await make(over: connection, progress)
        }
        making = work
        try await withTaskCancellationHandler { try await work.value } onCancel: { work.cancel() }
    }

    private func make(over connection: Connection, _ progress: @escaping @MainActor (Loaded) -> Void) async throws {
        if try await borrow(over: connection, progress) { return await published.clear() }
        try Task.checkCancellation()
        let version = try await published.newest(over: connection), (old, before) = shelf.newest
        if version.etag == before.etag || version.etag == refused { return }
        let made = shelf.folder.appending(path: "made")
        defer { try? FileManager.default.removeItem(at: made) }
        do {
            let have = try await published.fetch(version, over: connection, allowed: allowed, progress: progress)
            try createFolder()
            // It's all here, so nothing stops it any more. The one inside the app has the lines of works that have since ended.
            let within = shelf.within, time = now()
            let opened = try await Maker.make(published.file, have: have, to: made, lines: old == within ? [old] : [old, within], now: time)
            guard opened.isBetter(than: before, on: today) else { throw RefusedError(errorDescription: "it covers the wrong days, or too few places") }
            try keep(made, Origin(etag: version.etag, madeAt: time, lastDay: opened.lastDay, places: opened.places))
        } catch is RefusedError {
            refused = version.etag
        }
        await published.clear()
    }

    /// Takes the timetable that the server made, and says whether there's no need to ask PTV.
    private func borrow(over connection: Connection, _ progress: @escaping @MainActor (Loaded) -> Void) async throws -> Bool {
        let before = shelf.newest.origin, made = shelf.folder.appending(path: "made"), format = shelf.format
        guard let format, server.joined != nil else { return false }
        try createFolder()
        defer { try? FileManager.default.removeItem(at: made) }
        guard let etag = try await server.timetable(format: format, known: [before.etag, refused].compactMap(\.self), over: connection, allowed: allowed, to: made, progress: progress) else { return false }
        // PTV may have a newer one that the server couldn't use.
        if etag == before.etag { return !endsSoon }
        if etag == refused { return false }
        let planner = open(made), opened = try? await planner.opened()
        planner.close()
        // One that was made earlier came from an earlier file.
        guard let opened, opened.builtAt > before.madeAt, opened.isBetter(than: before, on: today) else {
            if opened != nil { refused = etag }
            return false
        }
        try keep(made, Origin(etag: etag, madeAt: opened.builtAt, lastDay: opened.lastDay, places: opened.places))
        return true
    }

    private func keep(_ made: URL, _ origin: Origin) throws {
        guard rename(made.path, shelf.pack.path) == 0 else { throw StuckError(errorDescription: "there’s nowhere to keep the timetable") }
        try Shelf.encoder.encode(origin).write(to: shelf.about, options: .atomic)
    }

    /// iOS copies this folder into backups unless told not to, and any phone can make its own.
    private func createFolder() throws {
        try FileManager.default.createDirectory(at: shelf.folder, withIntermediateDirectories: true)
        var folder = shelf.folder, values = URLResourceValues()
        values.isExcludedFromBackup = true
        try folder.setResourceValues(values)
    }

    /// Two at once would open the same timetable twice, so this waits for the last one, and nothing stops it.
    private func openNewest() async {
        let before = opening
        let work = Task {
            await before?.value
            await openNext()
        }
        opening = work
        await work.value
    }

    private func openNext() async {
        let (file, origin) = shelf.newest
        if origin == current {
            // It may have ended since it was opened.
            guard case .ready(let planner, let opened) = state, opened.lastDay < today else { return }
            state = .opening
            return planner.close()
        }
        current = origin
        let planner = open(file)
        guard let opened = try? await planner.opened() else {
            planner.close()
            guard file == shelf.pack else { return }
            // One from another version of the app doesn't open. The one inside this version does.
            try? FileManager.default.removeItem(at: shelf.pack)
            return await openNext()
        }
        if opened.lastDay < today { return planner.close() }
        if case .ready(let last, _) = state { last.close() }
        state = .ready(planner, opened)
    }

    /// A file of PTV's that no use could be made of, so that it's fetched only once.
    private var refused: String? {
        get { try? String(contentsOf: shelf.folder.appending(path: "refused"), encoding: .utf8) }
        set {
            try? createFolder()
            try? newValue?.write(to: shelf.folder.appending(path: "refused"), atomically: true, encoding: .utf8)
        }
    }
}

private extension Opened {
    /// PTV has published timetables that start next month, or leave out most of the state.
    func isBetter(than old: Origin, on day: Int) -> Bool {
        // Anything that covers today beats having none.
        firstDay...max(firstDay, lastDay) ~= day && (old.lastDay < day || (lastDay >= min(day + 7, old.lastDay) && places >= old.places / 2))
    }
}
