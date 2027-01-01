package com.sammykins.ptv.widget

import com.sammykins.ptv.nearby.best
import com.sammykins.ptv.nearby.group
import com.sammykins.ptv.nearby.walk
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Nearby
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Trips
import com.sammykins.ptv.planner.Way
import com.sammykins.ptv.saved.Label
import com.sammykins.ptv.trips.Itinerary
import kotlinx.serialization.Serializable
import kotlin.math.abs

/** What PTV last said to a question that widgets ask. */
sealed interface News {
    /** When it said so, as Unix time. */
    val at: Long

    /** Whether the live feeds answered, or had nothing to say because nothing leaves soon. */
    val live: Boolean

    /** Where the rider was, when the answer depends on that. */
    val here: Here?

    /** Whether everything it knew of has left, which says nothing about what else there is. */
    fun isSpent(now: Long): Boolean

    /** In seconds. The phone's clock may have been put back since. */
    fun age(now: Long) = abs(now - at)

    fun isOld(now: Long) = age(now) >= HOLD

    companion object {
        /** How long to count down on what PTV said, in seconds. */
        const val HOLD = 900L
    }
}

/** About the lines near the rider. */
@Serializable
data class NearNews(
    override val at: Long,
    override val here: Here,
    val near: Nearby,
    override val live: Boolean,
) : News {
    override fun isSpent(now: Long) = near.lines.isNotEmpty() && near.lines.closest(1, now).isEmpty()

    /** Without the live times, which leaves clock times and outlines. The minutes would go on counting down to a time that nobody has checked. */
    fun timetabled() = copy(near = near.copy(lines = near.lines.map { it.timetabled() }))
}

/** About one line. */
@Serializable
data class LineNews(
    override val at: Long,
    val near: NearbyLine,
    override val live: Boolean,
) : News {
    override val here get() = null

    override fun isSpent(now: Long) = near.ways.isNotEmpty() && near.ways.none { it.best(now) != null || it.bus.isNotEmpty() }

    fun timetabled() = copy(near = near.timetabled())
}

/** About trips to home and to work, so that a tap can change from one to the other at once. */
@Serializable
data class TripNews(
    override val at: Long,
    override val here: Here?,
    val ways: Map<Label, TripsTo>,
    override val live: Boolean,
    val stepFree: Boolean = false,
) : News {
    override fun isSpent(now: Long) = ways.values.any { it.isSpent(now, stepFree) }
}

@Serializable
data class TripsTo(
    val to: Place,
    /** Where they start, when that isn't where the rider was. */
    val from: Place?,
    val trips: Trips,
) {
    /** Those that the rider can still set out for. */
    fun ahead(now: Long, stepFree: Boolean): List<Itinerary> =
        if (stepFree && trips.unknown != "") emptyList()
        else listOfNotNull(trips.bused?.let { Itinerary(it, now) }) + trips.trips.map { Itinerary(it) }.filter { it.depart > now - 30 }

    fun isSpent(now: Long, stepFree: Boolean) = (!stepFree || trips.unknown == "") && trips.trips.isNotEmpty() && ahead(now, stepFree).isEmpty()

    fun timetabled() = copy(trips = trips.copy(trips = trips.trips.map { trip -> trip.copy(legs = trip.legs.map { it.copy(ride = it.ride?.copy(late = null)) }) }))
}

private fun NearbyLine.timetabled() = copy(ways = ways.map { way -> way.copy(next = way.next.map { it.copy(late = null) }) })

/** A line on a widget, and the way of it that shows. */
data class Shown(
    val near: NearbyLine,
    val way: Way,
)

/** The [most] to show. The closest line of each kind comes before a second of any, so two trains to the city never push out the tram. */
fun List<NearbyLine>.closest(
    most: Int,
    now: Long,
): List<Shown> {
    val nearest = compareBy<Shown>({ it.way.walk() }, { it.way.best(now)?.at ?: now })
    val kinds = mapNotNull { near -> near.ways.firstOrNull { it.best(now) != null || it.bus.isNotEmpty() }?.let { Shown(near, it) } }.groupBy { it.near.group }.mapValues { it.value.sortedWith(nearest) }
    val picked = kinds.values.flatMap { it.withIndex() }.sortedWith(compareBy<IndexedValue<Shown>> { it.index }.thenBy(nearest) { it.value }).take(most).map { it.value }
    return kinds.toSortedMap().values.flatten().filter { it in picked }
}
