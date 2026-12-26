package com.sammykins.ptv.ui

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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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

/** A stop on its line. A list of them is one long piece, with the line running through it. */
@Composable
fun StopRow(
    call: Call,
    first: Boolean,
    last: Boolean,
    colour: Color,
    height: Dp,
    modifier: Modifier = Modifier,
    what: StopIs = StopIs.Ahead,
    /** A few words after the name. */
    note: String? = null,
) {
    val colours = MaterialTheme.colorScheme
    val background = colours.item
    val off = what == StopIs.WhereTheyGetOff
    val faint = if (what == StopIs.Beyond) 0.3f else 1f
    val weight = if (off) FontWeight.SemiBold else FontWeight.Normal
    Row(modifier.fillMaxWidth().height(height).alpha(if (what == StopIs.Passed) 0.6f else 1f).padding(horizontal = SIDE), Arrangement.spacedBy(GAP), Alignment.CenterVertically) {
        Text(if (call.passes) "" else LocalClock.current.time(call.at), Modifier.width(timeWidth()), if (first || off) colours.onBackground else colours.quiet, style = Type.small, fontWeight = weight)
        Box(
            Modifier.width(RAIL).fillMaxHeight().drawBehind {
                val middle = Offset(size.width / 2, size.height / 2)
                val top = if (first) middle.y else 0f
                val bottom = if (last) middle.y else size.height
                drawRect(colour, Offset(middle.x - 3.dp.toPx(), top), Size(6.dp.toPx(), bottom - top), faint)
                if (call.passes) return@drawBehind
                drawCircle(background, 7.dp.toPx(), middle)
                if (off) drawCircle(colour, 7.dp.toPx(), middle) else drawCircle(colour, 5.5.dp.toPx(), middle, faint, Stroke(3.dp.toPx()))
            },
        )
        val name = if (what == StopIs.Passed || call.passes) colours.quiet else colours.onBackground
        Text(stopName(call.name), Modifier.weight(1f), name, style = Type.body, fontWeight = weight, textDecoration = if (call.passes) TextDecoration.LineThrough else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (call.passes) Text("Won’t stop", color = colours.error, style = Type.small, maxLines = 1) else note?.let { Text(it, color = colours.quiet, style = Type.small, maxLines = 1) }
    }
}

/** The line is thin where a replacement bus runs past stations that the trains stop at. */
@Composable
fun MissedStops(
    names: List<String>,
    colour: Color,
) = Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = SIDE), Arrangement.spacedBy(GAP)) {
    Spacer(Modifier.width(timeWidth()))
    Box(Modifier.width(RAIL).fillMaxHeight().drawBehind { drawRect(colour, Offset(size.width / 2 - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height)) })
    Text("Doesn’t stop at ${list(names.map(::shortName), "or")}", Modifier.padding(vertical = 8.dp), MaterialTheme.colorScheme.quiet, style = Type.small)
}
