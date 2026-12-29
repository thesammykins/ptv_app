package com.sammykins.ptv.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterExitState.PostExit
import androidx.compose.animation.EnterExitState.Visible
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.ResizeMode
import androidx.compose.animation.SharedTransitionScope.SharedContentState
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Screen

/**
 * The way between a screen and the one that it comes from or goes to. With [carries], what both of them have goes from
 * one place to the other and the rest comes in around it. Otherwise the whole screen moves, and nothing here does anything.
 */
@Stable
class Passage(
    val shared: SharedTransitionScope,
    val visible: AnimatedVisibilityScope,
    val carries: Boolean,
    /** The screen at the far end. */
    val other: Screen,
)

val LocalPassage = compositionLocalOf<Passage?> { null }

/** Something with this [key] on both screens is one thing. Text changes its size with [ContentScale.FillHeight], and a surface its shape without a [scale]. */
@Composable
fun Modifier.travels(
    key: String,
    scale: ContentScale? = ContentScale.None,
    at: Alignment = Alignment.TopStart,
    above: Float = 1f,
): Modifier {
    val passage = LocalPassage.current ?: return this
    val bounds = MaterialTheme.motionScheme.bounds()
    return with(passage.shared) {
        sharedBounds(
            rememberSharedContentState(key),
            passage.visible,
            enter = fadeIn(tween(FADE)),
            exit = fadeOut(tween(FADE)),
            boundsTransform = bounds,
            resizeMode = if (scale == null) ResizeMode.RemeasureToBounds else ResizeMode.scaleToBounds(scale, at),
            zIndexInOverlay = above,
        )
    }
}

/** What [Flood] needs to find the same surface on the other screen. */
@Composable
fun rememberShared(key: String): SharedContentState? = LocalPassage.current?.shared?.run { rememberSharedContentState(key) }

/** Stays above what travels. With [surface], only while that does. */
@Composable
fun Modifier.above(
    z: Float = 1f,
    surface: SharedContentState? = null,
): Modifier {
    val passage = LocalPassage.current ?: return this
    return with(passage.shared) { renderInSharedTransitionScopeOverlay(z) { passage.carries && isTransitionActive && surface?.isMatchFound != false } }
}

/** How far a screen's own parts are from being where they belong, from 0 to 1, and how clear they are. */
@Stable
class Arrival(
    val far: State<Float>,
    val clear: State<Float>,
)

/** The parts with a higher [order] come in later, and from further away. */
@Composable
fun rememberArrival(order: Int = 0): Arrival? {
    val passage = LocalPassage.current?.takeIf { it.carries } ?: return null
    val motion = MaterialTheme.motionScheme
    val transition = passage.visible.transition
    val far =
        transition.animateFloat({ if (targetState == PostExit) tween(LEAVE, easing = FastOutLinearInEasing) else motion.defaultSpatialSpec() }, "far") { if (it == Visible) 0f else 1f }
    val clear = transition.animateFloat({ if (targetState == PostExit) tween(LEAVE) else tween(FADE, WAIT + order * STEP) }, "clear") { if (it == Visible) 1f else 0f }
    return Arrival(far, clear)
}

/** Comes in from below, or from above with [down], and goes back the same way. */
@Composable
fun Modifier.arrives(
    order: Int = 0,
    down: Boolean = false,
) = arrives(rememberArrival(order), order, down)

fun Modifier.arrives(
    arrival: Arrival?,
    order: Int = 0,
    down: Boolean = false,
) = if (arrival == null) {
    this
} else {
    graphicsLayer {
        translationY = (if (down) -1 else 1) * (24 + 8 * order).dp.toPx() * arrival.far.value
        alpha = arrival.clear.value
    }
}

/** Comes in without moving, for something that may have nothing to travel from. What does travel isn't faded by it. */
@Composable
fun Modifier.fades(): Modifier {
    val arrival = rememberArrival() ?: return this
    return graphicsLayer { alpha = arrival.clear.value }
}

/**
 * A surface behind something, which [travels] and changes its colour and corners on the way. [other] is its colour on the
 * other screen, and [round] how round it is there. It's as round as a group while it's [held].
 */
@Composable
fun BoxScope.Flood(
    surface: SharedContentState?,
    colour: Color,
    corners: Corners,
    other: Color,
    round: Corners,
    held: State<Float>? = null,
) {
    val passage = LocalPassage.current
    if (passage == null || surface == null) {
        Box(Modifier.matchParentSize().background(colour, corners.shape()))
        return
    }
    val motion = MaterialTheme.motionScheme
    val transition: Transition<EnterExitState> = passage.visible.transition
    val fill = transition.animateFloat({ tween(FLOOD) }, "colour") { if (it == Visible) 1f else 0f }
    val turn = transition.animateFloat({ motion.defaultSpatialSpec() }, "corners") { if (it == Visible) 0f else 1f }
    val bounds = motion.bounds()
    with(passage.shared) {
        Box(
            Modifier
                .matchParentSize()
                .sharedElement(surface, passage.visible, bounds)
                .graphicsLayer {
                    shape = corners.toward(Corners(Corners.GROUP), held?.value ?: 0f).toward(round, turn.value).shape()
                    clip = true
                }.drawBehind {
                    // On Back the two surfaces can find each other after composition, before the first frame.
                    drawRect(if (surface.isMatchFound) lerp(other, colour, fill.value) else colour)
                },
        )
    }
}

/** How things get from one place to another. It ends when nobody can see it move any more. */
private fun MotionScheme.bounds(): BoundsTransform {
    val spec: FiniteAnimationSpec<Rect> = defaultSpatialSpec()
    val ends = if (spec is SpringSpec) spring(spec.dampingRatio, spec.stiffness, Rect.VisibilityThreshold) else spec
    return BoundsTransform { _, _ -> ends }
}

private const val FADE = 160
private const val FLOOD = 200
private const val LEAVE = 110
private const val WAIT = 40
private const val STEP = 25
