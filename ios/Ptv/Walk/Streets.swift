import MapKit
import Observation

/// A walk along the street, as Apple's maps have it.
struct Footpath: Hashable {
    let seconds: Int
    let path: [Here]
    let turns: [Turn]
}

/// Asks Apple's maps how to walk along the street, and remembers what they say for as long as the app is open.
@MainActor @Observable final class Streets {
    /// What there is for each walk, or nil when nobody knows a way.
    private var known: [(foot: Foot, path: Footpath?)] = []
    @ObservationIgnored private var asking: Set<Foot> = []
    /// Apple answers about 50 questions a minute and refuses the rest. Nothing is asked before this.
    @ObservationIgnored private var quiet = Date.distantPast
    private let internet: Internet

    init(_ internet: Internet) { self.internet = internet }

    /// What's known about a walk now. One from close to where another starts is the same walk, or each step that the rider takes would make a new one.
    func path(_ foot: Foot) -> Footpath? { said(foot)?.path }

    /// What's known about each of these once there's an answer for all of them, or once the time is up.
    func paths(_ feet: [Foot], by end: Date) async -> [Foot: Footpath] {
        feet.forEach(ask)
        while feet.contains(where: asking.contains), .now < end, !Task.isCancelled { try? await Task.sleep(for: .milliseconds(50)) }
        return Dictionary(uniqueKeysWithValues: Set(feet).compactMap { foot in path(foot).map { (foot, $0) } })
    }

    /// An answer whose walks take as long as Apple's maps say. Each new answer can have walks that the last one didn't, so
    /// this asks again until one has none, or until this many seconds after the first.
    func settled<Answer>(within seconds: Double, feet: (Answer) -> [Foot], ask: ([Walked]) async throws -> Answer) async throws -> Answer {
        var answer = try await ask([]), walked: [Walked] = [], asked: Set<Foot> = []
        let end = Date.now + seconds
        while .now < end {
            let new = Set(feet(answer)).subtracting(asked), found = await paths(Array(new), by: end)
            if found.isEmpty { break }
            asked.formUnion(new)
            walked += found.map { Walked(from: $0.from, to: $0.to, seconds: $1.seconds) }
            answer = try await ask(walked)
        }
        return answer
    }

    private func said(_ foot: Foot) -> (foot: Foot, path: Footpath?)? { known.first { $0.foot.isLike(foot) } }

    private func ask(_ foot: Foot) {
        if said(foot) != nil || asking.contains(foot) || .now < quiet || internet.connection == nil { return }
        asking.insert(foot)
        Task {
            defer { asking.remove(foot) }
            let question = MKDirections.Request()
            question.source = MKMapItem(location: foot.start.location, address: nil)
            question.destination = MKMapItem(location: foot.end.location, address: nil)
            question.transportType = .walking
            do {
                known.append((foot, try await MKDirections(request: question).calculate().routes.first.map(Footpath.init)))
            } catch MKError.directionsNotFound {
                known.append((foot, nil))
            } catch MKError.loadingThrottled {
                quiet = .now + 20
            } catch {}
        }
    }
}

private extension Foot {
    /// Whether it's between the same stops, and the rider's own end is within about 20 metres.
    func isLike(_ other: Foot) -> Bool { from == other.from && to == other.to && start.isAt(other.start) && end.isAt(other.end) }
}

private extension Here {
    func isAt(_ other: Here) -> Bool { abs(lat - other.lat) < 0.0002 && abs(lon - other.lon) < 0.00025 }

    var location: CLLocation { CLLocation(latitude: lat, longitude: lon) }
}

private extension Footpath {
    init(_ route: MKRoute) {
        var at = [CLLocationCoordinate2D](repeating: .init(), count: route.polyline.pointCount)
        route.polyline.getCoordinates(&at, range: NSRange(location: 0, length: at.count))
        var metres = 0.0
        // A step's distance is what the rider walks before it.
        let turns = route.steps.map { step in
            metres += step.distance
            return Turn(said: step.instructions, at: metres)
        }
        self.init(seconds: Int(route.expectedTravelTime.rounded(.up)), path: at.map { Here(lat: $0.latitude, lon: $0.longitude) }, turns: turns)
    }
}

extension Footpath {
    /// How far along it someone here is, in metres, and which point of `path` comes next. Nil when they're nowhere near it.
    func place(of here: Here) -> (metres: Double, next: Int)? {
        let me = MKMapPoint(here.spot), points = path.map { MKMapPoint($0.spot) }, scale = MKMapPointsPerMeterAtLatitude(here.lat)
        var gone = 0.0, best: (away: Double, metres: Double, next: Int)?
        for (i, (a, b)) in zip(points, points.dropFirst()).enumerated() {
            let (dx, dy) = (b.x - a.x, b.y - a.y), long = hypot(dx, dy)
            let part = long == 0 ? 0 : min(1, max(0, ((me.x - a.x) * dx + (me.y - a.y) * dy) / (long * long)))
            let away = hypot(a.x + dx * part - me.x, a.y + dy * part - me.y) / scale
            if best == nil || away < best!.away { best = (away, (gone + long * part) / scale, i + 1) }
            gone += long
        }
        return best.flatMap { $0.away < 60 ? ($0.metres, $0.next) : nil }
    }
}
