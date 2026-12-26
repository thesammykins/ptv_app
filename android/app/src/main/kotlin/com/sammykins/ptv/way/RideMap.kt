package com.sammykins.ptv.way

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.map.Drawn
import com.sammykins.ptv.map.Inks
import com.sammykins.ptv.map.Picture
import com.sammykins.ptv.map.Spot
import com.sammykins.ptv.map.Tile
import com.sammykins.ptv.map.Town
import com.sammykins.ptv.map.View
import com.sammykins.ptv.map.draw
import com.sammykins.ptv.map.tiles
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.planner.Seen
import com.sammykins.ptv.planner.Track
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

private val HEIGHT = 214.dp

/** What the map shows at one moment. */
private data class Scene(
    val view: View,
    val vehicle: Spot?,
    val rider: Spot?,
) {
    fun toward(
        next: Scene,
        part: Float,
    ) = Scene(
        // Zooming in the middle of a slide would blur the streets.
        View(if (view.world == next.view.world) view.middle.toward(next.view.middle, part) else next.view.middle, next.view.world),
        next.vehicle?.let { vehicle?.toward(it, part) ?: it },
        next.rider?.let { rider?.toward(it, part) ?: it },
    )
}

/**
 * The ride on a map: the vehicle coming to the rider, and then taking them along. PTV says where a vehicle was a minute or
 * two ago, so it moves each time there's word of it, and trails the list of stops.
 */
@Composable
fun RideMap(
    parts: Parts,
    planner: Planner,
    ride: Stage.Ride,
    now: Long,
    modifier: Modifier = Modifier,
) {
    var track by remember(planner, ride.keys) { mutableStateOf<Track?>(null) }
    var seen by remember(planner, ride.keys) { mutableStateOf<Seen?>(null) }
    var rider by remember { mutableStateOf<Here?>(null) }
    val waiting = now < ride.depart
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(planner, ride.keys) { track = parts.ask(planner) { track(ride.keys) } }
    LaunchedEffect(planner, ride.keys) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                // What was heard last is still the best there is when the internet drops out.
                parts.ask(planner) { seen(ride.keys) }?.let { seen = it }
                delay(EVERY)
            }
        }
    }
    val lost = seen.at(now) == null
    LaunchedEffect(waiting || lost) {
        if (!waiting && !lost) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                rider = parts.whereabouts.find()
                delay(EVERY)
            }
        }
    }
    val colours = MaterialTheme.colorScheme
    val vehicle = seen.at(now)
    val ago = vehicle?.let { "Seen ${((now - it.at) / 60f).roundToInt().coerceAtLeast(1)} min ago" }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(HEIGHT)
            .clip(Corners(Corners.GROUP).shape())
            .background(colours.item)
            .clearAndSetSemantics { contentDescription = listOfNotNull("Map of the ${ride.line.kind.word()} and its stops", ago).joinToString(". ") },
    ) {
        val line = track ?: return@BoxWithConstraints
        val inks =
            Inks(
                ground = colours.item.toArgb(),
                road = colours.outlineVariant.copy(alpha = 0.55f).compositeOver(colours.item).toArgb(),
                quiet = colours.quiet.toArgb(),
                strong = colours.onBackground.toArgb(),
                park = PARK.compositeOver(colours.item).toArgb(),
                water = WATER.compositeOver(colours.item).toArgb(),
                line = ride.partAt(now).line.fill.toArgb(),
            )
        val drawn = remember(line) { Drawn(line.whole.map(::Spot), line.ride.map(::Spot), line.stops.map(::Spot)) }
        val scene = scene(ride, drawn, vehicle?.let { Spot(Here(it.lat, it.lon)) }, rider?.let(::Spot), now, maxWidth.value, maxHeight.value)
        Moving(parts, scene, drawn, inks, ride.partAt(now).line, maxWidth.value, maxHeight.value)
        if (ago != null && scene.vehicle != null) Note(ago, Modifier.align(Alignment.TopStart).padding(10.dp))
    }
}

private suspend fun <T> Parts.ask(
    planner: Planner,
    question: suspend Planner.() -> T,
): T? =
    try {
        timetables.ask(planner, question)
    } catch (_: RefusedException) {
        null
    }

/** Where a vehicle was, unless that was too long ago to say much. */
private fun Seen?.at(now: Long) = this?.takeIf { now - it.at < STALE }

private fun scene(
    ride: Stage.Ride,
    drawn: Drawn,
    vehicle: Spot?,
    rider: Spot?,
    now: Long,
    width: Float,
    height: Float,
): Scene {
    // Trains have their stops further apart.
    val close = View.CLOSE / if (ride.line.kind == Kind.Train || ride.line.kind == Kind.Coach) 2 else 1
    val along = ride.along(now)
    if (along == null) {
        val (w, h) = width - 2 * EDGE to height - 2 * EDGE
        // Whatever is too far off to show with the stop is left out.
        val both = listOfNotNull(drawn.stops.first(), rider?.takeIf { View.of(listOf(drawn.stops.first(), it), w, h, close).world >= close / FURTHEST })
        val all = both + listOfNotNull(vehicle)
        val view = View.of(all, w, h, close)
        return if (view.world >= close / FURTHEST) Scene(view, vehicle, rider.takeIf { both.size > 1 }) else Scene(View.of(both, w, h, close), null, rider.takeIf { both.size > 1 })
    }
    val stop = along.toInt().coerceAtMost(drawn.stops.lastIndex)
    val next = drawn.stops[minOf(stop + 1, drawn.stops.lastIndex)]
    val here = vehicle ?: rider ?: drawn.stops[stop].toward(next, along - stop)
    // There's more room ahead than behind.
    val (dx, dy) = next.x - here.x to next.y - here.y
    val far = maxOf(abs(dx), abs(dy)).coerceAtLeast(1e-9)
    val lead = minOf(AHEAD / close, far)
    return Scene(View(Spot(here.x + dx / far * lead, here.y + dy / far * lead), close), vehicle, rider.takeIf { vehicle == null })
}

/** Slides from one scene to the next. The town for the next one is drawn first, away from the screen. */
@Composable
private fun Moving(
    parts: Parts,
    scene: Scene,
    drawn: Drawn,
    inks: Inks,
    line: Line,
    width: Float,
    height: Float,
) {
    val density = LocalDensity.current.density
    var before by remember { mutableStateOf<Picture?>(null) }
    var picture by remember { mutableStateOf<Picture?>(null) }
    var from by remember { mutableStateOf(scene) }
    var to by remember { mutableStateOf(scene) }
    val slide = remember { Animatable(1f) }
    val towns = remember { ConcurrentHashMap<Tile, Town>() }
    LaunchedEffect(scene, drawn, inks, width) {
        val start = from.toward(to, slide.value)
        val near = start.view.world == scene.view.world && start.view.apart(scene.view) < 2 * width
        // One picture has to do for the whole slide.
        val view = if (near) scene.view.copy(middle = start.view.middle.toward(scene.view.middle, 0.5f)) else scene.view
        val wide = width + if (near) (abs(start.view.middle.x - scene.view.middle.x) * view.world).toFloat() else 0f
        val high = height + if (near) (abs(start.view.middle.y - scene.view.middle.y) * view.world).toFloat() else 0f
        val needed = view.tiles(wide, high)

        suspend fun show() {
            val next = withContext(Dispatchers.Default) { draw(view, wide, high, density, needed.mapNotNull { tile -> towns[tile]?.let { tile to it } }.toMap(), drawn, inks) }
            before = picture
            picture = next
        }
        towns.keys.retainAll(needed.toSet())
        val streets = (needed - towns.keys).map { async(Dispatchers.IO) { parts.tiles.get(it)?.also { town -> towns[it] = town } } }
        // The vehicle was there a minute ago, so nobody minds if it waits for the streets it's on.
        val late = withTimeoutOrNull(if (picture == null) FIRST else PATIENCE) { streets.awaitAll() } == null
        show()
        from = start
        to = scene
        slide.snapTo(0f)
        slide.animateTo(1f, tween(if (near) SLIDE else FADE, easing = LinearOutSlowInEasing))
        if (late && streets.awaitAll().any { it != null }) {
            show()
            from = scene
            slide.snapTo(0f)
            slide.animateTo(1f, tween(FADE))
        }
    }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val shown = from.toward(to, slide.value)
            before?.let { paint(it, shown.view, 1f) }
            picture?.let { paint(it, shown.view, if (before == null) 1f else (slide.value * 3).coerceAtMost(1f)) }
        }
        if (picture != null) {
            val shown = { from.toward(to, slide.value) }
            if (to.rider != null) Marker({ shown().let { it.view to it.rider } }) { Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White).padding(3.dp).clip(CircleShape).background(RIDER)) }
            if (to.vehicle != null) Marker({ shown().let { it.view to it.vehicle } }) { Vehicle(line) }
        }
        if (picture?.hasTown == true) Note("© OpenMapTiles © OpenStreetMap", Modifier.align(Alignment.BottomEnd).padding(horizontal = 8.dp, vertical = 6.dp), small = true)
    }
}

private fun DrawScope.paint(
    picture: Picture,
    view: View,
    alpha: Float,
) {
    val scale = (view.world / picture.view.world).toFloat()
    val x = (picture.view.middle.x - view.middle.x) * view.world * density + size.width / 2
    val y = (picture.view.middle.y - view.middle.y) * view.world * density + size.height / 2
    val (w, h) = picture.bitmap.width * scale to picture.bitmap.height * scale
    drawImage(picture.bitmap.asImageBitmap(), dstOffset = IntOffset((x - w / 2).roundToInt(), (y - h / 2).roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()), alpha = alpha)
}

/** Keeps something over its place on the map. */
@Composable
private fun Marker(
    where: () -> Pair<View, Spot?>,
    content: @Composable () -> Unit,
) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    Box(
        Modifier.offset {
            val (view, spot) = where()
            if (spot == null) IntOffset.Zero else IntOffset(((spot.x - view.middle.x) * view.world * density).roundToInt(), ((spot.y - view.middle.y) * view.world * density).roundToInt())
        },
    ) { content() }
}

@Composable
private fun Note(
    text: String,
    modifier: Modifier,
    small: Boolean = false,
) = Text(
    text,
    modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.item).padding(horizontal = 8.dp, vertical = 2.dp),
    if (small) MaterialTheme.colorScheme.quiet else MaterialTheme.colorScheme.onBackground,
    style = if (small) Type.credit else Type.small,
)

/** How often to ask where the vehicle and the rider are, in milliseconds. */
private const val EVERY = 30_000L

/** A vehicle seen longer ago than this could be anywhere, in seconds. */
private const val STALE = 300L
private const val SLIDE = 1200
private const val FADE = 400

/** How long to wait for streets before showing the line without them, in milliseconds. The first is while there's no map at all. */
private const val FIRST = 300L
private const val PATIENCE = 2_000L

/** Room around what a map has to show, in dp. */
private const val EDGE = 40f

/** How far ahead of the vehicle the middle of the map is, in dp. */
private const val AHEAD = 35.0

/** How many times further out than usual the map goes to show the rider and the vehicle together. */
private const val FURTHEST = 12

private val PARK = Color(0x425AA469)
private val WATER = Color(0x424A90D9)

/** What people know as their own place on a map. */
private val RIDER = Color(0xFF1A73E8)
