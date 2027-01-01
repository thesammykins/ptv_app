package com.sammykins.ptv.way

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screens
import com.sammykins.ptv.map.Sights
import com.sammykins.ptv.nearby.rememberAsk
import com.sammykins.ptv.planner.Foot
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.trips.AccessWarning
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.trips.StageList
import com.sammykins.ptv.ui.ACT
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.FLOATING
import com.sammykins.ptv.ui.FloatingRows
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.Hero
import com.sammykins.ptv.ui.LARGE
import com.sammykins.ptv.ui.LineAnd
import com.sammykins.ptv.ui.LineKeys
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.LocalRoom
import com.sammykins.ptv.ui.Name
import com.sammykins.ptv.ui.RIDE_MAP
import com.sammykins.ptv.ui.RoundButton
import com.sammykins.ptv.ui.SideButton
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.above
import com.sammykins.ptv.ui.arrives
import com.sammykins.ptv.ui.bleeds
import com.sammykins.ptv.ui.bottomInset
import com.sammykins.ptv.ui.field
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.floats
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.minutesTo
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.stopName
import com.sammykins.ptv.ui.top
import com.sammykins.ptv.ui.travels
import com.sammykins.ptv.ui.walkMinutes
import com.sammykins.ptv.ui.warning
import com.sammykins.ptv.voice.Detail
import com.sammykins.ptv.voice.Speaker
import com.sammykins.ptv.voice.Speech
import com.sammykins.ptv.walk.Footpath
import com.sammykins.ptv.walk.TurnList
import kotlinx.coroutines.delay

/** What to do now, and every stop still to come. The trip carries on when the rider goes [onBack]. [onOther] shows the other ways to go. */
@Composable
fun OnTheWayScreen(
    parts: Parts,
    screens: Screens,
    following: Following,
    onSee: (Sights?) -> Unit,
    onDone: () -> Unit,
    onEnd: () -> Unit,
    onOther: () -> Unit,
) {
    val now = rememberNow(parts.now)
    val stepFree by parts.stepFree.enabled.collectAsStateWithLifecycle()
    val trip = following.itinerary
    val step = following.stepAt(now, LocalClock.current)
    val ride = trip.rides.firstOrNull { now < it.arrive }
    val feet = trip.stages.filterIsInstance<Stage.Walk>().filter { now < it.arrive }.mapNotNull { it.foot }.distinct()
    var paths by remember(feet) { mutableStateOf(emptyMap<Foot, Footpath>()) }
    LaunchedEffect(feet) {
        while (paths.size < feet.size) {
            paths = parts.streets.paths(feet, 10_000)
            delay(30_000)
        }
    }
    val stage = trip.stages.firstOrNull { now < it.arrive } as? Stage.Walk
    val walk = stage?.foot?.let(paths::get)
    val sights = sightsOf(parts, screens, following, ride, paths, now)
    LaunchedEffect(sights) { onSee(sights) }
    LaunchedEffect(step.line?.id) { step.line?.let { screens.pivot = it.id } }
    val room = LocalRoom.current
    val head = @Composable { Head(step, count(trip, ride, now), trip.rides.lastOrNull()?.line) }
    var floats by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = room.top(RIDE_MAP))) {
            if (room.tall) head()
            val scroll = rememberScrollState()
            // How far down the vehicle is, and how high a stop is.
            var spot by remember { mutableStateOf<Pair<Int, Int>?>(null) }
            val here = ride?.along(now)
            LaunchedEffect(room.tall, ride?.from?.name, here?.toInt(), stage?.foot) {
                if (room.tall && here != null) spot?.let { (y, stop) -> scroll.animateScrollTo((y - stop * 3 / 2).coerceAtLeast(0)) } else if (room.tall) scroll.animateScrollTo(0)
            }
            Column(Modifier.weight(1f).arrives(1).padding(horizontal = 10.dp).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).verticalScroll(scroll)) {
                if (!room.tall) Box(Modifier.bleeds(10.dp)) { head() }
                if (trip.unknown.isNotEmpty()) AccessWarning(trip.unknown, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                if (stepFree && following.noStepFreeWay) {
                    Text("No confirmed step-free alternative found", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.warning, style = Type.body)
                }
                if (walk != null) {
                    val goal = ride?.from?.name ?: trip.bused?.from ?: following.destination
                    val gone = if (sights?.rider == null) walk.metres * (now - stage.depart) / (stage.arrive - stage.depart) else walk.place(sights.rider)?.first ?: 0.0
                    TurnList(walk, stopName(goal), gone)
                    if (ride != null || trip.bused != null) {
                        Spacer(Modifier.height(8.dp))
                        StageList(trip, following.destination, trip.stages.indexOf(stage) + 1)
                    }
                } else {
                    if (ride != null) LiveStops(ride, now) { y, stop -> spot = y to stop }
                    Rest(trip, following.destination, step, ride, now)
                }
                Spacer(Modifier.height(maxOf(FLOATING + bottomInset(), with(LocalDensity.current) { floats.toDp() })))
            }
        }
        Row(Modifier.above(3f).fillMaxWidth().padding(12.dp), Arrangement.spacedBy(24.dp, Alignment.End)) {
            RoundButton(Glyphs.Back, "Back", Modifier.arrives(1, down = true), screens::back)
            Spacer(Modifier.weight(1f))
            // The card already says where someone gets off who is there once they do.
            if (!step.arrived && trip.bused == null && (trip.stages.lastOrNull() != ride || following.switch != null)) Goal(following.destination, trip.arrive, following.switch?.was, now, Modifier.arrives(1, down = true))
        }
        FloatingRows(Modifier.align(Alignment.BottomEnd).above(3f).onSizeChanged { floats = it.height }) {
            if (!step.arrived) {
                val usual by parts.speech.said.collectAsStateWithLifecycle()
                val ask = rememberAsk(parts.whereabouts)
                Speaker(following.speech ?: usual ?: Speech(), usual ?: Speech(), Modifier.arrives(1)) {
                    parts.follower.hear(it)
                    if (it.detail == Detail.Turns) ask()
                }
            }
            if (!step.arrived && following.ways(now, stepFree).size > 1) SideButton("Other ways", Modifier.arrives(1), onOther)
            Box(Modifier.arrives(1)) { SideButton(if (step.arrived) "Done" else "End trip", Modifier.travels(ACT, null, above = 3f), if (step.arrived) onDone else onEnd) }
        }
    }
}

/** What matters most to someone at this point of a trip, or null when nobody has a number for it. */
@Composable
private fun count(
    trip: Itinerary,
    ride: Stage.Ride?,
    now: Long,
): Count? {
    if (ride != null && now >= ride.depart) return Count.Stops(ride.calls.count { it.at > now })
    if (ride != null) return if (ride.counts(now)) Count.Minutes(minutesTo(ride.depart, now)) else Count.At(LocalClock.current.time(ride.depart))
    val walk = trip.stages.lastOrNull()?.takeIf { now < it.arrive }
    return if (walk != null) Count.Minutes(walkMinutes(walk.arrive - maxOf(now, walk.depart))) else if (trip.bused != null) null else Count.Done
}

/** What to do now, in the colour of the line that it's about. [last] is the line that someone who has arrived came on. */
@Composable
private fun Head(
    step: Step,
    count: Count?,
    last: Line?,
) {
    val colours = MaterialTheme.colorScheme
    val line = step.line ?: last?.takeIf { step.arrived }
    val colour by animateColorAsState(line?.fill ?: colours.primaryContainer, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "line")
    val ink = line?.fill?.ink ?: colours.onPrimaryContainer
    val keys = line?.let(::LineKeys)
    Hero(keys?.card ?: "card", colour, ink, Corners(28.dp), Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {
        if (step.line != null && keys != null) {
            LineAnd(step.line, turned = true, chipModifier = Modifier.travels(keys.chip)) { Name(sign(step.toward), Type.sign, Modifier.travels(keys.sign, at = Alignment.CenterStart)) }
        }
        val words = @Composable { modifier: Modifier ->
            Column(modifier) {
                Text(step.todo, style = Type.now)
                if (step.beside.isNotEmpty()) Text(step.beside, Modifier.padding(top = 4.dp), style = Type.beside)
                listOfNotNull(step.warning, step.thenWarning).forEach { Text(it, Modifier.padding(top = 2.dp), style = Type.body, fontWeight = FontWeight.SemiBold) }
            }
        }
        val badge = @Composable { if (count != null) Badge(count, colour, keys?.count ?: "count") }
        val rest = Modifier.padding(top = 8.dp).travels(keys?.rest ?: "rest").fillMaxWidth()
        if (LocalDensity.current.fontScale > LARGE) {
            Column(rest) {
                words(Modifier)
                badge()
            }
        } else {
            Row(rest.heightIn(min = 92.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                words(Modifier.weight(1f))
                badge()
            }
        }
    }
}

/** The rest of the trip after the ride that the rider is on or waiting for. */
@Composable
private fun Rest(
    trip: Itinerary,
    goal: String,
    step: Step,
    ride: Stage.Ride?,
    now: Long,
) {
    val card = Modifier.padding(top = if (ride == null) 0.dp else 8.dp).fillMaxWidth().clip(Corners(28.dp).shape()).background(MaterialTheme.colorScheme.item)
    if (ride == null) {
        // The buses that suddenly replace trains have no times, so what comes after them has none either.
        step.then?.let { Text(it, card.padding(horizontal = 18.dp, vertical = 16.dp), style = Type.body) }
        if (trip.stages.isNotEmpty() && !step.arrived) Wave(trip, now, Modifier.padding(horizontal = 10.dp, vertical = 14.dp))
        return
    }
    val next = trip.stages.indexOf(ride) + 1
    if (next < trip.stages.size || trip.bused != null) Column(card.padding(top = 12.dp)) { StageList(trip, goal, next) }
}

/** Where the trip ends and when, over the map. */
@Composable
private fun Goal(
    name: String,
    at: Long,
    was: Long?,
    now: Long,
    modifier: Modifier,
) = Row(modifier.floats().clip(CircleShape).background(MaterialTheme.colorScheme.field).heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Name(name, Type.body, Modifier.weight(1f, fill = false), maxLines = 1)
    Arrival(at, was, now)
}

/** When the rider gets there, after when they would have before the trip changed. */
@Composable
private fun Arrival(
    at: Long,
    was: Long?,
    now: Long,
) {
    val clock = LocalClock.current
    val time = clock.on(at, now)
    val before = was?.let(clock::time)?.takeIf { it != clock.time(at) } ?: return Text(time, style = Type.beside)
    val struck = Type.body.toSpanStyle().copy(color = MaterialTheme.colorScheme.quiet, textDecoration = TextDecoration.LineThrough)
    val gap = if (LocalDensity.current.fontScale > LARGE) "\n" else " "
    val both =
        buildAnnotatedString {
            withStyle(struck) { append(before) }
            append(gap + time)
        }
    Text(both, Modifier.semantics { contentDescription = "$time, was $before" }, textAlign = TextAlign.End, style = Type.beside)
}
