package com.sammykins.ptv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How round each corner is. Pieces of a group are round at its ends and nearly square where they meet. */
@Immutable
data class Corners(
    val topStart: Dp,
    val topEnd: Dp,
    val bottomEnd: Dp,
    val bottomStart: Dp,
) {
    constructor(all: Dp) : this(all, all, all, all)

    /** No corner can be less than square. */
    fun shape() = RoundedCornerShape(topStart.coerceAtLeast(0.dp), topEnd.coerceAtLeast(0.dp), bottomEnd.coerceAtLeast(0.dp), bottomStart.coerceAtLeast(0.dp))

    companion object {
        /** For the piece at [i] of a list of [count]. */
        fun down(
            i: Int,
            count: Int,
        ) = down(i == 0, i == count - 1)

        fun down(
            first: Boolean,
            last: Boolean,
        ): Corners {
            val top = if (first) GROUP else 6.dp
            val bottom = if (last) GROUP else 6.dp
            return Corners(top, top, bottom, bottom)
        }

        /** For the parts of one long piece, which meet with no space between them. */
        fun ends(
            first: Boolean,
            last: Boolean,
        ): Corners {
            val top = if (first) GROUP else 0.dp
            val bottom = if (last) GROUP else 0.dp
            return Corners(top, top, bottom, bottom)
        }

        /** For the piece at [i] of a row of [count]. */
        fun across(
            i: Int,
            count: Int,
        ): Corners {
            val start = if (i == 0) ROW else 8.dp
            val end = if (i == count - 1) ROW else 8.dp
            return Corners(start, end, end, start)
        }

        val GROUP = 26.dp
        val ROW = 24.dp
    }
}

/** The space between the pieces of a group. */
val SEAM = 3.dp

@Composable
fun rememberPresses() = remember { MutableInteractionSource() }

/**
 * A surface to press. Its corners spring to [to] while it's held, or for as long as it's [on]. Only drawing reads the
 * spring, so nothing is laid out again while it moves.
 */
@Composable
fun Modifier.springy(
    presses: InteractionSource,
    corners: Corners,
    to: Dp,
    colour: Color,
    on: Boolean = false,
): Modifier {
    val turn = rememberHeld(presses, on)
    return graphicsLayer {
        shape = corners.toward(Corners(to), turn.value).shape()
        clip = true
    }.background(colour)
}

/** Springs to 1 while something is held, or for as long as it's [on]. */
@Composable
fun rememberHeld(
    presses: InteractionSource,
    on: Boolean = false,
): State<Float> {
    val held by presses.collectIsPressedAsState()
    return animateFloatAsState(if (held || on) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corners")
}

/** Part of the way from one shape to another. A spring goes a little past its end. */
fun Corners.toward(
    to: Corners,
    part: Float,
) = Corners(topStart + (to.topStart - topStart) * part, topEnd + (to.topEnd - topEnd) * part, bottomEnd + (to.bottomEnd - bottomEnd) * part, bottomStart + (to.bottomStart - bottomStart) * part)
