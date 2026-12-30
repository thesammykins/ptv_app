package com.sammykins.ptv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.sammykins.ptv.alerts.FollowedLine
import com.sammykins.ptv.alerts.Said
import com.sammykins.ptv.map.Aim
import com.sammykins.ptv.map.Lock
import com.sammykins.ptv.map.Network
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RideKey
import com.sammykins.ptv.saved.Label
import com.sammykins.ptv.server.Invitation

sealed interface Screen {
    data object Nearby : Screen

    sealed interface MapPick : Screen {
        data class Along(val line: com.sammykins.ptv.planner.Line) : MapPick
        data class Together(val rides: List<RideKey>) : MapPick
        data class Service(val ride: RideKey) : MapPick
    }

    /** A line that the first screen showed as [near], or that the rider follows. An alert about it can have [said] why to look. */
    data class Line(
        val near: NearbyLine?,
        /** The way it faces, or null for whichever comes first. */
        val direction: Int?,
        val followed: FollowedLine? = null,
        val said: Said? = null,
        /** Whether [near] is about where they followed it, because they're a long way from it now. */
        val away: Boolean = false,
    ) : Screen

    /** Finds where to go, or changes either end of [trips]. */
    data class Search(
        val trips: Trips?,
        val save: Label? = null,
        val from: Boolean = false,
    ) : Screen

    /** Either end can be where the rider is, represented by null. */
    data class Trips(
        val from: Place?,
        val to: Place?,
        val time: Time = Time.Now,
        /** The [com.sammykins.ptv.trips.Itinerary.name] of the trip to open, for one that a widget showed. */
        val shown: String? = null,
    ) : Screen {
        init {
            require(from != null || to != null)
        }
    }

    data object Settings : Screen

    /** What the app says out loud on every trip. */
    data object Speech : Screen

    /** Joins a server, or shows the one that this phone has joined. */
    data object Server : Screen

    /** Takes one of the rider's own keys. */
    data class Key(
        val key: For,
    ) : Screen {
        enum class For { LiveTimes, Notices }
    }

    data object OnTheWay : Screen
}

sealed interface Time {
    data object Now : Time

    data class Leave(
        val at: Long,
    ) : Time

    data class Arrive(
        val at: Long,
    ) : Time
}

/** The screens the rider came through, and what each should remember when they go back to it. */
class Screens : ViewModel() {
    /** A screen that was opened, numbered so that what it remembers can't turn up on another one. */
    data class Opened(
        val number: Int,
        val screen: Screen,
    ) {
        /** Where they had panned before opening another sheet from the map. */
        var map: Aim? = null
    }

    private var count = 0
    private val behind = mutableStateListOf(Opened(count, Screen.Nearby))

    val shown: Opened get() = behind.last()
    val top: Screen get() = behind.last().screen
    val number: Int get() = behind.last().number
    val canGoBack: Boolean get() = behind.size > 1

    /** Where the rider was when the first screen last looked. */
    var here by mutableStateOf<Here?>(null)

    /** The last answer, so the first screen isn't empty while it asks again. */
    var nearby by mutableStateOf<List<NearbyLine>?>(null)

    /** The direction that each line was last turned to. */
    val directions = mutableStateMapOf<String, Int>()

    /** The screen that was on top before this one. */
    var left: Screen by mutableStateOf(Screen.Nearby)
        private set

    /** The line that the first screen opens from, and closes in on again. */
    var pivot by mutableStateOf<String?>(null)

    fun open(screen: Screen) {
        left = top
        if (screen is Screen.Line) pivot = screen.near?.line?.id
        behind += Opened(++count, screen)
    }

    /** Shows the other way of the line on top, which is still the same screen. */
    fun turn(line: Screen.Line) {
        behind[behind.lastIndex] = behind.last().copy(screen = line)
    }

    /** Whether the trip under way has a bar on this screen. */
    fun showBarOn(screen: Screen) = screen == Screen.Nearby || ((screen is Screen.Line || screen is Screen.Trips) && !choosing)

    /** Shows the trip under way, on top of whatever is open. It's on this [line] now. */
    fun openWay(line: Line? = null) {
        if (top == Screen.OnTheWay) return
        open(Screen.OnTheWay)
        pivot = line?.id
    }

    /** To a server that the rider may want to join. */
    var invitation by mutableStateOf<Invitation?>(null)

    /** Whether the rider is looking at the other ways to go on their trip. */
    var otherWays by mutableStateOf(false)

    /** How the rider locked the map of their trip, or null while it follows them. */
    var locked by mutableStateOf<Lock?>(null)

    /** Shows the trip that the rider just chose, which starts on this [line]. They're done with choosing, so only the first screen is behind it. */
    fun setOff(line: Line?) {
        locked = null
        val from = top
        while (canGoBack) back()
        openWay(line)
        left = from
    }

    fun isOpen(number: Int) = behind.any { it.number == number }

    fun back() {
        if (!canGoBack) return
        left = top
        behind.removeAt(behind.lastIndex)
    }

    /** Opens a screen in place of the one on top. */
    fun replace(screen: Screen) {
        left = top
        behind[behind.lastIndex] = Opened(++count, screen)
    }

    private var planner: Planner? = null
    var network = Network()
        private set

    /** What to show once there's a timetable. */
    private var asked: Screen? = null

    /** Shows a line that the rider follows, on top of whatever is open. */
    fun openLine(
        followed: FollowedLine,
        said: Said? = null,
    ) {
        val line = Screen.Line(null, directions[followed.line.id], followed, said)
        show(line)
    }

    /** Shows something that was asked for outside the app, on top of whatever is open or in place of another one like it. */
    fun show(screen: Screen) {
        if (planner == null) asked = screen else if (top::class == screen::class) replace(screen) else open(screen)
    }

    /** Whether a trip is open to look at, or a stop to get off at is chosen. Its button then takes the place of the bar for the trip under way. */
    var choosing by mutableStateOf(false)

    /**
     * Starts again when the timetable changes, because what the screens hold belongs to the old one. The trip can
     * outlive the screens, so it comes first when it's still [underWay].
     */
    fun use(
        planner: Planner,
        underWay: Boolean,
    ) {
        if (this.planner === planner) return
        this.planner = planner
        network = Network()
        while (canGoBack) back()
        replace(Screen.Nearby)
        nearby = null
        if (underWay) openWay()
        asked?.let(::open)
        asked = null
    }
}
