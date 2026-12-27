package com.sammykins.ptv.alerts

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.springy

/** Follows a line, or stops following it. */
@Composable
fun Bell(
    line: Line,
    on: Boolean,
    modifier: Modifier = Modifier,
    colour: Color = Color.Transparent,
    onChange: (Boolean) -> Unit,
) {
    val presses = rememberPresses()
    val colours = MaterialTheme.colorScheme
    Box(
        modifier
            .springy(presses, Corners(24.dp), 16.dp, if (on) colours.secondaryContainer else colour, on)
            .toggleable(on, presses, LocalIndication.current, role = Role.Switch, onValueChange = onChange)
            .size(48.dp),
        Alignment.Center,
    ) { Icon(if (on) Glyphs.Following else Glyphs.Follow, "Follow ${line.own.name}", tint = if (on) colours.onSecondaryContainer else colours.quiet) }
}
