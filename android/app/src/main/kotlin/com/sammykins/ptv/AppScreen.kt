package com.sammykins.ptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sammykins.ptv.live.KeyScreen
import com.sammykins.ptv.nearby.LineScreen
import com.sammykins.ptv.nearby.NearbyScreen
import com.sammykins.ptv.search.SearchScreen
import com.sammykins.ptv.server.JoinSheet
import com.sammykins.ptv.server.ServerScreen
import com.sammykins.ptv.settings.SettingsScreen
import com.sammykins.ptv.timetable.Timetable
import com.sammykins.ptv.timetable.TimetableScreen
import com.sammykins.ptv.trips.TripsScreen
import com.sammykins.ptv.ui.ground
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.way.Following
import com.sammykins.ptv.way.OnTheWayScreen
import com.sammykins.ptv.way.OtherWays
import com.sammykins.ptv.way.RideMap
import com.sammykins.ptv.way.WayBar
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
    // A trip that can still be brought back needs the timetable it came from.
    val refresh = suspend { parts.timetables.refresh { parts.follower.current.value != null || snacks.currentSnackbarData != null || screens.canGoBack } }
    val end = { trip: Following ->
        parts.follower.stop()
        screens.back()
        scope.launch {
            // Whoever opens something else is done with the old trip, and needs the room.
            val here = screens.number
            val leaving =
                launch {
                    snapshotFlow { screens.number }.first { it != here }
                    snacks.currentSnackbarData?.dismiss()
                }
            val answer = snacks.showSnackbar("Trip ended", "Undo", duration = SnackbarDuration.Long)
            leaving.cancel()
            if (answer == SnackbarResult.ActionPerformed) {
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
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.ground).safeDrawingPadding()) {
        when (val ready = timetable) {
            is Timetable.Ready -> Ready(parts, ready, screens, end, onGo, onFollow)
            else -> TimetableScreen(ready, onAllow = parts.timetables::allow, onRetry = { tries++ })
        }
        screens.invitation?.let { invitation ->
            JoinSheet(parts.server, invitation) { joined ->
                screens.invitation = null
                if (joined && screens.top == Screen.Server) screens.back()
                // The server may have the timetable that this phone is missing.
                if (joined) tries++
            }
        }
        SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter)) { Snackbar(it, shape = RoundedCornerShape(16.dp)) }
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
    val shift = with(LocalDensity.current) { 32.dp.roundToPx() }
    // The bar lies over the screens, and only those that show it leave room. Then one on its way out doesn't jump.
    var barHeight by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(screens.shown, Modifier.fillMaxSize(), { move(motion, shift) }, contentKey = { it.number }, label = "screen") { (number, screen) ->
            kept.SaveableStateProvider(number) {
                DisposableEffect(Unit) { onDispose { if (!screens.isOpen(number)) kept.removeState(number) } }
                val room = if (following != null && screens.showBarOn(screen)) with(LocalDensity.current) { barHeight.toDp() } else 0.dp
                Box((if (number == screens.number) Modifier else Modifier.untouchable()).padding(bottom = room)) {
                    when (screen) {
                        Screen.Nearby -> NearbyScreen(parts, planner, screens)
                        is Screen.Line -> LineScreen(parts, planner, screens, screen, onGo, onFollow)
                        is Screen.Search -> SearchScreen(parts, planner, screens, screen)
                        is Screen.Trips -> TripsScreen(parts, planner, timetable.opened, screens, screen, onGo)
                        Screen.Settings -> SettingsScreen(parts, timetable.opened, screens, onFollow)
                        Screen.Server -> ServerScreen(parts, screens)
                        is Screen.Key -> KeyScreen(parts, screens, screen)
                        Screen.OnTheWay -> OnTheWay(parts, lastOf(following), screens, onEnd)
                    }
                }
            }
        }
        val bar = Modifier.align(Alignment.BottomCenter).onSizeChanged { if (it.height > 0) barHeight = it.height }
        AnimatedVisibility(following != null && screens.showBarOn(screens.top), bar, slideInVertically(motion.defaultSpatialSpec()) { it }, fadeOut(motion.fastEffectsSpec())) {
            lastOf(following)?.let { WayBar(it, rememberNow(parts.now), screens::openWay) }
        }
    }
}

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
    onEnd: (Following) -> Unit,
) {
    if (trip == null) return
    val now = rememberNow(parts.now)
    OnTheWayScreen(trip, now, screens::back, onDone = parts.follower::stop, onEnd = { onEnd(trip) }, onOther = { screens.otherWays = true }) { RideMap(parts, trip.planner, it, now) }
    if (screens.otherWays && trip.ways(now).size > 1) {
        OtherWays(trip, now, onDismiss = { screens.otherWays = false }) {
            screens.otherWays = false
            parts.follower.take(it)
        }
    }
}

/** A new screen comes in from the right, and the one behind it from the left. The search field makes its own way. */
private fun AnimatedContentTransitionScope<Screens.Opened>.move(
    motion: MotionScheme,
    shift: Int,
): ContentTransform {
    val from = if (targetState.number > initialState.number) shift else -shift
    val fade = fadeIn(motion.defaultEffectsSpec())
    val enter = if (targetState.screen == Screen.Search(null)) fade else fade + slideInHorizontally(motion.defaultSpatialSpec()) { from }
    return ContentTransform(enter, fadeOut(motion.fastEffectsSpec()), sizeTransform = null)
}

/** For a screen on its way out, or a second tap would open something twice. */
private fun Modifier.untouchable() =
    pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    }
