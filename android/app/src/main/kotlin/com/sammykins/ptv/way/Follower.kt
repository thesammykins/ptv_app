package com.sammykins.ptv.way

import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.timetable.Timetables
import com.sammykins.ptv.trips.Itinerary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.update

/** The trip that the rider is on. */
data class Following(
    val itinerary: Itinerary,
    val destination: String,
    /** The planner that made the trip. No other knows what its rides are. */
    val planner: Planner,
)

/** Keeps the trip that the rider is on up to date, for the screen and for the notification. */
class Follower(
    private val timetables: Timetables,
    private val now: () -> Long,
) {
    private val trip = MutableStateFlow<Following?>(null)

    val current: StateFlow<Following?> = trip.asStateFlow()

    fun start(following: Following) {
        trip.value = following
    }

    fun stop() {
        trip.value = null
    }

    /** Asks how the trip is running every half a minute, and stops a while after it ends. */
    suspend fun run() =
        trip.distinctUntilChangedBy { it?.planner to it?.destination }.collectLatest {
            while (trip.value != null) {
                delay(EVERY)
                refresh()
            }
        }

    private suspend fun refresh() {
        val before = trip.value ?: return
        if (now() > before.itinerary.arrive + LINGER) return stop()
        val after =
            try {
                timetables.ask(before.planner) { follow(before.itinerary.trip) } ?: return stop()
            } catch (_: RefusedException) {
                return stop()
            }
        trip.update { if (it === before) before.copy(itinerary = Itinerary(after)) else it }
    }

    private companion object {
        const val EVERY = 30_000L
        const val LINGER = 300L
    }
}
