package com.sammykins.ptv.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** How a window shares its space. The map is above what a rider reads, or beside it in one that's [wide]. */
@Immutable
data class Room(
    /** How wide the part with the words is. */
    val pane: Dp,
    val wide: Boolean,
    /** Whether something can stay on top while the rest scrolls. */
    val tall: Boolean,
    /** Whether a map fits above. */
    val map: Boolean,
)

val LocalRoom = staticCompositionLocalOf { Room(360.dp, wide = false, tall = true, map = true) }

@Composable
fun rememberRoom(): Room {
    val window = LocalWindowInfo.current.containerDpSize
    val sides = WindowInsets.safeDrawing.asPaddingValues()
    val wide = window.width >= WIDE
    val small = LocalDensity.current.fontScale <= LARGE
    val across = window.width - sides.calculateStartPadding(LayoutDirection.Ltr) - sides.calculateEndPadding(LayoutDirection.Ltr)
    return Room(if (wide) PANE else across, wide, small && window.height > 560.dp, small && !wide && window.height >= 640.dp)
}

/** Wide enough for a map beside the words, such as a phone that unfolds. */
private val WIDE = 600.dp
private val PANE = 344.dp

/** How high the map is above a line, and above a ride on it. */
val LINE_MAP = 214.dp
val RIDE_MAP = 268.dp

/** As wide as it would be without the space of [by] at each side. */
fun Modifier.bleeds(by: Dp) =
    layout { it, room ->
        val side = by.roundToPx()
        val all = it.measure(room.copy(maxWidth = room.maxWidth + 2 * side))
        layout(room.maxWidth, all.height) { all.place(-side, 0) }
    }

/** Where the words start on a screen with a map this high, or below its round buttons when the map isn't above. */
fun Room.top(map: Dp): Dp = if (this.map) map + 10.dp else 72.dp
