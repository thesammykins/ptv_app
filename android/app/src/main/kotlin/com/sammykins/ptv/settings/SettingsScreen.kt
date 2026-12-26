package com.sammykins.ptv.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.planner.Opened
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.dayAndMonth
import com.sammykins.ptv.ui.dayOf
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.springy
import java.time.LocalDate

/** The rider's keys, and what the app has to work with. */
@Composable
fun SettingsScreen(
    parts: Parts,
    opened: Opened,
    screens: Screens,
) {
    val key by parts.key.current.collectAsStateWithLifecycle()
    val timetableKey by parts.timetableKey.current.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(parts.whereabouts.allowed) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    // The rider may come back from changing it in Android's settings.
    LaunchedEffect(Unit) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { allowed = parts.whereabouts.allowed } }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) { Title("Settings") }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
            Setting("Live times", if (key == null) "Add key" else "On", 0, 2) { screens.open(Screen.Key(Screen.Key.For.LiveTimes)) }
            Setting("Bus and V/Line notices", if (timetableKey == null) "Add key" else "On", 1, 2) { screens.open(Screen.Key(Screen.Key.For.Notices)) }
            Setting("Timetable", "Until ${dayAndMonth(LocalDate.ofEpochDay(opened.lastDay))}", 0, 2, "Last updated ${dayAndMonth(dayOf(opened.builtAt))}")
            Setting("Location", if (allowed) "Allowed" else "Not allowed", 1, 2) {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
            }
            val saved = parts.saved.places
            saved.forEachIndexed { i, it -> Setting(it.name, it.where, i, saved.size) { screens.open(Screen.Trips(from = null, to = it.place)) } }
        }
    }
}

/** The setting at [i] of a group of [count]. */
@Composable
private fun Setting(
    name: String,
    value: String,
    i: Int,
    count: Int,
    note: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val presses = rememberPresses()
    val surface = Modifier.padding(bottom = if (i == count - 1) 14.dp else SEAM).springy(presses, Corners.down(i, count), Corners.GROUP, MaterialTheme.colorScheme.item)
    val press = if (onClick == null) surface else surface.clickable(presses, LocalIndication.current, role = Role.Button, onClick = onClick)
    FlowRow(press.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.padding(end = 16.dp)) {
            Text(name, style = Type.body)
            if (note != null) Text(note, color = MaterialTheme.colorScheme.quiet, style = Type.small)
        }
        Text(value, color = MaterialTheme.colorScheme.quiet, style = Type.body)
    }
}
