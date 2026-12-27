import MapKit
import SwiftUI

/// What the map behind the sheet shows.
struct Sights: Equatable {
    /// A line or a ride, and its next vehicle.
    struct Route: Equatable {
        let line: Line
        let path: [Here]
        var seen: Seen?
    }

    /// What it's about. The map only moves away from where the rider has put it once this changes.
    let about: String
    /// Every line near the rider, or every ride of a trip. The first is on top.
    var routes: [Route] = []
    /// Where the rider walks.
    var walks: [[Here]] = []
    /// The line that a screen is about.
    var line: Line?
    /// All of that line, and the rider's part of it.
    var track: Track?
    /// Whether the rider has said where they get off.
    var ends = false
    /// Where its vehicle was last seen.
    var seen: Seen?
    var rider: Here?
    /// Where a trip starts, unless that's where the rider is, and where it ends.
    var start: Place?
    var goal: Place?
    /// What has to fit on the map.
    var look: [Here]
    /// How much to show at least, in metres across. Any closer and the streets lose their names.
    var least = 500.0
}

/// The map that everything else is on. It takes up the whole screen, and what matters stays in the part that shows.
struct Ground: View {
    let sights: Sights?
    /// The space that other things cover.
    let covered: EdgeInsets
    /// Goes up when the rider wants to see what it's about again.
    let aims: Int
    @Environment(\.accessibilityReduceMotion) private var isStill
    @State private var camera = MapCameraPosition.region(.init(center: .init(latitude: -37.8183, longitude: 144.9671), latitudinalMeters: 6_000, longitudinalMeters: 6_000))

    var body: some View {
        Map(position: $camera) {
            if let sights {
                let below = sights.routes.indices.reversed()
                ForEach(below, id: \.self) { i in
                    let route = sights.routes[i]
                    MapPolyline(coordinates: route.path.map(\.spot)).stroke(route.line.stroke.opacity(0.8), style: .init(lineWidth: 4, lineCap: .round, lineJoin: .round))
                }
                if let line = sights.line, let track = sights.track {
                    MapPolyline(coordinates: track.whole.map(\.spot)).stroke(line.stroke.opacity(0.35), style: .init(lineWidth: 5, lineCap: .round, lineJoin: .round))
                    MapPolyline(coordinates: track.ride.map(\.spot)).stroke(line.stroke, style: .init(lineWidth: 7, lineCap: .round, lineJoin: .round))
                    ForEach(Array(track.stops.enumerated()), id: \.offset) { i, stop in
                        let end = sights.ends && i == track.stops.count - 1
                        Annotation("", coordinate: stop.spot) {
                            Circle().fill(end ? Color.primary : .item).stroke(end ? Color.item : line.stroke, lineWidth: 2).frame(width: end ? 13 : i == 0 ? 11 : 6, height: end ? 13 : i == 0 ? 11 : 6)
                        }
                    }
                }
                ForEach(sights.walks.indices, id: \.self) { i in
                    MapPolyline(coordinates: sights.walks[i].map(\.spot)).stroke(.blue, style: .init(lineWidth: 3.5, lineCap: .round, lineJoin: .round, dash: [0.1, 7]))
                }
                if let start = sights.start { Annotation("", coordinate: start.at.spot) { Circle().fill(Color.item).stroke(Color.primary, lineWidth: 3).frame(width: 13, height: 13) } }
                if let goal = sights.goal { Marker(stopName(goal.name), coordinate: goal.at.spot) }
                if let rider = sights.rider {
                    Annotation("", coordinate: rider.spot) { Circle().fill(.blue).stroke(.white, lineWidth: 3).frame(width: 18, height: 18).shadow(radius: 2) }
                }
                ForEach(below, id: \.self) { i in
                    let route = sights.routes[i]
                    if let seen = route.seen { Annotation("", coordinate: seen.spot.spot) { VehicleMark(line: route.line).frame(width: 30, height: 30) } }
                }
                if let line = sights.line, let seen = sights.seen { Annotation("", coordinate: seen.spot.spot) { VehicleMark(line: line).frame(width: 34, height: 34) } }
            }
        }
        .mapStyle(.standard(elevation: .realistic, pointsOfInterest: .excludingAll)).mapControlVisibility(.hidden)
        .safeAreaPadding(covered)
        // The sheet says all of this in words, and a map's suburbs and pins would come before it.
        .accessibilityRepresentation { EmptyView() }
        .onChange(of: sights, initial: true) { old, new in if old == nil || old?.about != new?.about || old?.look != new?.look && !camera.positionedByUser { aim(isFirst: old?.look == nil) } }
        .onChange(of: covered) { if !camera.positionedByUser { aim() } }
        .onChange(of: aims) { aim() }
    }

    private func aim(isFirst: Bool = false) {
        guard let sights, !sights.look.isEmpty else { return }
        withAnimation(isFirst || isStill ? nil : .smooth(duration: 0.6)) { camera = .rect(around(sights.look, least: sights.least)) }
    }

    private func around(_ spots: [Here], least metres: Double) -> MKMapRect {
        let points = spots.map { MKMapPoint($0.spot) }, least = metres * MKMapPointsPerMeterAtLatitude(spots[0].lat)
        let (left, right) = (points.map(\.x).min()!, points.map(\.x).max()!), (top, bottom) = (points.map(\.y).min()!, points.map(\.y).max()!)
        let wide = max(least, (right - left) * 1.6), tall = max(least / 2, (bottom - top) * 1.6)
        return MKMapRect(x: (left + right - wide) / 2, y: (top + bottom - tall) / 2, width: wide, height: tall)
    }
}

extension Here {
    var spot: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }

    /// In a straight line.
    func metres(to other: Here) -> Double { MKMapPoint(spot).distance(to: MKMapPoint(other.spot)) }
}

extension Place {
    var at: Here { Here(lat: lat, lon: lon) }
}

/// A vehicle on a map or a list of stops.
struct VehicleMark: View {
    let line: Line

    var body: some View {
        Circle().fill(line.coat).stroke(Color.item, lineWidth: 3).overlay { line.kind.glyph.resizable().scaledToFit().padding(8).foregroundStyle(line.coatInk) }.accessibilityHidden(true)
    }
}

extension Seen {
    var spot: Here { Here(lat: lat, lon: lon) }

    /// PTV says where a vehicle was a minute or two ago. Any older than this and it could be anywhere.
    func isFresh(_ now: Int) -> Bool { now - at < 300 }
}
