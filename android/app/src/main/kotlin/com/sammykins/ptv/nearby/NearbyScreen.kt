package com.sammykins.ptv.nearby

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.live.hasLiveTimes
import com.sammykins.ptv.map.Sights
import com.sammykins.ptv.planner.Due
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Near
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.planner.Notice
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.Way
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Countdown
import com.sammykins.ptv.ui.FLOATING
import com.sammykins.ptv.ui.Flood
import com.sammykins.ptv.ui.LineAnd
import com.sammykins.ptv.ui.LineKeys
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.LocalPassage
import com.sammykins.ptv.ui.LocalRoom
import com.sammykins.ptv.ui.Name
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.arrives
import com.sammykins.ptv.ui.bottomInset
import com.sammykins.ptv.ui.fades
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.list
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberArrival
import com.sammykins.ptv.ui.rememberHeld
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.rememberShared
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.travels
import com.sammykins.ptv.ui.warning
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val EVERY = 30_000L

/** The lines that leave near the rider. [barHeight] is the room that the trip under way takes at the bottom. */
@Composable
fun NearbyScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    barHeight: Dp,
    sheet: AnchoredDraggableState<Height>?,
    onSee: (Sights?) -> Unit,
) {
    val live = hasLiveTimes(parts)
    var allowed by remember { mutableStateOf(parts.whereabouts.allowed) }
    var lost by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { allowed = parts.whereabouts.allowed }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(planner, live, allowed) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // The rider may have changed it in Android's settings.
            allowed = parts.whereabouts.allowed
            while (allowed) {
                val here = parts.whereabouts.find()
                lost = here == null
                screens.here = here
                if (here != null) parts.timetables.ask(planner) { near(Near(here.lat, here.lon, parts.now())) }?.let {
                    screens.nearby = it.lines
                    parts.widgets.hear(here, it)
                }
                delay(EVERY)
            }
        }
    }
    val now = rememberNow(parts.now)
    val sights = if (sheet != null || LocalRoom.current.wide) sightsNearby(screens.here) else null
    LaunchedEffect(sights) { onSee(sights) }
    val lines = screens.nearby
    Box(Modifier.fillMaxSize()) {
        NearbySheet(sheet) {
            if (!live) TextLink("Add live times", Modifier.arrives()) { screens.open(Screen.Key(Screen.Key.For.LiveTimes)) }
            when {
                !allowed -> TextLink("Show lines near me", Modifier.arrives()) { ask.launch(PhoneWhereabouts.PERMISSIONS) }
                lines == null -> if (lost) Note("Your phone can’t find where you are")
                lines.isEmpty() -> Note("Nothing leaves near here in the next hour and a half")
                else -> Lines(lines, now, screens, barHeight, sheet == null || sheet.settledValue == Height.Full)
            }
        }
        Dock(parts.saved, screens, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Note(text: String) = Text(text, Modifier.arrives().padding(horizontal = 24.dp, vertical = 16.dp), color = MaterialTheme.colorScheme.quiet, style = Type.body)

/** Trains, trams and buses are each a group. The planner lists them in that order. */
@Composable
private fun Lines(
    lines: List<NearbyLine>,
    now: Long,
    screens: Screens,
    barHeight: Dp,
    scroll: Boolean,
) = Column(Modifier.fillMaxSize()) {
    Axis(Modifier.arrives(down = true).padding(horizontal = 24.dp))
    val arrival = rememberArrival()
    // The other lines move out of the way of the one that opens, and close in again behind it.
    val other = LocalPassage.current?.other
    val middle = if (other is Screen.Line || other == Screen.OnTheWay) lines.indexOfFirst { it.line.id == screens.pivot } else -1
    LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp), userScrollEnabled = scroll, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = FLOATING + barHeight + bottomInset())) {
        itemsIndexed(lines, key = { _, near -> near.line.id }) { i, near ->
            val first = lines.getOrNull(i - 1)?.group != near.group
            val last = lines.getOrNull(i + 1)?.group != near.group
            val opens = i == middle && arrival != null
            LineRow(near, now, screens, Corners.down(first, last), Modifier.padding(bottom = if (last) 12.dp else SEAM).then(if (opens) Modifier.fades() else Modifier.arrives(arrival, down = i < middle)))
        }
    }
}

/** The buses that stand in for a train sit under it. */
val NearbyLine.group get() = if (line.replaces) Kind.Train else if (line.kind == Kind.Coach) Kind.Bus else line.kind

/** A line and its next half hour. A drag to the side turns it around. */
@Composable
private fun LineRow(
    near: NearbyLine,
    now: Long,
    screens: Screens,
    corners: Corners,
    modifier: Modifier,
) {
    val way = near.way(screens.directions[near.line.id]) ?: return
    val presses = rememberPresses()
    val turn = { screens.directions[near.line.id] = near.turned(way).direction }
    val open = { screens.open(Screen.Line(near, way.direction)) }
    val shown = if (way.bus.isEmpty()) near.line else near.line.asBus()
    Box(modifier) {
        val surface = rememberShared(LineKeys(shown).card)
        Flood(surface, MaterialTheme.colorScheme.item, corners, shown.fill, Corners(28.dp, 28.dp, 8.dp, 8.dp), rememberHeld(presses))
        Box(Modifier.clipToBounds().clickable(presses, LocalIndication.current, onClick = open).turns(near.ways.size > 1, turn)) { Way(near, shown, way, now) }
    }
}

/** Follows a finger sideways. Past [FAR], or at a flick, the other way comes in from the far side. */
@Composable
private fun Modifier.turns(
    can: Boolean,
    onTurn: () -> Unit,
): Modifier {
    if (!can) return this
    val by = remember { Animatable(0f) }
    var width by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val far = with(LocalDensity.current) { FAR.toPx() }
    // The last move and the lift can arrive together. A queued move would cancel the spring back.
    val drag = rememberDraggableState { scope.launch(start = CoroutineStart.UNDISPATCHED) { by.snapTo(by.value + it) } }
    return onSizeChanged { width = it.width }
        .semantics {
            customActions = listOf(
                CustomAccessibilityAction("Turn around") {
                    onTurn()
                    true
                },
            )
        }.draggable(
            drag,
            Orientation.Horizontal,
            onDragStopped = { speed ->
                val end = by.value + speed * 0.12f
                if (abs(end) > far) {
                    onTurn()
                    by.snapTo(by.value - sign(end) * width)
                }
                by.animateTo(0f, spring, speed)
            },
        ).graphicsLayer { translationX = by.value }
}

/** How far a row has to go before it turns around. */
private val FAR = 90.dp

/** One way of one line, and what is wrong on it. */
@Composable
private fun Way(
    near: NearbyLine,
    line: Line,
    way: Way,
    now: Long,
) {
    val keys = LineKeys(line)
    val best = way.best(now)
    val due = best ?: way.next.firstOrNull()
    val small = MaterialTheme.colorScheme.quiet
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            LineAnd(line, Modifier.weight(1f), chipModifier = Modifier.travels(keys.chip)) { Name(near.toward(way, due), Type.sign, Modifier.travels(keys.sign, at = Alignment.CenterStart)) }
            if (due != null) Countdown(due, now, Modifier.travels(keys.count, ContentScale.FillHeight, Alignment.CenterEnd)) else Text("No set times", style = Type.body, fontWeight = FontWeight.Medium)
        }
        Column(Modifier.travels(keys.rest)) {
            if (line.replaces) Text(if (way.street.isEmpty()) "Replacement bus" else "Replacement bus on ${way.street}", Modifier.padding(top = 4.dp), small, style = Type.small)
            if (way.next.isNotEmpty()) Strip(line, way, now, Modifier.padding(top = 6.dp))
            val clock = LocalClock.current
            way.gone(now, best)?.let { Text("${clock.time(it.at)} ${it.gone.word()}", Modifier.padding(top = 4.dp), MaterialTheme.colorScheme.error, style = Type.small) }
            near.trouble?.let { Text(it.title, Modifier.padding(top = 4.dp), MaterialTheme.colorScheme.warning, style = Type.small) }
        }
    }
}

/** Where [due] goes, or whatever stands in for it. */
fun NearbyLine.toward(
    way: Way,
    due: Due?,
): String = if (way.bus.isNotEmpty()) shortName(way.bus) else if (line.replaces) list(way.ends.map(::sign)) else due?.let { sign(it.toward) }.orEmpty()

/** One that the rider may be waiting for and that won't come, from now until soon after the [best] one. */
private fun Way.gone(
    now: Long,
    best: Due?,
) = next.firstOrNull { it.gone != Gone.No && it.at >= now && (best == null || it.at < best.at + 600) }

/** What is wrong on a line now. The buses that stand in for its trains leave that to the trains' own row. */
val NearbyLine.trouble: Notice? get() = if (line.replaces) null else notices.firstOrNull { it.trouble }

/** The bus that suddenly stands in for this line's trains. */
fun Line.asBus() = copy(kind = Kind.Bus, replaces = true)

private fun Gone.word() =
    when (this) {
        Gone.Cancelled -> "cancelled"
        Gone.EndsHere -> "ends here"
        else -> "won’t stop"
    }
