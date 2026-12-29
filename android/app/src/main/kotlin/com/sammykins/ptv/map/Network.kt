package com.sammykins.ptv.map

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen.MapPick
import com.sammykins.ptv.Screens
import com.sammykins.ptv.live.hasLiveTimes
import com.sammykins.ptv.planner.Area
import com.sammykins.ptv.planner.DrawnLine
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.VehicleRow
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One timetable's map. Opening a different sheet doesn't fetch the positions again. */
class Network {
    internal var rail by mutableStateOf<List<Trace>?>(null)
    internal var buses by mutableStateOf(emptyList<Trace>())
    internal var fleet by mutableStateOf(emptyList<MovingVehicle>())
    internal var area by mutableStateOf<Area?>(null)
    internal var nearby by mutableStateOf(emptyList<Line>())
    internal var nextPoll = 0L
}

internal class MovingVehicle(val line: Line, val row: VehicleRow) {
    val spot = Spot(Here(row.lat, row.lon))
    fun stale(now: Long) = now - row.at >= 180
    fun lost(now: Long) = now - row.at >= 600
}

/** A line on the map can cover several route IDs, such as Traralgon and Bairnsdale trains. */
internal fun Line.matches(other: Line?) = kind == other?.kind && name == other.name && replaces == other.replaces

internal val Line.bus get() = kind == Kind.Bus || kind == Kind.Coach

/** One unit is the zoom at which a kilometre takes up about a third of the phone. */
internal val View.zoom get() = (world / (View.CLOSE * 0.6)).toFloat()

/** Leave room around the edges for a pan, but never ask for a whole state's buses. */
internal fun View.busArea(size: Size): Area? {
    if (zoom <= 0.45f) return null
    val dx = size.width * 0.65 / world
    val dy = size.height * 0.65 / world
    fun lat(y: Double) = atan(sinh(PI * (1 - 2 * y))) * 180 / PI
    return Area(lat(middle.y + dy), (middle.x - dx) * 360 - 180, lat(middle.y - dy), (middle.x + dx) * 360 - 180)
}

@Composable
internal fun Network.Listen(parts: Parts, planner: Planner, screens: Screens) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val nearbyLines = screens.nearby.orEmpty().map { it.line }.filter { it.bus }
    LaunchedEffect(this, nearbyLines) { nearby = nearbyLines }
    LaunchedEffect(this) {
        if (rail == null) rail = withContext(Dispatchers.Default) {
            parts.ask(planner) { lines().sortedBy { it.line.kind == Kind.Train }.map(::Trace) }
        }
    }
    val wanted = area
    LaunchedEffect(this, wanted) {
        if (wanted == null) return@LaunchedEffect
        delay(180)
        buses = withContext(Dispatchers.Default) { parts.ask(planner) { lines(wanted).map(::Trace) }.orEmpty() }
    }
    val live = hasLiveTimes(parts)
    LaunchedEffect(this, lifecycle, live) {
        if (!live) {
            fleet = emptyList()
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Let the first location fix and the nearby lines arrive together.
            delay(350)
            while (true) {
                delay(nextPoll - SystemClock.elapsedRealtime())
                val pick = screens.top
                val line = when (pick) {
                    is MapPick.Along -> pick.line
                    is MapPick.Service -> fleet.find { it.row.ride == pick.ride }?.line
                    else -> null
                }
                val ids = nearby.map { it.id } + listOfNotNull(line?.takeIf { it.bus }?.id)
                val box = area
                val now = parts.now()
                nextPoll = SystemClock.elapsedRealtime() + LOOK_EVERY
                val found = withContext(Dispatchers.Default) {
                    parts.ask(planner) {
                        val all = moving(now, box, ids.distinct())
                        all.vehicles.map { MovingVehicle(all.lines[it.line], it) }
                    }
                }
                // A lost connection looks like an empty network. Never renew the age of a sighting.
                fleet = if (found.isNullOrEmpty()) fleet.filterNot { it.lost(now) } else found
            }
        }
    }
}

/** Decode once, including how far to the right each corner goes per lane width on the screen. */
internal class Trace(drawn: DrawnLine) {
    val line = drawn.line
    val pieces = drawn.strokes.flatMap { stroke ->
        var lat = 0
        var lon = 0
        var lane = 0
        val corners = List(stroke.size / 3) { i ->
            lat += stroke[i * 3]
            lon += stroke[i * 3 + 1]
            lane += stroke[i * 3 + 2]
            Spot(Here(lat / 100_000.0, lon / 100_000.0)) to lane / 10f
        }
        val right = corners.zipWithNext { (a), (b) ->
            val normal = Offset((a.y - b.y).toFloat(), (b.x - a.x).toFloat())
            normal / normal.getDistance().coerceAtLeast(1e-12f)
        }
        val points = corners.mapIndexed { i, (spot, lanes) ->
            val before = right.getOrNull(i - 1)
            val after = right.getOrNull(i)
            val direction = if (before != null && after != null) (before + after) / 2f else before ?: after ?: Offset.Zero
            Corner(spot, direction * lanes)
        }
        // A long line may cross the window only once. Skip whole stretches without projecting each corner.
        points.windowed(48, 47, partialWindows = true).filter { it.size > 1 }.map(::Piece)
    }

    class Corner(val at: Spot, val offset: Offset)

    class Piece(val points: List<Corner>) {
        private val left = points.minOf { it.at.x }
        private val right = points.maxOf { it.at.x }
        private val top = points.minOf { it.at.y }
        private val bottom = points.maxOf { it.at.y }

        fun visible(view: View, dx: Double, dy: Double) =
            left <= view.middle.x + dx && right >= view.middle.x - dx && top <= view.middle.y + dy && bottom >= view.middle.y - dy
    }
}
