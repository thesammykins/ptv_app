package com.sammykins.ptv.widget

import com.sammykins.ptv.nearby.best
import com.sammykins.ptv.nearby.group
import com.sammykins.ptv.nearby.walk
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Nearby
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.planner.Way
import kotlinx.serialization.Serializable
import kotlin.math.abs

/** What PTV last said about the lines near the rider. */
@Serializable
data class News(
    /** When it said so, as Unix time. */
    val at: Long,
    val here: Here,
    val near: Nearby,
    /** Whether the live feeds answered, or had nothing to say because no line is close. */
    val live: Boolean,
) {
    fun isOld(now: Long) = age(now) >= HOLD

    /** In seconds. The phone's clock may have been put back since. */
    fun age(now: Long) = abs(now - at)

    /** Whether everything it knew of has left, which says nothing about what else there is. */
    fun isSpent(now: Long) = near.lines.isNotEmpty() && near.lines.closest(1, now).isEmpty()

    /** Without the live times, which leaves clock times and outlines. The minutes would go on counting down to a time that nobody has checked. */
    fun timetabled() = copy(near = near.copy(lines = near.lines.map { line -> line.copy(ways = line.ways.map { way -> way.copy(next = way.next.map { it.copy(late = null) }) }) }))

    companion object {
        /** How long to count down on what PTV said, in seconds. */
        const val HOLD = 900L
    }
}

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
