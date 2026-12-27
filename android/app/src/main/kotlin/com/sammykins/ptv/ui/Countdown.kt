package com.sammykins.ptv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Due
import com.sammykins.ptv.planner.Gone

/** Whether to count down to it. Only live times are sure enough, and past an hour a clock is easier. */
fun Due.counts(now: Long) = gone == Gone.No && late != null && at - now < 3_600

fun minutesTo(
    at: Long,
    now: Long,
) = Math.floorDiv(at - now, 60L).coerceAtLeast(0)

/** How long until something leaves, or when it does. It's struck out when it won't. */
@Composable
fun Countdown(
    due: Due,
    now: Long,
    modifier: Modifier = Modifier,
    huge: Boolean = false,
) {
    if (!due.counts(now)) {
        val style = if (huge) Type.hugeTime else Type.time
        return Rolling(LocalClock.current.time(due.at), if (due.gone == Gone.No) style else style.copy(textDecoration = TextDecoration.LineThrough), modifier)
    }
    val minutes = minutesTo(due.at, now)
    Row(modifier) {
        Rolling(if (minutes == 0L) "Now" else "$minutes", if (huge && minutes == 0L) Type.hugeTime else if (huge) Type.hugeMinutes else Type.minutes, Modifier.alignByBaseline())
        if (minutes > 0) Text("min", Modifier.alignByBaseline().padding(start = 3.dp), style = if (huge) Type.detail else Type.small)
    }
}

/** Text that comes up into place when it changes. */
@Composable
fun Rolling(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    colour: Color = LocalContentColor.current,
) {
    val before = remember { arrayOf(text) }
    val roll = remember(text) { Animatable(if (before[0] == text) 0f else 1f).also { before[0] = text } }
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(roll) { roll.animateTo(0f, spring) }
    Text(
        text,
        modifier.graphicsLayer {
            translationY = size.height * 0.35f * roll.value
            alpha = (1 - roll.value).coerceIn(0f, 1f)
        },
        colour,
        style = style,
        maxLines = 1,
    )
}
