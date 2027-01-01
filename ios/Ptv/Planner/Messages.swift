// These match the types in `blood/bridge`. Times are Unix time, and are when things are really expected to happen.

/// One question. Exactly one field is set.
struct Question: Encodable {
    var find: Find?
    var suburbs: Suburbs?
    var near: Near?
    var calls: RideKey?
    var board: Board?
    var plan: Plan?
    var follow: Follow?
    var track: Rides?
    var seen: Rides?
    var line: LineAt?
    var watch: Watch?
    var works: Works?
    var lines: Lines?
    var moving: Moving?
    var doing: Doing?
    var boarding: Boarding?
}

/// One step of making a timetable. Exactly one field is set.
struct MakerStep: Encodable {
    var wanted: Wanted?
    var make: Make?
}

struct Wanted: Encodable {
    let file: String
    let bytes: Int
    let have: [Piece]
}

struct Pieces: Decodable {
    let pieces: [Piece]
}

/// Some of a file's bytes, up to but not including `to`.
struct Piece: Codable, Hashable {
    let from: Int
    let to: Int
}

struct Make: Encodable {
    let file: String
    let have: [Piece]
    let to: String
    let lines: [String]
    let now: Int
}

struct Refused: Decodable {
    let error: String
}

struct Stuck: Decodable {
    let stuck: String
}

/// The timetable's days are counted from 1 January 1970.
struct Opened: Codable, Hashable {
    let firstDay: Int
    let lastDay: Int
    let builtAt: Int
    let places: Int
}

struct Find: Encodable {
    let text: String
    let here: Here?
}

struct Suburbs: Encodable {
    let names: [String]
}

/// The middle of the stops in each suburb, or nil for one with none.
struct Middles: Decodable {
    let at: [Here?]
}

struct Matches: Decodable, Hashable {
    /// Whether the words can only mean the one place.
    let sure: Bool
    let places: [Place]
}

struct Place: Codable, Hashable, Identifiable {
    /// PTV's own stop number, which stays the same from one timetable to the next, or empty for an address.
    let id: String
    let name: String
    /// Empty outside Victoria.
    let suburb: String
    let railway: Bool
    let lat: Double
    let lon: Double

    /// Where it is, for an address. The planner knows where its own places are.
    var spot: Here? { id.isEmpty ? Here(lat: lat, lon: lon) : nil }

    /// Tells it apart from other places in a list.
    var key: String { id.isEmpty ? "\(lat),\(lon) \(name)" : id }

    func isSame(_ other: Place?) -> Bool { other.map { id == $0.id && (!id.isEmpty || (lat == $0.lat && lon == $0.lon)) } ?? false }
}

/// Why a rider can't catch something.
enum Gone: String, Codable {
    case no = ""
    case cancelled
    /// It won't stop where the rider needs it to.
    case passes
    /// It stops where the rider is, and nowhere after.
    case ends
    /// Buses run instead on part of the way.
    case suspended
}

/// One ride on one service. Every timetable numbers its trips differently, so don't save this.
struct RideKey: Codable, Hashable {
    let trip: Int
    let day: Int
    let on: Int
    let off: Int
    let stay: Bool
}

struct Near: Encodable {
    let lat: Double
    let lon: Double
    let now: Int
}

struct Nearby: Codable {
    /// Where the rider is, or empty a long way from any stop and outside Victoria.
    let suburb: String
    let lines: [NearbyLine]
}

struct NearbyLine: Codable, Hashable {
    let line: Line
    let ways: [Way]
    let notices: [Notice]

    /// The way that goes in this `direction`, or the first when nothing does.
    func way(_ direction: Int?) -> Way? { ways.first { $0.direction == direction } ?? ways.first }

    /// The way after this one.
    func turned(_ way: Way?) -> Way { ways[((ways.firstIndex { $0 == way } ?? -1) + 1) % ways.count] }
}

/// The line with this ID, from the closest of its stops wherever the rider is.
struct LineAt: Encodable {
    let id: String
    let lat: Double
    let lon: Double
    let now: Int
}

/// The IDs of lines to look for trouble on.
struct Watch: Encodable {
    let lines: [String]
    let now: Int
}

/// The IDs of lines whose trains buses may replace, from the day `first` on.
struct Works: Encodable {
    let lines: [String]
    let first: Int
}

struct AllReplaced: Decodable {
    let days: [Replaced]
}

/// A `day` when buses replace trains on part of a `line`, counted from 1 January 1970.
struct Replaced: Decodable, Hashable {
    let line: String
    let day: Int
    /// When the first bus leaves and the last gets in.
    let from: Int
    let until: Int
    /// The stations at the ends of that part, or none when nobody can say.
    let ends: [String]
}

/// One direction of a line, from the closest stop.
struct Way: Codable, Hashable {
    /// Tells a line's two ways apart, whichever of them have anything soon.
    let direction: Int
    let stop: String
    let metres: Int
    /// Every bus at each of a few times when these are replacement buses, because several leave together.
    var next: [Due]
    /// The street that replacement buses leave from, or empty when nobody knows.
    let street: String
    /// Where replacement buses go, the closest first.
    let ends: [String]
    /// Where the buses that suddenly replace trains go, or empty. They have no times, so `next` is empty.
    let bus: String
}

struct Due: Codable, Hashable {
    let toward: String
    let platform: String
    let at: Int
    /// Seconds late, or nil when only the timetable is known.
    var late: Int?
    let gone: Gone
    /// From here to the end of its run.
    let ride: RideKey
}

struct Calls: Decodable {
    let calls: [Call]
}

struct Call: Codable, Hashable {
    let name: String
    let at: Int
    /// Whether it won't stop here today.
    let passes: Bool
    /// The stations just before it where the trains stop and this replacement bus doesn't.
    let misses: [String]
}

struct Board: Encodable {
    let ride: RideKey
    let here: Here?
    let now: Int
    /// How long a map says that the walk in the last answer takes.
    let walked: Int?
    var stepFree = false

    private enum CodingKeys: String, CodingKey { case ride, here, now, walked, stepFree = "step_free" }
}

/// The trip on a service that the rider picked from a line, and `to` is where they get off.
struct Boarded: Decodable, Hashable {
    let trip: Trip
    let to: Place
    let unknown: String?
}

/// From a place by ID or from `here`, and to one by ID or to `there`. One of `leave` and `arrive` is set.
struct Plan: Encodable, Hashable {
    var from = ""
    var here: Here?
    var to = ""
    var there: Here?
    var leave: Int?
    var arrive: Int?
    var now: Int
    var shared = false
    /// The numbers of buses that trips between these ends have used before, which only `Glance` needs.
    var also: [String] = []
    var walked: [Walked] = []
    var stepFree = false

    private enum CodingKeys: String, CodingKey { case from, here, to, there, leave, arrive, now, shared, also, walked, stepFree = "step_free" }
}

/// How long a map says that a walk takes, by the stops that its `Foot` gave.
struct Walked: Encodable, Hashable {
    let from: Int?
    let to: Int?
    let seconds: Int
}

/// The part of a walk that's along the street, for a map to be asked about. `from` and `to` are stops, or nil where the
/// rider starts or where they're going.
struct Foot: Codable, Hashable {
    let from: Int?
    let to: Int?
    let start: Here
    let end: Here
}

struct Here: Codable, Hashable {
    let lat: Double
    let lon: Double
}

/// Rides that the rider makes without getting off.
struct Rides: Encodable {
    let rides: [RideKey]
}

/// Where rides go on a map.
struct Track: Decodable, Hashable {
    /// All of the line that the service follows.
    let whole: [Here]
    /// The part from where the rider gets on to where they get off.
    let ride: [Here]
    /// Each stop on the way.
    let stops: [Here]
}

struct Sighting: Decodable {
    let seen: Seen?
}

/// Where the vehicle was `at` one moment, usually a minute or two ago.
struct Seen: Decodable, Hashable {
    let lat: Double
    let lon: Double
    let at: Int
}

/// Part of the ground.
struct Area: Encodable, Hashable {
    let south: Double
    let west: Double
    let north: Double
    let east: Double
}

/// The bus lines in an area, or every train and tram line without one.
struct Lines: Encodable {
    let area: Area?
}

struct AllDrawn: Decodable {
    let lines: [Drawn]
}

/// A line on a map of all of them.
struct Drawn: Decodable, Hashable {
    let line: Line
    /// Each goes from corner to corner, with three numbers for each: latitude and longitude in hundred-thousandths of a
    /// degree, then how far to the right to draw the line in tenths of its width. After the first corner, each number is how
    /// much more it is than the last corner's.
    let strokes: [[Int]]
}

/// The trains and trams on their way, with the buses in an area and those on some lines wherever they are.
struct Moving: Encodable {
    let now: Int
    let area: Area?
    let lines: [String]
}

struct Vehicles: Decodable, Hashable {
    let lines: [Line]
    let vehicles: [Vehicle]
}

struct Vehicle: Decodable, Hashable {
    /// Which of `Vehicles.lines`.
    let line: Int
    let toward: String
    /// What's painted on it, or empty.
    let number: String
    let lat: Double
    let lon: Double
    /// When PTV last saw it there.
    let at: Int
    /// Degrees clockwise from north.
    let bearing: Int?
    /// All of its trip.
    let ride: RideKey
}

/// Where these vehicles stop next.
struct Doing: Encodable {
    let rides: [RideKey]
    let now: Int
}

struct Done: Decodable {
    /// In the order of `Doing.rides`, with nil for one that has finished.
    let next: [NextStop?]
}

struct NextStop: Decodable, Hashable {
    let stop: String
    let at: Int
}

/// A vehicle that the rider tapped, wherever they are.
struct Boarding: Encodable {
    let ride: RideKey
    let here: Here?
    let now: Int
}

struct Boardable: Decodable, Hashable {
    let line: Line
    let toward: String
    /// Every stop on its trip.
    let calls: [Call]
    /// The first of them that it hasn't left. It's as many as there are when it has finished.
    let next: Int
    /// The closest of them to the rider, when it's near enough to walk.
    let mine: Int?
    /// Everything that leaves there on the line, the same way.
    let way: Way?
}

/// The best trip comes first, after the one on the buses that suddenly replace trains. `lost` has the trips that live news rules out.
struct Trips: Codable, Hashable {
    var trips: [Trip]
    let bused: Bused?
    let lost: [Lost]
    /// "from" or "to" for an end that's more than half an hour's walk from any stop.
    let far: String
    /// Nil only for older answers. Empty means the returned trips need no consent.
    var unknown: String? = nil

    var feet: [Foot] { (trips + [bused?.first].compactMap(\.self)).flatMap(\.feet) }
}

struct Trip: Codable, Hashable {
    let depart: Int
    let arrive: Int
    var legs: [Leg]
    /// What is wrong on its lines right now, in a few words each.
    let trouble: [String]

    var sent: [FollowLeg] { legs.map { FollowLeg(walk: $0.walk, foot: $0.foot, ride: $0.ride?.key) } }
    var feet: [Foot] { legs.compactMap(\.foot) }
}

/// A trip on the buses that replace trains when something breaks. PTV gives them no times.
struct Bused: Codable, Hashable {
    /// The way to the bus, unless the rider is there already.
    let first: Trip?
    let line: Line
    let from: String
    let to: String
    let notice: Notice
    /// The rest of the way, with times that no longer count.
    let after: Trip?
}

/// A walk or a ride.
struct Leg: Codable, Hashable {
    let depart: Int
    let arrive: Int
    /// Seconds on foot.
    let walk: Int?
    /// Nil for a walk that's too short for directions, or that stays inside a station.
    let foot: Foot?
    var ride: Ride?
    var via: String? = nil
}

struct Ride: Codable, Hashable {
    let key: RideKey
    let line: Line
    let toward: String
    let platform: String
    /// The street that a replacement bus leaves from, or empty.
    let street: String
    /// Seconds late leaving, or nil when only the timetable is known.
    var late: Int?
    /// Seconds to spare after the last ride. Below zero means that this one will have left.
    let spare: Int?
    let gone: Gone
    /// From getting on to getting off.
    let calls: [Call]
}

struct Lost: Codable, Hashable {
    let depart: Int
    let why: Why
    /// The service to blame, and when the timetable has it leaving.
    let kind: Kind
    let at: Int
    let late: Int
    /// What the rider would miss.
    let nextKind: String
    let nextAt: Int
}

enum Why: String, Codable {
    case cancelled, passes, suspended, missed
    case tooLate = "late"
}

struct Follow: Encodable {
    let legs: [FollowLeg]
    let to: String
    let there: Here?
    let now: Int
    let others: [[FollowLeg]]
    let shared: Bool
    let walked: [Walked]
    var stepFree = false

    private enum CodingKeys: String, CodingKey { case legs, to, there, now, others, shared, walked, stepFree = "step_free" }
}

struct FollowLeg: Encodable {
    let walk: Int?
    let foot: Foot?
    let ride: RideKey?
}

/// How a trip and the others that the rider could change to are running now.
struct Followed: Decodable, Hashable {
    let trip: Trip
    let others: [Trip]
    /// Set when the trip no longer works.
    let rescue: Rescue?
}

/// Why a trip no longer works, and other ways there, best first. When the rider is on a ride, each starts with it.
struct Rescue: Decodable, Hashable {
    let why: Why
    /// The service that they can't take, and when the timetable has it leaving.
    let line: Line
    let at: Int
    /// Whether it's the last one that day.
    let last: Bool
    let ways: [Trip]
    let bused: Bused?
}
