package com.sammykins.ptv.voice

import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.some
import com.sammykins.ptv.ui.walkMinutes
import com.sammykins.ptv.ui.word
import com.sammykins.ptv.walk.Footpath
import com.sammykins.ptv.walk.Turn
import com.sammykins.ptv.way.Following

/** Something to say between two times. After [until] it's too late to be of use. */
data class Cue(
    /** The same for the same news, however its times and words change. */
    val id: String,
    val detail: Detail,
    val from: Long,
    val until: Long,
    val text: String,
)

/** Before a stop, as long as the buzz gives. */
private const val READY = 120L

/** How long after something begins it's still worth saying. */
private const val FRESH = 45L

/** From how far before a turn until how far after it the app says it, in metres. A phone can be that far off. */
private const val NEAR = 25.0
private const val PAST = 20.0

/** How far along a walk someone has surely set out, in metres. A phone that lies still can seem to move a little. */
const val OUT = 15.0

/** How much later than it seemed a cue has to come before it's worth saying again, in seconds. PTV can guess wrong about a bus. */
private const val AGAIN = 120L

/** Knows what the rider has heard, so that everything is said once. */
class Narrator {
    private val told = mutableSetOf<String>()

    /** What to say now, in order. Nothing counts as heard while the rider wants less than its [detail]. */
    fun next(
        cues: List<Cue>,
        now: Long,
        detail: Detail,
    ): List<Cue> {
        cues.forEach { if (it.from - now >= AGAIN) told -= it.id }
        return cues.filter { it.detail <= detail && now in it.from..<it.until && told.add(it.id) }.sortedBy { it.from }
    }
}

/** Everything there is to say on this trip, in the words for this moment. [isOut] is whether they've set out already. */
fun Following.cues(
    now: Long,
    clock: Clock,
    isOut: Boolean = false,
): List<Cue> =
    buildList {
        val stages = itinerary.stages
        stages.forEachIndexed { i, stage ->
            val next = stages.getOrNull(i + 1) as? Stage.Ride
            when (stage) {
                is Stage.Walk -> {
                    val far = some(walkMinutes(stage.arrive - stage.depart).toInt(), "minute")
                    val leaves = next?.let { " The ${it.called} leaves at ${clock.time(it.depart)}." }.orEmpty()
                    val instruction = stage.via.trimEnd('.').ifEmpty { "Walk $far to ${next?.start ?: end}" }
                    val words = "${if (i == 0) "Leave now. " else ""}$instruction.$leaves"
                    if (i > 0 || !isOut) add(Cue("walk ${stage.foot} ${next?.keys}", Detail.Steps, stage.depart, stage.depart + FRESH, words))
                }
                is Stage.Ride -> addAll(itinerary.cues(i, stage, stages.getOrNull(i - 1)?.arrive, now))
            }
        }
        change(clock)?.let(::add)
        if (itinerary.bused == null) add(Cue("there ${itinerary.rides.lastOrNull()?.keys}", Detail.Steps, itinerary.arrive, itinerary.arrive + FRESH, "You’re at $end."))
    }.map { it.copy(text = aloud(it.text)) }

private val Following.end get() = destination.replace("/", ", ")

private fun Itinerary.cues(
    i: Int,
    ride: Stage.Ride,
    /** When the rider gets to the stop, or null when they start there. */
    there: Long?,
    now: Long,
): List<Cue> =
    buildList {
        val key = ride.keys.last()
        val stop = ride.names(ride.to.name)
        if (ride.depart - (there ?: 0) > READY) add(Cue("soon $key", Detail.Steps, ride.depart - READY, ride.depart - FRESH, "The ${ride.called}${if (ride.line.kind == Kind.Train) "" else " to ${sign(ride.toward)}"} leaves in ${left(ride.depart, now)}."))
        add(Cue("on $key", Detail.Steps, ride.depart + 15, ride.depart + 15 + FRESH, "Stay on for ${some(ride.calls.size - 1, "stop")}, to $stop."))
        ride.stays.forEach { stay ->
            val at = ride.calls.indexOfFirst { it.name == stay.at }
            val before = ride.calls.getOrNull(at - 1) ?: return@forEach
            add(Cue("stay $at $key", Detail.Steps, before.at, ride.calls[at].at + FRESH, "Stay on at ${ride.names(stay.at)}.${stay.becomes?.let { " This becomes the ${it.name} ${it.kind.word()}." }.orEmpty()}"))
        }
        // A ride this short says so as it starts.
        if (ride.arrive - ride.depart > READY) {
            add(Cue("off $key", Detail.GetOff, ride.arrive - READY, ride.arrive, "Get off in ${left(ride.arrive, now)} at $stop.${after(i)}"))
            // Straight after the one above it would only say the same again.
            val last = ride.calls[ride.calls.size - 2].at + 15
            if (last !in ride.arrive - READY - FRESH..ride.arrive - READY + FRESH) add(Cue("next $key", Detail.Steps, last, ride.arrive, "$stop is next."))
        }
    }

/** The minutes until [at] for something said within the last two of them. */
private fun left(
    at: Long,
    now: Long,
) = some(Math.ceilDiv(at - now, 60L).coerceIn(1, 2).toInt(), "minute")

/** What follows the ride at [i]. */
private fun Itinerary.after(i: Int): String {
    val walk = stages.getOrNull(i + 1) as? Stage.Walk
    if (walk != null && walk.via.isNotEmpty()) return " ${walk.via.trimEnd('.')}."
    val next = stages.getOrNull(if (walk == null) i + 1 else i + 2) as? Stage.Ride
    val far = walk?.let { "walk ${some(walkMinutes(it.arrive - it.depart).toInt(), "minute")}" }
    return when {
        next != null -> " Then ${far?.let { "$it to " }.orEmpty()}the ${next.called}."
        bused != null -> " Then take the replacement bus."
        else -> far?.let { " Then $it." }.orEmpty()
    }
}

/** Why the trip changed, and what to do instead. */
private fun Following.change(clock: Clock): Cue? {
    val change = switch ?: return null
    val on = itinerary.rides.getOrNull(change.at).takeIf { change.ride != null }
    val next = itinerary.rides.getOrNull(change.at + if (change.ride == null) 0 else 1)
    val same = next != null && next.line.id == change.rescue.line.id && !next.line.replaces
    val instead =
        listOfNotNull(
            on?.takeIf { change.isSooner(itinerary) }?.let { "Get off at ${it.names(it.to.name)}." },
            when {
                next != null -> if (same) "The next one is at ${clock.time(next.depart)}." else "Take the ${next.called} at ${clock.time(next.depart)}."
                itinerary.bused != null -> "Take the replacement bus from ${shortName(itinerary.bused.from).replace("/", ", ")}."
                else -> null
            },
        )
    // A time alone could be anything's when it's only heard.
    val at = clock.time(change.rescue.at)
    val why = change.says(itinerary, clock).removeSuffix(".").replace(at, "$at ${change.rescue.line.kind.word()}")
    return Cue("change ${change.rescue.hashCode()}", Detail.GetOff, 0, on?.arrive ?: next?.depart ?: itinerary.arrive, (listOf("$why.") + instead).joinToString(" "))
}

/** The turns that the rider is about to come to, [gone] metres into this walk. Two can be close enough to say together. */
fun Footpath.cues(
    gone: Double,
    walk: Stage.Walk,
): List<Cue> =
    turns.withIndex().filter { (_, it) -> it.at - gone in -PAST..NEAR }.map { (i, it) ->
        // Someone who hasn't set out yet is close to the first ones all along, and those come after how far the walk is.
        Cue("turn ${walk.foot} $i", Detail.Turns, if (gone < OUT && it.at <= NEAR) walk.depart + 10 else 0, walk.arrive, aloud("${it.said}."))
    }

/** Such as `Turn left onto Gold St` for `Left on Gold St`. */
private val Turn.said get() =
    when (direction) {
        Turn.Direction.Left -> "Turn left onto ${text.removePrefix("Left on ")}"
        Turn.Direction.Right -> "Turn right onto ${text.removePrefix("Right on ")}"
        else -> if (at > 0) "Keep going, onto ${text.removePrefix("Straight on to ")}" else "Start ${text.replaceFirstChar(Char::lowercase)}"
    }

/** Such as `86 tram`, or `Flinders Street train` by where it goes, which is what a platform's screens say. */
private val Stage.Ride.called get() = if (line.replaces) "replacement bus" else if (line.kind == Kind.Train) "${sign(toward)} train" else "${line.name} ${line.kind.word()}"

/** Where a walk to it ends. */
private val Stage.Ride.start get() = if (platform.firstOrNull()?.isDigit() == true) "${names(from.name)}, platform $platform" else names(from.name)

/** A stop without the street that the whole ride goes along, so `Gold St/Queens Pde` is `Gold St` on Queens Pde. */
private fun Stage.Ride.names(stop: String): String {
    val parts = shortName(stop).split('/')
    val own = parts.filter { part -> calls.count { part in shortName(it.name).split('/') } == 1 }
    return own.ifEmpty { parts }.joinToString()
}

/** Voices read `Pde` as it's written, and `St` can be a saint. */
private fun aloud(text: String) = SHORT.replace(text) { "${it.groupValues[1]} ${FULL.getValue(it.groupValues[2])}" }

private val FULL = mapOf("St" to "Street", "Rd" to "Road", "Pde" to "Parade", "Ave" to "Avenue", "Av" to "Avenue", "Gr" to "Grove", "Hwy" to "Highway", "Dr" to "Drive", "Ct" to "Court", "Cres" to "Crescent", "Bvd" to "Boulevard", "Tce" to "Terrace", "Pl" to "Place", "Sq" to "Square", "Ln" to "Lane")
private val SHORT = Regex("""(\w) (${FULL.keys.joinToString("|")})\b(?! [A-Z])""")
