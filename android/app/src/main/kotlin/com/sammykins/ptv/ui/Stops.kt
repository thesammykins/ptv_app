package com.sammykins.ptv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Call

/** What a stop is to the rider. */
enum class StopIs { Ahead, Passed, WhereTheyGetOff, Beyond }

/** The space beside the times that the line is drawn down the middle of. */
private val RAIL = 20.dp
private val SIDE = 16.dp
private val GAP = 8.dp

/** How far across a list of stops the middle of the line is. */
@Composable
fun railMiddle(): Dp = SIDE + timeWidth() + GAP + RAIL / 2

/** Which part of a list of stops the rider is on the line for, such as from 2.5 to 6 for halfway from the third stop to the seventh. */
class Reach(
    val from: () -> Float,
    val to: () -> Float,
)

/** The stop at [i] on its line. A list of them is one long piece, with the line running through it. */
@Composable
fun StopRow(
    call: Call,
    i: Int,
    last: Boolean,
    colour: Color,
    height: Dp,
    reach: Reach,
    modifier: Modifier = Modifier,
    what: StopIs = StopIs.Ahead,
    /** A few words after the name. */
    note: String? = null,
) {
    val colours = MaterialTheme.colorScheme
    val background = colours.item
    val strong = colours.onBackground
    val off = what == StopIs.WhereTheyGetOff
    val weight = if (off) FontWeight.Bold else FontWeight.Normal
    val name = if (what == StopIs.Passed || what == StopIs.Beyond || call.passes) colours.quiet else colours.onBackground
    val end = animateFloatAsState(if (off) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "end")
    Row(modifier.fillMaxWidth().height(height).padding(horizontal = SIDE), Arrangement.spacedBy(GAP), Alignment.CenterVertically) {
        Text(if (call.passes) "" else LocalClock.current.time(call.at), Modifier.width(timeWidth()), if (i == 0 || off) name else colours.quiet, style = Type.small, fontWeight = weight)
        Box(
            Modifier.width(RAIL).fillMaxHeight().drawBehind {
                val middle = Offset(size.width / 2, size.height / 2)
                val (top, bottom) = (if (i == 0) middle.y else 0f) to (if (last) middle.y else size.height)
                rail(colour, top, bottom, 0.28f)
                val (from, to) = middle.y + (reach.from() - i) * size.height to middle.y + (reach.to() - i) * size.height
                rail(colour, from.coerceIn(top, bottom), to.coerceIn(top, bottom), 1f)
                if (call.passes) return@drawBehind
                val on = from <= middle.y + 1 && to >= middle.y - 1
                val ring = if (on) colour else colour.copy(alpha = 0.4f).compositeOver(background)
                drawCircle(ring, 6.dp.toPx(), middle)
                drawCircle(background, 3.dp.toPx(), middle)
                if (end.value > 0.01f) {
                    val side = 20.dp.toPx() * end.value
                    val edge = 4.dp.toPx() * end.value
                    square(background, middle, side)
                    square(strong, middle, side - edge)
                }
            },
        )
        Text(stopName(call.name), Modifier.weight(1f), name, style = Type.body, fontWeight = weight, textDecoration = if (call.passes) TextDecoration.LineThrough else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (call.passes) Text("Won’t stop", color = colours.error, style = Type.small, maxLines = 1) else note?.let { Text(it, color = colours.quiet, style = Type.small, maxLines = 1) }
    }
}

private fun DrawScope.rail(
    colour: Color,
    from: Float,
    to: Float,
    alpha: Float,
) {
    if (to > from) drawRect(colour, Offset(size.width / 2 - 3.dp.toPx(), from), Size(6.dp.toPx(), to - from), alpha)
}

private fun DrawScope.square(
    colour: Color,
    middle: Offset,
    side: Float,
) = drawRoundRect(colour, middle - Offset(side / 2, side / 2), Size(side, side), CornerRadius(side / 3))

/** The line is thin where a replacement bus runs past stations that the trains stop at. */
@Composable
fun MissedStops(
    names: List<String>,
    colour: Color,
    alpha: Float = 1f,
) = Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = SIDE), Arrangement.spacedBy(GAP)) {
    Spacer(Modifier.width(timeWidth()))
    Box(Modifier.width(RAIL).fillMaxHeight().drawBehind { drawRect(colour, Offset(size.width / 2 - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height), alpha) })
    Text("Doesn’t stop at ${list(names.map(::shortName), "or")}", Modifier.padding(vertical = 8.dp), MaterialTheme.colorScheme.quiet, style = Type.small)
}
