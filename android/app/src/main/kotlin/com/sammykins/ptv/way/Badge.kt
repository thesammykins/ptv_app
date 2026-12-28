package com.sammykins.ptv.way

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LARGE
import com.sammykins.ptv.ui.Rolling
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.some
import com.sammykins.ptv.ui.travels
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What there's most reason to look at on a trip. */
sealed interface Count {
    /** The minutes until something leaves, or until the rider is there on foot. */
    data class Minutes(
        val left: Long,
    ) : Count

    data class Stops(
        val left: Int,
    ) : Count

    /** When it leaves, for one that only the timetable knows. */
    data class At(
        val time: String,
    ) : Count

    data object Done : Count
}

/** A count in a shape with as many bumps, so that it gets simpler as the rider gets closer. At the last stop it bursts. */
@Composable
fun Badge(
    count: Count,
    ink: Color,
    key: String,
    modifier: Modifier = Modifier,
) {
    val paper = LocalContentColor.current
    val left =
        when (count) {
            is Count.Minutes -> count.left.toInt()
            is Count.Stops -> count.left
            is Count.At -> CALM
            Count.Done -> 0
        }
    val burst = count is Count.Done || (count is Count.Stops && left < 2)
    val want = if (burst) MOST else left.coerceIn(FEWEST, MOST)
    var from by remember { mutableIntStateOf(want) }
    var to by remember { mutableIntStateOf(want) }
    val part = remember { Animatable(1f) }
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(want) {
        if (want == to) return@LaunchedEffect
        from = to
        to = want
        part.snapTo(0f)
        part.animateTo(1f, spring)
    }
    val path = remember { Path() }
    val shape =
        Modifier.drawBehind {
            path.apply {
                rewind()
                val now = part.value.coerceIn(-0.1f, 1.15f)
                val deep = if (burst) 0.16f else 0.075f
                val middle = size.width / 2
                repeat(POINTS) { i ->
                    val a = i * 2 * PI.toFloat() / POINTS
                    val r = middle * 0.9f * (1 - deep) * (1 + deep * ((1 - now) * cos(from * a) + now * cos(to * a)))
                    // It turns a little each time, so the change is easy to see.
                    val turn = a + (now - 1) * 0.5f
                    val (x, y) = middle + r * sin(turn) to middle - r * cos(turn)
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            drawPath(path, paper)
        }
    val scale = LocalDensity.current.fontScale
    // Large text puts it on a line of its own, where it can grow with what's in it.
    Box(modifier.size(if (scale > LARGE) 80.dp * scale else 96.dp), Alignment.Center) {
        Box(Modifier.matchParentSize().then(shape))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val moves = Modifier.travels(key, ContentScale.FillHeight, Alignment.Center, above = 2f)
            when (count) {
                is Count.Minutes -> Rolling(if (count.left == 0L) "Now" else "${count.left}", if (count.left == 0L) Type.time else Type.count, moves, ink)
                is Count.Stops -> Rolling("${count.left}", Type.count, moves, ink)
                is Count.At -> Rolling(count.time, Type.time, moves, ink)
                Count.Done -> Icon(Glyphs.Done, null, Modifier.size(34.dp), ink)
            }
            val unit = if (count is Count.Stops) some(count.left, "stop").substringAfter(' ') else if (count is Count.Minutes && count.left > 0) "min" else null
            if (unit != null) Text(unit, color = ink, style = Type.small)
        }
    }
}

private const val POINTS = 120
private const val FEWEST = 3
private const val MOST = 12

/** The bumps around something that isn't a count. */
private const val CALM = 9
