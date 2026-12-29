package com.sammykins.ptv.map

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector3D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.R
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screen.MapPick
import com.sammykins.ptv.Screens
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.RoundButton
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.coat
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.word
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The town, with the lines, the vehicles and the rider on it. It's [size] dp, and nothing covers the part of it that's
 * [clear]. PTV says where a vehicle was a minute or two ago, so one moves each time there's word of it.
 */
@Composable
fun CityMap(
    tiles: Tiles,
    sights: Sights?,
    size: Size,
    clear: Rect,
    bottom: () -> Float,
    screens: Screens,
    now: Long,
    modifier: Modifier = Modifier,
) {
    val colours = MaterialTheme.colorScheme
    Box(modifier.size(size.width.dp, size.height.dp).clipToBounds().background(colours.item)) {
        if (sights == null) return@Box
        val fit = sights.look.view((clear.width - 2 * EDGE).coerceAtLeast(1f), (clear.height - 2 * EDGE).coerceAtLeast(1f))
        val middle = fit.middle.copy(x = fit.middle.x + (size.center.x - clear.center.x) / fit.world)
        val view = View(middle, fit.world)
        val camera = remember { Camera(view) }
        val network = screens.network
        val top = screens.top
        val pick = top as? MapPick
        val dim = top != Screen.Nearby && top !is MapPick.Together
        val edge by rememberUpdatedState(bottom)
        val density = LocalDensity.current.density
        // Keep a little more than the sheet exposes, in steps so the drawing can move with it.
        val height by remember(clear, size, density) {
            derivedStateOf { (ceil((edge() / density + clear.top + 60) / 128) * 128).coerceAtMost(size.height) }
        }
        val traffic by remember(network, camera, size, top, now, clear, density) {
            derivedStateOf { Traffic(network, camera.view, size, height, pick, dim, now) }
        }
        val resources = LocalResources.current
        val text = remember(resources) { Traffic.lettering(resources.getFont(R.font.plex)) }
        val opened = screens.shown
        var moved by remember(sights.of, opened.number) { mutableStateOf(opened.map) }
        LaunchedEffect(moved, view, size) { network.area = (moved ?: view).busArea(size) }
        val streets = rememberStreets(tiles, sights, moved ?: view, size, camera, moved != null)
        val gestures = Modifier.pointerInput(sights.of, size, opened.number) {
            detectTransformGestures { centre, pan, zoom, _ ->
                moved = camera.move(centre / density - size.center, pan / density, zoom)
            }
        }.pointerInput(sights.of, size, top, now) {
            if (top == Screen.OnTheWay) return@pointerInput
            detectTapGestures { tap ->
                val point = tap / density
                val hit = traffic.pick(point)
                when {
                    hit == null -> if (pick != null) screens.back()
                    hit is MapPick.Together && camera.view.zoom < 0.8f -> {
                        moved = camera.move(point - size.center, size.center - point, 2.2f)
                    }
                    hit != top -> {
                        opened.map = moved
                        screens.open(hit)
                    }
                }
            }
        }
        // Move the map with the sheet without redrawing the streets. Stop before the rider disappears under the status bar.
        Box(Modifier.fillMaxSize().offset {
            val visible = (bottom() - clear.top * density).coerceAtLeast(84.dp.toPx())
            IntOffset(0, (visible / 2 + (clear.top - size.center.y) * density).roundToInt())
        }) {
            Canvas(Modifier.fillMaxSize().then(gestures).clearAndSetSemantics { contentDescription = sights.about }) {
                clipRect(top = center.y - height * density / 2, bottom = center.y + height * density / 2) {
                    streets.under?.let { paint(it, camera.view, 1f) }
                    streets.over?.let { paint(it, camera.view, streets.fade.value) }
                    scale(density, Offset.Zero) { with(traffic) { traces(colours.item) } }
                }
            }
            Routes(sights, camera)
            Canvas(Modifier.fillMaxSize()) {
                scale(density, Offset.Zero) { with(traffic) { vehicles(colours.item, colours.quiet, text) } }
            }
            sights.rider?.let { Marker(it, camera) { Rider() } }
            for (vehicle in sights.vehicles) key(vehicle.key) { Marker(vehicle.spot, camera) { VehicleMark(vehicle.line) } }
        }
        val room by remember(clear, density) { derivedStateOf { edge() >= (clear.top + 84) * density } }
        if (room) Notes(sights.note, streets.over?.hasTown == true, clear, bottom)
        if (room && (moved != null || pick != null && sights.rider != null)) {
            RoundButton(Glyphs.Here, "Recenter map", Modifier.offset { IntOffset((clear.right - 60).dp.roundToPx(), bottom().roundToInt() - 84.dp.roundToPx()) }) {
                opened.map = null
                moved = if (pick != null && sights.rider != null) View(sights.rider, View.CLOSE * 0.6) else null
            }
        }
    }
}

/** How far a camera is from where it's going, in dp, and how much closer it is, as a percentage of a natural logarithm. */
private data class Shift(
    val x: Float,
    val y: Float,
    val zoom: Float,
) {
    companion object {
        val NONE = Shift(0f, 0f, 0f)
        val VECTOR = TwoWayConverter<Shift, AnimationVector3D>({ AnimationVector3D(it.x, it.y, it.zoom) }, { Shift(it.v1, it.v2, it.v3) })
    }
}

/** Where the map is looking from. A new place to go takes over from wherever it is, at the speed it was going. */
private class Camera(
    first: View,
) {
    private var to by mutableStateOf(first)
    private var shift by mutableStateOf(Shift.NONE)
    private var speed = Shift.NONE

    val view: View get() = to.world.let { world -> View(Spot(to.middle.x + shift.x / world, to.middle.y + shift.y / world), world * exp(shift.zoom / 100.0)) }

    /** Keep the point between the fingers under them as they move apart. */
    fun move(centre: Offset, pan: Offset, zoom: Float): View {
        val before = view
        val world = (before.world * zoom).coerceIn(View.CLOSE / 256, View.CLOSE * 8)
        val x = before.middle.x + centre.x / before.world - (centre.x + pan.x) / world
        val y = before.middle.y + centre.y / before.world - (centre.y + pan.y) / world
        shift = Shift.NONE
        speed = Shift.NONE
        to = View(Spot(x.coerceIn(0.0, 1.0), y.coerceIn(0.0, 1.0)), world)
        return to
    }

    suspend fun go(
        next: View,
        spring: FiniteAnimationSpec<Shift>,
    ) {
        val now = view
        // Places are too small a part of the world for a Float, but not how far apart two of them are.
        val from = Shift(((now.middle.x - next.middle.x) * next.world).toFloat(), ((now.middle.y - next.middle.y) * next.world).toFloat(), (ln(now.world / next.world) * 100).toFloat())
        to = next
        shift = from
        animate(Shift.VECTOR, from, Shift.NONE, speed, spring) { value, velocity ->
            shift = value
            speed = velocity
        }
        speed = Shift.NONE
    }

    /** Where a place is from the middle of the screen, in dp. */
    fun of(spot: Spot): Offset = view.let { Offset(((spot.x - it.middle.x) * it.world).toFloat(), ((spot.y - it.middle.y) * it.world).toFloat()) }
}

/** The town as it was drawn last, and before that while the new one comes in over it. */
private class Streets {
    var under by mutableStateOf<Picture?>(null)
    var over by mutableStateOf<Picture?>(null)
    val fade = Animatable(0f)
}

/** Draws the town away from the screen, and sends the camera there. */
@Composable
private fun rememberStreets(
    tiles: Tiles,
    sights: Sights,
    view: View,
    size: Size,
    camera: Camera,
    moved: Boolean,
): Streets {
    val colours = MaterialTheme.colorScheme
    val inks =
        Inks(
            ground = colours.item.toArgb(),
            road = colours.outlineVariant.copy(alpha = 0.55f).compositeOver(colours.item).toArgb(),
            quiet = colours.quiet.toArgb(),
            park = PARK.compositeOver(colours.item).toArgb(),
            water = WATER.compositeOver(colours.item).toArgb(),
        )
    val density = LocalDensity.current.density
    val resources = LocalResources.current
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Shift>()
    val streets = remember { Streets() }
    val shown = remember { arrayOfNulls<Any>(1) }
    val lines = sights.routes.map { it.whole } + sights.walks
    LaunchedEffect(sights.of, view, size, inks, lines, moved) {
        val new = streets.over == null || shown[0] != sights.of
        shown[0] = sights.of
        if (moved && camera.view == view) delay(120) else if (new || moved) launch { camera.go(view, spring) }
        val (wide, high) = size.width + 2 * SPARE to size.height + 2 * SPARE
        val needed = view.tiles(wide, high)

        suspend fun show(towns: Map<Tile, Town>) {
            val next = withContext(Dispatchers.Default) { draw(view, wide, high, density, towns, lines, inks, resources.getFont(R.font.plex)) }
            streets.under = streets.over
            streets.over = next
            launch {
                streets.fade.snapTo(0f)
                streets.fade.animateTo(1f, tween(FADE))
                streets.under = null
            }
        }
        val towns = needed.map { tile -> async(Dispatchers.IO) { tiles.get(tile)?.let { tile to it } } }
        val late = withTimeoutOrNull(if (new) FIRST else PATIENCE) { towns.awaitAll() } == null
        show(needed.mapNotNull { tile -> tiles.ready(tile)?.let { tile to it } }.toMap())
        if (!new && !moved) launch { camera.go(view, spring) }
        if (late) towns.awaitAll().filterNotNull().takeIf { it.isNotEmpty() }?.let { show(it.toMap()) }
    }
    return streets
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

/** A route as paths, in dp from its first place on a close map. */
private class Drawn(
    val route: Route,
) {
    val from = route.whole.first()
    val whole = path(route.whole)
    val ride = PathMeasure().apply { setPath(path(route.ride?.path.orEmpty()), false) }
    val till = PathMeasure().apply { setPath(path(route.ride?.till.orEmpty()), false) }.length

    private fun path(spots: List<Spot>) =
        Path().apply {
            spots.forEachIndexed { i, it ->
                val x = ((it.x - from.x) * View.CLOSE).toFloat()
                val y = ((it.y - from.y) * View.CLOSE).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
}

/** The ride's line draws itself out from where the rider gets on, and then follows where they get off. */
@Composable
private fun Routes(
    sights: Sights,
    camera: Camera,
) {
    val all = sights.routes.filter { it.whole.size > 1 }.map { remember(it) { Drawn(it) } }
    val mine = all.find { it.route.ride != null }
    val reach = remember { Animatable(0f) }
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(mine?.till) { if (mine == null) reach.snapTo(0f) else reach.animateTo(mine.till, spring) }
    val colours = MaterialTheme.colorScheme
    val (ground, strong) = colours.item to colours.onBackground
    Canvas(Modifier.fillMaxSize()) {
        for (it in all) if (it !== mine) line(it, it.whole, it.route.line.on(ground), camera, NEARBY, 4.dp.toPx())
        for (walk in sights.walks) {
            val path = Path()
            walk.forEachIndexed { i, point ->
                val at = center + camera.of(point) * density
                if (i == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
            }
            drawPath(path, strong, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0f, 7.dp.toPx()))))
        }
        sights.start?.let { end(center + camera.of(it) * density, strong, ground, 1f) }
        sights.end?.let { end(center + camera.of(it) * density, ground, strong, 1f) }
        if (mine == null) return@Canvas
        val colour = mine.route.line.on(ground)
        line(mine, mine.whole, colour, camera, WHOLE, 4.4.dp.toPx())
        val part = Path()
        mine.ride.getSegment(0f, reach.value.coerceIn(0f, mine.ride.length), part, true)
        line(mine, part, colour, camera, 1f, 6.dp.toPx())
        val ride = mine.route.ride ?: return@Canvas
        val out = if (mine.till > 0) (reach.value / mine.till).coerceIn(0f, 1f) else 1f
        val stops = ride.stops.map { center + camera.of(it) * density }
        // Dots that would touch each other say nothing.
        val apart = stops.zipWithNext { a, b -> (b - a).getDistance() }.sorted()
        val dots = if (apart.isNotEmpty() && apart[apart.size / 2] > APART.dp.toPx()) stops.dropLast(if (ride.chosen) 1 else 0) else stops.take(1)
        for (at in dots) {
            drawCircle(colour, 3.85.dp.toPx(), at, out)
            drawCircle(ground, 2.15.dp.toPx(), at, out)
        }
        if (ride.chosen) end(stops.last(), ground, strong, out)
    }
}

/** Where the rider gets off, or walks to. */
private fun DrawScope.end(
    at: Offset,
    ground: Color,
    strong: Color,
    alpha: Float,
) {
    drawCircle(ground, 7.3.dp.toPx(), at, alpha)
    drawCircle(strong, 4.7.dp.toPx(), at, alpha)
}

private fun DrawScope.line(
    drawn: Drawn,
    path: Path,
    colour: Color,
    camera: Camera,
    alpha: Float,
    width: Float,
) {
    val at = center + camera.of(drawn.from) * density
    val scale = (camera.view.world / View.CLOSE).toFloat() * density
    withTransform({
        translate(at.x, at.y)
        scale(scale, scale, Offset.Zero)
    }) { drawPath(path, colour, alpha, Stroke(width / scale, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
}

/** Keeps something over its place on the map, and moves it when that changes. */
@Composable
private fun Marker(
    spot: Spot,
    camera: Camera,
    content: @Composable () -> Unit,
) {
    var from by remember { mutableStateOf(spot) }
    var to by remember { mutableStateOf(spot) }
    var part by remember { mutableFloatStateOf(1f) }
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(spot) {
        if (spot == to) return@LaunchedEffect
        from = from.toward(to, part)
        to = spot
        part = 0f
        animate(Float.VectorConverter, 0f, 1f, 0f, spring) { value, _ -> part = value }
    }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Box(Modifier.offset { (camera.of(from.toward(to, part)) * density).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }) { content() }
    }
}

@Composable
private fun Rider() = Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White).padding(3.dp).clip(CircleShape).background(RIDER))

/** A vehicle, on the map or on its list of stops. */
@Composable
fun VehicleMark(line: Line) {
    Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.item).padding(3.dp).clip(CircleShape).background(line.coat).size(28.dp), Alignment.Center) {
        Icon(Glyphs.of(line), "The ${line.kind.word()} is here", Modifier.size(20.dp), line.coat.ink)
    }
}

/** How old the vehicle's place is, and whose map this is, along the bottom of what's [clear]. */
@Composable
private fun Notes(
    note: String?,
    hasTown: Boolean,
    clear: Rect,
    bottom: () -> Float,
) {
    Box(Modifier.offset { IntOffset(clear.left.dp.roundToPx(), bottom().roundToInt() - NOTES.roundToPx()) }.size(clear.width.dp, NOTES).padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (note != null) Note(note, Modifier.align(Alignment.BottomStart))
        if (hasTown) Note("© OpenMapTiles © OpenStreetMap", Modifier.align(Alignment.BottomEnd), small = true)
    }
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

private val NOTES = 48.dp

/** How long to wait for streets before showing the map without them, in milliseconds. The first is for somewhere new. */
private const val FIRST = 250L
private const val PATIENCE = 2_000L
private const val FADE = 250

/** Room around what a map has to show, in dp, and how much more of the town to draw than fits. */
private const val EDGE = 40f
private const val SPARE = 48f

/** How far apart stops have to be for each to get a dot, in dp. */
private const val APART = 14

/** How strong a line is when the rider hasn't picked it, and the rest of the one that they have. */
private const val NEARBY = 0.75f
private const val WHOLE = 0.35f

private val PARK = Color(0x425AA469)
private val WATER = Color(0x424A90D9)

/** What people know as their own place on a map. */
private val RIDER = Color(0xFF1A73E8)
