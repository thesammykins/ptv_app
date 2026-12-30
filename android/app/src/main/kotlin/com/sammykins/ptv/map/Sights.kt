package com.sammykins.ptv.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.planner.RideKey
import com.sammykins.ptv.planner.Seen
import com.sammykins.ptv.planner.Track
import com.sammykins.ptv.ui.word
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** What the map behind the screens shows. The screen on top says so. */
@Immutable
data class Sights(
    /** The map moves to something new at once, and along with the same thing only when it has the streets there. */
    val of: Any,
    val look: Look,
    val routes: List<Route>,
    val vehicles: List<Vehicle>,
    val rider: Spot?,
    /** What it says to someone who can't see it. */
    val about: String,
    val note: String? = null,
    /** Where the rider is walking to at the end of their trip. */
    val end: Spot? = null,
    val start: Spot? = null,
    val walks: List<List<Spot>> = emptyList(),
    /** The part of their trip that the rider is on, when the map can turn with them. */
    val going: Going? = null,
)

enum class Going { OnFoot, OnBoard }

/** A line, and the [ride] on it when it's one that the rider picked. */
@Immutable
class Route(
    val line: Line,
    val whole: List<Spot>,
    val ride: Ride? = null,
) {
    /** From where the rider gets on. It's drawn as far as [till] goes, which is where they get off once they've [chosen]. */
    @Immutable
    class Ride(
        val path: List<Spot>,
        val till: List<Spot>,
        val stops: List<Spot>,
        val chosen: Boolean,
    )
}

/** A vehicle at the place where it was last seen. [key] tells it apart from the others. */
@Immutable
data class Vehicle(
    val key: Any,
    val line: Line,
    val spot: Spot,
)

/** What a map is about, which decides where it is and how close. */
sealed interface Look {
    fun view(
        width: Float,
        height: Float,
    ): View

    /** Where the rider is and how close to come, when it's them that the map follows. */
    val rider: View? get() = null

    /** Keeps the rider's own [spot] in the middle, close enough to see each path that they could turn into. */
    data class On(val spot: Spot) : Look {
        override val rider = View(spot, View.WALKING)

        override fun view(width: Float, height: Float) = rider
    }

    /** All of a trip or a walk, including detours. */
    data class Fit(val path: List<Spot>) : Look {
        override fun view(width: Float, height: Float) = View.of(path, width, height, View.CLOSE * 2)
    }

    /** Shows [spot], and each of the [others] that doesn't need the map to be too far out. */
    data class Around(
        val spot: Spot,
        val others: List<Spot>,
        val closest: Double,
    ) : Look {
        override fun view(
            width: Float,
            height: Float,
        ): View {
            val fit = { spots: List<Spot> -> View.of(spots, width, height, closest) }
            return fit(others.fold(listOf(spot)) { all, it -> if (fit(all + it).world < closest / FURTHEST) all else all + it })
        }
    }

    /** Follows what is at [spot] and on its way to [next], with more room ahead of it than behind. */
    data class Along(
        val spot: Spot,
        val next: Spot,
        val closest: Double,
    ) : Look {
        override val rider = View(spot, closest)

        override fun view(
            width: Float,
            height: Float,
        ): View {
            val (dx, dy) = next.x - spot.x to next.y - spot.y
            val far = maxOf(abs(dx), abs(dy)).coerceAtLeast(1e-9)
            val lead = minOf(AHEAD / closest, far)
            return View(Spot(spot.x + dx / far * lead, spot.y + dy / far * lead), closest)
        }
    }

    companion object {
        /** How close to come for a line. Trains have their stops further apart. */
        fun closest(kind: Kind) = View.CLOSE / if (kind == Kind.Train || kind == Kind.Coach) 2 else 1

        /** How many times further out than usual the map goes to show the others as well. */
        private const val FURTHEST = 12

        /** How far ahead the middle of the map is, in dp. */
        private const val AHEAD = 35.0
    }
}

/** Where these rides go, or null until the planner has said. */
@Composable
fun rememberTrack(
    parts: Parts,
    planner: Planner,
    rides: List<RideKey>,
): Track? {
    var track by remember(planner, rides) { mutableStateOf<Track?>(null) }
    LaunchedEffect(planner, rides) { if (rides.isNotEmpty()) track = parts.ask(planner) { track(rides) } }
    return track
}

/** Where the vehicle for these rides was last seen, unless that was too long ago to say much. */
@Composable
fun rememberSeen(
    parts: Parts,
    planner: Planner,
    rides: List<RideKey>,
    now: Long,
): Seen? {
    var seen by remember(planner, rides) { mutableStateOf<Seen?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(planner, rides) {
        if (rides.isEmpty()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                // What was heard last is still the best there is when the internet drops out.
                parts.ask(planner) { seen(rides) }?.let { seen = it }
                delay(LOOK_EVERY)
            }
        }
    }
    return seen?.takeIf { it.isFresh(now) }
}

/** Where the rider is, asked for only while it's [wanted]. With [each] it's every few steps that they take. */
@Composable
fun rememberRider(
    parts: Parts,
    first: Here?,
    wanted: Boolean,
    each: Boolean = false,
): Here? {
    var rider by remember { mutableStateOf(first) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(wanted, each) {
        if (!wanted) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                rider = parts.whereabouts.find()
                if (each) withTimeoutOrNull(LOOK_EVERY) { parts.whereabouts.follow().collect { rider = it } } else delay(LOOK_EVERY)
            }
        }
    }
    return rider
}

suspend fun <T> Parts.ask(
    planner: Planner,
    question: suspend Planner.() -> T,
): T? =
    try {
        timetables.ask(planner, question)
    } catch (_: RefusedException) {
        null
    }

/** Such as `Seen 2 min ago`. */
fun Seen.ago(now: Long) = "Seen ${((now - at) / 60f).roundToInt().coerceAtLeast(1)} min ago"

/** Such as `Map of the tram and its stops`. */
fun about(
    line: Line,
    ago: String?,
) = listOfNotNull("Map of the ${line.kind.word()} and its stops", ago).joinToString(". ")

/** How often to ask where a vehicle and the rider are, in milliseconds. */
const val LOOK_EVERY = 30_000L

/** A vehicle seen more than 5 minutes ago could be anywhere. */
fun Seen.isFresh(now: Long) = now - at < 300
