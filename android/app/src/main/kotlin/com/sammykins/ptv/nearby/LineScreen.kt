package com.sammykins.ptv.nearby

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.planner.Call
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LineChip
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Piece
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.stopName
import com.sammykins.ptv.ui.warning

/** The next few departures of one line, and where the chosen one stops. */
@Composable
fun LineScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    screen: Screen.Line,
) {
    val clock = LocalClock.current
    val near = screen.line
    val way = near.ways[screen.way]
    var chosen by remember(screen) { mutableIntStateOf(way.next.indexOfFirst { it.gone == Gone.No }.coerceAtLeast(0)) }
    val due = way.next[chosen]
    var calls by remember(screen) { mutableStateOf(emptyList<Call>()) }
    LaunchedEffect(due) { if (due.gone != Gone.Cancelled) parts.timetables.ask(planner) { calls(due.ride) }?.let { calls = it } }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) {
            LineChip(near.line)
            val turn =
                Modifier.clip(CircleShape).clickable(near.ways.size > 1, "Turn around", Role.Button) {
                    val other = (screen.way + 1) % near.ways.size
                    screens.ways[near.line.id] = other
                    screens.replace(Screen.Line(near, other))
                }
            Row(turn.weight(1f).heightIn(min = 48.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Text(sign(due.toward), Modifier.weight(1f, fill = false), style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (near.ways.size > 1) Icon(Glyphs.Turn, null, Modifier.size(18.dp), MaterialTheme.colorScheme.quiet)
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp), Arrangement.spacedBy(SEAM)) {
            way.next.forEachIndexed { i, x ->
                val on = i == chosen
                val off = x.gone != Gone.No
                Piece(Corners.across(i, way.next.size), { chosen = i }, on = on, role = Role.Tab) {
                    Text(
                        clock.time(x.at),
                        color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else if (off) MaterialTheme.colorScheme.quiet else MaterialTheme.colorScheme.onBackground,
                        style = Type.body,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        textDecoration = if (off) TextDecoration.LineThrough else null,
                    )
                }
            }
        }
        when (due.gone) {
            Gone.No -> late(due.at, due.late, clock)?.let { Status(it, MaterialTheme.colorScheme.warning) }
            Gone.Cancelled -> Status("Cancelled", MaterialTheme.colorScheme.error)
            Gone.PassesStop -> Status("Won’t stop at ${stopName(way.stop)}", MaterialTheme.colorScheme.error)
        }
        if (due.gone != Gone.Cancelled) Stops(calls, near.line.fill)
    }
}

@Composable
private fun Status(
    text: String,
    colour: Color,
) = Text(text, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp), colour, style = Type.body)

@Composable
private fun Stops(
    calls: List<Call>,
    colour: Color,
) {
    val clock = LocalClock.current
    val background = MaterialTheme.colorScheme.item
    if (calls.isEmpty()) return
    LazyColumn(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).clip(Corners(Corners.GROUP).shape()).background(background), contentPadding = PaddingValues(vertical = 10.dp)) {
        itemsIndexed(calls) { i, call ->
            val end = i == 0 || i == calls.lastIndex
            Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(clock.time(call.at), Modifier.width(48.dp), if (i == 0) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.quiet, style = Type.small)
                Box(
                    Modifier.width(20.dp).heightIn(min = 34.dp).drawBehind {
                        val middle = Offset(10.dp.toPx(), size.height / 2)
                        val top = if (i == 0) middle.y else 0f
                        val bottom = if (i == calls.lastIndex) middle.y else size.height
                        drawRect(colour, Offset(middle.x - 3.dp.toPx(), top), Size(6.dp.toPx(), bottom - top))
                        if (end) {
                            drawCircle(background, 6.dp.toPx(), middle)
                            drawCircle(colour, 4.5.dp.toPx(), middle, style = Stroke(3.dp.toPx()))
                        } else {
                            drawCircle(background, 2.dp.toPx(), middle)
                        }
                    },
                )
                Text(stopName(call.name), style = if (end) Type.body else Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
