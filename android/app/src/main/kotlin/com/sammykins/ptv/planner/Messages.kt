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
    val plan: Plan? = null,
    val follow: Follow? = null,
)

@Serializable
internal data class Refused(
    val error: String,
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
    /** PTV's own stop number, which stays the same from one timetable to the next. */
    val id: String,
    val name: String,
    /** Empty outside Victoria. */
    val suburb: String,
    val railway: Boolean,
    val lat: Double,
    val lon: Double,
)

@Serializable
data class Line(
    val id: String,
    val name: String,
    val kind: Kind,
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
}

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
internal data class Nearby(
    val lines: List<NearbyLine>,
)

@Serializable
data class NearbyLine(
    val line: Line,
    val ways: List<Way>,
)

/** One direction of a line, from the closest stop. */
@Serializable
data class Way(
    val stop: String,
    val metres: Int,
    val next: List<Due>,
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
)

/** From a place by ID or from [here]. One of [leave] and [arrive] is set. */
@Serializable
data class Plan(
    val from: String = "",
    val here: Here? = null,
    val to: String,
    val leave: Long? = null,
    val arrive: Long? = null,
    val now: Long,
)

@Serializable
data class Here(
    val lat: Double,
    val lon: Double,
)

/** The best trip comes first. [lost] has the trips that live news rules out. */
@Serializable
data class Trips(
    val trips: List<Trip>,
    val lost: List<Lost> = emptyList(),
)

@Serializable
data class Trip(
    val depart: Long,
    val arrive: Long,
    val legs: List<Leg>,
)

/** A walk or a ride. */
@Serializable
data class Leg(
    val depart: Long,
    val arrive: Long,
    /** Seconds on foot. */
    val walk: Long? = null,
    val ride: Ride? = null,
)

@Serializable
data class Ride(
    val key: RideKey,
    val line: Line,
    val toward: String,
    val platform: String,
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

    @SerialName("missed")
    Missed,

    @SerialName("late")
    TooLate,
}

@Serializable
internal data class Follow(
    val legs: List<FollowLeg>,
)

@Serializable
internal data class FollowLeg(
    val walk: Long? = null,
    val ride: RideKey? = null,
)
