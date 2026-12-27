package com.sammykins.ptv.nearby

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Due
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Way
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.counts
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.list
import com.sammykins.ptv.ui.minutesTo
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.quiet
import kotlin.math.roundToInt

/** How much of the future a strip shows, in minutes. */
private const val SPAN = 30

/**
 * How long the walk to a stop takes, in minutes, or 0 when the rider is as good as there. The streets make it a third longer
 * than a straight line, which is what the planner goes by too.
 */
fun Way.walk(): Int = if (metres > 100) Math.ceilDiv(metres, 63) else 0

/** What hasn't left yet, however it's running. */
fun Way.ahead(now: Long): List<Due> = next.filter { it.at > now - 30 }

/** The first one that the rider can still walk to. */
fun Way.best(now: Long): Due? = ahead(now).filter { it.gone == Gone.No }.let { running -> running.firstOrNull { it.at - now >= walk() * 60 } ?: running.firstOrNull() }

/** The times that every strip below shares. */
@Composable
fun Axis(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().clearAndSetSemantics {}) {
        for (minutes in listOf(10, 20, SPAN)) {
            val text = if (minutes == 10) "10 min" else "$minutes"
            // The last one ends where the strips do, and the others are over their minute.
            val place = if (minutes == SPAN) Modifier.align(Alignment.TopEnd) else Modifier.layout { it, room -> it.measure(room.copy(minWidth = 0)).let { text -> layout(room.maxWidth, text.height) { text.place((room.maxWidth * minutes / SPAN.toFloat() - text.width / 2f).roundToInt(), 0) } } }
            Text(text, place, MaterialTheme.colorScheme.quiet, style = Type.small)
        }
    }

/**
 * The next half hour at the rider's stop. The dots are the walk there, so whatever is over them has gone before the
 * rider arrives. The first one that they can catch is bigger, and one that only the timetable knows is an outline.
 */
@Composable
fun Strip(
    line: Line,
    way: Way,
    now: Long,
    modifier: Modifier = Modifier,
) {
    val colours = MaterialTheme.colorScheme
    val (item, quiet, strong) = Triple(colours.item, colours.quiet, colours.onBackground)
    val over = colours.surfaceContainerHighest
    val wrong = colours.error
    val fill = line.on(item)
    val glyph = rememberVectorPainter(Glyphs.of(line.kind))
    val cross = rememberVectorPainter(Glyphs.Remove)
    val walk = way.walk()
    val best = way.best(now)
    val marks = way.ahead(now).filter { it.at - now < SPAN * 60 }
    val clock = LocalClock.current
    Canvas(modifier.fillMaxWidth().height(28.dp).clearAndSetSemantics { contentDescription = words(way, best, now, clock) }) {
        val x = { at: Long -> (size.width * (at - now) / (SPAN * 60f)).coerceAtLeast(0f) }
        val far = size.width * walk / SPAN
        if (walk > 0) {
            val dot = 3.dp.toPx()
            drawLine(quiet, Offset(10.dp.toPx(), 14.dp.toPx()), Offset(far - 5.dp.toPx(), 14.dp.toPx()), dot, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0f, dot * 2)))
        }
        if (far < size.width) drawRoundRect(fill.copy(alpha = 0.34f).compositeOver(item), Offset(far, 12.dp.toPx()), Size(size.width - far, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
        drawRoundRect(strong, Offset(0f, 4.dp.toPx()), Size(4.dp.toPx(), 20.dp.toPx()), CornerRadius(2.dp.toPx()))
        // The next one is on top of those behind it.
        clipRect(left = -6.dp.toPx(), top = -6.dp.toPx(), bottom = size.height + 6.dp.toPx()) {
            for (due in marks.asReversed()) {
                val missed = due.at - now < walk * 60
                when {
                    due.gone != Gone.No -> mark(x(due.at), 24.dp.toPx(), over, wrong, item, cross)
                    missed -> mark(x(due.at), 24.dp.toPx(), over, quiet, item, glyph)
                    due.late == null -> mark(x(due.at), if (due === best) 28.dp.toPx() else 24.dp.toPx(), item, strong, item, glyph, edge = fill)
                    else -> mark(x(due.at), if (due === best) 28.dp.toPx() else 24.dp.toPx(), fill, fill.ink, item, glyph)
                }
            }
        }
    }
}

/** A vehicle on a strip, with a [gap] around it that keeps it apart from the one behind. */
private fun DrawScope.mark(
    x: Float,
    side: Float,
    colour: Color,
    ink: Color,
    gap: Color,
    glyph: Painter,
    edge: Color? = null,
) {
    val round = side / 3
    val space = 3.dp.toPx()
    val at = Offset(x, (size.height - side) / 2)
    drawRoundRect(gap, at - Offset(space, space), Size(side + 2 * space, side + 2 * space), CornerRadius(round + space))
    drawRoundRect(colour, at, Size(side, side), CornerRadius(round))
    if (edge != null) {
        val wide = 2.dp.toPx()
        drawRoundRect(edge, at + Offset(wide / 2, wide / 2), Size(side - wide, side - wide), CornerRadius(round - wide / 2), Stroke(wide))
    }
    val inside = 13.dp.toPx()
    translate(at.x + (side - inside) / 2, at.y + (side - inside) / 2) { with(glyph) { draw(Size(inside, inside), colorFilter = ColorFilter.tint(ink)) } }
}

/** What comes after the best one, for someone who can't see the strip. */
private fun words(
    way: Way,
    best: Due?,
    now: Long,
    clock: Clock,
): String {
    val say = { due: Due -> if (due.counts(now)) "${minutesTo(due.at, now)} min" else clock.time(due.at) }
    val running = way.ahead(now).filter { it.gone == Gone.No && it.at - now < SPAN * 60 }
    val soon = running.filter { best != null && it.at < best.at }.map(say)
    val later = running.filter { best != null && it.at > best.at }.map(say)
    val walk = way.walk().takeIf { it > 0 }?.let { "$it min walk" }
    return listOfNotNull(walk, soon.takeIf { it.isNotEmpty() }?.let { "too soon to walk to: ${list(it)}" }, later.takeIf { it.isNotEmpty() }?.let { "then ${list(it)}" }).joinToString(", ")
}
