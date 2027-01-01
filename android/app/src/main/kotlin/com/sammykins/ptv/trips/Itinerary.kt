package com.sammykins.ptv.trips

import com.sammykins.ptv.planner.Bused
import com.sammykins.ptv.planner.Call
import com.sammykins.ptv.planner.Foot
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.RideKey
import com.sammykins.ptv.planner.Trip
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.stopNumber
import com.sammykins.ptv.ui.street

/**
 * A trip as the rider sees it. A train that carries on as another is one ride, with a part for each line. With [bused],
 * [trip] only goes to where the replacement bus leaves, and nobody knows the times after that.
 */
class Itinerary(
    val trip: Trip,
    val bused: Bused? = null,
    val unknown: String = "",
) {
    constructor(bused: Bused, now: Long, unknown: String = "") : this(bused.first ?: Trip(now, now, emptyList()), bused, unknown)

    val stages: List<Stage> = stages(trip)
    val rides: List<Stage.Ride> = stages.filterIsInstance<Stage.Ride>()
    val depart: Long = stages.firstOrNull()?.depart ?: trip.depart
    val arrive: Long = stages.lastOrNull()?.arrive ?: trip.arrive

    /** What it rides and when each is due, by which [among] finds it again in a later answer. */
    val name: String get() = rides.joinToString { "${it.line.id} ${it.due}" }

    /** Seconds to spare at the tightest change, or null without a change. */
    val spare: Long? = rides.mapNotNull { it.spare }.minOrNull()

    /** Set when a change could be missed. */
    val tight: String? get() = spare?.takeIf { it < TIGHT }?.let { if (it < 60) "under 1 min to change" else "1 min to change" }

    /** What could go wrong, or null. */
    fun warning(clock: Clock): String? =
        listOfNotNull(rides.firstNotNullOfOrNull { late(it.depart, it.late, clock) }, tight).joinToString().replaceFirstChar { it.uppercase() }.ifEmpty { null }

    /** The station to walk to when the next ride leaves from another one. */
    fun elsewhere(ride: Stage.Ride): String? {
        val last = rides.getOrNull(rides.indexOf(ride) - 1) ?: return null
        val there = shortName(ride.from.name)
        return there.takeIf { ride.platform.isNotEmpty() && shortName(last.to.name) != there }
    }

    companion object {
        /** Which of [trips] is the one with this [name], or else starts with the same ride. */
        fun among(
            trips: List<Itinerary>,
            name: String,
        ): Int? = listOf<(Itinerary) -> Boolean>({ it.name == name }, { it.name.substringBefore(", ") == name.substringBefore(", ") }).firstNotNullOfOrNull { same -> trips.indexOfFirst(same).takeIf { it >= 0 } }

        /** A change with less than this to spare could be missed. The planner goes by the same number. */
        const val TIGHT = 120L

        /** Walks shorter than this only join the street to the platform. */
        private const val SHORTEST_WALK = 15L

        private fun stages(trip: Trip): List<Stage> {
            val out = mutableListOf<Stage>()
            for (leg in trip.legs) {
                val ride = leg.ride
                val last = out.lastOrNull()
                if (ride == null) {
                    if (leg.arrive - leg.depart >= SHORTEST_WALK || leg.via.isNotEmpty()) out += Stage.Walk(leg.depart, leg.arrive, leg.foot, leg.via)
                } else if (ride.key.stay && last is Stage.Ride) {
                    out[out.lastIndex] = last.goOn(ride.key, ride.line, ride.toward, ride.calls)
                } else {
                    val part = Part(ride.line, ride.toward, leg.depart, leg.arrive)
                    out += Stage.Ride(listOf(ride.key), listOf(part), ride.calls, emptyList(), ride.platform, ride.street, ride.late, ride.spare, ride.gone)
                }
            }
            return out
        }
    }
}

sealed interface Stage {
    val depart: Long
    val arrive: Long

    data class Walk(
        override val depart: Long,
        override val arrive: Long,
        val foot: Foot?,
        val via: String = "",
    ) : Stage

    data class Ride(
        /** What the planner calls each service that the rider is on. */
        val keys: List<RideKey>,
        val parts: List<Part>,
        val calls: List<Call>,
        /** Where the rider stays on board as one service becomes another. */
        val stays: List<Stay>,
        val platform: String,
        val street: String,
        val late: Long?,
        val spare: Long?,
        val gone: Gone,
    ) : Stage {
        override val depart get() = parts.first().depart
        override val arrive get() = parts.last().arrive

        /** When the timetable has it leaving, which is what riders call it by. */
        val due get() = depart - (late ?: 0)
        val line get() = parts.first().line
        val toward get() = parts.first().toward
        val from get() = calls.first()
        val to get() = calls.last()
        val missed get() = spare != null && spare < 0

        /** Where to wait, such as `platform 2`, `Bourke St, stop 6` or `the bus on Hoddle St`. */
        val place: String
            get() =
                when {
                    line.replaces -> if (street.isEmpty()) "the replacement bus" else "the bus on $street"
                    platform.isEmpty() -> street(from.name) + stopNumber(from.name)?.let { ", stop $it" }.orEmpty()
                    platform.first().isDigit() -> "platform $platform"
                    else -> platform
                }

        fun partAt(now: Long) = parts.firstOrNull { now < it.arrive } ?: parts.last()

        internal fun goOn(
            key: RideKey,
            next: Line,
            toward: String,
            more: List<Call>,
        ): Ride {
            val before = parts.last()
            val same = before.line.id == next.id
            val leaves = more.first().at
            val all =
                if (same) {
                    parts.dropLast(1) + before.copy(arrive = more.last().at)
                } else {
                    parts.dropLast(1) + before.copy(arrive = leaves) + Part(next, toward, leaves, more.last().at)
                }
            return copy(keys = keys + key, parts = all, calls = calls + more.drop(1), stays = stays + Stay(calls.last().name, next.takeUnless { same }))
        }
    }
}

data class Part(
    val line: Line,
    val toward: String,
    val depart: Long,
    val arrive: Long,
)

data class Stay(
    val at: String,
    /** Null when it goes on as the same line. */
    val becomes: Line?,
)
