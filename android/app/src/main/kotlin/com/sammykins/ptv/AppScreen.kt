package com.sammykins.ptv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sammykins.ptv.live.KeyScreen
import com.sammykins.ptv.nearby.LineScreen
import com.sammykins.ptv.nearby.NearbyScreen
import com.sammykins.ptv.search.SearchScreen
import com.sammykins.ptv.timetable.Timetable
import com.sammykins.ptv.timetable.TimetableScreen
import com.sammykins.ptv.trips.TripsScreen
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.way.OnTheWayScreen
import kotlinx.coroutines.launch

/** The whole app. [onGo] puts the trip on the lock screen. */
@Composable
fun AppScreen(
    parts: Parts,
    screens: Screens = viewModel(),
    onGo: () -> Unit,
) {
    val timetable by parts.timetables.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val refresh = suspend { parts.timetables.refresh { parts.follower.current.value != null || screens.canGoBack } }
    LaunchedEffect(Unit) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { refresh() } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        when (val ready = timetable) {
            is Timetable.Ready -> Ready(parts, ready, screens, onGo)
            else -> TimetableScreen(ready) { scope.launch { refresh() } }
        }
    }
}

@Composable
private fun Ready(
    parts: Parts,
    timetable: Timetable.Ready,
    screens: Screens,
    onGo: () -> Unit,
) {
    val planner = remember(timetable) { timetable.planner.also(screens::use) }
    val following by parts.follower.current.collectAsStateWithLifecycle()
    LaunchedEffect(following == null) {
        // The trip can outlive the screens, and it ends by itself.
        if (following != null && screens.top != Screen.OnTheWay) screens.open(Screen.OnTheWay)
        if (following == null && screens.top == Screen.OnTheWay) screens.back()
    }
    BackHandler(screens.canGoBack) { if (screens.top == Screen.OnTheWay) parts.follower.stop() else screens.back() }
    val top = screens.top
    val number = screens.number
    val kept = rememberSaveableStateHolder()
    kept.SaveableStateProvider(number) {
        DisposableEffect(Unit) { onDispose { if (!screens.isOpen(number)) kept.removeState(number) } }
        when (top) {
            Screen.Nearby -> NearbyScreen(parts, planner, screens)
            is Screen.Line -> LineScreen(parts, planner, screens, top)
            is Screen.Search -> SearchScreen(parts, planner, screens, top)
            is Screen.Trips -> TripsScreen(parts, planner, timetable.opened, screens, top, onGo)
            Screen.Key -> KeyScreen(parts, screens)
            Screen.OnTheWay -> following?.let { OnTheWayScreen(it, rememberNow(parts.now), parts.follower::stop) }
        }
    }
}
