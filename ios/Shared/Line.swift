/// A line, as the planner gives it. It matches the type in `blood/bridge`.
struct Line: Codable, Hashable, Identifiable {
    let id: String
    let name: String
    let kind: Kind
    /// Whether it's the bus that stands in for the trains of this name.
    let replaces: Bool
    /// The `id` of the line that it is, or that it stands in for. It stays the same from one timetable to the next.
    let trains: String
    /// Whether its notices come with the live times. The others need the second key.
    let live: Bool
    /// `0xRRGGBB`, when PTV gives it one.
    let colour: Int?
}

/// What riders call it. The buses that stand in for a train are buses.
enum Kind: String, Codable {
    case train, tram, bus, coach

    var word: String { rawValue }
}
