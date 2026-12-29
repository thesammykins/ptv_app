import MapKit
import Observation

/// One service, as the map or a list has it.
struct Service: Hashable {
    let line: Line
    let toward: String
    /// All of its trip.
    let ride: RideKey
}

/// What tells one service from every other.
struct Run: Hashable {
    let trip: Int
    let day: Int
}

extension RideKey {
    var run: Run { Run(trip: trip, day: day) }

    /// All of the trip that this is part of. `off` has to be its last stop.
    var whole: RideKey { RideKey(trip: trip, day: day, on: 0, off: off, stay: false) }

    /// Part of it, from one of its stops to another.
    func part(_ on: Int, _ off: Int) -> RideKey { RideKey(trip: trip, day: day, on: self.on + on, off: self.on + off, stay: stay) }
}

extension Line {
    /// Whether riders would call both the same. PTV can have several routes for one line.
    func isSame(_ other: Line) -> Bool { kind == other.kind && name == other.name && replaces == other.replaces }
}

/// A service whose vehicle PTV has seen.
struct Spotted: Hashable {
    let service: Service
    let at: Here
    /// When it was there.
    let seen: Int
    /// Which way it goes, in degrees clockwise from north.
    let bearing: Int?

    /// Whether it could be somewhere else by now.
    func isOld(_ now: Int) -> Bool { now - seen > 180 }

    /// Such as `Seen 4 min ago`, once that matters.
    func age(_ now: Int) -> String? { isOld(now) ? "Seen \((now - seen) / 60) min ago" : nil }
}

/// Every line, and what's running on them.
@MainActor @Observable final class City {
    /// Every train and tram line.
    private(set) var lines: [Ribbon] = []
    /// The bus lines around what the map shows.
    private(set) var buses: [Ribbon] = []
    private(set) var spotted: [Run: Spotted] = [:]
    /// Where to look for buses, or nil when the map is too far out for them.
    private(set) var area: Area?
    @ObservationIgnored private var planner: ObjectIdentifier?
    /// Where `buses` are.
    @ObservationIgnored private var drawn: Area?

    /// Takes in what the map shows now. It looks well around that, so that a small move needs nothing new.
    func look(at shown: MKMapRect, isClose: Bool) {
        if !isClose { return area = nil }
        if let area, area.has(shown) { return }
        area = Area(shown.insetBy(dx: -shown.width * 0.4, dy: -shown.height * 0.25))
    }

    /// What's on a line now, with what goes the same way together.
    func running(on line: Line) -> [Service] { spotted.values.map(\.service).filter { $0.line.isSame(line) }.sorted { ($0.toward, $0.ride.trip) < ($1.toward, $1.ride.trip) } }

    /// Keeps up with it until it's stopped. The vehicles on the bus lines with these IDs count wherever they are.
    func watch(_ parts: Parts, _ planner: Planner, always: [String]) async {
        if self.planner != ObjectIdentifier(planner) { (self.planner, lines, buses, drawn, spotted) = (ObjectIdentifier(planner), [], [], nil, [:]) }
        if lines.isEmpty, let found = try? await parts.timetables.ask(planner, { try await $0.lines() }) { lines = await Self.ribbons(found) }
        if let area, area != drawn, let found = try? await parts.timetables.ask(planner, { try await $0.lines(in: area) }) { (buses, drawn) = (await Self.ribbons(found), area) }
        if !parts.hasLiveTimes { return spotted = [:] }
        while !Task.isCancelled {
            if let found = try? await parts.timetables.ask(planner, { try await $0.moving(now: parts.now(), area: area, lines: always) }), !Task.isCancelled { take(found, parts.now()) }
            try? await Task.sleep(for: .seconds(30))
        }
    }

    private func take(_ found: Vehicles, _ now: Int) {
        // With no internet there's nothing to hear, and what was there a minute ago is better than an empty map.
        if found.vehicles.isEmpty { return spotted = spotted.filter { now - $0.value.seen < 600 } }
        spotted = Dictionary(found.vehicles.map { ($0.ride.run, Spotted(service: Service(line: found.lines[$0.line], toward: $0.toward, ride: $0.ride), at: Here(lat: $0.lat, lon: $0.lon), seen: $0.at, bearing: $0.bearing)) }) { $1 }
    }

    /// Away from the main thread, because there are thousands of corners.
    @concurrent private nonisolated static func ribbons(_ all: [Drawn]) async -> [Ribbon] { all.map(Ribbon.init) }
}

private extension Area {
    init(_ rect: MKMapRect) {
        let (a, b) = (MKMapPoint(x: rect.minX, y: rect.maxY).coordinate, MKMapPoint(x: rect.maxX, y: rect.minY).coordinate)
        self.init(south: a.latitude, west: a.longitude, north: b.latitude, east: b.longitude)
    }

    func has(_ rect: MKMapRect) -> Bool {
        let other = Area(rect)
        return other.south >= south && other.west >= west && other.north <= north && other.east <= east
    }
}
