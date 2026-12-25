package com.sammykins.ptv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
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

    fun shape() = RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart)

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
    val held by presses.collectIsPressedAsState()
    val turn = animateFloatAsState(if (held || on) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corners")
    return graphicsLayer {
        shape = corners.toward(to, turn.value, this)
        clip = true
    }.background(colour)
}

/** The spring goes a little past its end, but no corner can be less than square. */
private fun Corners.toward(
    to: Dp,
    turn: Float,
    density: Density,
) = with(density) {
    fun at(from: Dp) = CornerSize((from + (to - from) * turn).coerceAtLeast(0.dp).toPx())
    RoundedCornerShape(at(topStart), at(topEnd), at(bottomEnd), at(bottomStart))
}
