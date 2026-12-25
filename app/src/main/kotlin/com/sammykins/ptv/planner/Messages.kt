package com.sammykins.ptv.planner

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// These match the types in `blood/bridge`.

/** One question. Exactly one field is set. */
@Serializable
internal data class Question(
    val find: Find? = null,
    val plan: Plan? = null,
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

/** Places are named by ID and times are Unix time. One of [leave] and [arrive] is set. */
@Serializable
data class Plan(
    val from: String,
    val to: String,
    val leave: Long? = null,
    val arrive: Long? = null,
)

/** The best trip comes first. */
@Serializable
data class Trips(
    val trips: List<Trip>,
)

@Serializable
data class Trip(
    val depart: Long,
    val arrive: Long,
    val changes: Int,
    val legs: List<Leg>,
)

@Serializable
data class Leg(
    val depart: Long,
    val arrive: Long,
    /** Null for a walk. */
    val line: Line? = null,
    val toward: String = "",
    val platform: String = "",
    /** Whether the rider is already on board, because the last ride's train becomes this one. */
    val stay: Boolean = false,
    /** Where a ride calls, from getting on to getting off. */
    val calls: List<Call> = emptyList(),
)

@Serializable
data class Line(
    val id: String,
    val name: String,
    @SerialName("long_name") val longName: String,
    val mode: Int,
)

@Serializable
data class Call(
    val stop: String,
    val name: String,
    val at: Long,
)
