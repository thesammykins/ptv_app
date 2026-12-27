package com.sammykins.ptv.trips

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.label
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.word

/** Where each minute goes across the screen, the same for every trip on the list. */
class Scale(
    private val from: Long,
    private val till: Long,
    val width: Float,
) {
    fun x(at: Long): Float = (at - from) * width / (till - from)

    /** The times to mark, few enough to read. */
    val marks: List<Long> =
        buildList {
            val span = till - from
            val every = listOf(15L, 30, 60, 120, 240, 480).map { it * 60 }.first { span / it <= 5 || it == 480 * 60L }
            var at = Math.ceilDiv(from, every) * every
            while (at <= till) {
                add(at)
                at += every
            }
        }

    companion object {
        private const val STEP = 300L

        fun over(
            trips: List<Itinerary>,
            width: Float,
        ) = Scale(Math.floorDiv(trips.minOf { it.depart }, STEP) * STEP, Math.ceilDiv(trips.maxOf { it.arrive }, STEP) * STEP, width)
    }
}

private val tiny = Type.small.copy(fontSize = 12.sp)

@Composable
fun Axis(
    scale: Scale,
    modifier: Modifier = Modifier,
) {
    val clock = LocalClock.current
    val colour = MaterialTheme.colorScheme.quiet
    val ruler = rememberTextMeasurer()
    val height = with(LocalDensity.current) { tiny.lineHeight.toDp() }
    Canvas(modifier.fillMaxWidth().height(height)) {
        for (at in scale.marks) {
            val text = ruler.measure(clock.time(at), tiny)
            val x = scale.x(at) - text.size.width / 2
            if (x >= 0 && x + text.size.width <= size.width) drawText(text, colour, Offset(x, 0f))
        }
    }
}

/** A trip drawn to scale: a bar for each ride with its line's name under it, and dots for walks. */
@Composable
fun Bar(
    trip: Itinerary,
    scale: Scale,
    modifier: Modifier = Modifier,
) {
    val colour = LocalContentColor.current
    val quiet = MaterialTheme.colorScheme.quiet
    val ground = MaterialTheme.colorScheme.item
    val ruler = rememberTextMeasurer()
    val glyphs = Kind.entries.associateWith { rememberVectorPainter(Glyphs.of(it)) }
    val rides = trip.rides.flatMap { it.parts }
    val said = rides.joinToString(", then ") { "${it.line.name} ${it.line.kind.word()}" }
    val height = with(LocalDensity.current) { 36.dp + tiny.lineHeight.toDp() }
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = said }) {
        val thick = 32.dp.toPx()
        for (walk in trip.stages.filterIsInstance<Stage.Walk>()) {
            val dots = PathEffect.dashPathEffect(floatArrayOf(0f, 5.dp.toPx()))
            drawLine(quiet, Offset(scale.x(walk.depart), thick / 2), Offset(scale.x(walk.arrive), thick / 2), 2.dp.toPx(), StrokeCap.Round, dots)
        }
        for (part in rides) {
            val left = scale.x(part.depart)
            val wide = (scale.x(part.arrive) - left - 1.dp.toPx()).coerceAtLeast(3.dp.toPx())
            val fill = part.line.on(ground)
            drawRoundRect(fill, Offset(left, 0f), Size(wide, thick), CornerRadius(10.dp.toPx().coerceAtMost(wide / 2)))
            val glyph = 14.dp.toPx()
            if (wide > glyph + 3.dp.toPx()) {
                translate(left + (wide - glyph) / 2, (thick - glyph) / 2) {
                    with(glyphs.getValue(part.line.kind)) { draw(Size(glyph, glyph), colorFilter = ColorFilter.tint(fill.ink)) }
                }
            }
        }
        for ((name, x) in names(rides, scale, ruler, 8.dp.toPx())) drawText(ruler, name, Offset(x, 35.dp.toPx()), tiny.copy(color = colour), softWrap = false)
    }
}

/** Puts each name under its bar, and moves it over when the next one needs the room. */
private fun names(
    rides: List<Part>,
    scale: Scale,
    ruler: TextMeasurer,
    gap: Float,
): List<Pair<String, Float>> {
    val widths = rides.map { ruler.measure(it.line.label, tiny, softWrap = false).size.width }
    val at = FloatArray(rides.size)
    for (i in rides.indices) at[i] = maxOf(scale.x(rides[i].depart), if (i == 0) 0f else at[i - 1] + widths[i - 1] + gap)
    var end = scale.width
    for (i in rides.indices.reversed()) {
        at[i] = minOf(at[i], end - widths[i]).coerceAtLeast(0f)
        end = at[i] - gap
    }
    return rides.indices.map { rides[it].line.label to at[it] }
}
