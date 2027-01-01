package com.sammykins.ptv.planner

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// These match the types in `blood/bridge`. Times are Unix time, and are when things are really expected to happen.

/** One question. Exactly one field is set. */
@Serializable
internal data class Question(
    val find: Find? = null,
    val near: Near? = null,
    val calls: RideKey? = null,
    val board: Board? = null,
    val plan: Plan? = null,
    val follow: Follow? = null,
    val track: Rides? = null,
    val seen: Rides? = null,
    val lines: Lines? = null,
    val moving: Moving? = null,
    val doing: Doing? = null,
    val boarding: Boarding? = null,
    val line: LineAt? = null,
    val watch: Watch? = null,
    val works: Works? = null,
)

/** One step of making a timetable. Exactly one field is set. */
@Serializable
internal data class Step(
    val wanted: Wanted? = null,
    val make: Make? = null,
)

@Serializable
internal data class Wanted(
    val file: String,
    val bytes: Long,
    val have: List<Piece>,
)

@Serializable
internal data class Pieces(
    val pieces: List<Piece>,
)

/** Some of a file's bytes, up to but not including [to]. */
@Serializable
data class Piece(
    val from: Long,
    val to: Long,
)

@Serializable
internal data class Make(
    val file: String,
    val have: List<Piece>,
    val to: String,
    val lines: List<String>,
    val now: Long,
)

@Serializable
internal data class Refused(
    val error: String,
)

@Serializable
internal data class Stuck(
    val stuck: String,
)

/** The timetable's days are counted from 1 January 1970. */
@Serializable
data class Opened(
    @SerialName("first_day") val firstDay: Long,
    @SerialName("last_day") val lastDay: Long,
    @SerialName("built_at") val builtAt: Long,
    val places: Int,
)

@Serializable
internal data class Find(
    val text: String,
    val here: Here?,
)

@Serializable
data class Matches(
    /** Whether the words can only mean the one place. */
    val sure: Boolean,
    val places: List<Place>,
)

@Serializable
data class Place(
    /** PTV's own stop number, which stays the same from one timetable to the next, or empty for an address. */
    val id: String,
    val name: String,
    /** Empty outside Victoria. */
    val suburb: String,
    val railway: Boolean,
    val lat: Double,
    val lon: Double,
) {
    /** Where it is, for an address. The planner knows where its own places are. */
    val spot get() = if (id.isEmpty()) Here(lat, lon) else null

    /** Tells it apart from other places in a list. */
    val key get() = id.ifEmpty { "$lat,$lon $name" }

    fun isSame(other: Place?) = other != null && id == other.id && (id.isNotEmpty() || (lat == other.lat && lon == other.lon))
}

@Serializable
data class Line(
    val id: String,
    val name: String,
    val kind: Kind,
    /** Whether it's the bus that stands in for the trains of this name. */
    val replaces: Boolean = false,
    /** The [id] of the line that it is, or that it stands in for. It stays the same from one timetable to the next. */
    val trains: String,
    /** Whether its notices come with the live times. The others need the second key. */
    val live: Boolean,
    /** `0xRRGGBB`, when PTV gives it one. */
    val colour: Int? = null,
)

/** What riders call it. The buses that stand in for a train are buses. */
@Serializable
enum class Kind {
    @SerialName("train")
    Train,

    @SerialName("tram")
    Tram,

    @SerialName("bus")
    Bus,

    @SerialName("coach")
    Coach,
}

/** Why a rider can't catch something. */
@Serializable
enum class Gone {
    @SerialName("")
    No,

    @SerialName("cancelled")
    Cancelled,

    /** It won't stop where the rider needs it to. */
    @SerialName("passes")
    PassesStop,

    /** It stops where the rider is, and nowhere after. */
    @SerialName("ends")
    EndsHere,

    /** Buses run instead on part of the way. */
    @SerialName("suspended")
    Suspended,
}

/** One of PTV's notices. */
@Serializable
data class Notice(
    /** Stays the same while PTV changes the rest. */
    val id: String,
    /** What is wrong, in a few words. [text] can start with the same ones. */
    val title: String,
    val text: String,
    /** Whether it could spoil a trip now, and isn't work that PTV planned. */
    val trouble: Boolean,
    /** Minutes that it says a trip could take on top. */
    val extra: Int? = null,
)

/** One ride on one service. Every timetable numbers its trips differently, so don't save this. */
@Serializable
data class RideKey(
    val trip: Long,
    val day: Long,
    val on: Int,
    val off: Int,
    val stay: Boolean = false,
)

@Serializable
data class Near(
    val lat: Double,
    val lon: Double,
    val now: Long,
)

@Serializable
data class Nearby(
    /** Where the rider is, or empty a long way from any stop and outside Victoria. */
    val suburb: String,
    val lines: List<NearbyLine>,
)

@Serializable
data class NearbyLine(
    val line: Line,
    val ways: List<Way>,
    val notices: List<Notice>,
) {
    /** The way that goes in this [direction], or the first when nothing does. */
    fun way(direction: Int?): Way? = ways.firstOrNull { it.direction == direction } ?: ways.firstOrNull()

    /** The way after this one. */
    fun turned(way: Way?): Way = ways[(ways.indexOf(way) + 1) % ways.size]
}

/** The line with this ID, from the closest of its stops wherever the rider is. */
@Serializable
internal data class LineAt(
    val id: String,
    val lat: Double,
    val lon: Double,
    val now: Long,
)

/** The IDs of lines to look for trouble on. */
@Serializable
internal data class Watch(
    val lines: List<String>,
    val now: Long,
)

@Serializable
internal data class Troubles(
    val troubles: List<Trouble>,
)

/** A notice about trouble now, and which of the lines it's about. */
@Serializable
data class Trouble(
    val notice: Notice,
    val lines: List<String>,
)

/** The IDs of lines whose trains buses may replace, from the day [first] on. */
@Serializable
internal data class Works(
    val lines: List<String>,
    val first: Long,
)

@Serializable
internal data class AllReplaced(
    val days: List<Replaced>,
)

/** A [day] when buses replace trains on part of a [line], counted from 1 January 1970. */
@Serializable
data class Replaced(
    val line: String,
    val day: Long,
    /** When the first bus leaves and the last gets in. */
    val from: Long,
    val until: Long,
    /** The stations at the ends of that part, or none when nobody can say. */
    val ends: List<String>,
)

/** One direction of a line, from the closest stop. */
@Serializable
data class Way(
    /** 0 or 1, the same for this line however far ahead the question looks. */
    val direction: Int,
    val stop: String,
    val metres: Int,
    /** Every bus at each of a few times when these are replacement buses, because several leave together. */
    val next: List<Due>,
    /** The street that replacement buses leave from, or empty when nobody knows. */
    val street: String,
    /** Where replacement buses go, the closest first. */
    val ends: List<String>,
    /** Where the buses that suddenly replace trains go, or empty. They have no times, so [next] is empty. */
    val bus: String,
)

@Serializable
data class Due(
    val toward: String,
    val platform: String,
    val at: Long,
    /** Seconds late, or null when only the timetable is known. */
    val late: Long? = null,
    val gone: Gone,
    /** From here to the end of its run. */
    val ride: RideKey,
)

@Serializable
internal data class Calls(
    val calls: List<Call>,
)

@Serializable
data class Call(
    val name: String,
    val at: Long,
    /** Whether it won't stop here today. */
    val passes: Boolean = false,
    /** The stations just before it where the trains stop and this replacement bus doesn't. */
    val misses: List<String> = emptyList(),
)

@Serializable
internal data class Board(
    val ride: RideKey,
    val here: Here?,
    val now: Long,
    val walked: Int?,
    @SerialName("step_free") val stepFree: Boolean = false,
)

/** The trip on a service that the rider picked from a line, and [to] is where they get off. */
@Serializable
data class Boarded(
    val trip: Trip? = null,
    val to: Place? = null,
    /** Null when no access verdict was sent; nonempty when the selected ride needs consent. */
    val unknown: String? = null,
)

/** From a place by ID or from [here], and to one by ID or to [there]. One of [leave] and [arrive] is set. */
@Serializable
data class Plan(
    val from: String = "",
    val here: Here? = null,
    val to: String = "",
    val there: Here? = null,
    val leave: Long? = null,
    val arrive: Long? = null,
    val now: Long,
    val shared: Boolean = false,
    val walked: List<Walked> = emptyList(),
    @SerialName("step_free") val stepFree: Boolean = false,
)

@Serializable
data class Walked(
    val from: Long?,
    val to: Long?,
    val seconds: Int,
)

@Serializable
data class Here(
    val lat: Double,
    val lon: Double,
)

@Serializable
data class Area(val south: Double, val west: Double, val north: Double, val east: Double)

@Serializable
internal data class Lines(val area: Area?)

@Serializable
internal data class Drawn(val lines: List<DrawnLine>)

@Serializable
data class DrawnLine(val line: Line, val strokes: List<List<Int>>)

@Serializable
internal data class Moving(val now: Long, val area: Area?, val lines: List<String>)

@Serializable
data class Vehicles(val lines: List<Line>, val vehicles: List<VehicleRow>)

@Serializable
data class VehicleRow(
    val line: Int,
    val toward: String,
    val number: String,
    val lat: Double,
    val lon: Double,
    val at: Long,
    val bearing: Int?,
    val ride: RideKey,
)

@Serializable
internal data class Doing(val rides: List<RideKey>, val now: Long)

@Serializable
internal data class Done(val next: List<Next?>)

@Serializable
data class Next(val stop: String, val at: Long)

@Serializable
internal data class Boarding(val ride: RideKey, val here: Here?, val now: Long)

@Serializable
data class Boardable(
    val line: Line,
    val toward: String,
    val calls: List<Call>,
    val next: Int,
    val mine: Int?,
    val way: Way?,
)

/** Rides that the rider makes without getting off. */
@Serializable
internal data class Rides(
    val rides: List<RideKey>,
)

/** Where rides go on a map. */
@Serializable
data class Track(
    /** All of the line that the service follows. */
    val whole: List<Here>,
    /** The part from where the rider gets on to where they get off. */
    val ride: List<Here>,
    /** Each stop on the way. */
    val stops: List<Here>,
)

@Serializable
internal data class Sighting(
    val seen: Seen? = null,
)

/** Where the vehicle was [at] one moment, usually a minute or two ago. */
@Serializable
data class Seen(
    val lat: Double,
    val lon: Double,
    val at: Long,
) {
    val here get() = Here(lat, lon)
}

/** The best trip comes first, after the one on the buses that suddenly replace trains. [lost] has the trips that live news rules out. */
@Serializable
data class Trips(
    val trips: List<Trip>,
    val bused: Bused? = null,
    val lost: List<Lost> = emptyList(),
    /** "from" or "to" for an end that's more than half an hour's walk from any stop. */
    val far: String = "",
    /** Null when no access verdict was sent; nonempty when all results, including [bused], need consent. */
    val unknown: String? = null,
)

@Serializable
data class Trip(
    val depart: Long,
    val arrive: Long,
    val legs: List<Leg>,
    /** What is wrong on its lines right now, in a few words each. */
    val trouble: List<String> = emptyList(),
) {
    val feet get() = legs.mapNotNull { it.foot }
}

/** A trip on the buses that replace trains when something breaks. PTV gives them no times. */
@Serializable
data class Bused(
    /** The way to the bus, unless the rider is there already. */
    val first: Trip? = null,
    val line: Line,
    val from: String,
    val to: String,
    val notice: Notice,
    /** The rest of the way, with times that no longer count. */
    val after: Trip? = null,
)

/** A walk or a ride. */
@Serializable
data class Leg(
    val depart: Long,
    val arrive: Long,
    /** Seconds on foot. */
    val walk: Long? = null,
    /** Null for a walk that's too short for directions, or that stays inside a station. */
    val foot: Foot? = null,
    val ride: Ride? = null,
    /** The instruction for a walk along a particular path. */
    val via: String = "",
)

/**
 * The part of a walk that's along the street. [from] and [to] are stops, or null where the rider starts or where they're
 * going.
 */
@Serializable
data class Foot(
    val from: Long? = null,
    val to: Long? = null,
    val start: Here,
    val end: Here,
)

@Serializable
data class Ride(
    val key: RideKey,
    val line: Line,
    val toward: String,
    val platform: String,
    /** The street that a replacement bus leaves from, or empty. */
    val street: String,
    /** Seconds late leaving, or null when only the timetable is known. */
    val late: Long? = null,
    /** Seconds to spare after the last ride. Below zero means that this one will have left. */
    val spare: Long? = null,
    val gone: Gone,
    /** From getting on to getting off. */
    val calls: List<Call>,
)

@Serializable
data class Lost(
    val depart: Long,
    val why: Why,
    /** The service to blame, and when the timetable has it leaving. */
    val kind: Kind,
    val at: Long,
    val late: Long = 0,
    /** What the rider would miss. */
    @SerialName("next_kind") val nextKind: String = "",
    @SerialName("next_at") val nextAt: Long = 0,
)

@Serializable
enum class Why {
    @SerialName("cancelled")
    Cancelled,

    @SerialName("passes")
    PassesStop,

    @SerialName("suspended")
    Suspended,

    @SerialName("missed")
    Missed,

    @SerialName("late")
    TooLate,
}

@Serializable
internal data class Follow(
    val legs: List<FollowLeg>,
    val to: String,
    val there: Here?,
    val now: Long,
    val others: List<List<FollowLeg>>,
    val shared: Boolean,
    val walked: List<Walked>,
    @SerialName("step_free") val stepFree: Boolean = false,
)

@Serializable
internal data class FollowLeg(
    val walk: Long? = null,
    val foot: Foot? = null,
    val ride: RideKey? = null,
)

/** How a trip and the others that the rider could change to are running now. */
@Serializable
data class Followed(
    val trip: Trip,
    val others: List<Trip>,
    /** Set when the trip no longer works. */
    val rescue: Rescue? = null,
)

/** Why a trip no longer works, and other ways there, best first. When the rider is on a ride, each starts with it. */
@Serializable
data class Rescue(
    val why: Why,
    /** The service that they can't take, and when the timetable has it leaving. */
    val line: Line,
    val at: Long,
    /** Whether it's the last one that day. */
    val last: Boolean,
    val ways: List<Trip>,
    val bused: Bused? = null,
)
