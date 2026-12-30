package com.sammykins.ptv.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateRotation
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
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
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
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
    compass: Compass,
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
        val going = sights.going
        val turns = going != null && compass.turns(going)
        val locked = screens.locked.takeIf { going != null }
        val aim = locked?.aim ?: sights.look.aim(clear, turns, Offset(clear.center.x - size.center.x, 0f))
        val camera = remember { Camera(aim) }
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
        val goal = moved ?: aim
        // A map that can turn has more of the streets than fits, so it needs new ones only once it has come some way.
        val near = remember { arrayOf(goal) }
        if (going == null || near[0].isFar(goal)) near[0] = goal
        val streets = rememberStreets(tiles, sights, goal, near[0], size, clear, camera, moved != null)
        LaunchedEffect(near[0], size) { network.area = near[0].view().busArea(if (going == null) size else Size(size.maxDimension, size.maxDimension)) }
        val facing = rememberFacing(compass, going != null, goal.spot)
        LaunchedEffect(going, turns, locked, moved == null) {
            when {
                moved != null -> camera.face(goal.turn)
                locked != null -> camera.face(locked.aim.turn)
                turns -> snapshotFlow { facing.way.takeIf { facing.sure } }.filterNotNull().collectLatest(camera::face)
                else -> camera.face(0f)
            }
        }
        val rider = sights.look.rider
        LaunchedEffect(going, rider, locked, moved == null) {
            if (going == null || rider == null || locked == null || moved != null) return@LaunchedEffect
            val off = locked.aim.of(rider.middle)
            val inside = abs(off.x - locked.aim.at.x) < clear.width / 2 - ROOM && abs(off.y) < clear.height / 2 - ROOM
            if (!inside || going != locked.going) screens.locked = Lock(going, locked.aim.copy(spot = rider.middle, world = if (going == locked.going) locked.aim.world else rider.world))
        }
        var twist by remember { mutableFloatStateOf(0f) }
        val gestures = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                twist = 0f
                do {
                    val event = awaitPointerEvent()
                    twist += event.calculateRotation()
                } while (event.changes.any { it.pressed })
            }
        }.pointerInput(sights.of, size, opened.number, going != null && locked == null) {
            detectTransformGestures { centre, pan, zoom, turned ->
                // Two fingers never move quite straight apart, so a small turn doesn't count.
                moved = camera.move(centre / density - size.center, pan / density, zoom, if (abs(twist) > TWIST && going != null && locked == null) turned else 0f)
            }
        }.pointerInput(sights.of, size, top, now) {
            if (top == Screen.OnTheWay) return@pointerInput
            detectTapGestures { tap ->
                val point = tap / density
                val hit = traffic.pick(point)
                when {
                    hit == null -> if (pick != null) screens.back()
                    hit is MapPick.Together && camera.view.zoom < 0.8f -> {
                        moved = camera.move(point - size.center, size.center - point, 2.2f, 0f)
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
                    rotate(-camera.view.turn) { scale(density, Offset.Zero) { with(traffic) { traces(colours.item) } } }
                }
            }
            Routes(sights, camera)
            Canvas(Modifier.fillMaxSize()) {
                scale(density, Offset.Zero) { with(traffic) { vehicles(colours.item, colours.quiet, text) } }
            }
            // The way that the rider faces shines out from under them, or from what they're on.
            val sure by animateFloatAsState(if (going != null && facing.sure) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "sure")
            val beam = Modifier.drawBehind { if (sure > 0) beam(facing.way - camera.view.turn, sure) }
            sights.rider?.let { Marker(it, camera) { Rider(beam) } }
            for (vehicle in sights.vehicles) key(vehicle.key) { Marker(vehicle.spot, camera) { Box(if (going == Going.OnBoard) beam else Modifier) { VehicleMark(vehicle.line) } } }
        }
        val room by remember(clear, density) { derivedStateOf { edge() >= (clear.top + 84) * density } }
        if (room) Notes(sights.note, streets.over?.hasTown == true, clear, bottom)
        if (going != null) {
            val up = if (locked != null) Up.Locked else if (turns) Up.Ahead else Up.North
            // North comes back first when it's the rider who has turned the map.
            val next by remember(going, turns, moved == null) { derivedStateOf { if (compass.works && !turns && (moved == null || abs(shorter(camera.view.turn)) < 1)) Up.Ahead else Up.North } }
            var taps by remember { mutableIntStateOf(0) }
            val follow = {
                moved = null
                taps++
            }
            val place = { above: Dp -> Modifier.offset { IntOffset((clear.right - 60).dp.roundToPx(), bottom().roundToInt() - (84.dp + above).roundToPx()) } }
            if (room) {
                AnimatedVisibility(moved != null, place(58.dp), fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), 0.6f), fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())) {
                    RoundButton(Glyphs.Here, "Recenter map") {
                        if (locked != null && rider != null) screens.locked = Lock(going, camera.aim.copy(spot = rider.middle))
                        moved = null
                    }
                }
                CompassButton(
                    if (moved != null && up == Up.Ahead) Up.North else up,
                    next,
                    { camera.view.turn },
                    place(0.dp),
                    onHold = {
                        screens.locked = if (locked == null) Lock(going, camera.aim) else null
                        if (locked != null) moved = null
                        taps++
                    },
                ) {
                    if (locked != null) screens.locked = null else if (compass.works) compass.choose(going, next == Up.Ahead)
                    follow()
                }
                Box(Modifier.offset { IntOffset(clear.left.dp.roundToPx(), bottom().roundToInt() - 84.dp.roundToPx()) }.size((clear.width - 70).dp, 48.dp), Alignment.CenterEnd) { Said(up, taps, Modifier) }
            }
        } else if (room && (moved != null || pick != null && sights.rider != null)) {
            RoundButton(Glyphs.Here, "Recenter map", Modifier.offset { IntOffset((clear.right - 60).dp.roundToPx(), bottom().roundToInt() - 84.dp.roundToPx()) }) {
                opened.map = null
                moved = if (pick != null && sights.rider != null) Aim(sights.rider, View.CLOSE * 0.6) else null
            }
        }
    }
}

/** Where the map goes for this. One that [turns] shows more of what's ahead of the rider. [at] is where the middle of what's [clear] is. */
private fun Look.aim(
    clear: Rect,
    turns: Boolean,
    at: Offset,
): Aim {
    if (turns) rider?.let { return Aim(it.middle, it.world, at = at + Offset(0f, clear.height * LOW)) }
    val (wide, high) = (clear.width - 2 * EDGE).coerceAtLeast(1f) to (clear.height - 2 * EDGE).coerceAtLeast(1f)
    // It has to fit whichever way it's turned.
    val fit = if (turns) view(minOf(wide, high), minOf(wide, high)) else view(wide, high)
    return Aim(fit.middle, fit.world, at = at)
}

/** Where a place is from the middle of the screen, in dp. */
private fun Aim.of(spot: Spot) = view().let { it.of(spot).turned(-it.turn) }

private fun Aim.isFar(from: Aim) = world != from.world || hypot(spot.x - from.spot.x, spot.y - from.spot.y) * world > SPARE * 0.7f

/** Where a place is from the middle, in dp, before the map turns. */
private fun View.of(spot: Spot) = Offset(((spot.x - middle.x) * world).toFloat(), ((spot.y - middle.y) * world).toFloat())

/** A map that stays as the rider left it on this [going] of their trip, but goes along when they would leave it. */
data class Lock(
    val going: Going,
    val aim: Aim,
)

/** How far a camera is from where it's going, in dp, and how much closer it is, as a percentage of a natural logarithm. [low] is how much further down the screen its place is. */
private data class Shift(
    val x: Float,
    val y: Float,
    val zoom: Float,
    val low: Float,
) {
    companion object {
        val NONE = Shift(0f, 0f, 0f, 0f)
        val VECTOR = TwoWayConverter<Shift, AnimationVector4D>({ AnimationVector4D(it.x, it.y, it.zoom, it.low) }, { Shift(it.v1, it.v2, it.v3, it.v4) })
    }
}

/** Where the map is looking from. A new place to go takes over from wherever it is, at the speed it was going. */
private class Camera(
    first: Aim,
) {
    private var to by mutableStateOf(first)
    private var shift by mutableStateOf(Shift.NONE)
    private var speed = Shift.NONE
    private var turn by mutableFloatStateOf(first.turn)
    private var spin = 0f

    val aim: Aim get() = to.world.let { world -> Aim(Spot(to.spot.x + shift.x / world, to.spot.y + shift.y / world), world * exp(shift.zoom / 100.0), turn, to.at.copy(y = to.at.y + shift.low)) }
    val view: View get() = aim.view()

    /** Keep the point between the fingers under them as they move apart, or around each other. */
    fun move(centre: Offset, pan: Offset, zoom: Float, twist: Float): Aim {
        val before = aim
        val world = (before.world * zoom).coerceIn(View.CLOSE / 256, View.CLOSE * 8)
        turn = shorter(turn - twist)
        val from = (centre - before.at).turned(before.turn)
        val onto = (centre + pan - before.at).turned(turn)
        val x = before.spot.x + from.x / before.world - onto.x / world
        val y = before.spot.y + from.y / before.world - onto.y / world
        shift = Shift.NONE
        speed = Shift.NONE
        spin = 0f
        to = Aim(Spot(x.coerceIn(0.0, 1.0), y.coerceIn(0.0, 1.0)), world, turn, before.at)
        return to
    }

    /** Turns until this way is up, the shorter way round. */
    suspend fun face(way: Float) {
        turn = shorter(turn)
        animate(turn, turn + shorter(way - turn), spin, TURNING) { value, velocity ->
            turn = value
            spin = velocity
        }
        spin = 0f
    }

    /** It only goes there, because [face] does the turning. */
    suspend fun go(
        next: Aim,
        spring: FiniteAnimationSpec<Shift>,
    ) {
        val now = aim
        // Places are too small a part of the world for a Float, but not how far apart two of them are.
        val from = Shift(((now.spot.x - next.spot.x) * next.world).toFloat(), ((now.spot.y - next.spot.y) * next.world).toFloat(), (ln(now.world / next.world) * 100).toFloat(), now.at.y - next.at.y)
        to = next
        shift = from
        animate(Shift.VECTOR, from, Shift.NONE, speed, spring) { value, velocity ->
            shift = value
            speed = velocity
        }
        speed = Shift.NONE
    }

    /** Where a place is from the middle of the screen, in dp, for what the map takes along as it turns. */
    fun of(spot: Spot): Offset = view.of(spot)

    /** The same for what stays upright. */
    fun upright(spot: Spot): Offset = aim.of(spot)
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
    goal: Aim,
    near: Aim,
    size: Size,
    clear: Rect,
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
            building = colours.outlineVariant.copy(alpha = 0.22f).compositeOver(colours.item).toArgb(),
            footpath = colours.outlineVariant.toArgb(),
        )
    val density = LocalDensity.current.density
    val resources = LocalResources.current
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Shift>()
    val streets = remember { Streets() }
    val shown = remember { arrayOfNulls<Any>(1) }
    val lines = sights.routes.map { it.whole } + sights.walks
    val canTurn = sights.going != null
    LaunchedEffect(goal, canTurn) { if (canTurn && camera.aim != goal) camera.go(goal, spring) }
    LaunchedEffect(sights.of, near, size, inks, lines, moved && !canTurn) {
        val new = streets.over == null || shown[0] != sights.of
        shown[0] = sights.of
        if (moved && camera.aim == goal) delay(120) else if ((new || moved) && !canTurn) launch { camera.go(goal, spring) }
        // Far enough around the rider for every way that they could turn, or as much as fits.
        val reach = if (canTurn) hypot(size.width / 2 + abs(near.at.x), maxOf(clear.top, 0f) + clear.height / 2 + maxOf(near.at.y, 0f)) else 0f
        val view = if (canTurn) View(near.spot, near.world) else near.view()
        val (wide, high) = if (canTurn) 2 * (reach + SPARE) to 2 * (reach + SPARE) else size.width + 2 * SPARE to size.height + 2 * SPARE
        val sharp = minOf(density, MOST_PIXELS / maxOf(wide, high))
        val needed = view.tiles(wide, high)

        suspend fun show(towns: Map<Tile, Town>) {
            val next = withContext(Dispatchers.Default) { draw(view, wide, high, if (canTurn) sharp else density, towns, lines, inks, resources.getFont(R.font.plex)) }
            val turned = camera.view.turn
            next.names.forEach { it.start(turned) }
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
        if (!new && !moved && !canTurn) launch { camera.go(goal, spring) }
        if (late) towns.awaitAll().filterNotNull().takeIf { it.isNotEmpty() }?.let { show(it.toMap()) }
    }
    LaunchedEffect(streets.over) {
        val names = streets.over?.names ?: return@LaunchedEffect
        snapshotFlow { camera.view.turn }.collect { turned -> for (name in names) if (name.isWrong(turned)) launch { name.turnOver { camera.view.turn } } }
    }
    return streets
}

private fun DrawScope.paint(
    picture: Picture,
    view: View,
    alpha: Float,
) {
    val scale = (view.world / picture.view.world).toFloat() * density / picture.density
    val x = (picture.view.middle.x - view.middle.x) * view.world * density + size.width / 2
    val y = (picture.view.middle.y - view.middle.y) * view.world * density + size.height / 2
    val (w, h) = picture.bitmap.width * scale to picture.bitmap.height * scale
    val at = IntOffset((x - w / 2).roundToInt(), (y - h / 2).roundToInt())
    rotate(-view.turn) {
        drawImage(picture.bitmap.asImageBitmap(), dstOffset = at, dstSize = IntSize(w.roundToInt(), h.roundToInt()), alpha = alpha)
        withTransform({
            translate(at.x.toFloat(), at.y.toFloat())
            scale(scale, scale, Offset.Zero)
        }) { picture.write(drawContext.canvas.nativeCanvas, alpha) }
    }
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
    Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = -camera.view.turn }) {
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
        Box(Modifier.offset { (camera.upright(from.toward(to, part)) * density).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }) { content() }
    }
}

@Composable
private fun Rider(modifier: Modifier) = Box(modifier.size(20.dp).clip(CircleShape).background(Color.White).padding(3.dp).clip(CircleShape).background(RIDER))

/** Light that gets weaker further out, this many degrees clockwise from straight up. */
private fun DrawScope.beam(
    way: Float,
    alpha: Float,
) {
    val far = 58.dp.toPx()
    val light = Brush.radialGradient(0.1f to RIDER.copy(alpha = 0.62f), 1f to RIDER.copy(alpha = 0f), center = center, radius = far)
    drawArc(light, way - 90 - BEAM / 2, BEAM, true, center - Offset(far, far), Size(2 * far, 2 * far), alpha)
}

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

/** How far below the middle a rider is with the map turned their way, as a part of its height. */
private const val LOW = 0.2f

/** How close to the edge a rider can come before a locked map goes along, in dp. */
private const val ROOM = 30f

/** How far two fingers have to turn before the map does, and how wide the light is that the rider faces, in degrees. */
private const val TWIST = 12f
private const val BEAM = 57f

/** The longest side of a map that can turn. A tablet's would take 90 MB at its sharpest. */
private const val MOST_PIXELS = 2_600f

/** Keeps up with someone who turns, and never swings past. */
private val TURNING = spring<Float>(dampingRatio = 1f, stiffness = 170f, visibilityThreshold = 0.05f)

/** How far apart stops have to be for each to get a dot, in dp. */
private const val APART = 14

/** How strong a line is when the rider hasn't picked it, and the rest of the one that they have. */
private const val NEARBY = 0.75f
private const val WHOLE = 0.35f

private val PARK = Color(0x425AA469)
private val WATER = Color(0x424A90D9)

/** What people know as their own place on a map. */
private val RIDER = Color(0xFF1A73E8)
