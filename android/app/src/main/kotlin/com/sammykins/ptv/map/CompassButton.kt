package com.sammykins.ptv.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.field
import com.sammykins.ptv.ui.floats
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberHeld
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.springy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What's at the top of the map. */
internal enum class Up(
    val label: String,
) {
    North("North up"),
    Ahead("Turns with you"),
    Locked("Locked"),
}

/** Always points north on a map with [turn] up. A tap puts [next] up, and a ring fills around it for as long as someone has to hold it. */
@Composable
internal fun CompassButton(
    up: Up,
    next: Up,
    turn: () -> Float,
    modifier: Modifier,
    onHold: () -> Unit,
    onClick: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val presses = rememberPresses()
    val pressed by presses.collectIsPressedAsState()
    val held = rememberHeld(presses)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val long = LocalViewConfiguration.current.longPressTimeoutMillis
    val ring = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        ring.snapTo(0f)
        if (!pressed) return@LaunchedEffect
        delay(WAIT)
        ring.animateTo(1f, tween((long - WAIT).toInt().coerceAtLeast(1), easing = LinearEasing))
    }
    val fill by animateColorAsState(
        when (up) {
            Up.North -> colours.field
            Up.Ahead -> colours.secondaryContainer
            Up.Locked -> colours.inverseSurface
        },
        motion.defaultEffectsSpec(),
        label = "fill",
    )
    val lock by animateFloatAsState(if (up == Up.Locked) 1f else 0f, motion.fastSpatialSpec(), label = "lock")
    val south = if (up == Up.Ahead) colours.onSecondaryContainer else colours.quiet
    val ringed = colours.primary
    Box(
        modifier
            .graphicsLayer {
                scaleX = 1 + held.value * 0.12f
                scaleY = scaleX
            }.drawBehind {
                // Far enough out to clear the corners.
                val gap = 5.dp.toPx()
                if (ring.value > 0) drawArc(ringed, -90f, 360 * ring.value, false, Offset(-gap, -gap), Size(size.width + 2 * gap, size.height + 2 * gap), style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round))
            }
            .floats()
            .springy(presses, Corners(24.dp), 16.dp, fill, on = up == Up.Ahead)
            .combinedClickable(
                presses,
                LocalIndication.current,
                role = Role.Button,
                onClickLabel = if (up == Up.Locked) "Unlock" else if (next == Up.North) "Put north up" else "Turn with me",
                onLongClickLabel = if (up == Up.Locked) "Unlock" else "Lock",
                onLongClick = {
                    scope.launch { ring.snapTo(0f) }
                    onHold()
                },
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }.semantics {
                contentDescription = "Compass"
                stateDescription = up.label
            }.size(48.dp),
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            rotate(-turn()) {
                val needle = (1 - lock).coerceIn(0f, 1f)
                triangle(NEEDLE, 9.5f, 24f, 6f, needle)
                rotate(180f) { triangle(south, 9.5f, 24f, 6f, needle) }
                triangle(NEEDLE, 3.5f, 10f, 4.5f, lock.coerceIn(0f, 1f))
            }
        }
        Icon(
            Glyphs.Locked,
            null,
            Modifier.size(20.dp).graphicsLayer {
                alpha = lock.coerceIn(0f, 1f)
                scaleX = 0.4f + 0.6f * lock
                scaleY = scaleX
            },
            colours.inverseOnSurface,
        )
    }
}

/** Points up from [base] to [tip], which are dp from the top. */
private fun DrawScope.triangle(
    colour: Color,
    tip: Float,
    base: Float,
    half: Float,
    alpha: Float,
) {
    if (alpha == 0f) return
    val path =
        Path().apply {
            moveTo(center.x, tip.dp.toPx())
            lineTo(center.x + half.dp.toPx(), base.dp.toPx())
            lineTo(center.x - half.dp.toPx(), base.dp.toPx())
            close()
        }
    drawPath(path, colour, alpha)
}

/** Says what's [up] for a moment after that changes, or after another of the rider's [taps]. */
@Composable
internal fun Said(
    up: Up,
    taps: Int,
    modifier: Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val first = remember { up to taps }
    var shows by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(false) }
    LaunchedEffect(up, taps) {
        if (!changed && first == up to taps) return@LaunchedEffect
        changed = true
        shows = true
        delay(SAID)
        shows = false
    }
    AnimatedVisibility(shows, modifier, fadeIn(motion.fastEffectsSpec()) + slideInHorizontally(motion.fastSpatialSpec()) { it / 5 }, fadeOut(motion.defaultEffectsSpec())) {
        Text(
            up.label,
            Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.inverseSurface).padding(horizontal = 14.dp, vertical = 7.dp).semantics { liveRegion = LiveRegionMode.Polite },
            MaterialTheme.colorScheme.inverseOnSurface,
            maxLines = 1,
            style = Type.body,
        )
    }
}

/** How long before the ring starts, so that a tap doesn't show one, and how long the words stay, in milliseconds. */
private const val WAIT = 90L
private const val SAID = 1_500L

/** People know a compass by its red end. */
private val NEEDLE = Color(0xFFE5372B)
