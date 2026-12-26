package com.sammykins.ptv.ui

import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Notice
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

val Melbourne: ZoneId = ZoneId.of("Australia/Melbourne")

fun dayOf(at: Long): LocalDate = Instant.ofEpochSecond(at).atZone(Melbourne).toLocalDate()

/** Writes times the way the phone is set to. */
class Clock(
    private val hours24: Boolean,
) {
    private val short = DateTimeFormatter.ofPattern(if (hours24) "H:mm" else "h:mm", Locale.ENGLISH)

    /** Such as `5:45`, where the rider can tell which half of the day it is. */
    fun time(at: Long): String = short.format(Instant.ofEpochSecond(at).atZone(Melbourne))

    /** Such as `5:45 pm`. */
    fun full(at: Long): String {
        val half = if (Instant.ofEpochSecond(at).atZone(Melbourne).hour < 12) "am" else "pm"
        return if (hours24) time(at) else "${time(at)} $half"
    }

    /** Such as `7 to 9 am` or `11:30 am to 1 pm`, from half hours after midnight. */
    fun between(
        from: Int,
        to: Int,
    ): String {
        val time = { half: Int ->
            val (hour, minute) = half / 2 % 24 to if (half % 2 == 1) ":30" else ""
            if (hours24) "$hour${minute.ifEmpty { ":00" }}" else "${(hour + 11) % 12 + 1}$minute"
        }
        val side = { half: Int -> if (hours24) "" else if (half / 2 % 24 < 12) " am" else " pm" }
        return "${time(from)}${side(from).takeIf { it != side(to) }.orEmpty()} to ${time(to)}${side(to)}"
    }

    /** Such as `5:45`, or `5:45 am` when that isn't today. */
    fun on(
        at: Long,
        now: Long,
    ): String = if (dayOf(at) == dayOf(now)) time(at) else full(at)
}

/** Such as `Today`, `Tomorrow` or `Sat 26 Dec`. */
fun dayName(
    day: LocalDate,
    today: LocalDate,
): String =
    when (day) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> {
            val week = day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
            "$week ${day.dayOfMonth} ${day.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
        }
    }

private val DAY_AND_MONTH = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)

/** Such as `28 March`. */
fun dayAndMonth(day: LocalDate): String = DAY_AND_MONTH.format(day)

/** Such as `Sunday 10 January`. */
fun fullDay(day: LocalDate): String = "${day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${dayAndMonth(day)}"

/** The day of a service that leaves [at], as riders think of it. */
fun tonight(at: Long): String = if (Instant.ofEpochSecond(at).atZone(Melbourne).hour in 4..16) "today" else "tonight"

/** Such as `Reservoir, Epping and Mernda`. */
fun list(
    items: List<String>,
    and: String = "and",
): String = if (items.size < 2) items.joinToString() else "${items.dropLast(1).joinToString()} $and ${items.last()}"

fun some(
    n: Int,
    what: String,
) = if (n == 1) "1 $what" else "$n ${what}s"

/** Such as `48 min` or `1 h 5 min`, counted as a clock shows it. */
fun length(
    from: Long,
    to: Long,
): String {
    val minutes = (to / 60 - from / 60).toInt()
    return when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }
}

/** Whole minutes to walk somewhere, and never none. */
fun walkMinutes(seconds: Long): Long = ((seconds + 30) / 60).coerceAtLeast(1)

fun late(seconds: Long?): String? = seconds?.takeIf { it >= 60 }?.let { "${it / 60} min late" }

/** Such as `The 4:24 is 10 min late`, for beside an [at] of 4:34. A delay alone reads as one still to add. */
fun late(
    at: Long,
    seconds: Long?,
    clock: Clock,
): String? = late(seconds)?.let { "The ${clock.time(at - (seconds ?: 0))} is $it" }

fun Kind.word(): String = name.lowercase(Locale.ENGLISH)

fun Kind.words(): String = word() + if (this == Kind.Bus || this == Kind.Coach) "es" else "s"

/** Such as `Mernda bus` for the one that stands in for its trains, where nothing else says that it's a bus. */
val Line.label get() = if (replaces) "$name bus" else name

/** What a notice says after its title. */
fun Notice.rest(): String = text.removePrefix(title).trimStart('.', ' ').replaceFirstChar { it.uppercase() }

/** Such as `Allow up to 30 min extra`. */
fun Notice.allow(): String? = extra?.let { "Allow up to $it min extra" }

/** What a notice asks riders on their way to do. */
fun Notice.advice(): String? = text.split(". ").firstOrNull { it.startsWith("Check ") }?.removeSuffix(".")

private val NUMBER_IN_FRONT = Regex("""^(\d+\w?)-""")
private val NUMBER_BEHIND = Regex(""" #(\w+)$""")
private val STOP_BEHIND = Regex(""" - Stop \w+$""")

/** PTV writes a tram stop's number as `138-Luna Park` or `Spencer St #122`. */
fun stopNumber(name: String): String? = (NUMBER_IN_FRONT.find(name) ?: NUMBER_BEHIND.find(name))?.groupValues?.get(1)

/** A stop without its number, such as `Luna Park` or `Clifton Hill Station`. */
fun stopName(name: String): String =
    name
        .replace(NUMBER_IN_FRONT, "")
        .replace(NUMBER_BEHIND, "")
        .replace(" Railway Station", " Station")

/** Such as `Clifton Hill`, where it can only be a station. */
fun shortName(name: String): String = stopName(name).removeSuffix(" Station")

/** The last street of a corner, which is the one across the line. */
fun street(name: String): String = shortName(name).split('/').last()

/** What the front of the vehicle says. Trams that stop short add a stop number. */
fun sign(toward: String): String = toward.replace(STOP_BEHIND, "").removeSuffix(" Station")
