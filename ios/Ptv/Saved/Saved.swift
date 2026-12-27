import Foundation
import Observation

/// Home and work, which riders go to more than anywhere else.
enum Tag: String, Codable, CaseIterable {
    case home, work

    var name: String { rawValue.upperFirst }
    var symbol: String { self == .home ? "house" : "briefcase" }
}

/// A place that the rider wants to get to in one tap. It goes by its own name without a `tag`.
struct SavedPlace: Codable, Hashable {
    let tag: Tag?
    let place: Place

    var name: String { tag?.name ?? stopName(place.name) }

    /// Its suburb, after its own name when that isn't already said.
    var detail: String { [tag == nil ? "" : stopName(place.name), place.suburb].filter { !$0.isEmpty }.joined(separator: ", ") }
}

/// The rider's saved places, which are home, then work, then the others as they were saved, and the few they went to last.
/// They outlive a timetable, because a stop has PTV's own number.
@MainActor @Observable final class Saved {
    private(set) var places: [SavedPlace]
    /// Newest first.
    private(set) var recent: [Place]
    private let kept: UserDefaults

    init(_ kept: UserDefaults) {
        self.kept = kept
        places = Self.read(kept, "saved") ?? []
        recent = Self.read(kept, "recent") ?? []
    }

    func find(_ place: Place) -> SavedPlace? { places.first { $0.place.isSame(place) } }

    /// What the rider calls it.
    func name(of place: Place) -> String { find(place)?.name ?? stopName(place.name) }

    /// What it looks like in a list.
    func symbol(of place: Place) -> String {
        if let saved = find(place) { return saved.tag?.symbol ?? "star" }
        return place.id.isEmpty ? "mappin.and.ellipse" : place.railway ? "tram" : "signpost.right"
    }

    /// There's one home and one work, so this takes the place of the last one.
    func save(_ place: Place, as tag: Tag?) {
        let others = places.filter { !$0.place.isSame(place) && (tag == nil || $0.tag != tag) }, all = others + [SavedPlace(tag: tag, place: place)]
        keep(Tag.allCases.flatMap { tag in all.filter { $0.tag == tag } } + all.filter { $0.tag == nil })
    }

    func remove(_ place: Place) { keep(places.filter { !$0.place.isSame(place) }) }

    func went(to place: Place) {
        // A saved place has a row of its own.
        if find(place) != nil { return }
        recent = Array(([place] + recent.filter { !$0.isSame(place) }).prefix(5))
        write(recent, "recent")
    }

    private func keep(_ all: [SavedPlace]) {
        places = all
        write(all, "saved")
    }

    private func write(_ value: some Encodable, _ name: String) { kept.set(try? JSONEncoder().encode(value), forKey: name) }

    private static func read<Value: Decodable>(_ kept: UserDefaults, _ name: String) -> Value? { kept.data(forKey: name).flatMap { try? JSONDecoder().decode(Value.self, from: $0) } }
}
