package com.sammykins.ptv.way

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.map.VehicleMark
import com.sammykins.ptv.planner.Call
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.MissedStops
import com.sammykins.ptv.ui.Reach
import com.sammykins.ptv.ui.StopIs
import com.sammykins.ptv.ui.StopRow
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.railMiddle
import kotlin.math.roundToInt

/** Where a ride is along its stops, such as 2.5 for halfway from the third to the fourth, or null before it leaves. */
fun Stage.Ride.along(now: Long): Float? = if (now < depart) null else calls.along(now)

internal fun List<Call>.along(now: Long): Float {
    val next = indexOfFirst { it.at > now }
    if (next < 0) return lastIndex.toFloat()
    if (next == 0) return 0f
    val (from, to) = this[next - 1].at to this[next].at
    return next - 1 + (now - from).toFloat() / (to - from).coerceAtLeast(1)
}

@Composable
private fun rowHeight(): Dp = maxOf(40.dp, with(LocalDensity.current) { Type.body.lineHeight.toDp() } + 12.dp)

/**
 * Every stop of a ride, with the vehicle moving down them. [onMove] gets how far down it is, in pixels, and how high a stop is.
 */
@Composable
fun LiveStops(
    ride: Stage.Ride,
    now: Long,
    onMove: (Int, Int) -> Unit,
) {
    val along = ride.along(now)
    val glide by animateFloatAsState(along ?: 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "vehicle")
    val height = rowHeight()
    val middle = railMiddle()
    val part = ride.partAt(now)
    // The line is behind the vehicle until it leaves.
    val reach = Reach({ if (along == null) 0f else glide }, { ride.calls.lastIndex.toFloat() })
    Box(Modifier.fillMaxWidth().clip(Corners(Corners.GROUP).shape()).background(MaterialTheme.colorScheme.item).padding(vertical = 8.dp)) {
        Layout({
            ride.calls.forEachIndexed { i, call ->
                val last = i == ride.calls.lastIndex
                val colour = ride.partAt(call.at).line.on(MaterialTheme.colorScheme.item)
                Column {
                    if (call.misses.isNotEmpty()) MissedStops(call.misses, colour)
                    val what = if (along != null && i <= along && !last) StopIs.Passed else if (last) StopIs.WhereTheyGetOff else StopIs.Ahead
                    StopRow(call, i, last, colour, height, reach, what = what, note = "Stay on".takeIf { ride.stays.any { it.at == call.name } })
                }
            }
            if (along != null) VehicleMark(part.line)
        }) { all, room ->
            val placed = all.map { it.measure(room.copy(minHeight = 0, minWidth = 0)) }
            val rows = placed.take(ride.calls.size)
            val half = height.roundToPx() / 2
            val tops = rows.runningFold(0) { y, row -> y + row.height }
            layout(room.maxWidth, tops.last()) {
                rows.forEachIndexed { i, row -> row.place(0, tops[i]) }
                placed.getOrNull(rows.size)?.let {
                    // Where its last stop is, and then as far as it has got to the next one.
                    val i = glide.toInt().coerceIn(0, rows.lastIndex)
                    val from = tops[i + 1] - half
                    val to = tops[minOf(i + 2, rows.size)] - half
                    val y = from + ((to - from) * (glide - i)).roundToInt()
                    it.place(middle.roundToPx() - it.width / 2, y - it.height / 2, zIndex = 1f)
                    onMove(y, height.roundToPx())
                }
            }
        }
    }
}
