package com.sammykins.ptv.nearby

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.alerts.Bell
import com.sammykins.ptv.alerts.Said
import com.sammykins.ptv.alerts.TravelSheet
import com.sammykins.ptv.live.hasLiveTimes
import com.sammykins.ptv.live.hasNotices
import com.sammykins.ptv.map.Sights
import com.sammykins.ptv.map.ask
import com.sammykins.ptv.planner.Boarded
import com.sammykins.ptv.planner.Call
import com.sammykins.ptv.planner.Due
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.planner.Notice
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.planner.RideKey
import com.sammykins.ptv.planner.Way
import com.sammykins.ptv.trips.ACCESS_UNKNOWN
import com.sammykins.ptv.trips.AccessWarning
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.StageList
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Countdown
import com.sammykins.ptv.ui.FLOATING
import com.sammykins.ptv.ui.FloatingRow
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.GoButton
import com.sammykins.ptv.ui.Hero
import com.sammykins.ptv.ui.LARGE
import com.sammykins.ptv.ui.LINE_MAP
import com.sammykins.ptv.ui.LineAnd
import com.sammykins.ptv.ui.LineKeys
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.LocalRoom
import com.sammykins.ptv.ui.MissedStops
import com.sammykins.ptv.ui.Name
import com.sammykins.ptv.ui.Reach
import com.sammykins.ptv.ui.RoundButton
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.StopIs
import com.sammykins.ptv.ui.StopRow
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.above
import com.sammykins.ptv.ui.arrives
import com.sammykins.ptv.ui.bleeds
import com.sammykins.ptv.ui.bottomInset
import com.sammykins.ptv.ui.field
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.floats
import com.sammykins.ptv.ui.follow
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.rest
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.springy
import com.sammykins.ptv.ui.stopName
import com.sammykins.ptv.ui.street
import com.sammykins.ptv.ui.tonight
import com.sammykins.ptv.ui.top
import com.sammykins.ptv.ui.travels
import com.sammykins.ptv.ui.warning
import com.sammykins.ptv.way.Following
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How far off a stop can be, in metres, for a trip from it to start with the walk there. */
private const val FAR = 2_000

/** How long to wait for the phone to say where it is, in milliseconds, when the rider has only asked for a line. */
private const val PATIENCE = 2_000L

/** The next few departures of one line, where the chosen one stops, and what PTV says about it. */
@Composable
fun LineScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    screen: Screen.Line,
    barHeight: Dp,
    onSee: (Sights?) -> Unit,
    onGo: () -> Unit,
    onFollow: () -> Unit,
) {
    var near by remember { mutableStateOf(screen.near) }
    var away by remember { mutableStateOf(screen.away) }
    if (screen.followed != null) {
        LaunchedEffect(Unit) {
            if (near != null) return@LaunchedEffect
            if (screens.here == null) screens.here = withTimeoutOrNull(PATIENCE) { parts.whereabouts.find() }
            val from = { spot: Here -> suspend { parts.timetables.ask(planner) { line(screen.followed.line.id, spot, parts.now()) } } }
            near =
                try {
                    // Someone a long way from the line cares about the part that they know.
                    val here = screens.here?.let { from(it)() }?.takeIf { near -> near.ways.any { it.metres < FAR } }
                    away = here == null
                    here ?: from(screen.followed.spot)()
                } catch (_: RefusedException) {
                    // PTV has taken it out of the timetable.
                    NearbyLine(screen.followed.line, emptyList(), emptyList())
                }
        }
    }
    val own = near?.line ?: screen.followed?.line ?: return
    val now = rememberNow(parts.now)
    val way = near?.way(screen.direction)
    val line = if (way == null || way.bus.isEmpty()) own else own.asBus()
    var chosen by remember(way) { mutableIntStateOf(way?.let { it.next.indexOf(it.best(parts.now())) }?.coerceAtLeast(0) ?: 0) }
    // Buses that suddenly replace trains have no times.
    val due = way?.next?.getOrNull(chosen)
    var calls by remember { mutableStateOf(emptyList<Call>()) }
    LaunchedEffect(due) { if (due != null && due.gone != Gone.Cancelled) parts.timetables.ask(planner) { calls(due.ride) }?.let { calls = it } }
    // Another departure can stop at different places, so this is a name.
    var offAt by remember(way) { mutableStateOf<String?>(null) }
    val off = calls.indices.firstOrNull { it > 0 && calls[it].name == offAt && !calls[it].passes }.takeIf { due?.gone == Gone.No }
    val followed = parts.follows.has(own)
    var asking by remember { mutableStateOf(false) }
    DisposableEffect(off != null) {
        screens.choosing = off != null
        onDispose { screens.choosing = false }
    }
    val spot = screens.here.takeIf { !away } ?: screen.followed?.spot
    val sights = sightsOf(parts, planner, screens, line, due, off, away, spot, now)
    LaunchedEffect(sights) { onSee(sights) }
    val room = LocalRoom.current
    val head = @Composable {
        Card(line, own, near, way, due, now) {
            val other = near?.turned(way)?.direction
            if (other != null) screens.directions[own.id] = other
            screens.turn(screen.copy(near = near, direction = other, away = away))
        }
        when {
            way == null || due == null -> {}
            own.replaces -> Buses(way, due) { chosen = way.next.indexOf(it) }
            else -> Times(way, chosen) { chosen = it }
        }
        Spacer(Modifier.height(10.dp))
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = room.top(LINE_MAP))) {
            if (room.tall) head()
            val missing = followed && !(if (own.live) hasLiveTimes(parts) else hasNotices(parts))
            // The buses' own words above say why they run.
            val said = screen.said?.takeIf { !own.replaces }
            val troubles = near?.notices.orEmpty().filter { it.trouble && !own.replaces }
            val list = rememberLazyListState()
            val before = (if (room.tall) 0 else 1) + (if (missing) 1 else 0) + listOfNotNull(said).size + troubles.size
            LaunchedEffect(off) { if (off != null) list.follow(before + off) }
            val reach = remember { Animatable(0f) }
            val slow = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
            LaunchedEffect(calls, off) { if (calls.isNotEmpty()) reach.animateTo((off ?: calls.lastIndex).toFloat(), slow) }
            val stroke = line.on(MaterialTheme.colorScheme.item)
            LazyColumn(Modifier.weight(1f).fillMaxWidth().arrives(2), list, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = FLOATING + barHeight + bottomInset())) {
                if (!room.tall) item { Column(Modifier.bleeds(10.dp)) { head() } }
                if (missing) item { TextLink("Add a key for alerts") { screens.open(Screen.Key(if (own.live) Screen.Key.For.LiveTimes else Screen.Key.For.Notices)) } }
                if (said != null) item { Slab(said, MaterialTheme.colorScheme.onBackground) }
                items(troubles) { Slab(Said(it.title, it.rest()), MaterialTheme.colorScheme.warning) }
                if (due != null && due.gone != Gone.Cancelled) stops(calls, stroke, off, Reach({ 0f }, reach::value), if (due.gone == Gone.No) { i -> offAt = if (i == off) null else calls[i].name } else null)
                val more = near?.notices.orEmpty().filter { !it.trouble }
                itemsIndexed(more) { i, notice -> Planned(notice, Corners.down(i, more.size)) }
            }
        }
        Row(Modifier.above(3f).arrives(1, down = true).fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween) {
            RoundButton(Glyphs.Back, "Back", onClick = screens::back)
            Bell(own, followed, Modifier.floats(), MaterialTheme.colorScheme.field) { on ->
                if (!on) parts.follows.unfollow(own) else if (spot != null) parts.follows.follow(own, spot, near?.notices.orEmpty().map { it.id })
                if (on && parts.follows.said == null) asking = true else if (on) onFollow()
            }
        }
        val ride = if (due != null && off != null) due.ride.copy(off = due.ride.on + off) else null
        BoardButton(parts, planner, screens, line, ride, screens.here.takeIf { !away && way != null && way.metres < FAR }, onGo)
    }
    if (asking) {
        TravelSheet(parts.follows) {
            asking = false
            onFollow()
        }
    }
}

/** A ride picked from either the departures or the map, with a walk only when the rider starts nearby. */
@Composable
internal fun BoxScope.BoardButton(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    line: Line,
    ride: RideKey?,
    here: Here?,
    onGo: () -> Unit,
) {
    val stepFree by parts.stepFree.enabled.collectAsStateWithLifecycle()
    key(ride, here, planner, stepFree) {
        val scope = rememberCoroutineScope()
        var going by remember { mutableStateOf(false) }
        var pending by remember { mutableStateOf<Following?>(null) }
        var unavailable by remember { mutableStateOf<String?>(null) }
        var revealed by remember { mutableStateOf(false) }
        val opened = remember { screens.number }
        val start = { trip: Following ->
            if (screens.number == opened && parts.stepFree.enabled.value == stepFree) {
                parts.follower.start(trip)
                screens.setOff(line)
                onGo()
            }
        }
        AnimatedVisibility(ride != null, Modifier.align(Alignment.BottomCenter), slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it }, slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it }) {
            FloatingRow {
                GoButton("Go", enabled = !going && ride != null) {
                    if (ride == null || going) return@GoButton
                    going = true
                    scope.launch {
                        try {
                            val result = parts.ask(planner) {
                                parts.streets.settled(2_000, { said: Boarded -> said.trip?.feet.orEmpty() }) { board(ride, here, parts.now(), it.firstOrNull()?.seconds, stepFree) }
                            }
                            if (screens.number != opened || parts.stepFree.enabled.value != stepFree) return@launch
                            val trip = result?.trip
                            val to = result?.to
                            if (trip == null || to == null) {
                                if (stepFree) unavailable = "No step-free trip found"
                            } else if (stepFree && result.unknown == null) {
                                unavailable = "Connie couldn’t check step-free access for this trip"
                            } else {
                                val unknown = result.unknown.takeIf { stepFree }.orEmpty()
                                val following = Following(Itinerary(trip, unknown = unknown), to, planner, checkedStepFree = stepFree)
                                if (unknown.isEmpty()) start(following) else {
                                    revealed = false
                                    pending = following
                                }
                            }
                        } finally {
                            going = false
                        }
                    }
                }
            }
        }
        pending?.takeIf { screens.number == opened }?.let { trip ->
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text(if (revealed) "Trip to ${trip.destination}" else ACCESS_UNKNOWN, style = Type.title) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (revealed) {
                            AccessWarning(trip.itinerary.unknown)
                            StageList(trip.itinerary, trip.destination)
                        } else Text(trip.itinerary.unknown, style = Type.body)
                    }
                },
                confirmButton = {
                    TextButton({ if (revealed) start(trip) else revealed = true }) {
                        Text(if (revealed) "Go" else "Show trip anyway", style = Type.body)
                    }
                },
                dismissButton = { TextButton({ pending = null }) { Text("Cancel", style = Type.body) } },
            )
        }
        unavailable?.takeIf { screens.number == opened }?.let { message ->
            AlertDialog(
                onDismissRequest = { unavailable = null },
                title = { Text(message, style = Type.title) },
                text = { Text("Try another departure or stop.", style = Type.body) },
                confirmButton = { TextButton({ unavailable = null }) { Text("OK", style = Type.body) } },
            )
        }
    }
}

/** A line in its own colour: which way it goes, where to get on, and how long until the chosen one leaves. */
@Composable
private fun Card(
    line: Line,
    own: Line,
    near: NearbyLine?,
    way: Way?,
    due: Due?,
    now: Long,
    onTurn: () -> Unit,
) = Hero(line, Corners(28.dp, 28.dp, 8.dp, 8.dp), Modifier.padding(horizontal = 10.dp)) {
    val keys = LineKeys(line)
    val turns = near != null && near.ways.size > 1
    LineAnd(line, turned = true, chipModifier = Modifier.travels(keys.chip)) {
        Row(Modifier.offset((-4).dp).clip(RoundedCornerShape(12.dp)).clickable(turns, "Turn around", Role.Button, onClick = onTurn).heightIn(min = 36.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val title = if (way == null) "" else if (own.replaces) "Replacement bus" else if (due == null) shortName(way.bus) else sign(due.toward)
            Row(Modifier.travels(keys.sign, at = Alignment.CenterStart), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Name(title, Type.sign, Modifier.weight(1f, fill = false))
                if (turns) Icon(Glyphs.Turn, null, Modifier.size(18.dp))
            }
        }
    }
    val where = listOfNotNull(way?.let { where(it, due, own) }, if (near == null) null else status(way, due, own))
    val words = @Composable { modifier: Modifier -> Column(modifier.padding(bottom = 6.dp)) { where.forEach { Text(it, style = Type.body, fontWeight = FontWeight.Medium) } } }
    val count = @Composable { if (due != null) Countdown(due, now, Modifier.travels(keys.count, ContentScale.FillHeight, Alignment.CenterEnd), huge = true) }
    if (LocalDensity.current.fontScale > LARGE) {
        Column(Modifier.padding(top = 8.dp).travels(keys.rest)) {
            words(Modifier)
            count()
        }
    } else {
        Row(Modifier.padding(top = 8.dp).travels(keys.rest).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
            words(Modifier.weight(1f))
            count()
        }
    }
}

/** Where to get on, such as `Platform 2` or `Gold St, 2 min walk`. */
private fun where(
    way: Way,
    due: Due?,
    own: Line,
): String? {
    val platform = due?.platform.orEmpty()
    return when {
        due == null || own.replaces -> null
        platform.isEmpty() -> listOfNotNull(street(way.stop), way.walk().takeIf { it > 0 }?.let { "$it min walk" }).joinToString()
        platform.first().isDigit() -> "Platform $platform"
        else -> platform
    }
}

/** What is different about the chosen one. */
@Composable
private fun status(
    way: Way?,
    due: Due?,
    own: Line,
): String? =
    when {
        way == null -> "Nothing leaves in the next 24 hours"
        due == null -> "The replacement buses have no set times"
        own.replaces -> "Buses replace trains from ${shortName(way.stop)} to ${sign(way.ends.last())} ${tonight(due.at)}"
        due.gone == Gone.No -> late(due.late)
        due.gone == Gone.Cancelled -> "Cancelled"
        due.gone == Gone.EndsHere -> "Ends at ${stopName(way.stop)}"
        else -> "Won’t stop at ${stopName(way.stop)}"
    }

@Composable
private fun Times(
    way: Way,
    chosen: Int,
    onChoose: (Int) -> Unit,
) {
    val clock = LocalClock.current
    TimeRow(way.next.map { Choice(clock.time(it.at), it.gone != Gone.No) }, chosen, ends = true, onChoose)
}

/** Several replacement buses leave at once for different stations, so the rider chooses a time and then a bus. */
@Composable
private fun Buses(
    way: Way,
    due: Due,
    onChoose: (Due) -> Unit,
) {
    val clock = LocalClock.current
    val times = way.next.map { it.at }.distinct()
    val leaving = { at: Long -> way.next.filter { it.at == at }.sortedBy { way.ends.indexOf(it.toward) } }
    val buses = leaving(due.at)
    TimeRow(times.map { Choice(clock.time(it)) }, times.indexOf(due.at), ends = buses.size < 2) { i -> onChoose(leaving(times[i]).let { all -> all.find { it.toward == due.toward } ?: all.first() }) }
    if (buses.size > 1) TimeRow(buses.map { Choice("To ${sign(it.toward)}") }, buses.indexOf(due), ends = true) { onChoose(buses[it]) }
}

/** All that PTV says about what is wrong now, or what an alert said. */
@Composable
private fun Slab(
    said: Said,
    colour: Color,
) =
    Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(Corners(Corners.GROUP).shape()).background(MaterialTheme.colorScheme.item).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(said.title, color = colour, style = Type.body, fontWeight = FontWeight.SemiBold)
        if (said.text.isNotEmpty()) Text(said.text, Modifier.padding(top = 4.dp), style = Type.body)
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
    reach: Reach,
    onChoose: ((Int) -> Unit)?,
) = itemsIndexed(calls) { i, call ->
    val (first, last) = (i == 0) to (i == calls.lastIndex)
    Column(Modifier.padding(bottom = if (last) 12.dp else 0.dp).clip(Corners.ends(first, last).shape()).background(MaterialTheme.colorScheme.item).padding(top = if (first) 6.dp else 0.dp, bottom = if (last) 6.dp else 0.dp)) {
        if (call.misses.isNotEmpty()) MissedStops(call.misses, colour, if (off == null || i <= off) 1f else 0.28f)
        val tap = if (first || call.passes || onChoose == null) Modifier else Modifier.selectable(i == off, role = Role.RadioButton) { onChoose(i) }
        val what = if (off == null || i < off) StopIs.Ahead else if (i == off) StopIs.WhereTheyGetOff else StopIs.Beyond
        StopRow(call, i, last, colour, maxOf(48.dp, with(LocalDensity.current) { Type.body.lineHeight.toDp() } + 12.dp), reach, tap, what)
    }
}
