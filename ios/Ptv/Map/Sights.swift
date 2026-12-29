import MapKit
import SwiftUI

/// What the map behind the sheet shows, besides every line and what's on them.
struct Sights: Equatable {
    /// A ride of a trip.
    struct Route: Equatable {
        let line: Line
        let path: [Here]
    }

    /// What it's about. The map only moves away from where the rider has put it once this changes.
    let about: String
    /// Every ride of a trip. The first is on top.
    var routes: [Route] = []
    /// Where the rider walks.
    var walks: [[Here]] = []
    /// The line that a screen is about.
    var line: Line?
    /// All of that line, and the rider's part of it.
    var track: Track?
    /// Whether the rider has said where they get off.
    var ends = false
    /// What the first and the last stop of the rider's part are called, where the map says so.
    var names: [String] = []
    /// The services that a screen is about, which all go by one vehicle.
    var rides: [RideKey] = []
    /// Where that was last seen.
    var seen: Seen?
    /// A line whose vehicles all matter.
    var only: Line?
    var rider: Here?
    /// Where a trip starts, unless that's where the rider is, and where it ends.
    var start: Place?
    var goal: Place?
    /// What has to fit on the map. Without any, the map stays where it is.
    var look: [Here]
    /// How much to show at least, in metres across. Any closer and the streets lose their names. Nil leaves the map as far in
    /// as it is, and moves it only when something isn't in sight.
    var least: Double? = 500

    /// Whether it's about one line or trip, and everything else steps back.
    var isPicky: Bool { line != nil || only != nil || !routes.isEmpty || !walks.isEmpty }
}

extension Here {
    var spot: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }

    /// In a straight line.
    func metres(to other: Here) -> Double { MKMapPoint(spot).distance(to: MKMapPoint(other.spot)) }
}

extension Place {
    var at: Here { Here(lat: lat, lon: lon) }
}

extension Seen {
    var spot: Here { Here(lat: lat, lon: lon) }

    /// PTV says where a vehicle was a minute or two ago. Any older than this and it could be anywhere.
    func isFresh(_ now: Int) -> Bool { now - at < 300 }
}
