package com.sammykins.ptv.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.alerts.Bell
import com.sammykins.ptv.alerts.TravelSheet
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Opened
import com.sammykins.ptv.server.Standing
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.LARGE
import com.sammykins.ptv.ui.LineChip
import com.sammykins.ptv.ui.LocalClock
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
import com.sammykins.ptv.voice.NAME
import com.sammykins.ptv.voice.Speech
import java.time.LocalDate

/** The rider's keys, and what the app has to work with. */
@Composable
fun SettingsScreen(
    parts: Parts,
    opened: Opened,
    screens: Screens,
    onFollow: () -> Unit,
) {
    val key by parts.key.current.collectAsStateWithLifecycle()
    val timetableKey by parts.timetableKey.current.collectAsStateWithLifecycle()
    val server by parts.server.joined.collectAsStateWithLifecycle()
    val speech by parts.speech.said.collectAsStateWithLifecycle()
    val stepFree by parts.stepFree.enabled.collectAsStateWithLifecycle()
    val answers = server?.takeIf { it.standing == Standing.Answers }
    var allowed by remember { mutableStateOf(parts.whereabouts.allowed) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val notices = remember { NotificationManagerCompat.from(context) }
    var mayAlert by remember { mutableStateOf(notices.areNotificationsEnabled()) }
    // The rider may come back from changing them in Android's settings.
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            allowed = parts.whereabouts.allowed
            mayAlert = notices.areNotificationsEnabled()
            parts.server.check()
        }
    }
    // A line stays here after a tap on its bell, for whoever didn't mean it.
    val followed = remember { parts.follows.lines }
    var travelling by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) { Title("Settings") }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
            val host =
                when (server?.standing) {
                    null -> "None"
                    Standing.Answers -> server?.host.orEmpty()
                    Standing.Silent -> "Can’t reach it"
                    Standing.Removed -> "Removed"
                }
            Setting("Server", host, 0, 3) { screens.open(Screen.Server) }
            Setting("Live times", if (key != null || answers?.live == true) "On" else "Add key", 1, 3) { screens.open(Screen.Key(Screen.Key.For.LiveTimes)) }
            Setting("Bus and V/Line notices", if (timetableKey != null || answers?.notices == true) "On" else "Add key", 2, 3) { screens.open(Screen.Key(Screen.Key.For.Notices)) }
            if (followed.isNotEmpty()) {
                val travel = parts.follows.travel
                val before = if (mayAlert) 1 else 2
                if (!mayAlert) Setting("Alerts", "Not allowed", 0, before + followed.size) { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                Setting("Travel times", "${travel.days()}\n${travel.times(LocalClock.current)}", before - 1, before + followed.size) { travelling = true }
                followed.forEachIndexed { i, it ->
                    Followed(it.line, parts.follows.has(it.line), Corners.down(before + i, before + followed.size), { screens.openLine(it) }) { on ->
                        if (on) parts.follows.follow(it.line, it.spot, emptyList()) else parts.follows.unfollow(it.line)
                        if (on) onFollow()
                    }
                }
            }
            Setting(NAME, (speech ?: Speech()).detail.label, 0, 2) { screens.open(Screen.Speech) }
            StepFreeSetting(stepFree) {
                if (it) {
                    parts.follower.enableStepFree()
                    screens.otherWays = false
                }
                parts.stepFree.choose(it)
                parts.widgets.redrawTrips()
            }
            Setting("Timetable", "Until ${dayAndMonth(LocalDate.ofEpochDay(opened.lastDay))}", 0, 2, "Last updated ${dayAndMonth(dayOf(opened.builtAt))}")
            Setting("Location", if (allowed) "Allowed" else "Not allowed", 1, 2) {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
            }
            val saved = parts.saved.places
            saved.forEachIndexed { i, it -> Setting(it.name, it.where, i, saved.size) { screens.open(Screen.Trips(from = null, to = it.place)) } }
        }
    }
    if (travelling) TravelSheet(parts.follows) { travelling = false }
}

@Composable
private fun StepFreeSetting(on: Boolean, onChange: (Boolean) -> Unit) {
    val presses = rememberPresses()
    Row(
        Modifier.padding(bottom = 14.dp)
            .fillMaxWidth()
            .springy(presses, Corners.down(1, 2), Corners.GROUP, MaterialTheme.colorScheme.item)
            .toggleable(on, presses, LocalIndication.current, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Step-free trips", style = Type.body)
            Text("Avoid stairs at stations and steps when getting on or off. Connie asks before showing trips if PTV hasn’t confirmed access.", color = MaterialTheme.colorScheme.quiet, style = Type.small)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** A line that the rider follows. A tap shows it. */
@Composable
private fun Followed(
    line: Line,
    on: Boolean,
    corners: Corners,
    onClick: () -> Unit,
    onChange: (Boolean) -> Unit,
) {
    val presses = rememberPresses()
    Row(
        Modifier
            .padding(bottom = if (corners.bottomStart == Corners.GROUP) 14.dp else SEAM)
            .springy(presses, corners, Corners.GROUP, MaterialTheme.colorScheme.item)
            .clickable(presses, LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { LineChip(line) }
        Bell(line, on, onChange = onChange)
    }
}

/** The setting at [i] of a group of [count]. */
@Composable
fun Setting(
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
        Text(value, color = MaterialTheme.colorScheme.quiet, textAlign = if (LocalDensity.current.fontScale > LARGE) TextAlign.Start else TextAlign.End, style = Type.body)
    }
}
