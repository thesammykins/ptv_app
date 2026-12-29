package com.sammykins.ptv.nearby

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ColorScheme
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
import com.sammykins.ptv.ui.coat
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
    val glyph = rememberVectorPainter(Glyphs.of(line))
    val cross = rememberVectorPainter(Glyphs.Remove)
    val clock = LocalClock.current
    Canvas(modifier.fillMaxWidth().height(STRIP).clearAndSetSemantics { contentDescription = words(way, way.best(now), now, clock) }) { strip(way, now, Inks.of(line, colours), glyph, cross) }
}

val STRIP = 28.dp

/** What's still to come within the half hour that a strip shows. */
fun Way.soon(now: Long): List<Due> = ahead(now).filter { it.at - now < SPAN * 60 }

/** What to draw a line's strip in. */
class Inks(
    /** Behind it. */
    val ground: Color,
    val strong: Color,
    val quiet: Color,
    /** Around something that the rider can't catch. */
    val over: Color,
    val error: Color,
    /** Around a vehicle, which is in [mark]. */
    val coat: Color,
    val mark: Color,
    /** The road that they come along. */
    val road: Color,
) {
    companion object {
        /** In the colours of the phone's wallpaper, with the line's own on its road and its vehicles. */
        fun of(
            line: Line,
            colours: ColorScheme,
            ground: Color = colours.item,
        ) = Inks(ground, colours.onBackground, colours.quiet, colours.surfaceContainerHighest, colours.error, line.coat, line.coat.ink, line.on(ground).copy(alpha = 0.34f).compositeOver(ground))

        /** On the line's own colour, where everything is in black or white. */
        fun on(line: Line): Inks {
            val (ground, ink) = line.fill to line.fill.ink
            val faint = { alpha: Float -> ink.copy(alpha = alpha).compositeOver(ground) }
            return Inks(ground, ink, faint(0.76f), faint(0.24f), ink, ink, ground, faint(0.34f))
        }
    }
}

/** Draws a [Strip] over everything there is to draw on. [glyph] is the line's vehicle, and [cross] is for one that isn't coming. */
fun DrawScope.strip(
    way: Way,
    now: Long,
    inks: Inks,
    glyph: Painter,
    cross: Painter,
) {
    val (quiet, strong) = inks.quiet to inks.strong
    val item = inks.ground
    val walk = way.walk()
    val best = way.best(now)
    val x = { at: Long -> (size.width * (at - now) / (SPAN * 60f)).coerceAtLeast(0f) }
    val far = size.width * walk / SPAN
    if (walk > 0) {
        val dot = 3.dp.toPx()
        drawLine(quiet, Offset(10.dp.toPx(), 14.dp.toPx()), Offset(far.coerceAtMost(size.width) - 5.dp.toPx(), 14.dp.toPx()), dot, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0f, dot * 2)))
    }
    if (far < size.width) drawRoundRect(inks.road, Offset(far, 12.dp.toPx()), Size(size.width - far, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
    drawRoundRect(strong, Offset(0f, 4.dp.toPx()), Size(4.dp.toPx(), 20.dp.toPx()), CornerRadius(2.dp.toPx()))
    // The next one is on top of those behind it.
    clipRect(left = -6.dp.toPx(), top = -6.dp.toPx(), bottom = size.height + 6.dp.toPx()) {
        for (due in way.soon(now).asReversed()) {
            val missed = due.at - now < walk * 60
            when {
                due.gone != Gone.No -> mark(x(due.at), 24.dp.toPx(), inks.over, inks.error, item, cross)
                missed -> mark(x(due.at), 24.dp.toPx(), inks.over, quiet, item, glyph)
                due.late == null -> mark(x(due.at), if (due === best) 28.dp.toPx() else 24.dp.toPx(), item, strong, item, glyph, edge = inks.coat.on(item))
                else -> mark(x(due.at), if (due === best) 28.dp.toPx() else 24.dp.toPx(), inks.coat, inks.mark, item, glyph)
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
    val middle = Offset(x + side / 2, size.height / 2)
    drawCircle(gap, side / 2 + 3.dp.toPx(), middle)
    drawCircle(colour, side / 2, middle)
    if (edge != null) {
        val wide = 2.dp.toPx()
        drawCircle(edge, (side - wide) / 2, middle, style = Stroke(wide))
    }
    val inside = side * 0.63f
    translate(middle.x - inside / 2, middle.y - inside / 2) { with(glyph) { draw(Size(inside, inside), colorFilter = ColorFilter.tint(ink)) } }
}

/** What comes after the best one, for someone who can't see the strip. */
fun words(
    way: Way,
    best: Due?,
    now: Long,
    clock: Clock,
): String {
    val say = { due: Due -> if (due.counts(now)) "${minutesTo(due.at, now)} min" else clock.time(due.at) }
    val running = way.ahead(now).filter { it.gone == Gone.No && it.at - now < SPAN * 60 }
    val soon = running.filter { best != null && it.at < best.at }.map(say).distinct()
    val later = running.filter { best != null && it.at > best.at }.map(say).distinct()
    val walk = way.walk().takeIf { it > 0 }?.let { "$it min walk" }
    return listOfNotNull(walk, soon.takeIf { it.isNotEmpty() }?.let { "too soon to walk to: ${list(it)}" }, later.takeIf { it.isNotEmpty() }?.let { "then ${list(it)}" }).joinToString(", ")
}
