import MapKit
import SwiftUI

/// What the map behind a screen shows.
struct Sights: Equatable {
    /// A line and its next vehicle, for a map of everything near the rider.
    struct Route: Equatable {
        let line: Line
        let whole: [Here]
        let seen: Seen?
    }

    /// The first is on top.
    var near: [Route] = []
    /// The line that a screen is about.
    var line: Line?
    /// All of the line, and the rider's part of it.
    var track: Track?
    /// Whether the rider has said where they get off.
    var ends = false
    /// Where the vehicle was last seen.
    var seen: Seen?
    var rider: Here?
    /// What has to fit on the map.
    var look: [Here]
    /// How much to show at least, in metres across. Any closer and the streets lose their names.
    var least = 500.0
}

/// The one map behind every screen. It takes up the whole screen, and what matters stays in the part that shows.
struct Ground: View {
    let sights: Sights?
    /// The space that other things cover.
    let covered: EdgeInsets
    @State private var camera = MapCameraPosition.region(.init(center: .init(latitude: -37.8183, longitude: 144.9671), latitudinalMeters: 6_000, longitudinalMeters: 6_000))

    var body: some View {
        Map(position: $camera, interactionModes: []) {
            if let sights {
                ForEach(sights.near.reversed(), id: \.line.id) { MapPolyline(coordinates: $0.whole.map(\.spot)).stroke($0.line.stroke.opacity(0.75), style: .init(lineWidth: 4, lineCap: .round, lineJoin: .round)) }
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
                if let rider = sights.rider {
                    Annotation("", coordinate: rider.spot) { Circle().fill(.blue).stroke(.white, lineWidth: 3).frame(width: 16, height: 16).shadow(radius: 2) }
                }
                ForEach(sights.near.reversed(), id: \.line.id) { route in if let seen = route.seen { Annotation("", coordinate: seen.spot.spot) { VehicleMark(line: route.line).frame(width: 30, height: 30) } } }
                if let line = sights.line, let seen = sights.seen { Annotation("", coordinate: seen.spot.spot) { VehicleMark(line: line).frame(width: 34, height: 34) } }
            }
        }
        .mapStyle(.standard(elevation: .flat, emphasis: .muted, pointsOfInterest: .excludingAll))
        .safeAreaPadding(covered)
        .allowsHitTesting(false)
        // Hiding a map leaves its suburbs and pins to be read out.
        .accessibilityRepresentation { EmptyView() }
        .onChange(of: sights?.look, initial: true) { before, look in
            guard let look, !look.isEmpty else { return }
            withAnimation(before == nil ? nil : .slow) { camera = .rect(around(look, least: sights?.least ?? 500)) }
        }
    }

    private func around(_ spots: [Here], least metres: Double) -> MKMapRect {
        let points = spots.map { MKMapPoint($0.spot) }, least = metres * MKMapPointsPerMeterAtLatitude(spots[0].lat)
        let (left, right) = (points.map(\.x).min()!, points.map(\.x).max()!), (top, bottom) = (points.map(\.y).min()!, points.map(\.y).max()!)
        let wide = max(least, (right - left) * 1.35), tall = max(least / 3, (bottom - top) * 1.6)
        return MKMapRect(x: (left + right - wide) / 2, y: (top + bottom - tall) / 2, width: wide, height: tall)
    }
}

extension Here {
    var spot: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }
}

/// A vehicle on a map or a list of stops.
struct VehicleMark: View {
    let line: Line

    var body: some View {
        Circle().fill(line.fill).stroke(Color.item, lineWidth: 3).overlay { line.kind.glyph.resizable().scaledToFit().padding(8).foregroundStyle(line.ink) }.accessibilityHidden(true)
    }
}

extension Seen {
    var spot: Here { Here(lat: lat, lon: lon) }

    /// PTV says where a vehicle was a minute or two ago. Any older than this and it could be anywhere.
    func isFresh(_ now: Int) -> Bool { now - at < 300 }

    /// Such as `Seen 1 min ago`.
    func ago(_ now: Int) -> String { now - at < 60 ? "Seen just now" : "Seen \((now - at) / 60) min ago" }
}
