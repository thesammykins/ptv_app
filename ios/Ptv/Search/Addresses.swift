import MapKit
import Observation

/// Victoria, and the towns across the river that its trains and coaches go to.
private let victoria = (south: -39.2, north: -33.9, west: 140.9, east: 150.1)

/// Asks Apple's maps for what the timetable doesn't have, such as addresses, from as much of the name as there is.
@MainActor @Observable final class Addresses: NSObject, MKLocalSearchCompleterDelegate {
    /// The last answer and what it's an answer to. The likeliest comes first, and nil means that nothing can look now.
    private(set) var said: (text: String, found: [MKLocalSearchCompletion]?)?
    @ObservationIgnored private let maps = MKLocalSearchCompleter()

    override init() {
        super.init()
        maps.delegate = self
        maps.resultTypes = [.address, .pointOfInterest]
        maps.region = MKCoordinateRegion(center: .init(latitude: -37.8183, longitude: 144.9671), latitudinalMeters: 300_000, longitudinalMeters: 300_000)
        maps.regionPriority = .required
    }

    func look(for text: String) { maps.queryFragment = text }

    nonisolated func completerDidUpdateResults(_: MKLocalSearchCompleter) { MainActor.assumeIsolated { said = (maps.queryFragment, Array(maps.results.prefix(5))) } }

    nonisolated func completer(_: MKLocalSearchCompleter, didFailWithError why: any Error) {
        let isNowhere = (why as? MKError)?.code == .placemarkNotFound
        MainActor.assumeIsolated { said = (maps.queryFragment, isNowhere ? [] : nil) }
    }
}

extension MKLocalSearchCompletion {
    /// Such as `Clifton Hill VIC 3068`. Every place here is in the same country.
    var detail: String { subtitle.replacing(/,? ?Australia$/, with: "") }

    /// Where it is, such as `120 Gold St` in `Clifton Hill`, or nil when nothing can say.
    @MainActor func place() async -> Place? {
        guard let item = try? await MKLocalSearch(request: .init(completion: self)).start().mapItems.first else { return nil }
        let at = item.location.coordinate, suburb = item.addressRepresentations?.cityName ?? ""
        guard victoria.south...victoria.north ~= at.latitude, victoria.west...victoria.east ~= at.longitude else { return nil }
        return Place(id: "", name: title, suburb: suburb == title ? "" : suburb, railway: false, lat: at.latitude, lon: at.longitude)
    }
}
