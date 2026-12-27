package com.sammykins.ptv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Screen
import com.sammykins.ptv.planner.Line

/** What each part of a line is called when it goes from one screen to another. */
class LineKeys(
    line: Line,
) {
    val card = "card ${line.id}"
    val chip = "chip ${line.id}"
    val sign = "sign ${line.id}"
    val count = "count ${line.id}"

    /** Everything under its name. */
    val rest = "rest ${line.id}"
}

/** A card in a line's own colour. Its row on the first screen grows into it. */
@Composable
fun Hero(
    line: Line,
    corners: Corners,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = Hero(LineKeys(line).card, line.fill, line.fill.ink, corners, modifier, content)

@Composable
fun Hero(
    key: String,
    colour: Color,
    ink: Color,
    corners: Corners,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = Box(modifier.fades()) {
    val surface = rememberShared(key)
    Flood(surface, colour, corners, if (LocalPassage.current?.other == Screen.Nearby) MaterialTheme.colorScheme.item else colour, Corners(8.dp))
    CompositionLocalProvider(LocalContentColor provides ink) { Column(Modifier.above(surface = surface).fillMaxWidth().padding(HERO), content = content) }
}

private val HERO = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)
