package com.sammykins.ptv.way

import androidx.compose.foundation.background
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LineAndSign
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.SideButton
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.warning

/** What to do now, and what comes next. The trip carries on when the rider goes [onBack]. */
@Composable
fun OnTheWayScreen(
    following: Following,
    now: Long,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onEnd: () -> Unit,
) {
    val clock = LocalClock.current
    val colours = MaterialTheme.colorScheme
    val trip = following.itinerary
    val step = trip.stepAt(now, following.destination, clock)
    val more = step.then != null || step.thenWarning != null
    Column(Modifier.fillMaxSize()) {
        TopBar(onBack) {
            Title(following.destination, Modifier.weight(1f))
            Text(clock.time(trip.arrive), Modifier.padding(end = 8.dp), style = Type.title)
        }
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
        Wave(trip, now, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp))
        SideButton(if (step.arrived) "Done" else "End trip", onClick = if (step.arrived) onDone else onEnd)
    }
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
