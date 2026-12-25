package com.sammykins.ptv.way

import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.some
import com.sammykins.ptv.ui.walkMinutes
import com.sammykins.ptv.ui.word
import kotlin.math.abs

/** What a rider should do at one moment, and what comes after it. */
data class Step(
    val todo: String,
    val line: Line? = null,
    val toward: String = "",
    val detail: String = "",
    val warning: String? = null,
    val then: String? = null,
    val thenWarning: String? = null,
    /** Whether [then] is close enough to need on a lock screen. */
    val soon: Boolean = false,
    val arrived: Boolean = false,
) {
    /** The [detail] and [warning] on one line, such as `The 4:24 leaves at 4:34, 10 min late`. */
    val brief get() = listOfNotNull(detail.ifEmpty { null }, warning).joinToString(if (warning?.first()?.isDigit() == true) ", " else ". ")
}

fun Itinerary.stepAt(
    now: Long,
    destination: String,
    clock: Clock,
): Step {
    val i = stages.indexOfFirst { now < it.arrive }
    if (i < 0) return Step("You’re at $destination", arrived = true)
    return when (val stage = stages[i]) {
        is Stage.Walk -> walking(stage, stages.getOrNull(i + 1) as Stage.Ride?, now, destination, clock)
        is Stage.Ride -> if (now < stage.depart) waiting(stage, "Wait ${if (stage.platform.isEmpty()) "at" else "on"} ${stage.place}", now, clock) else riding(stage, i, now, clock)
    }
}

private fun Itinerary.walking(
    walk: Stage.Walk,
    next: Stage.Ride?,
    now: Long,
    destination: String,
    clock: Clock,
): Step {
    if (next == null) return Step("Walk to $destination", detail = "${walkMinutes(walk.arrive - maxOf(now, walk.depart))} min")
    if (now < walk.depart) return waiting(next, "Leave at ${clock.time(walk.depart)}", now, clock)
    return waiting(next, "Walk to ${listOfNotNull(elsewhere(next), next.place).joinToString()}", now, clock)
}

/** Before a ride, wherever the rider is. */
private fun waiting(
    ride: Stage.Ride,
    todo: String,
    now: Long,
    clock: Clock,
): Step {
    val minutes = Math.ceilDiv(ride.depart - now, 60L)
    val leaves =
        when {
            ride.late == null -> "Leaves at ${clock.time(ride.depart)}"
            minutes <= 0 -> "The ${clock.time(ride.due)} leaves now"
            abs(ride.late) >= 60 -> "The ${clock.time(ride.due)} leaves at ${clock.time(ride.depart)}"
            else -> "The ${clock.time(ride.due)} leaves in $minutes min"
        }
    return Step(todo, ride.line, ride.toward, leaves, ride.trouble(clock) ?: late(ride.late), "Then ${some(ride.calls.size - 1, "stop")} to ${shortName(ride.to.name)}, ${clock.time(ride.arrive)}")
}

private fun Itinerary.riding(
    ride: Stage.Ride,
    i: Int,
    now: Long,
    clock: Clock,
): Step {
    val left = ride.calls.filter { it.at > now }
    val part = ride.partAt(now)
    val to = shortName(ride.to.name)
    val stay = ride.stays.find { it.at == left.first().name }
    val (then, thenWarning) = after(i, clock)
    val warning = late(ride.depart, ride.late, clock)
    if (stay != null && left.size > 1) {
        val rest = "${some(left.size, "stop")} to $to"
        val detail = stay.becomes?.let { "It becomes the ${it.name} ${it.kind.word()}, $rest" } ?: rest
        return Step("Stay on at ${shortName(stay.at)}", part.line, part.toward, detail, warning, then, thenWarning)
    }
    val soon = left.size < 2
    val todo = if (soon) "Get off next at $to" else "Stay on to $to"
    return Step(todo, part.line, part.toward, "${some(left.size, "stop")}, ${clock.time(ride.arrive)}", warning, then, thenWarning, soon)
}

/** What follows the ride at [i], and what could go wrong with it. */
private fun Itinerary.after(
    i: Int,
    clock: Clock,
): Pair<String?, String?> {
    val walk = stages.getOrNull(i + 1) as? Stage.Walk
    val next = stages.getOrNull(if (walk == null) i + 1 else i + 2) as? Stage.Ride
    val minutes = walk?.let { "walk ${walkMinutes(it.arrive - it.depart)} min" }
    if (next == null) return minutes?.let { "Then $it" } to null
    val to = "the ${next.line.name} ${next.line.kind.word()} at ${clock.time(next.depart)}"
    return "Then ${if (minutes == null) "" else "$minutes to "}$to" to next.trouble(clock)
}

/** Why the rider may not catch a ride, or null. */
fun Stage.Ride.trouble(clock: Clock): String? =
    when {
        gone == Gone.Cancelled -> "The ${clock.time(due)} is cancelled"
        gone == Gone.PassesStop -> "The ${clock.time(due)} won’t stop here"
        missed -> "You’ll miss the ${clock.time(due)}"
        spare != null && spare < 60 -> "Under 1 min to spare"
        spare != null && spare < Itinerary.TIGHT -> "1 min to spare"
        else -> null
    }
