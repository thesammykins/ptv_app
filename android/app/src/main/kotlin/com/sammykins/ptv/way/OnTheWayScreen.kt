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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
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

/** What to do now, and what comes next. The trip carries on when the rider goes [onBack]. [onOther] shows the other ways to go. */
@Composable
fun OnTheWayScreen(
    following: Following,
    now: Long,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onEnd: () -> Unit,
    onOther: () -> Unit,
) {
    val clock = LocalClock.current
    val colours = MaterialTheme.colorScheme
    val trip = following.itinerary
    val step = following.stepAt(now, clock)
    val more = step.then != null || step.thenWarning != null
    Column(Modifier.fillMaxSize()) {
        TopBar(onBack) {
            Title(following.destination, Modifier.weight(1f))
            if (trip.bused == null) Arrival(trip.arrive, following.switch?.was, now)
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
        if (trip.stages.isNotEmpty()) Wave(trip, now, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp))
        val end = if (step.arrived) "Done" to onDone else "End trip" to onEnd
        SideButtons(if (!step.arrived && following.ways(now).size > 1) listOf("Other ways" to onOther, end) else listOf(end))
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
