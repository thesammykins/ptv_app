package com.sammykins.ptv.trips

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.Time
import com.sammykins.ptv.map.Look
import com.sammykins.ptv.map.Route
import com.sammykins.ptv.map.Sights
import com.sammykins.ptv.map.Spot
import com.sammykins.ptv.map.ask
import com.sammykins.ptv.planner.Bused
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Lost
import com.sammykins.ptv.planner.Opened
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Plan
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.planner.Trips
import com.sammykins.ptv.planner.Why
import com.sammykins.ptv.saved.SaveSheet
import com.sammykins.ptv.saved.SavedPlace
import com.sammykins.ptv.saved.icon
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.FLOATING
import com.sammykins.ptv.ui.FloatingRow
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.GoButton
import com.sammykins.ptv.ui.LINE_MAP
import com.sammykins.ptv.ui.LineChip
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.LocalRoom
import com.sammykins.ptv.ui.Name
import com.sammykins.ptv.ui.Piece
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.RoundButton
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.allow
import com.sammykins.ptv.ui.bottomInset
import com.sammykins.ptv.ui.dayName
import com.sammykins.ptv.ui.dayOf
import com.sammykins.ptv.ui.follow
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.length
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.springy
import com.sammykins.ptv.ui.top
import com.sammykins.ptv.ui.warning
import com.sammykins.ptv.ui.word
import com.sammykins.ptv.walk.path
import com.sammykins.ptv.way.Following

/** What the planner said, and when it was asked. */
private sealed interface Answer {
    data object NotYet : Answer

    data object NoLocation : Answer

    data object NoAccessVerdict : Answer

    /** Null is where the rider is. */
    data class TooFar(
        val from: Place?,
    ) : Answer

    data class Found(
        val trips: List<Itinerary>,
        val lost: List<Lost>,
        val unknown: String,
    ) : Answer
}

@Composable
fun TripsScreen(
    parts: Parts,
    planner: Planner,
    opened: Opened,
    screens: Screens,
    screen: Screen.Trips,
    barHeight: Dp,
    onSee: (Sights?) -> Unit,
    onGo: () -> Unit,
) {
    val clock = LocalClock.current
    val stepFree by parts.stepFree.enabled.collectAsStateWithLifecycle()
    var answer by remember(screen, planner, stepFree) { mutableStateOf<Answer>(Answer.NotYet) }
    var chosen by remember(screen, planner, stepFree) { mutableStateOf<Int?>(null) }
    var revealed by remember(answer) { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var here by remember(screen) { mutableStateOf(screens.here) }
    LaunchedEffect(screen, planner, stepFree) {
        if (screen.from == null || screen.to == null) {
            here = parts.whereabouts.find()
            if (here == null) {
                answer = Answer.NoLocation
                return@LaunchedEffect
            }
        }
        answer = ask(parts, planner, screen, here, stepFree).also {
            if (screen.shown != null && it is Answer.Found && it.unknown.isEmpty()) chosen = Itinerary.among(it.trips, screen.shown)
        }
    }
    DisposableEffect(chosen != null) {
        screens.choosing = chosen != null
        onDispose { screens.choosing = false }
    }
    val found = answer as? Answer.Found
    val hidden = !revealed && !found?.unknown.isNullOrEmpty()
    val visible = found?.trips.orEmpty().takeUnless { hidden }.orEmpty()
    val pick = chosen?.let(visible::getOrNull)
    val shown = pick ?: visible.firstOrNull()
    val room = LocalRoom.current
    if (room.map || room.wide) {
        LaunchedEffect(screen, here, shown) {
            val rider = here?.let(::Spot)
            val start = screen.from?.let { Spot(Here(it.lat, it.lon)) }
            val end = screen.to?.let { Spot(Here(it.lat, it.lon)) }
            val ends = listOfNotNull(start ?: rider, end ?: rider)
            val routes = shown?.rides.orEmpty().mapNotNull { ride ->
                parts.ask(planner) { track(ride.keys) }?.let { Route(ride.line, it.ride.map(::Spot)) }
            }
            val feet = shown?.trip?.feet.orEmpty()
            val paths = parts.streets.paths(feet, 4_000)
            val walks = feet.map { it.path(paths) }
            val look = Look.Fit(ends + walks.flatten() + routes.flatMap { it.whole })
            onSee(Sights(screen, look, routes, emptyList(), rider, "Map of the trip", end = end, start = start, walks = walks))
        }
    }
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp)) {
            RoundButton(Glyphs.Back, "Back", onClick = screens::back)
            Box(Modifier.weight(1f), Alignment.Center) {
                Piece(Corners(24.dp), { asking = true }) { Name(words(screen.time, clock, parts.now()), Type.body, maxLines = 1) }
            }
            if (screen.to != null) SaveButton(parts.saved.find(screen.to)) { saving = true } else Spacer(Modifier.size(48.dp))
        }
        Column(Modifier.fillMaxSize().padding(top = room.top(LINE_MAP))) {
            Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(SEAM)) {
                    listOf(screen.from, screen.to).forEachIndexed { i, place ->
                        val saved = place?.let(parts.saved::find)
                        val icon = when {
                            place == null -> Glyphs.Here
                            saved != null -> saved.label.icon
                            place.id.isEmpty() -> Glyphs.Address
                            else -> Glyphs.Stop
                        }
                        Piece(Corners.down(i, 2), { screens.open(Screen.Search(screen, from = i == 0)) }, Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                                Icon(icon, if (i == 0) "From" else "To", Modifier.size(21.dp), MaterialTheme.colorScheme.quiet)
                                Name(place?.let(parts.saved::nameOf) ?: "Your location", Type.body)
                            }
                        }
                    }
                }
                Piece(Corners(24.dp), { screens.replace(screen.copy(from = screen.to, to = screen.from)) }) {
                    Icon(Glyphs.Turn, "Swap", Modifier.rotate(90f).size(22.dp))
                }
            }
            when (val said = answer) {
                Answer.NotYet -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), MaterialTheme.colorScheme.primary, 2.dp) }
                Answer.NoLocation -> Note("Your phone can’t find where you are")
                Answer.NoAccessVerdict -> Note("Connie couldn’t check step-free access for this search")
                is Answer.TooFar -> Note("No stop is within a 30 minute walk of ${said.from?.let(parts.saved::nameOf) ?: "you"}")
                is Answer.Found -> {
                    if (hidden) {
                        AccessGate(said.unknown, Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) { revealed = true }
                    } else {
                        if (said.unknown.isNotEmpty()) TextLink("Hide unconfirmed trips") { chosen = null; revealed = false }
                        said.lost.map { words(it, clock) }.distinct().takeIf { it.isNotEmpty() }?.let {
                            Text(it.joinToString("\n"), Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp), MaterialTheme.colorScheme.warning, style = Type.small)
                        }
                        if (visible.isEmpty()) {
                            Note(when {
                                stepFree -> "No step-free trips found"
                                screen.time is Time.Arrive -> "It’s too late to get there by ${clock.time(screen.time.at)}"
                                else -> "Nothing goes there then"
                            })
                        } else {
                            val goal = screen.to?.let(parts.saved::nameOf) ?: "where you are"
                            TripList(visible, goal, chosen, FLOATING + barHeight + bottomInset(), Modifier.weight(1f)) { chosen = if (chosen == it) null else it }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(pick != null, Modifier.align(Alignment.BottomCenter), slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it }, slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it }) {
            FloatingRow {
                GoButton("Go") {
                    if (pick == null) return@GoButton
                    val to = screen.to ?: here?.let { Place("", "Your location", "", false, it.lat, it.lon) } ?: return@GoButton
                    if (parts.stepFree.enabled.value != stepFree) return@GoButton
                    parts.follower.start(Following(pick, to, planner, checkedStepFree = stepFree))
                    screens.setOff(pick.rides.firstOrNull()?.line)
                    onGo()
                }
            }
        }
    }
    if (saving && screen.to != null) SaveSheet(parts.saved, screen.to) { saving = false }
    if (asking) {
        WhenSheet(screen.time, parts.now(), opened, onDismiss = { asking = false }) {
            asking = false
            screens.replace(screen.copy(time = it))
        }
    }
}

private suspend fun ask(
    parts: Parts,
    planner: Planner,
    screen: Screen.Trips,
    here: Here?,
    stepFree: Boolean,
): Answer {
    val now = parts.now()
    val plan =
        Plan(
            from = screen.from?.id.orEmpty(),
            here = if (screen.from == null) here else screen.from.spot,
            to = screen.to?.id.orEmpty(),
            there = if (screen.to == null) here else screen.to.spot,
            leave = if (screen.time is Time.Leave) screen.time.at else if (screen.time is Time.Now) now else null,
            arrive = (screen.time as? Time.Arrive)?.at,
            now = now,
            stepFree = stepFree,
        )
    val said =
        try {
            parts.timetables.ask(planner) {
                parts.streets.settled(4_000, { said: Trips -> (said.trips + listOfNotNull(said.bused?.first)).flatMap { it.feet } }) {
                    plan(plan.copy(walked = it))
                }
            } ?: return Answer.NotYet
        } catch (_: RefusedException) {
            Trips(emptyList())
        }
    if (said.far.isNotEmpty()) return Answer.TooFar(if (said.far == "to") screen.to else screen.from)
    val hasTrips = said.trips.isNotEmpty() || said.bused != null
    if (stepFree && hasTrips && said.unknown == null) return Answer.NoAccessVerdict
    val unknown = said.unknown.takeIf { stepFree && hasTrips }.orEmpty()
    return Answer.Found(listOfNotNull(said.bused?.let { Itinerary(it, now, unknown) }) + said.trips.map { Itinerary(it, unknown = unknown) }, said.lost, unknown)
}

@Composable
private fun SaveButton(
    saved: SavedPlace?,
    onClick: () -> Unit,
) = RoundButton(if (saved == null) Glyphs.Star else Glyphs.Starred, if (saved == null) "Save this place" else "Saved as ${saved.name}", onClick = onClick)

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(horizontal = 24.dp, vertical = 16.dp), MaterialTheme.colorScheme.quiet, style = Type.body)

@Composable
private fun TripList(
    trips: List<Itinerary>,
    goal: String,
    chosen: Int?,
    below: Dp,
    modifier: Modifier,
    onChoose: (Int) -> Unit,
) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val timed = trips.filter { it.bused == null }
    val scale = if (timed.isEmpty()) null else with(LocalDensity.current) { Scale.over(timed, (maxWidth - 56.dp).toPx()) }
    val list = rememberLazyListState()
    // The steps and the Go button both take room, so follow the bottom of the open trip while they come in.
    LaunchedEffect(chosen) {
        if (chosen != null) list.follow(chosen)
    }
    Column {
        // Above a trip without times it would have nothing to measure.
        if (scale != null && timed.size == trips.size) Axis(scale, Modifier.padding(start = 28.dp, end = 28.dp, bottom = 4.dp))
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = below), verticalArrangement = Arrangement.spacedBy(SEAM)) {
            itemsIndexed(trips) { i, trip -> TripCard(trip, goal, scale, Corners.down(i, trips.size), open = i == chosen) { onChoose(i) } }
        }
    }
}

@Composable
private fun TripCard(
    trip: Itinerary,
    goal: String,
    scale: Scale?,
    corners: Corners,
    open: Boolean,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    val colours = MaterialTheme.colorScheme
    val colour by animateColorAsState(if (open) colours.secondaryContainer else colours.item, MaterialTheme.motionScheme.fastEffectsSpec(), label = "card")
    Column(Modifier.springy(presses, corners, Corners.GROUP, colour, on = open)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(presses, LocalIndication.current, onClickLabel = if (open) "Hide the steps" else "Show the steps", onClick = onClick)
                .semantics { stateDescription = if (open) "Open" else "Closed" }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (trip.bused != null) Bused(trip, trip.bused) else if (scale != null) Timed(trip, scale)
            if (open && trip.unknown.isNotEmpty()) Text(ACCESS_UNKNOWN, Modifier.padding(top = 4.dp), color = colours.warning, style = Type.small)
        }
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            open && (trip.stages.isNotEmpty() || trip.bused?.after != null),
            enter = expandVertically(motion.defaultSpatialSpec(), Alignment.Top) + fadeIn(motion.defaultEffectsSpec()),
            exit = shrinkVertically(motion.fastSpatialSpec(), Alignment.Top) + fadeOut(motion.fastEffectsSpec()),
        ) { StageList(trip, goal) }
    }
}

@Composable
private fun Timed(
    trip: Itinerary,
    scale: Scale,
) {
    val clock = LocalClock.current
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text("${clock.time(trip.depart)} – ${clock.time(trip.arrive)}", Modifier.alignByBaseline(), style = Type.title)
        Text(length(trip.depart, trip.arrive), Modifier.alignByBaseline(), MaterialTheme.colorScheme.quiet, style = Type.body)
    }
    Bar(trip, scale, Modifier.padding(top = 8.dp))
    (listOfNotNull(trip.warning(clock)) + trip.trip.trouble).forEach { Text(it, color = MaterialTheme.colorScheme.warning, style = Type.small) }
}

/** The way on buses that suddenly replace trains. Only the rides before them have times. */
@Composable
private fun Bused(
    trip: Itinerary,
    bused: Bused,
) {
    val clock = LocalClock.current
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text("Replacement bus", Modifier.alignByBaseline(), style = Type.title)
        Text("No set times", Modifier.alignByBaseline(), MaterialTheme.colorScheme.quiet, style = Type.small)
    }
    val parts =
        trip.rides.map { it.line to "${clock.time(it.depart)} to ${shortName(it.to.name)}" } +
            (bused.line to "${shortName(bused.from)} to ${shortName(bused.to)}") +
            bused.after?.let(::Itinerary)?.rides.orEmpty().map { it.line to "${shortName(it.from.name)} to ${shortName(it.to.name)}" }
    for ((line, where) in parts) {
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            LineChip(line, small = true)
            Text(where, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    Text(listOfNotNull(bused.notice.title, bused.notice.allow()).joinToString(". "), Modifier.padding(top = 8.dp), MaterialTheme.colorScheme.warning, style = Type.small)
}

private fun words(
    time: Time,
    clock: Clock,
    now: Long,
): String {
    val (what, at) =
        when (time) {
            Time.Now -> return "Leave now"
            is Time.Leave -> "Leave" to time.at
            is Time.Arrive -> "By" to time.at
        }
    val day = dayOf(at)
    val today = dayOf(now)
    return when (day) {
        today -> "$what ${clock.time(at)}"
        today.plusDays(1) -> "$what ${clock.full(at)} tomorrow"
        else -> "$what ${clock.full(at)}, ${dayName(day, today)}"
    }
}

/** Says which trip won't work and why. */
private fun words(
    lost: Lost,
    clock: Clock,
): String {
    val vehicle = "${clock.time(lost.at)} ${lost.kind.word()}"
    val next = "${clock.time(lost.nextAt)} ${lost.nextKind}"
    val why =
        when (lost.why) {
            Why.Cancelled -> "Its $vehicle is cancelled."
            Why.PassesStop -> "Its $vehicle won’t stop where you need it."
            Why.Suspended -> "Buses are replacing its $vehicle."
            Why.Missed -> if (lost.late >= 60) "Its ${lost.kind.word()} is ${lost.late / 60} min late, so you’d miss the $next." else "The $next is leaving early, so you’d miss it."
            Why.TooLate -> "Its ${lost.kind.word()} is running late."
        }
    return "The ${clock.time(lost.depart)} trip won’t make it. $why"
}
