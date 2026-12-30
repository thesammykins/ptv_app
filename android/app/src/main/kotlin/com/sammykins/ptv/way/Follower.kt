package com.sammykins.ptv.way

import com.sammykins.ptv.planner.Followed
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.planner.Trip
import com.sammykins.ptv.timetable.Timetables
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.ui.stopName
import com.sammykins.ptv.voice.Speech
import com.sammykins.ptv.walk.Streets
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
    val to: Place,
    /** The planner that made the trip. No other knows what its rides are. */
    val planner: Planner,
    /** Set once the trip that they set out on no longer works. */
    val switch: Switch? = null,
    /** What they changed about what the app says on this trip, or null while it goes by what they want on every trip. */
    val speech: Speech? = null,
) {
    val destination get() = stopName(to.name)

    /** The other ways that they can still take, and this one. */
    fun ways(now: Long): List<Itinerary> = switch?.open(itinerary, now).orEmpty()

    /** This trip with new times, or another one when it no longer works. */
    fun after(
        said: Followed,
        now: Long,
    ): Following {
        val timed = copy(itinerary = Itinerary(said.trip.after(itinerary.trip, now), itinerary.bused))
        val ways = switch?.ways.orEmpty()
        val others = said.others.iterator()
        val same = timed.copy(switch = switch?.copy(ways = ways.map { if (it === itinerary) timed.itinerary else if (it.rides.isEmpty()) it else Itinerary(others.next(), it.bused) }))
        val (best, next) = said.rescue?.let { Switch.of(same, it, now) } ?: return same
        return copy(itinerary = best, switch = next)
    }
}

/**
 * This trip with what [before] had for the part that's behind the rider. A feed forgets a stop once the vehicle has passed
 * it, and what it said last is better than what can be worked out later.
 */
private fun Trip.after(
    before: Trip,
    now: Long,
): Trip =
    copy(
        legs =
            legs.zip(before.legs) { leg, old ->
                val ride = leg.ride
                val was = old.ride
                when {
                    leg.arrive <= now && old.arrive <= now -> old
                    ride == null || was == null || leg.depart > now || old.depart > now -> leg
                    else -> leg.copy(depart = old.depart, ride = ride.copy(late = was.late, calls = ride.calls.zip(was.calls) { call, then -> if (call.at <= now && then.at <= now) then else call }))
                }
            },
    )

/** Keeps the trip that the rider is on up to date, for the screen and for the notification. */
class Follower(
    private val timetables: Timetables,
    private val streets: Streets,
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

    /** The rider would rather go this way. */
    fun take(way: Itinerary) = trip.update { it?.copy(itinerary = way) }

    /** The rider wants to hear more or less of this trip. */
    fun hear(speech: Speech) = trip.update { it?.copy(speech = speech) }

    /** Asks how the trip is running after each [wait] in milliseconds, and stops a while after it ends. */
    suspend fun run(wait: () -> Long) =
        trip.distinctUntilChangedBy { it?.planner to it?.to }.collectLatest {
            while (trip.value != null) {
                delay(wait())
                refresh()
            }
        }

    private suspend fun refresh() {
        val before = trip.value ?: return
        val way = before.itinerary
        if (now() > way.arrive + if (way.bused == null) LINGER else NO_TIMES) return stop()
        // Someone who only has a replacement bus to take has nothing with a time.
        if (way.rides.isEmpty()) return
        val others = before.switch?.ways.orEmpty().filter { it !== way && it.rides.isNotEmpty() }.map { it.trip }
        val said =
            try {
                timetables.ask(before.planner) {
                    streets.settled(4_000, { said: Followed -> said.rescue?.ways.orEmpty().flatMap { it.feet }.filter { it.to == null } }) {
                        follow(way.trip, before.to, now(), others, it)
                    }
                } ?: return stop()
            } catch (_: RefusedException) {
                return stop()
            }
        val after = before.after(said, now())
        // They may have taken another way since, or changed what they hear.
        trip.update { if (it?.itinerary === way) after.copy(speech = it.speech) else it }
    }

    private companion object {
        const val LINGER = 300L

        /** How long someone could be on a replacement bus. */
        const val NO_TIMES = 3 * 3600L
    }
}
