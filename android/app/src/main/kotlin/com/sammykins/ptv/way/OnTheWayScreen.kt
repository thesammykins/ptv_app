package com.sammykins.ptv.way

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.trips.StageList
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LARGE
import com.sammykins.ptv.ui.LineAndSign
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.SideButtons
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.warning

/** What to do now, and every stop still to come. The trip carries on when the rider goes [onBack]. [onOther] shows the other ways to go. */
@Composable
fun OnTheWayScreen(
    following: Following,
    now: Long,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onEnd: () -> Unit,
    onOther: () -> Unit,
    map: @Composable (Stage.Ride) -> Unit,
) {
    val clock = LocalClock.current
    val colours = MaterialTheme.colorScheme
    val trip = following.itinerary
    val step = following.stepAt(now, clock)
    val ride = trip.rides.firstOrNull { now < it.arrive }
    Column(Modifier.fillMaxSize()) {
        TopBar(onBack) {
            Title(following.destination, Modifier.weight(1f))
            if (trip.bused == null) Arrival(trip.arrive, following.switch?.was, now)
        }
        if (ride == null) Steps(step, trip, now, Modifier.weight(1f)) else Riding(step, trip, ride, now, map, Modifier.weight(1f))
        val end = if (step.arrived) "Done" to onDone else "End trip" to onEnd
        SideButtons(if (!step.arrived && following.ways(now).size > 1) listOf("Other ways" to onOther, end) else listOf(end))
    }
}

/** What to do when there's no ride left with a time. */
@Composable
private fun Steps(
    step: Step,
    trip: Itinerary,
    now: Long,
    modifier: Modifier,
) = Column(modifier) {
    val colours = MaterialTheme.colorScheme
    val more = step.then != null || step.thenWarning != null
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
        Panel(if (more) Corners(32.dp, 32.dp, 8.dp, 8.dp) else Corners(32.dp), colours.primaryContainer, colours.onPrimaryContainer, PaddingValues(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 24.dp)) {
            if (step.arrived) Arrived()
            step.line?.let { LineAndSign(it, sign(step.toward), Modifier.padding(bottom = 16.dp)) }
            Text(step.todo, style = Type.todo)
            if (step.detail.isNotEmpty()) Text(step.detail, Modifier.padding(top = 12.dp), style = Type.detail)
            step.warning?.let { Text(it, color = colours.warning, style = Type.detail) }
        }
        if (more) {
            Panel(Corners(8.dp, 8.dp, 28.dp, 28.dp), colours.item, colours.onBackground, PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
                step.then?.let { Text(it, style = Type.body) }
                step.thenWarning?.let { Text(it, color = colours.warning, style = Type.body) }
            }
        }
    }
    if (trip.stages.isNotEmpty()) Wave(trip, now, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp))
}

/** The ride that the rider is on or waiting for, stop by stop, and then the rest of the trip. */
@Composable
private fun Riding(
    step: Step,
    trip: Itinerary,
    ride: Stage.Ride,
    now: Long,
    map: @Composable (Stage.Ride) -> Unit,
    modifier: Modifier,
) = Column(modifier) {
    val scroll = rememberScrollState()
    // How far down the vehicle is, and how high a stop is.
    var spot by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // Without room for both, the step moves up with the stops.
    val tall = LocalDensity.current.fontScale <= LARGE && LocalWindowInfo.current.containerDpSize.height > SHORT
    val here = ride.along(now)
    LaunchedEffect(tall, ride.from.name, here?.toInt()) {
        if (tall && here != null) spot?.let { (y, stop) -> scroll.animateScrollTo((y - stop * 3 / 2).coerceAtLeast(0)) } else if (tall) scroll.animateScrollTo(0)
    }
    if (tall) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 5.dp), Arrangement.spacedBy(SEAM)) {
            if (LocalWindowInfo.current.containerDpSize.height >= ROOM_FOR_MAP) map(ride)
            Now(step)
        }
    }
    Column(Modifier.weight(1f).verticalScroll(scroll).padding(start = 12.dp, end = 12.dp, top = if (tall) 0.dp else 8.dp)) {
        if (!tall) Now(step)
        LiveStops(ride, now) { y, stop -> spot = y to stop }
        val next = trip.stages.indexOf(ride) + 1
        if (next < trip.stages.size || trip.bused != null) {
            Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(Corners(Corners.GROUP).shape()).background(MaterialTheme.colorScheme.item).padding(top = 12.dp)) { StageList(trip, next) }
        }
    }
}

private val SHORT = 560.dp

/** A map on a screen shorter than this would leave no room for the stops. */
private val ROOM_FOR_MAP = 640.dp

/** What to do now, small enough to leave room for the stops. */
@Composable
private fun Now(step: Step) {
    val colours = MaterialTheme.colorScheme
    Panel(Corners(Corners.GROUP), colours.primaryContainer, colours.onPrimaryContainer, PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 16.dp)) {
        step.line?.let { LineAndSign(it, sign(step.toward), Modifier.padding(bottom = 8.dp), small = true) }
        Text(step.todo, style = Type.now)
        if (step.detail.isNotEmpty()) Text(step.detail, Modifier.padding(top = 4.dp), style = Type.field)
        listOfNotNull(step.warning, step.thenWarning).forEach { Text(it, color = colours.warning, style = Type.field) }
    }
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
    val before = was?.let(clock::time)?.takeIf { it != clock.time(at) } ?: return Text(time, Modifier.padding(end = 8.dp), style = Type.title)
    val struck = Type.body.toSpanStyle().copy(color = MaterialTheme.colorScheme.quiet, textDecoration = TextDecoration.LineThrough)
    val gap = if (LocalDensity.current.fontScale > LARGE) "\n" else " "
    val both =
        buildAnnotatedString {
            withStyle(struck) { append(before) }
            append(gap + time)
        }
    Text(both, Modifier.padding(end = 8.dp).semantics { contentDescription = "$time, was $before" }, textAlign = TextAlign.End, style = Type.title)
}

@Composable
private fun Panel(
    corners: Corners,
    colour: Color,
    ink: Color,
    inside: PaddingValues,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(LocalContentColor provides ink) {
    Column(Modifier.padding(bottom = SEAM).fillMaxWidth().clip(corners.shape()).background(colour).padding(inside)) { content() }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Arrived() =
    Box(Modifier.padding(bottom = 16.dp).size(96.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primary)) {
        Icon(Glyphs.Done, null, Modifier.fillMaxSize(), MaterialTheme.colorScheme.onPrimary)
    }
