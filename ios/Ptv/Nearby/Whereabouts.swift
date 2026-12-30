import CoreLocation
import Foundation
import Observation

/// Where the rider is, while the app is open. During a trip it goes on after that, because iOS then lets the app go on too.
@MainActor @Observable final class Whereabouts: NSObject, CLLocationManagerDelegate {
    enum Leave { case unasked, given, refused }

    private(set) var leave = Leave.unasked
    /// Nil until the phone knows.
    private(set) var here: Here?
    /// The same after every few steps, for a map that goes along with them.
    private(set) var close: Here?
    /// The same as the phone knows it each second, for as long as that's `isExact`.
    @ObservationIgnored private(set) var exact: (here: Here, at: Date)?
    private let manager = CLLocationManager()
    /// Whether to go on while the app is out of sight.
    var goesOn = false { didSet { if goesOn != oldValue { tune() } } }
    /// Whether the app is in sight. When it isn't, nobody needs to know exactly.
    var isSeen = true { didSet { if isSeen != oldValue { tune() } } }

    /// Whether the app says each turn of a walk, which takes knowing exactly also while it's out of sight.
    var isExact = false { didSet { if isExact != oldValue { tune() } } }

    override init() {
        super.init()
        manager.delegate = self
        tune()
    }

    /// Somewhere that the rider always is.
    init(at here: Here) {
        super.init()
        (self.here, close) = (here, here)
        leave = .given
    }

    /// iOS stops an app that asks for less than this in the background, or only for longer moves.
    private func tune() {
        manager.allowsBackgroundLocationUpdates = goesOn
        manager.pausesLocationUpdatesAutomatically = !goesOn
        manager.desiredAccuracy = isSeen || isExact ? kCLLocationAccuracyNearestTenMeters : kCLLocationAccuracyHundredMeters
        manager.distanceFilter = goesOn ? kCLDistanceFilterNone : Self.move
    }

    /// How far the rider has to move before it matters, in metres.
    private static let move = 20.0
    private static let step = 3.0

    func ask() { manager.requestWhenInUseAuthorization() }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        MainActor.assumeIsolated {
            leave = status == .notDetermined ? .unasked : status == .authorizedWhenInUse || status == .authorizedAlways ? .given : .refused
            if leave == .given { self.manager.startUpdatingLocation() }
        }
    }

    nonisolated func locationManager(_: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let last = locations.last else { return }
        MainActor.assumeIsolated {
            let next = Here(lat: last.coordinate.latitude, lon: last.coordinate.longitude)
            exact = (next, last.timestamp)
            if !isSeen { return }
            if here.map({ $0.metres(to: next) >= Self.move }) ?? true { here = next }
            if close.map({ $0.metres(to: next) >= Self.step }) ?? true { close = next }
        }
    }

    nonisolated func locationManager(_: CLLocationManager, didFailWithError _: any Error) {}
}
