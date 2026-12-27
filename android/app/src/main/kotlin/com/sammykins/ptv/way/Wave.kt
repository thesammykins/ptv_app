package com.sammykins.ptv.way

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.ground
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.quiet
import kotlin.math.PI
import kotlin.math.sin

/** A length of the trip in one colour, or none for walking and waiting. */
data class Stretch(
    val from: Long,
    val till: Long,
    val line: Line?,
) {
    val seconds get() = till - from
}

fun Itinerary.stretches(): List<Stretch> =
    buildList {
        var at = depart
        for (stage in stages) {
            if (stage.depart - at > 30) add(Stretch(at, stage.depart, null))
            when (stage) {
                is Stage.Walk -> add(Stretch(stage.depart, stage.arrive, null))
                is Stage.Ride -> stage.parts.forEach { add(Stretch(it.depart, it.arrive, it.line)) }
            }
            at = stage.arrive
        }
    }.filter { it.seconds > 0 }

/** The whole trip as a bar. What's behind is solid, what's ahead is faint, and the ride that the rider is on makes waves. */
@Composable
fun Wave(
    trip: Itinerary,
    now: Long,
    modifier: Modifier,
) {
    val grey = MaterialTheme.colorScheme.quiet
    val ink = MaterialTheme.colorScheme.onBackground
    val ground = MaterialTheme.colorScheme.ground
    val drawing =
        Modifier.drawWithCache {
            val all = trip.stretches()
            val thick = 10.dp.toPx()
            val cap = thick / 2
            val gap = 5.dp.toPx()
            val middle = size.height / 2
            // Every stretch gets room for its round ends, however short it is.
            val room = (size.width - gap * (all.size - 1) - thick * all.size).coerceAtLeast(0f)
            val total = all.sumOf { it.seconds }.toFloat()
            val pieces = mutableListOf<Piece>()
            var head = if (now <= trip.depart) 0f else size.width
            var x = 0f
            for (stretch in all) {
                val wide = thick + room * stretch.seconds / total
                val left = x + cap
                val right = maxOf(left + 0.1f, x + wide - cap)
                val colour = stretch.line?.on(ground) ?: grey
                val behind = if (stretch.line == null) 0.6f else 1f
                val ahead = if (stretch.line == null) 0.25f else 0.38f
                if (now >= stretch.till) {
                    pieces += Piece(flat(left, right, middle), colour, behind)
                } else if (now <= stretch.from) {
                    // Between two stretches the rider is about to start this one.
                    if (now > trip.depart) head = minOf(head, x)
                    pieces += Piece(flat(left, right, middle), colour, ahead)
                } else {
                    val at = x + wide * (now - stretch.from) / stretch.seconds
                    head = at
                    val clear = cap + 4.dp.toPx()
                    if (at - clear > left) {
                        val path = if (stretch.line == null) flat(left, at - clear, middle) else waves(left, at - clear, middle, 26.dp.toPx(), 5.dp.toPx(), 8.dp.toPx())
                        pieces += Piece(path, colour, behind)
                    }
                    if (right > at + clear) pieces += Piece(flat(at + clear, right, middle), colour, ahead)
                }
                x += wide + gap
            }
            val line = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val mark = Size(5.dp.toPx(), 30.dp.toPx())
            val corner = Offset((head - mark.width / 2).coerceIn(0f, size.width - mark.width), middle - mark.height / 2)
            onDrawBehind {
                for (piece in pieces) drawPath(piece.path, piece.colour, piece.alpha, line)
                drawRoundRect(ink, corner, mark, CornerRadius(mark.width / 2))
            }
        }
    Box(modifier.fillMaxWidth().height(34.dp).clearAndSetSemantics {}.then(drawing))
}

private class Piece(
    val path: Path,
    val colour: Color,
    val alpha: Float,
)

private fun flat(
    from: Float,
    till: Float,
    y: Float,
) = Path().apply {
    moveTo(from, y)
    lineTo(till, y)
}

/** Waves that calm down over the last [ease] at both ends, so they meet the flat parts. */
private fun waves(
    from: Float,
    till: Float,
    y: Float,
    long: Float,
    high: Float,
    ease: Float,
) = Path().apply {
    moveTo(from, y)
    var x = from
    while (x < till) {
        val calm = minOf(1f, (x - from) / ease, (till - x) / ease)
        lineTo(x, y - high * calm * sin((x - from) / long * 2 * PI.toFloat()))
        x += long / 16
    }
    lineTo(till, y)
}
