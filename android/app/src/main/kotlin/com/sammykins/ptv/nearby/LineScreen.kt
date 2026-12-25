package com.sammykins.ptv.nearby

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.planner.Call
import com.sammykins.ptv.planner.Due
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Notice
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.Way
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
import com.sammykins.ptv.ui.list
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.rest
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.springy
import com.sammykins.ptv.ui.stopName
import com.sammykins.ptv.ui.timeWidth
import com.sammykins.ptv.ui.tonight
import com.sammykins.ptv.ui.warning

/** The next few departures of one line, where the chosen one stops, and what PTV says about it. */
@Composable
fun LineScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    screen: Screen.Line,
) {
    val near = screen.line
    val way = near.ways[screen.way]
    val line = if (way.bus.isEmpty()) near.line else near.line.asBus()
    var chosen by remember(screen) { mutableIntStateOf(way.next.indexOfFirst { it.gone == Gone.No }.coerceAtLeast(0)) }
    // Buses that suddenly replace trains have no times.
    val due = way.next.getOrNull(chosen)
    var calls by remember(screen) { mutableStateOf(emptyList<Call>()) }
    LaunchedEffect(due) { if (due != null && due.gone != Gone.Cancelled) parts.timetables.ask(planner) { calls(due.ride) }?.let { calls = it } }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) {
            LineChip(line)
            val turn =
                Modifier.clip(CircleShape).clickable(near.ways.size > 1, "Turn around", Role.Button) {
                    val other = (screen.way + 1) % near.ways.size
                    screens.ways[near.line.id] = other
                    screens.replace(Screen.Line(near, other))
                }
            Row(turn.weight(1f).heightIn(min = 48.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                val title = if (near.line.replaces) "Replacement bus" else if (due == null) shortName(way.bus) else sign(due.toward)
                Text(title, Modifier.weight(1f, fill = false), style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (near.ways.size > 1) Icon(Glyphs.Turn, null, Modifier.size(18.dp), MaterialTheme.colorScheme.quiet)
            }
        }
        when {
            due == null -> Status("The replacement buses have no set times", MaterialTheme.colorScheme.onBackground)
            near.line.replaces -> Buses(way, due) { chosen = way.next.indexOf(it) }
            else -> Times(way, chosen) { chosen = it }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            // The buses' own words above say why they run.
            if (!near.line.replaces) items(near.notices.filter { it.trouble }) { Trouble(it) }
            if (due != null && due.gone != Gone.Cancelled) stops(calls, line.fill)
            val more = near.notices.filter { !it.trouble }
            itemsIndexed(more) { i, notice -> Planned(notice, Corners.down(i, more.size)) }
        }
    }
}

@Composable
private fun Times(
    way: Way,
    chosen: Int,
    onChoose: (Int) -> Unit,
) {
    val clock = LocalClock.current
    val due = way.next[chosen]
    Choices(way.next.map { clock.time(it.at) to (it.gone != Gone.No) }, chosen, onChoose)
    when (due.gone) {
        Gone.No -> late(due.at, due.late, clock)?.let { Status(it, MaterialTheme.colorScheme.warning) }
        Gone.Cancelled -> Status("Cancelled", MaterialTheme.colorScheme.error)
        Gone.EndsHere -> Status("Ends at ${stopName(way.stop)}", MaterialTheme.colorScheme.error)
        Gone.PassesStop, Gone.Suspended -> Status("Won’t stop at ${stopName(way.stop)}", MaterialTheme.colorScheme.error)
    }
}

/** Several replacement buses leave at once for different stations, so the rider chooses a time and then a bus. */
@Composable
private fun Buses(
    way: Way,
    due: Due,
    onChoose: (Due) -> Unit,
) {
    val clock = LocalClock.current
    Status("Buses replace trains from ${shortName(way.stop)} to ${sign(way.ends.last())} ${tonight(due.at)}", MaterialTheme.colorScheme.warning)
    val times = way.next.map { it.at }.distinct()
    val leaving = { at: Long -> way.next.filter { it.at == at }.sortedBy { way.ends.indexOf(it.toward) } }
    Choices(times.map { clock.time(it) to false }, times.indexOf(due.at)) { i -> onChoose(leaving(times[i]).let { all -> all.find { it.toward == due.toward } ?: all.first() }) }
    val buses = leaving(due.at)
    Choices(buses.map { "To ${sign(it.toward)}" to false }, buses.indexOf(due)) { onChoose(buses[it]) }
}

/** A row to choose from. Each is what it says, and whether it's crossed out. */
@Composable
private fun Choices(
    all: List<Pair<String, Boolean>>,
    chosen: Int,
    onChoose: (Int) -> Unit,
) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp), Arrangement.spacedBy(SEAM)) {
    all.forEachIndexed { i, (text, off) ->
        val on = i == chosen
        Piece(Corners.across(i, all.size), { onChoose(i) }, on = on, role = Role.Tab) {
            Text(
                text,
                color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else if (off) MaterialTheme.colorScheme.quiet else MaterialTheme.colorScheme.onBackground,
                style = Type.body,
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                textDecoration = if (off) TextDecoration.LineThrough else null,
            )
        }
    }
}

@Composable
private fun Status(
    text: String,
    colour: Color,
) = Text(text, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp), colour, style = Type.body)

/** All that PTV says about what is wrong now. */
@Composable
private fun Trouble(notice: Notice) =
    Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(Corners(Corners.GROUP).shape()).background(MaterialTheme.colorScheme.item).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(notice.title, color = MaterialTheme.colorScheme.warning, style = Type.body, fontWeight = FontWeight.SemiBold)
        notice.rest().ifEmpty { null }?.let { Text(it, Modifier.padding(top = 4.dp), style = Type.body) }
    }

/** Work that PTV planned, and closed car parks. It opens when the rider wants to know more. */
@Composable
private fun Planned(
    notice: Notice,
    corners: Corners,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val presses = rememberPresses()
    val motion = MaterialTheme.motionScheme
    Column(Modifier.padding(bottom = SEAM).springy(presses, corners, Corners.GROUP, MaterialTheme.colorScheme.item, on = open)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(presses, LocalIndication.current, onClickLabel = if (open) "Hide the notice" else "Read the notice") { open = !open }
                .semantics { stateDescription = if (open) "Open" else "Closed" }
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(notice.title, style = Type.body)
            AnimatedVisibility(
                open,
                enter = expandVertically(motion.defaultSpatialSpec(), Alignment.Top) + fadeIn(motion.defaultEffectsSpec()),
                exit = shrinkVertically(motion.fastSpatialSpec(), Alignment.Top) + fadeOut(motion.fastEffectsSpec()),
            ) { Text(notice.rest(), Modifier.padding(top = 6.dp), MaterialTheme.colorScheme.quiet, style = Type.small) }
        }
    }
}

private fun LazyListScope.stops(
    calls: List<Call>,
    colour: Color,
) {
    itemsIndexed(calls) { i, call ->
        val (first, last) = (i == 0) to (i == calls.lastIndex)
        Column(Modifier.padding(bottom = if (last) 12.dp else 0.dp).clip(Corners.ends(first, last).shape()).background(MaterialTheme.colorScheme.item).padding(top = if (first) 10.dp else 0.dp, bottom = if (last) 10.dp else 0.dp)) {
            if (call.misses.isNotEmpty()) Missed(call.misses, colour)
            Stop(call, first, last, colour)
        }
    }
}

@Composable
private fun Stop(
    call: Call,
    first: Boolean,
    last: Boolean,
    colour: Color,
) {
    val clock = LocalClock.current
    val background = MaterialTheme.colorScheme.item
    val end = first || last
    Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(clock.time(call.at), Modifier.width(timeWidth()), if (first) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.quiet, style = Type.small)
        Box(
            Modifier.width(20.dp).heightIn(min = 34.dp).drawBehind {
                val middle = Offset(10.dp.toPx(), size.height / 2)
                val top = if (first) middle.y else 0f
                val bottom = if (last) middle.y else size.height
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

/** The line is thin where the bus runs past stations that the trains stop at. */
@Composable
private fun Missed(
    names: List<String>,
    colour: Color,
) = Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
    Spacer(Modifier.width(timeWidth()))
    Box(Modifier.width(20.dp).fillMaxHeight().drawBehind { drawRect(colour, Offset(9.dp.toPx(), 0f), Size(2.dp.toPx(), size.height)) })
    Text("Doesn’t stop at ${list(names.map(::shortName), "or")}", Modifier.padding(vertical = 8.dp), MaterialTheme.colorScheme.quiet, style = Type.small)
}
