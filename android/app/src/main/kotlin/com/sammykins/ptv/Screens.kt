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

    data object Key : Screen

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
    private class Opened(
        val number: Int,
        val screen: Screen,
    )

    private var count = 0
    private val behind = mutableStateListOf(Opened(count, Screen.Nearby))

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

    fun isOpen(number: Int) = behind.any { it.number == number }

    fun back() {
        if (canGoBack) behind.removeAt(behind.lastIndex)
    }

    /** Opens a screen in place of the one on top. */
    fun replace(screen: Screen) {
        behind[behind.lastIndex] = Opened(++count, screen)
    }

    private var planner: Planner? = null

    /** Starts again when the timetable changes, because what the screens hold belongs to the old one. */
    fun use(planner: Planner) {
        if (this.planner === planner) return
        this.planner = planner
        behind.clear()
        open(Screen.Nearby)
        nearby = null
    }
}
