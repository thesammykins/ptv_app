package com.sammykins.ptv.way

import com.sammykins.ptv.planner.Bused
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.advice
import com.sammykins.ptv.ui.allow
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.minutesTo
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
    /** The [detail] without what the count beside it on the screen says. */
    val beside: String = detail,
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

/** How long before their stop a rider hears about it, in seconds. PTV's live times are too rough for less, and trams often stop every minute. */
private const val READY = 120L

/** The ride that is about to end for the rider, or null. One this short from the start says nothing they don't know. */
fun Following.ending(now: Long): Stage.Ride? = itinerary.rides.find { now in it.depart..<it.arrive && it.isEnding(now) && it.arrive - it.depart > READY }

private fun Stage.Ride.isEnding(now: Long) = arrive - now <= READY

/** The step at one moment, and why the app changed the trip for as long as that is news. */
fun Following.stepAt(
    now: Long,
    clock: Clock,
): Step {
    val ride = switch?.let { itinerary.rides.getOrNull(it.at) }
    if (switch == null || ride == null || now >= if (switch.ride == null) ride.depart else ride.arrive) return itinerary.stepAt(now, destination, clock)
    val step = itinerary.stepAt(now, destination, clock, sooner = switch.isSooner(itinerary))
    val why = switch.says(itinerary, clock)
    // A lock screen should say it however far off the change is.
    return if (switch.isUrgent(itinerary)) step.copy(warning = why, soon = true) else step.copy(thenWarning = why, soon = true)
}

/** With [sooner], the rider has to get off before the stop that they had in mind. */
private fun Itinerary.stepAt(
    now: Long,
    destination: String,
    clock: Clock,
    sooner: Boolean = false,
): Step {
    val i = stages.indexOfFirst { now < it.arrive }
    if (i < 0) return bused?.let(::boarding) ?: Step("You’re at $destination", arrived = true)
    return when (val stage = stages[i]) {
        is Stage.Walk -> walking(stage, stages.getOrNull(i + 1) as Stage.Ride?, now, destination, clock)
        is Stage.Ride -> if (now < stage.depart) waiting(stage, "Wait ${stage.wait} ${stage.place}", now, clock) else riding(stage, i, now, clock, sooner)
    }
}

/** Nobody knows when the bus leaves or how long it takes. */
private fun boarding(bused: Bused): Step {
    val after = bused.after?.let(::Itinerary)
    val next = after?.rides?.firstOrNull()
    val via = (after?.stages?.firstOrNull() as? Stage.Walk)?.via.orEmpty()
    val then = via.takeIf { it.isNotEmpty() } ?: next?.let { "Then the ${it.line.name} ${it.line.kind.word()} from ${shortName(bused.to)}" } ?: bused.notice.advice()
    return Step("Take the replacement bus", bused.line, shortName(bused.to), "No set times", warning = bused.notice.allow(), then = then)
}

private fun Itinerary.walking(
    walk: Stage.Walk,
    next: Stage.Ride?,
    now: Long,
    destination: String,
    clock: Clock,
): Step {
    if (next == null) return Step(walk.via.ifEmpty { if (bused == null) "Walk to $destination" else "Walk to the replacement bus" }, detail = "${walkMinutes(walk.arrive - maxOf(now, walk.depart))} min", beside = "")
    if (now < walk.depart) {
        val step = waiting(next, "Leave at ${clock.time(walk.depart)}", now, clock, from = true)
        return if (walk.via.isEmpty()) step else step.copy(beside = listOf(step.beside, walk.via).filter { it.isNotEmpty() }.joinToString(" · "))
    }
    return waiting(next, walk.via.ifEmpty { "Walk to ${listOfNotNull(elsewhere(next), next.place).joinToString()}" }, now, clock)
}

/** Before a ride, wherever the rider is. */
private fun waiting(
    ride: Stage.Ride,
    todo: String,
    now: Long,
    clock: Clock,
    from: Boolean = false,
): Step {
    val minutes = minutesTo(ride.depart, now)
    val leaves =
        when {
            ride.late == null -> "${if (ride.line.replaces) "Replacement bus leaves" else "Leaves"} at ${clock.time(ride.depart)}"
            minutes == 0L -> "The ${clock.time(ride.due)} leaves now"
            abs(ride.late) >= 60 -> "The ${clock.time(ride.due)} leaves at ${clock.time(ride.depart)}"
            else -> "The ${clock.time(ride.due)} leaves in $minutes min"
        }
    val where = if (ride.line.replaces) ride.place.removePrefix("the ") else "from ${ride.place}"
    val beside = listOfNotNull(clock.time(ride.depart).takeIf { ride.counts(now) }, where.takeIf { from }).joinToString(" ").replaceFirstChar { it.uppercase() }
    return Step(todo, ride.line, ride.toward, leaves, beside, ride.trouble(clock) ?: late(ride.late), "Then ${some(ride.calls.size - 1, "stop")} to ${shortName(ride.to.name)}, ${clock.time(ride.arrive)}")
}

private fun Itinerary.riding(
    ride: Stage.Ride,
    i: Int,
    now: Long,
    clock: Clock,
    sooner: Boolean,
): Step {
    val left = ride.calls.filter { it.at > now }
    val part = ride.partAt(now)
    val to = shortName(ride.to.name)
    val stay = ride.stays.find { it.at == left.first().name }
    val (then, thenWarning) = after(i, clock)
    val warning = late(ride.late)?.let { "The ${clock.time(ride.due)} left $it" }
    val ending = ride.isEnding(now)
    if (stay != null && left.size > 1 && !ending) {
        val rest = "${some(left.size, "stop")} to $to"
        val detail = stay.becomes?.let { "It becomes the ${it.name} ${it.kind.word()}, $rest" } ?: rest
        return Step("Stay on at ${shortName(stay.at)}", part.line, part.toward, detail, stay.becomes?.let { "It becomes the ${it.name} ${it.kind.word()}" } ?: clock.time(ride.arrive), warning, then, thenWarning)
    }
    val next = left.size < 2
    val todo =
        when {
            ending -> "Get off in ${Math.ceilDiv(ride.arrive - now, 60L)} min at $to"
            next -> "Get off next at $to"
            sooner -> "Get off at $to"
            else -> "Stay on to $to"
        }
    return Step(todo, part.line, part.toward, "${some(left.size, "stop")}, ${clock.time(ride.arrive)}", clock.time(ride.arrive), warning, then, thenWarning, soon = next || ending)
}

/** What follows the ride at [i], and what could go wrong with it. */
private fun Itinerary.after(
    i: Int,
    clock: Clock,
): Pair<String?, String?> {
    val walk = stages.getOrNull(i + 1) as? Stage.Walk
    val next = stages.getOrNull(if (walk == null) i + 1 else i + 2) as? Stage.Ride
    if (walk != null && walk.via.isNotEmpty()) return walk.via to next?.trouble(clock)
    val minutes = walk?.let { "walk ${walkMinutes(it.arrive - it.depart)} min" }
    if (next == null) return (if (bused != null) "Then take the replacement bus" else minutes?.let { "Then $it" }) to null
    val platform = next.platform.takeIf { it.firstOrNull()?.isDigit() == true }?.let { ", platform $it" }.orEmpty()
    val to = "the ${next.line.name} ${next.line.kind.word()} at ${clock.time(next.depart)}$platform"
    return "Then ${if (minutes == null) "" else "$minutes to "}$to" to next.trouble(clock)
}

private val Stage.Ride.wait get() = if (line.replaces) "for" else if (platform.firstOrNull()?.isDigit() == true) "on" else "at"

/** Whether to count down to it, as with [com.sammykins.ptv.planner.Due]. */
fun Stage.Ride.counts(now: Long) = late != null && depart - now < 3_600

/** Why the rider may not catch a ride, or null. */
fun Stage.Ride.trouble(clock: Clock): String? =
    when {
        gone == Gone.Cancelled -> "The ${clock.time(due)} is cancelled"
        gone == Gone.Suspended -> "Buses are replacing the ${clock.time(due)}"
        gone != Gone.No -> "The ${clock.time(due)} won’t stop here"
        missed -> "You’ll miss the ${clock.time(due)}"
        spare != null && spare < 60 -> "Under 1 min to spare"
        spare != null && spare < Itinerary.TIGHT -> "1 min to spare"
        else -> null
    }
