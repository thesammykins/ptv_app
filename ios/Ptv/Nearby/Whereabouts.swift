import CoreLocation
import Observation

/// Where the rider is, while the app is open.
@MainActor @Observable final class Whereabouts: NSObject, CLLocationManagerDelegate {
    enum Leave { case unasked, given, refused }

    private(set) var leave = Leave.unasked
    /// Nil until the phone knows.
    private(set) var here: Here?
    private let manager = CLLocationManager()

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
        manager.distanceFilter = 20
    }

    /// Somewhere that the rider always is.
    init(at here: Here) {
        super.init()
        self.here = here
        leave = .given
    }

    func ask() { manager.requestWhenInUseAuthorization() }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        MainActor.assumeIsolated {
            leave = status == .notDetermined ? .unasked : status == .authorizedWhenInUse || status == .authorizedAlways ? .given : .refused
            if leave == .given { self.manager.startUpdatingLocation() }
        }
    }

    nonisolated func locationManager(_: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let last = locations.last?.coordinate else { return }
        MainActor.assumeIsolated { here = Here(lat: last.latitude, lon: last.longitude) }
    }

    nonisolated func locationManager(_: CLLocationManager, didFailWithError _: any Error) {}
}
