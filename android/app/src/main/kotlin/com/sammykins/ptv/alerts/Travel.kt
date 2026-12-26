package com.sammykins.ptv.alerts

import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.Melbourne
import com.sammykins.ptv.ui.dayOf
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Part of a day, in half hours after midnight. There's none of it when both ends are the same. */
@Serializable
data class Span(
    val from: Int,
    val to: Int,
)

/** When the rider travels: some days of the week, each with a morning and an evening. */
@Serializable
data class Travel(
    val days: Set<DayOfWeek> = DayOfWeek.entries.take(5).toSet(),
    val morning: Span = Span(14, 18),
    val evening: Span = Span(32, 38),
) {
    private val spans get() = listOf(morning, evening).filter { it.from < it.to }

    /** Their travel times that start on this day, in Unix time. */
    fun on(day: LocalDate): List<LongRange> = if (day.dayOfWeek in days) spans.map { day.at(it.from)..<day.at(it.to) } else emptyList()

    /** The travel time that [at] is in, or else the next one. */
    fun next(at: Long): LongRange? = (0L..7).firstNotNullOfOrNull { n -> on(dayOf(at).plusDays(n)).firstOrNull { at <= it.last } }

    /** Such as `Mon to Fri` or `Mon, Wed, Fri`. */
    fun days(): String {
        val sorted = days.sorted()
        val name = { day: DayOfWeek -> day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
        return when {
            sorted.isEmpty() -> "No days"
            sorted.size == DayOfWeek.entries.size -> "Every day"
            sorted.size > 2 && sorted.last().value - sorted.first().value == sorted.lastIndex -> "${name(sorted.first())} to ${name(sorted.last())}"
            else -> sorted.joinToString(transform = name)
        }
    }

    /** Such as `7 to 9 am`, a line for each. */
    fun times(clock: Clock): String = spans.joinToString("\n") { clock.between(it.from, it.to) }.ifEmpty { "Never" }
}

private fun LocalDate.at(half: Int): Long {
    // Midnight at the end of a day is the start of the next.
    val day = plusDays((half / DAY).toLong())
    return day.atTime(half % DAY / 2, half % 2 * 30).atZone(Melbourne).toEpochSecond()
}

/** Half hours in a day. */
private const val DAY = 48
