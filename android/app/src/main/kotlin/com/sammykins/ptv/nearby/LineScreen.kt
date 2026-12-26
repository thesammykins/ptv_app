package com.sammykins.ptv.nearby

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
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
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LineChip
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.MissedStops
import com.sammykins.ptv.ui.Piece
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.StopIs
import com.sammykins.ptv.ui.StopRow
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.follow
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.rest
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.springy
import com.sammykins.ptv.ui.stopName
import com.sammykins.ptv.ui.tonight
import com.sammykins.ptv.ui.warning
import com.sammykins.ptv.way.Following
import kotlinx.coroutines.launch

/** The next few departures of one line, where the chosen one stops, and what PTV says about it. */
@Composable
fun LineScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    screen: Screen.Line,
    onGo: () -> Unit,
) {
    val near = screen.line
    val way = near.ways[screen.way]
    val line = if (way.bus.isEmpty()) near.line else near.line.asBus()
    var chosen by remember(screen) { mutableIntStateOf(way.next.indexOfFirst { it.gone == Gone.No }.coerceAtLeast(0)) }
    // Buses that suddenly replace trains have no times.
    val due = way.next.getOrNull(chosen)
    var calls by remember(screen) { mutableStateOf(emptyList<Call>()) }
    LaunchedEffect(due) { if (due != null && due.gone != Gone.Cancelled) parts.timetables.ask(planner) { calls(due.ride) }?.let { calls = it } }
    // Another departure can stop at different places, so this is a name.
    var offAt by remember(screen) { mutableStateOf<String?>(null) }
    val off = calls.indices.firstOrNull { it > 0 && calls[it].name == offAt && !calls[it].passes }.takeIf { due?.gone == Gone.No }
    val scope = rememberCoroutineScope()
    var going by remember { mutableStateOf(false) }
    DisposableEffect(off != null) {
        screens.choosing = off != null
        onDispose { screens.choosing = false }
    }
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
        // The buses' own words above say why they run.
        val troubles = if (near.line.replaces) emptyList() else near.notices.filter { it.trouble }
        val list = rememberLazyListState()
        // "Get off at" comes before the stops.
        LaunchedEffect(off) { if (off != null) list.follow(troubles.size + 1 + off) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            items(troubles) { Trouble(it) }
            if (due != null && due.gone != Gone.Cancelled) stops(calls, line.fill, off, if (due.gone == Gone.No) { i -> offAt = calls[i].name } else null)
            val more = near.notices.filter { !it.trouble }
            itemsIndexed(more) { i, notice -> Planned(notice, Corners.down(i, more.size)) }
        }
        AnimatedVisibility(off != null, enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it }, exit = ExitTransition.None) {
            MainButton("Go", enabled = !going) {
                if (due == null || off == null) return@MainButton
                going = true
                scope.launch {
                    try {
                        val ride = due.ride.copy(off = due.ride.on + off)
                        parts.timetables.ask(planner) { board(ride, screens.here, parts.now()) }?.let {
                            parts.follower.start(Following(Itinerary(it.trip), it.to, planner))
                            screens.setOff()
                            onGo()
                        }
                    } finally {
                        going = false
                    }
                }
            }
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

/** Where a service stops from here on. The rider can tap where they get [off], when it's one that they can catch. */
private fun LazyListScope.stops(
    calls: List<Call>,
    colour: Color,
    off: Int?,
    onChoose: ((Int) -> Unit)?,
) {
    if (onChoose != null && calls.isNotEmpty()) item { Text("Get off at", Modifier.padding(start = 16.dp, bottom = 6.dp), MaterialTheme.colorScheme.quiet, style = Type.small) }
    itemsIndexed(calls) { i, call ->
        val (first, last) = (i == 0) to (i == calls.lastIndex)
        Column(Modifier.padding(bottom = if (last) 12.dp else 0.dp).clip(Corners.ends(first, last).shape()).background(MaterialTheme.colorScheme.item).padding(top = if (first) 6.dp else 0.dp, bottom = if (last) 6.dp else 0.dp)) {
            if (call.misses.isNotEmpty()) MissedStops(call.misses, colour)
            val tap = if (first || call.passes || onChoose == null) Modifier else Modifier.selectable(i == off, role = Role.RadioButton) { onChoose(i) }
            val what = if (off == null || i < off) StopIs.Ahead else if (i == off) StopIs.WhereTheyGetOff else StopIs.Beyond
            StopRow(call, first, last, colour, maxOf(48.dp, with(LocalDensity.current) { Type.body.lineHeight.toDp() } + 12.dp), tap, what)
        }
    }
}
