import CoreLocation

extension Here {
    var spot: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }

    /// In a straight line.
    func metres(to other: Here) -> Double { CLLocation(latitude: lat, longitude: lon).distance(from: CLLocation(latitude: other.lat, longitude: other.lon)) }
}

extension Place {
    var at: Here { Here(lat: lat, lon: lon) }
}
