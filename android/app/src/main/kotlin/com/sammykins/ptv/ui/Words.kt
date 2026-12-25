package com.sammykins.ptv.ui

import com.sammykins.ptv.planner.Kind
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
