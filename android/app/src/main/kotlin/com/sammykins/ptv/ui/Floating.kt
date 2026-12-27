package com.sammykins.ptv.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How high something that floats at the bottom is, with the space around it. A list needs this much more room to scroll clear of it. */
val FLOATING = 88.dp

/** The room that the phone keeps for its own buttons at the bottom. */
@Composable
fun bottomInset(): Dp = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()

/** What floats at the bottom of a screen, over whatever scrolls. */
@Composable
fun FloatingRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) = Row(
    modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
    Arrangement.spacedBy(8.dp, Alignment.End),
    Alignment.CenterVertically,
    content,
)

/** The main thing to do on a screen, which turns into the main thing to do on the next. */
@Composable
fun RowScope.GoButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = FloatingButton(text, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, Type.button, Modifier.weight(1f).travels(ACT, null, above = 3f), enabled, onClick)

/** Something else to do, no bigger than its words. */
@Composable
fun SideButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = FloatingButton(text, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, Type.field, modifier.widthIn(min = 128.dp), true, onClick)

/** What [travels] between "Go" and "End trip". */
const val ACT = "act"

@Composable
private fun FloatingButton(
    text: String,
    colour: Color,
    ink: Color,
    style: TextStyle,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.6f)
            .shadow(6.dp, CircleShape, clip = false)
            .springy(presses, Corners(30.dp), 18.dp, colour)
            .clickable(presses, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp),
        Alignment.Center,
    ) { Text(text, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), ink, textAlign = TextAlign.Center, style = style) }
}

/** Keeps something apart from the map that it's over. */
@Composable
fun Modifier.floats() = shadow(if (LocalRoom.current.map) 3.dp else 0.dp, CircleShape, clip = false)

/** A round button over a map, or at the top of a screen without one. */
@Composable
fun RoundButton(
    icon: ImageVector,
    name: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    Box(
        modifier
            .floats()
            .springy(presses, Corners(24.dp), 14.dp, MaterialTheme.colorScheme.field)
            .clickable(presses, LocalIndication.current, role = Role.Button, onClick = onClick)
            .size(48.dp),
        Alignment.Center,
    ) { Icon(icon, name, Modifier.size(22.dp)) }
}
