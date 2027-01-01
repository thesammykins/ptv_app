package com.sammykins.ptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import com.sammykins.ptv.live.KeyScreen
import com.sammykins.ptv.map.CityMap
import com.sammykins.ptv.map.Sights
import com.sammykins.ptv.map.Listen
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.nearby.Height
import com.sammykins.ptv.nearby.LineScreen
import com.sammykins.ptv.nearby.MapScreen
import com.sammykins.ptv.nearby.NearbyScreen
import com.sammykins.ptv.nearby.rememberAsk
import com.sammykins.ptv.nearby.rememberNearbySheet
import com.sammykins.ptv.search.SearchScreen
import com.sammykins.ptv.server.JoinSheet
import com.sammykins.ptv.server.ServerScreen
import com.sammykins.ptv.settings.SettingsScreen
import com.sammykins.ptv.timetable.Timetable
import com.sammykins.ptv.timetable.TimetableScreen
import com.sammykins.ptv.trips.TripsScreen
import com.sammykins.ptv.ui.FLOATING
import com.sammykins.ptv.ui.LINE_MAP
import com.sammykins.ptv.ui.LocalPassage
import com.sammykins.ptv.ui.LocalRoom
import com.sammykins.ptv.ui.Passage
import com.sammykins.ptv.ui.RIDE_MAP
import com.sammykins.ptv.ui.ground
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.ui.rememberRoom
import com.sammykins.ptv.voice.Detail
import com.sammykins.ptv.voice.SpeechScreen
import com.sammykins.ptv.voice.SpeechSheet
import com.sammykins.ptv.way.Following
import com.sammykins.ptv.way.OnTheWayScreen
import com.sammykins.ptv.way.OtherWays
import com.sammykins.ptv.way.WayBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The whole app. [onGo] puts the trip on the lock screen, and [onFollow] asks whether the app may alert the rider. */
@Composable
fun AppScreen(
    parts: Parts,
    screens: Screens = viewModel(),
    onGo: () -> Unit,
    onFollow: () -> Unit,
) {
    val timetable by parts.timetables.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snacks = remember { SnackbarHostState() }
    val stepFree by parts.stepFree.enabled.collectAsStateWithLifecycle()
    LaunchedEffect(stepFree) { if (stepFree) snacks.currentSnackbarData?.dismiss() }
    // A trip that can still be brought back needs the timetable it came from.
    val refresh = suspend { parts.timetables.refresh { parts.follower.current.value != null || snacks.currentSnackbarData != null || screens.canGoBack } }
    val end = { trip: Following ->
        parts.follower.stop()
        screens.back()
        if (!parts.stepFree.enabled.value) scope.launch {
            // Whoever opens something else is done with the old trip, and needs the room.
            val here = screens.number
            val leaving =
                launch {
                    snapshotFlow { screens.number }.first { it != here }
                    snacks.currentSnackbarData?.dismiss()
                }
            val answer = snacks.showSnackbar("Trip ended", "Undo", duration = SnackbarDuration.Long)
            leaving.cancel()
            if (answer == SnackbarResult.ActionPerformed && !parts.stepFree.enabled.value) {
                parts.follower.start(trip)
                screens.openWay()
                onGo()
            }
        }
        Unit
    }
    // Trying again starts this again, so that only one of them is ever fetching a timetable.
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { refresh() } }
    val room = rememberRoom()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.ground)) {
        when (val ready = timetable) {
            is Timetable.Ready -> CompositionLocalProvider(LocalRoom provides room) { Ready(parts, ready, screens, end, onGo, onFollow) }
            else -> Box(Modifier.safeDrawingPadding()) { TimetableScreen(ready, onAllow = parts.timetables::allow, onRetry = { tries++ }) }
        }
        screens.invitation?.let { invitation ->
            JoinSheet(parts.server, invitation) { joined ->
                screens.invitation = null
                if (joined && screens.top == Screen.Server) screens.back()
                // The server may have the timetable that this phone is missing.
                if (joined) tries++
            }
        }
        val floats = if (screens.top == Screen.Nearby) FLOATING - 12.dp else 0.dp
        SnackbarHost(snacks, Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(bottom = floats).width(room.pane)) { Snackbar(it, shape = RoundedCornerShape(16.dp)) }
    }
}

@Composable
private fun Ready(
    parts: Parts,
    timetable: Timetable.Ready,
    screens: Screens,
    onEnd: (Following) -> Unit,
    onGo: () -> Unit,
    onFollow: () -> Unit,
) {
    val planner = remember(timetable) { timetable.planner.also { screens.use(it, parts.follower.current.value != null) } }
    val following by parts.follower.current.collectAsStateWithLifecycle()
    // The trip also ends by itself, or from the lock screen.
    LaunchedEffect(following == null) { if (following == null && screens.top == Screen.OnTheWay) screens.back() }
    BackHandler(screens.canGoBack, screens::back)
    val kept = rememberSaveableStateHolder()
    val motion = MaterialTheme.motionScheme
    val room = LocalRoom.current
    val shift = with(LocalDensity.current) { 32.dp.roundToPx() }
    var sights by remember { mutableStateOf<Sights?>(null) }
    // The bar lies over the screens, and only those that show it leave room. Then one on its way out doesn't jump.
    var barHeight by remember { mutableIntStateOf(0) }
    val sheet = if (room.map) rememberNearbySheet(with(LocalDensity.current) { if (following == null) 0.dp else barHeight.toDp() }) else null
    val detail = if (room.map && screens.top is Screen.MapPick) androidx.compose.runtime.key(screens.number) { rememberNearbySheet(0.dp, detail = true) } else null
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        Ground(parts, planner, sights, screens, detail ?: sheet) { sights = null }
        Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).width(room.pane).fillMaxHeight()) {
            AnimatedContent(screens.shown, Modifier.fillMaxSize(), { move(motion, shift) }, contentKey = { it.number }, label = "screen") { (number, screen) ->
                val on = number == screens.number
                val other = if (on) screens.left else screens.top
                // A map pick moves as a whole. Sharing its line's colour would lift it over the words.
                val passage = if (screen is Screen.MapPick) null else remember(other) { Passage(this@SharedTransitionLayout, this, carries(screen, other), other) }
                // What the last screen showed stays until this one has something better, or its sheet covers the map.
                val see = { it: Sights? -> if (it != null && number == screens.number) sights = it }
                kept.SaveableStateProvider(number) {
                    DisposableEffect(Unit) { onDispose { if (!screens.isOpen(number)) kept.removeState(number) } }
                    val bar = if (following != null && screens.showBarOn(screen)) with(LocalDensity.current) { barHeight.toDp() } else 0.dp
                    CompositionLocalProvider(LocalPassage provides passage) {
                        val settled = remember(on) { mutableStateOf(false) }
                        LaunchedEffect(on) {
                            delay(DOUBLE_TAP)
                            settled.value = true
                        }
                        Box(if (on && settled.value) Modifier else Modifier.untouchable()) {
                            when (screen) {
                                Screen.Nearby -> NearbyScreen(parts, planner, screens, bar, sheet, see)
                                is Screen.MapPick -> {
                                    // Keep this sheet at the height the rider left it while it fades out.
                                    var own by remember { mutableStateOf(detail) }
                                    if (on) own = detail
                                    MapScreen(parts, planner, screens, screen, own, see, onGo)
                                }
                                is Screen.Line -> LineScreen(parts, planner, screens, screen, bar, see, onGo, onFollow)
                                is Screen.Search -> Whole { SearchScreen(parts, planner, screens, screen) }
                                is Screen.Trips -> TripsScreen(parts, planner, timetable.opened, screens, screen, bar, see, onGo)
                                Screen.Settings -> Whole { SettingsScreen(parts, timetable.opened, screens, onFollow) }
                                Screen.Speech -> Whole { SpeechScreen(parts, screens::back) }
                                Screen.Server -> Whole { ServerScreen(parts, screens) }
                                is Screen.Key -> Whole { KeyScreen(parts, screens, screen) }
                                Screen.OnTheWay -> OnTheWay(parts, lastOf(following), screens, see, onEnd)
                            }
                        }
                    }
                }
            }
            // On the first screen it's above the dock.
            val up by animateDpAsState(if (screens.top == Screen.Nearby) FLOATING - 12.dp else 0.dp, motion.defaultSpatialSpec(), label = "bar")
            val bar = Modifier.align(Alignment.BottomCenter).renderInSharedTransitionScopeOverlay(3f).offset { IntOffset(0, -up.roundToPx()) }.onSizeChanged { if (it.height > 0) barHeight = it.height }
            AnimatedVisibility(following != null && screens.showBarOn(screens.top), bar, slideInVertically(motion.defaultSpatialSpec()) { it }, fadeOut(motion.fastEffectsSpec())) {
                lastOf(following)?.let { WayBar(it, rememberNow(parts.now), screens::openWay) }
            }
        }
    }
}

/** A screen with nothing that floats, which stays clear of the phone's own buttons and its keyboard. */
@Composable
private fun Whole(content: @Composable () -> Unit) = Box(Modifier.safeDrawingPadding()) { content() }

/** Whether parts of one of these screens go on to the other. */
private fun carries(
    one: Screen,
    other: Screen,
): Boolean {
    val lines = { it: Screen -> it == Screen.Nearby || it is Screen.Line || it == Screen.OnTheWay }
    return (lines(one) && lines(other)) || setOf(one, other).let { Screen.Nearby in it && it.any { screen -> screen is Screen.Search && screen.trips == null } }
}

/**
 * The map, and the sheet that everything else is on. On a phone the sheet covers the map until a screen has something to
 * show on it. In a wide window it's beside the map.
 */
@Composable
private fun Ground(
    parts: Parts,
    planner: Planner,
    sights: Sights?,
    screens: Screens,
    sheet: AnchoredDraggableState<Height>?,
    onCovered: () -> Unit,
) {
    val top = screens.top
    val draggable = top == Screen.Nearby || top is Screen.MapPick
    val room = LocalRoom.current
    val window = LocalWindowInfo.current.containerDpSize
    val sides = WindowInsets.safeDrawing.asPaddingValues()
    val start = sides.calculateStartPadding(LayoutDirection.Ltr)
    val above = sides.calculateTopPadding()
    val density = LocalDensity.current
    val half = with(density) { sheet?.anchors?.positionOf(Height.Half)?.toDp() }
    val high = when {
        !room.map -> null
        draggable -> half
        top is Screen.Line || top is Screen.Trips -> LINE_MAP
        top == Screen.OnTheWay -> RIDE_MAP
        else -> null
    }
    val motion = MaterialTheme.motionScheme
    val base by animateDpAsState(if (room.wide) start + room.pane else if (high != null) above + high else 0.dp, motion.slowSpatialSpec(), label = "sheet")
    // Follow the finger directly. When sheets change, start from the last one's actual position.
    val active = sheet.takeIf { draggable }
    val drag = { if (active == null) 0f else active.requireOffset() - active.anchors.positionOf(Height.Half) }
    val previous = remember { arrayOf(drag) }
    val handover = remember(active) { Animatable(previous[0]() - drag()) }
    SideEffect { previous[0] = { handover.value + drag() } }
    LaunchedEffect(handover) {
        // A pick fades as a whole. Its extra height should be gone when the words are.
        val pick = top is Screen.MapPick || screens.left is Screen.MapPick
        handover.animateTo(0f, if (pick) motion.fastEffectsSpec() else motion.slowSpatialSpec())
    }
    val edge = { (with(density) { base.toPx() } + handover.value + drag()).coerceAtLeast(0f) }
    val shows by remember(room) { derivedStateOf { room.wide || base > 0.5.dp } }
    LaunchedEffect(shows) { if (!shows) onCovered() }
    val last = remember { arrayOf(LINE_MAP) }
    if (high != null) last[0] = high
    if (shows) {
        // Its round corners show a little more of the map.
        val size = Size(if (room.wide) (window.width - start - room.pane + ROUND).value else window.width.value, window.height.value)
        val clear =
            if (room.wide) {
                Rect(ROUND.value, above.value, size.width - sides.calculateEndPadding(LayoutDirection.Ltr).value, size.height - sides.calculateBottomPadding().value)
            } else {
                Rect(0f, (above + if (last[0] == RIDE_MAP || top is Screen.Trips) GOAL else 0.dp).value, size.width, (above + last[0]).value)
            }
        val bottom = { if (room.wide) clear.bottom * density.density else edge() }
        screens.network.Listen(parts, planner, screens)
        CityMap(parts.tiles, parts.compass, sights, size, clear, bottom, screens, rememberNow(parts.now), Modifier.offset(x = if (room.wide) start + room.pane - ROUND else 0.dp))
    }
    val colour = MaterialTheme.colorScheme.ground
    val surface = if (room.wide) Modifier.width(start + room.pane).fillMaxHeight() else Modifier.fillMaxSize().offset { IntOffset(0, edge().toInt()) }
    Canvas(surface.untouchable()) {
        val at = edge()
        val round = CornerRadius(minOf(at, ROUND.toPx()))
        // The corners at the far side are past the edge of the screen.
        val over = ROUND.toPx()
        if (room.wide) drawRoundRect(colour, Offset(-over, 0f), Size(at + over, size.height), round) else drawRoundRect(colour, Offset.Zero, Size(size.width, size.height + over), round)
    }
}

internal val ROUND = 30.dp

/** How much of the map above a ride is under where the trip ends and when. A place on the map is never closer than 40 dp to what covers it. */
private val GOAL = 36.dp

/** The last trip there was, so that what shows it can fade out after it ends. */
@Composable
private fun lastOf(following: Following?): Following? {
    val last = remember { arrayOfNulls<Following>(1) }
    if (following != null) last[0] = following
    return last[0]
}

@Composable
private fun OnTheWay(
    parts: Parts,
    trip: Following?,
    screens: Screens,
    onSee: (Sights?) -> Unit,
    onEnd: (Following) -> Unit,
) {
    if (trip == null) return
    OnTheWayScreen(parts, screens, trip, onSee, onDone = parts.follower::stop, onEnd = { onEnd(trip) }, onOther = { screens.otherWays = true })
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val ask = rememberAsk(parts.whereabouts)
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (parts.speech.said.value != null) return@LaunchedEffect
        // Android may be asking about notices first, and one question at a time is enough.
        delay(SETTLES)
        lifecycle.withResumed { asking = true }
    }
    if (asking) {
        SpeechSheet {
            asking = false
            parts.speech.choose(it)
            if (it.detail == Detail.Turns) ask()
        }
    }
    val now = rememberNow(parts.now)
    val stepFree by parts.stepFree.enabled.collectAsStateWithLifecycle()
    val ways = trip.ways(now, stepFree)
    LaunchedEffect(stepFree, ways.size) { if (stepFree && ways.size < 2) screens.otherWays = false }
    if (screens.otherWays && ways.size > 1) {
        OtherWays(trip, ways, now, onDismiss = { screens.otherWays = false }) {
            screens.otherWays = false
            parts.follower.take(it)
        }
    }
}

/** Screens that share something stay where they are while it moves. Any other comes in from the right, and the one behind it from the left. */
private fun AnimatedContentTransitionScope<Screens.Opened>.move(
    motion: MotionScheme,
    shift: Int,
): ContentTransform {
    if (carries(initialState.screen, targetState.screen)) return ContentTransform(EnterTransition.None, fadeOut(tween(LEAVE)), sizeTransform = null)
    val from = if (targetState.number > initialState.number) shift else -shift
    return ContentTransform(fadeIn(motion.defaultEffectsSpec()) + slideInHorizontally(motion.defaultSpatialSpec()) { from }, fadeOut(motion.fastEffectsSpec()), sizeTransform = null)
}

/** How long what doesn't move takes to go, in milliseconds. */
private const val LEAVE = 110

/** How long a trip that has just started takes to come in, in milliseconds. */
private const val SETTLES = 700L

/** How long the second tap of two can take, in milliseconds. */
private const val DOUBLE_TAP = 200L

/** For a screen on its way out or only just in, or the second of two taps would open something else. */
private fun Modifier.untouchable() =
    pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    }
