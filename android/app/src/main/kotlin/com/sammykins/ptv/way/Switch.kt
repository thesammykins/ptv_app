package com.sammykins.ptv.way

import com.sammykins.ptv.planner.Bused
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Leg
import com.sammykins.ptv.planner.Rescue
import com.sammykins.ptv.planner.Ride
import com.sammykins.ptv.planner.Trip
import com.sammykins.ptv.planner.Why
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.dayOf
import com.sammykins.ptv.ui.label
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.tonight
import com.sammykins.ptv.ui.walkMinutes
import com.sammykins.ptv.ui.word
import com.sammykins.ptv.ui.words

/** Why the app changed the rider's trip, and the other ways there. */
data class Switch(
    val rescue: Rescue,
    /** When the trip that they set out on would have got there, or null when nobody knew. */
    val was: Long?,
    /** The ride they were on, and where they meant to get off it, or null when they weren't on one. */
    val ride: Ride?,
    /** Which ride of the trip they were on or waiting for, counted from 0. */
    val at: Int,
    /** Every way there that the planner found, and the trip they had. */
    val ways: List<Itinerary>,
    val stepFree: Boolean = false,
) {
    /** The ways that a rider on [current] can still take. Live times can bring the old trip back. */
    fun open(
        current: Itinerary,
        now: Long,
    ): List<Itinerary> = ways.filter { it === current || (it.works(now) && now < current.leaves(it)) }

    /** What to tell a rider who takes this way, for as long as it's news. */
    fun says(
        way: Itinerary,
        clock: Clock,
    ): String {
        val kind = rescue.line.kind.word()
        val service = if (rescue.last) "last $kind" else clock.time(rescue.at)
        return when (rescue.why) {
            Why.Cancelled -> "The $service is cancelled"
            Why.PassesStop -> "The $service won’t stop where you need it"
            Why.Suspended -> way.bused?.notice?.title ?: "Buses are replacing the $service"
            Why.Missed, Why.TooLate ->
                when {
                    isSooner(way) -> "Staying on misses the $service"
                    rescue.last -> "No more ${rescue.line.name} ${rescue.line.kind.words()} ${tonight(rescue.at)}"
                    else -> "You’ll miss the $service"
                }
        }
    }

    /** Whether this way has the rider do something else before their ride ends, or they aren't on one. */
    fun isUrgent(way: Itinerary) = ride == null || rescue.last || isSooner(way)

    /** Whether this way has the rider get off before they meant to. */
    fun isSooner(way: Itinerary) = ride != null && way.trip.ride(ride)?.let { it.key.off < ride.key.off } ?: false

    /** What to call a way in a list, and what else there is to it. */
    fun name(
        way: Itinerary,
        all: List<Itinerary>,
        now: Long,
    ): Pair<String, String> {
        val mine = ride?.let { way.trip.ride(it) }
        val next = way.rides.drop(at + if (mine == null) 0 else 1)
        val then =
            next
                .mapIndexed { i, it ->
                    val service = "${it.line.label}${if (it.line.replaces) "" else " ${it.line.kind.word()}"}"
                    val again = it.line.id == rescue.line.id && it.due > rescue.at
                    if (i > 0 || !again) service else if (dayOf(it.depart) != dayOf(now) || it.depart - now > LONG) "first $service in the morning" else "next $service"
                }.plus(listOfNotNull(way.bused?.let { "replacement bus from ${shortName(it.from)}" }))
                .joinToString(", then ")
        if (mine != null && all.any { it.trip.ride(ride)?.key?.off != mine.key.off }) {
            val stop = shortName(mine.calls.last().name)
            return "${if (mine.key.off < ride.key.off) "Get off at" else "Stay on to"} $stop" to (then.ifEmpty { walk(way) }).upper()
        }
        val from = next.firstOrNull()?.let { way.stages.getOrNull(way.stages.indexOf(it) - 1) as? Stage.Walk }
        return then.ifEmpty { walk(way) }.upper() to if (next.isEmpty()) "" else from?.let { "${walkMinutes(it.arrive - it.depart)} min walk" } ?: "From the same stop"
    }

    companion object {
        /** A gap this long is until the next morning. */
        private const val LONG = 3 * 3600L

        /** Changes to the best of the other ways, or gives null when there isn't one. */
        fun of(
            before: Following,
            rescue: Rescue,
            now: Long,
            stepFree: Boolean = false,
        ): Pair<Itinerary, Switch>? {
            val old = before.itinerary
            val aboard = (rescue.ways.firstOrNull() ?: rescue.bused?.first)?.legs?.firstOrNull()?.ride
            val on = old.trip.legs.indexOfFirst { it.ride != null && it.ride.isSame(aboard) }
            // The other ways start from where the rider is, and the screen shows the trip from its start.
            val behind = old.trip.legs.take(if (on >= 0) on else old.trip.legs.indexOfLast { it.ride != null && it.arrive <= now } + 1)
            val ways = listOfNotNull(rescue.bused?.let { Itinerary(it.after(behind, now), now) }) + rescue.ways.map { Itinerary(it.after(behind)) }
            val best = ways.firstOrNull() ?: return null
            val at = best.rides.indexOfFirst { it.arrive > now }.let { if (it < 0) best.rides.size else it }
            val was = before.switch?.was ?: old.arrive.takeIf { old.bused == null }
            return best to Switch(rescue, was, old.trip.legs.getOrNull(on)?.ride, at, if (stepFree) ways else ways + old, stepFree)
        }

        private fun Trip.after(behind: List<Leg>) = if (behind.isEmpty()) this else copy(depart = behind.first().depart, legs = behind + legs)

        private fun Bused.after(
            behind: List<Leg>,
            now: Long,
        ) = copy(first = (first ?: Trip(now, now, emptyList())).after(behind).takeIf { it.legs.isNotEmpty() })
    }
}

private fun walk(way: Itinerary) = "Walk ${way.stages.lastOrNull()?.let { walkMinutes(it.arrive - it.depart) } ?: 1} min"

private fun String.upper() = replaceFirstChar { it.uppercase() }

private fun Ride.isSame(other: Ride?) = other != null && key.trip == other.key.trip && key.day == other.key.day

private fun Trip.ride(like: Ride): Ride? = legs.firstNotNullOfOrNull { leg -> leg.ride?.takeIf { it.isSame(like) } }

/** Whether everything that is still ahead runs and can be caught. */
private fun Itinerary.works(now: Long) = rides.none { it.depart > now && (it.gone != Gone.No || it.missed) }

/** The last moment that someone on this trip can still take the [other] one. */
private fun Itinerary.leaves(other: Itinerary): Long {
    val mine = trip.legs.mapNotNull { it.ride }
    val i = other.trip.legs.indices.filter { other.trip.legs[it].ride != null }
    for ((n, leg) in i.withIndex()) {
        val theirs = other.trip.legs[leg]
        val same = mine.getOrNull(n)
        if (same != null && same.isSame(theirs.ride)) {
            if (same.key.off == theirs.ride?.key?.off) continue
            return minOf(same.calls.last().at, theirs.arrive)
        }
        return theirs.depart - other.trip.legs.take(leg).takeLastWhile { it.ride == null }.sumOf { it.arrive - it.depart }
    }
    return Long.MAX_VALUE
}
