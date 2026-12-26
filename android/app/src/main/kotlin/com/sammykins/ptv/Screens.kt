package com.sammykins.ptv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Planner

sealed interface Screen {
    data object Nearby : Screen

    data class Line(
        val line: NearbyLine,
        val way: Int,
    ) : Screen

    /** Finds where to go, or where [trips] should start. */
    data class Search(
        val trips: Trips?,
    ) : Screen

    /** Starts where the rider is when [from] is null. */
    data class Trips(
        val from: Place?,
        val to: Place,
        val time: Time = Time.Now,
    ) : Screen

    data object Settings : Screen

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
    )

    private var count = 0
    private val behind = mutableStateListOf(Opened(count, Screen.Nearby))

    val shown: Opened get() = behind.last()
    val top: Screen get() = behind.last().screen
    val number: Int get() = behind.last().number
    val canGoBack: Boolean get() = behind.size > 1

    /** Where the rider was when the first screen last looked. */
    var here: Here? = null

    /** The last answer, so the first screen isn't empty while it asks again. */
    var nearby by mutableStateOf<List<NearbyLine>?>(null)

    /** Which way each line was last swiped to. */
    val ways = mutableStateMapOf<String, Int>()

    fun open(screen: Screen) {
        behind += Opened(++count, screen)
    }

    /** Whether the trip under way has a bar on this screen. */
    fun showBarOn(screen: Screen) = screen == Screen.Nearby || ((screen is Screen.Line || screen is Screen.Trips) && !choosing)

    /** Shows the trip under way, on top of whatever is open. */
    fun openWay() {
        if (top != Screen.OnTheWay) open(Screen.OnTheWay)
    }

    /** Whether the rider is looking at the other ways to go on their trip. */
    var otherWays by mutableStateOf(false)

    /** Shows the trip that the rider just chose. They're done with choosing, so only the first screen is behind it. */
    fun setOff() {
        while (canGoBack) back()
        openWay()
    }

    fun isOpen(number: Int) = behind.any { it.number == number }

    fun back() {
        if (canGoBack) behind.removeAt(behind.lastIndex)
    }

    /** Opens a screen in place of the one on top. */
    fun replace(screen: Screen) {
        behind[behind.lastIndex] = Opened(++count, screen)
    }

    private var planner: Planner? = null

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
        behind.clear()
        open(Screen.Nearby)
        nearby = null
        if (underWay) openWay()
    }
}
