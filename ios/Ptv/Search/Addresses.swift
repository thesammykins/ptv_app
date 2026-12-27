import MapKit
import Observation

/// Victoria, and the towns across the river that its trains and coaches go to.
private let victoria = (south: -39.2, north: -33.9, west: 140.9, east: 150.1)

/// Asks Apple's maps for what the timetable doesn't have, such as addresses, from as much of the name as there is.
@MainActor @Observable final class Addresses: NSObject, MKLocalSearchCompleterDelegate {
    struct Answer: Hashable {
        /// What it's an answer to.
        let text: String
        /// The likeliest comes first, and nil means that nothing can look now.
        let found: [Address]?
    }

    private(set) var said: Answer?
    @ObservationIgnored private let maps = MKLocalSearchCompleter()

    override init() {
        super.init()
        maps.delegate = self
        maps.resultTypes = [.address, .pointOfInterest]
        // The timetable has the stops already.
        maps.pointOfInterestFilter = MKPointOfInterestFilter(excluding: [.publicTransport])
        maps.regionPriority = .required
    }

    /// There can be more of them than Apple gives, so the ones around `here` matter most.
    func look(for text: String, around here: Here?) {
        maps.region = MKCoordinateRegion(center: here?.spot ?? .init(latitude: -37.8183, longitude: 144.9671), latitudinalMeters: 60_000, longitudinalMeters: 60_000)
        maps.queryFragment = text
    }

    nonisolated func completerDidUpdateResults(_: MKLocalSearchCompleter) { MainActor.assumeIsolated { said = Answer(text: maps.queryFragment, found: maps.results.compactMap(Address.init)) } }

    nonisolated func completer(_: MKLocalSearchCompleter, didFailWithError why: any Error) {
        let isNowhere = (why as? MKError)?.code == .placemarkNotFound
        MainActor.assumeIsolated { said = Answer(text: maps.queryFragment, found: isNowhere ? [] : nil) }
    }
}

/// An address or another place that Apple's maps suggest. They don't say where it is until someone asks for its `place`.
struct Address: Hashable {
    let name: String
    /// Such as `Clifton Hill`, or `63 Gold St, Collingwood` for a shop.
    let detail: String
    /// Nil outside Victoria, or when they don't say.
    let suburb: String?
    private let said: MKLocalSearchCompletion

    /// Nil for one that's too far away for any trip to go to.
    init?(_ said: MKLocalSearchCompletion) {
        let whole = "\(said.title), \(said.subtitle)"
        // Such as `1 Spring St, Perth, WA, Australia`. Some places say no more than their street.
        if !whole.contains(/\b(VIC|NSW|SA|ACT)\b/), whole.contains(/,.*,/) { return nil }
        self.said = said
        name = said.title.replacing(/, VIC$/, with: "")
        detail = said.subtitle.replacing(/(^|,? )Australia$/, with: "").replacing(/,? VIC( \d{4})?$/, with: "")
        suburb = !whole.contains(/\bVIC\b/) ? nil : detail.isEmpty ? name : detail.components(separatedBy: ", ").last
    }

    /// Where it is, or nil when nothing can say.
    @MainActor func place() async -> Place? {
        guard let item = try? await MKLocalSearch(request: .init(completion: said)).start().mapItems.first else { return nil }
        let at = item.location.coordinate, suburb = suburb ?? item.addressRepresentations?.cityName ?? ""
        guard victoria.south...victoria.north ~= at.latitude, victoria.west...victoria.east ~= at.longitude else { return nil }
        return Place(id: "", name: name, suburb: suburb == name ? "" : suburb, railway: false, lat: at.latitude, lon: at.longitude)
    }
}
