package com.sammykins.ptv.alerts

import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Replaced
import com.sammykins.ptv.planner.Trouble
import com.sammykins.ptv.timetable.Timetables
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.Melbourne
import com.sammykins.ptv.ui.dayOf
import com.sammykins.ptv.ui.fullDay
import com.sammykins.ptv.ui.rest
import com.sammykins.ptv.ui.shortName
import java.time.Instant
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Something to tell the rider about [lines] that they follow. [ids] are what they'll have heard about then. */
data class Alert(
    val ids: List<String>,
    val lines: List<FollowedLine>,
    val said: Said,
    /** Work that PTV planned can wait until they look. */
    val planned: Boolean,
)

/** What an alert says. */
data class Said(
    val title: String,
    val text: String,
)

/** Finds what the rider should hear about the lines that they follow. */
class Watcher(
    private val follows: Follows,
    private val timetables: Timetables,
    private val now: () -> Long,
) {
    /** Trouble on their lines now, when they're travelling and haven't heard about it. */
    suspend fun trouble(): List<Alert> {
        if (follows.lines.isEmpty() || !isTravelling) return emptyList()
        return news(timetables.glance { watch(follows.lines.map { it.line.id }, now()) }.orEmpty())
    }

    private val isTravelling get() = now().let { follows.travel.next(it)?.contains(it) == true }

    /** What of this the rider should hear about now. */
    fun news(troubles: List<Trouble>): List<Alert> {
        if (!isTravelling) return emptyList()
        return troubles.filter { follows.isNew(it.notice.id) }.groupBy { Said(it.notice.title, it.notice.rest()) }.map { (said, same) ->
            val about = same.flatMap { it.lines }.toSet()
            Alert(same.map { it.notice.id }, follows.lines.filter { it.line.id in about }, said, planned = false)
        }
    }

    /** Buses that replace trains on their lines, from 6 pm the evening before they first touch the rider's travel times. */
    suspend fun works(clock: Clock): List<Alert> {
        val at = now()
        val trains = follows.lines.filter { it.line.kind == Kind.Train }
        if (trains.isEmpty()) return emptyList()
        val days = timetables.glance { works(trains.map { it.line.id }, dayOf(at).minusDays(1).toEpochDay()) }.orEmpty()
        return days
            .stretches()
            .filter { follows.isNew(it.id) && it.touches(follows.travel, at)?.let { day -> at >= evening(day.minusDays(1)) } == true }
            .groupBy { Said("Buses replace trains", it.words(at, clock)) }
            .map { (said, same) -> Alert(same.map { it.id }, trains.filter { f -> same.any { it.line == f.line.id } }, said, planned = true) }
    }

    companion object {
        private const val EVENING = 18

        /** When to say what the next day holds. */
        fun evening(day: LocalDate): Long = day.atTime(EVENING, 0).atZone(Melbourne).toEpochSecond()
    }
}

/** Days in a row when the same part of a line has no trains. */
internal data class Stretch(
    val line: String,
    val days: List<Replaced>,
) {
    private val last get() = LocalDate.ofEpochDay(days.last().day)

    /** Goes by the last day, because a new timetable can leave out the ones that have passed. */
    val id get() = "works $line ${days.last().day} ${days.last().ends.joinToString("-")}"

    /** The first day from now on that has buses in the rider's travel times. */
    fun touches(
        travel: Travel,
        at: Long,
    ): LocalDate? =
        days.firstNotNullOfOrNull { works ->
            generateSequence(dayOf(works.from)) { it.plusDays(1) }
                .takeWhile { it <= dayOf(works.until) }
                .firstOrNull { day -> travel.on(day).any { it.first < works.until && it.last >= works.from && it.last >= at } }
        }

    /** Such as `Parliament to Camberwell, from Wednesday night until Sunday 10 January`. */
    fun words(
        at: Long,
        clock: Clock,
    ): String {
        val first = days.first()
        val start = "${LocalDate.ofEpochDay(first.day).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}${if (first.isNight) " night" else ""}"
        val times =
            when {
                days.all { it.isNight } -> "from ${clock.full(days.minBy { it.starts.toLocalTime() }.from)} ${if (days.size == 1) "on" else "each night until"} ${fullDay(last)}"
                days.size == 1 -> "on ${fullDay(last)}"
                first.from > at -> "from $start until ${fullDay(last)}"
                else -> "until ${fullDay(last)}"
            }
        return if (first.ends.isEmpty()) times.replaceFirstChar { it.uppercase() } else "${first.ends.joinToString(" to ", transform = ::shortName)}, $times"
    }
}

private val Replaced.starts get() = Instant.ofEpochSecond(from).atZone(Melbourne)

/** Whether the first bus leaves in the evening, or after midnight at the end of the day. */
private val Replaced.isNight get() = starts.hour >= NIGHT || starts.toLocalDate().toEpochDay() > day

private const val NIGHT = 18

internal fun List<Replaced>.stretches(): List<Stretch> {
    val out = mutableListOf<Stretch>()
    for (day in this) {
        val before = out.lastOrNull()
        if (before != null && before.line == day.line && before.days.last().let { it.day + 1 == day.day && it.ends == day.ends }) {
            out[out.lastIndex] = before.copy(days = before.days + day)
        } else {
            out += Stretch(day.line, listOf(day))
        }
    }
    return out
}
