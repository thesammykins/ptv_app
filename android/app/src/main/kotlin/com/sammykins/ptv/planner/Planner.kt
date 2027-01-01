package com.sammykins.ptv.planner

import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/** The planner has no answer to a question, such as one about a day that the timetable doesn't cover. */
class RefusedException(
    message: String,
) : Exception(message)

/** The planner has stopped, and answers nothing more. */
class PlannerException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Finds places and plans trips in one timetable. The planner has a thread of its own and answers one question at a
 * time. It skips a question that nobody is waiting for any more.
 *
 * [hear] gives the latest from a live feed at this address, or null. It's called on the planner's thread, so the
 * answer waits for it. [shared] says whether someone else asks for the feeds, and sends only the bus lines they're asked for.
 */
class Planner(
    pack: File,
    private val hear: (String) -> ByteArray?,
    private val shared: () -> Boolean,
) : AutoCloseable {
    private class Asked(
        val question: ByteArray,
    ) {
        val answer = CompletableDeferred<ByteArray>()
    }

    private val opening = CompletableDeferred<ByteArray>()
    private val waiting = LinkedBlockingQueue<Asked>()
    private val lock = Any()
    private var ended: PlannerException? = null

    init {
        thread(name = "planner", isDaemon = true) {
            val desk = Desk()
            val why =
                try {
                    if (NativePlanner(desk).open(pack.path)) {
                        PlannerException("the planner is closed")
                    } else {
                        PlannerException("the timetable is damaged, or from another version")
                    }
                } catch (broken: IllegalStateException) {
                    PlannerException(broken.message ?: "the planner stopped", broken)
                } catch (missing: LinkageError) {
                    PlannerException("this phone can't run the planner", missing)
                }
            end(why)
            desk.current?.answer?.completeExceptionally(why)
        }
    }

    /** What the timetable covers, once it's open. */
    suspend fun opened(): Opened = read(opening.await())

    /** The places [text] could mean. Of those that fit equally well, stations come first and then the nearest to [here]. */
    suspend fun find(
        text: String,
        here: Here? = null,
    ): Matches = ask(Question(find = Find(text, here)))

    suspend fun near(near: Near): Nearby = ask(Question(near = near))

    /** A line that the rider follows, however far away it is. It has no ways when nothing leaves in the next day. */
    suspend fun line(
        id: String,
        spot: Here,
        now: Long,
    ): NearbyLine = ask(Question(line = LineAt(id, spot.lat, spot.lon, now)))

    /** What is wrong now on the lines with these IDs. */
    suspend fun watch(
        lines: List<String>,
        now: Long,
    ): List<Trouble> = ask<Troubles>(Question(watch = Watch(lines, now))).troubles

    /** The days from [first] on when buses replace trains on each of these lines, in order. */
    suspend fun works(
        lines: List<String>,
        first: Long,
    ): List<Replaced> = ask<AllReplaced>(Question(works = Works(lines, first))).days

    /** Where a service calls from here on. */
    suspend fun calls(ride: RideKey): List<Call> = ask<Calls>(Question(calls = ride)).calls

    /** The trip for someone at [here] who picked this service and where to get off it. */
    suspend fun board(
        ride: RideKey,
        here: Here?,
        now: Long,
        walked: Int?,
        stepFree: Boolean = false,
    ): Boarded = ask(Question(board = Board(ride, here, now, walked, stepFree)))

    suspend fun plan(plan: Plan): Trips = ask(Question(plan = plan.copy(shared = shared())))

    /** How the trip that the rider is on to [to] is running, and [others] that they could change to. */
    suspend fun follow(
        trip: Trip,
        to: Place,
        now: Long,
        others: List<Trip>,
        walked: List<Walked>,
        stepFree: Boolean = false,
    ): Followed = ask(Question(follow = Follow(trip.sent(), to.id, to.spot, now, others.map { it.sent() }, shared(), walked, stepFree)))

    /** Where rides go on a map. */
    suspend fun track(rides: List<RideKey>): Track = ask(Question(track = Rides(rides)))

    /** Where the vehicle for these rides was last seen, or null when nobody has said. */
    suspend fun seen(rides: List<RideKey>): Seen? = ask<Sighting>(Question(seen = Rides(rides))).seen

    /** Every rail line, or the buses in an area. */
    suspend fun lines(area: Area? = null): List<DrawnLine> = ask<Drawn>(Question(lines = Lines(area))).lines

    suspend fun moving(now: Long, area: Area?, lines: List<String>): Vehicles = ask(Question(moving = Moving(now, area, lines)))

    suspend fun doing(rides: List<RideKey>, now: Long): List<Next?> = ask<Done>(Question(doing = Doing(rides, now))).next

    suspend fun boarding(ride: RideKey, here: Here?, now: Long): Boardable = ask(Question(boarding = Boarding(ride, here, now)))

    private fun Trip.sent() = legs.map { FollowLeg(it.walk, it.foot, it.ride?.key) }

    /** Finishes the question in hand and gives back the memory. */
    override fun close() = end(PlannerException("the planner is closed"))

    private suspend inline fun <reified T> ask(question: Question): T {
        val asked = Asked(json.encodeToString(question).encodeToByteArray())
        synchronized(lock) {
            ended?.let { throw it }
            waiting.put(asked)
        }
        return try {
            read(asked.answer.await())
        } finally {
            asked.answer.cancel()
        }
    }

    private fun end(why: PlannerException) {
        val left =
            synchronized(lock) {
                if (ended == null) ended = why
                ArrayList<Asked>().also { waiting.drainTo(it) }
            }
        opening.completeExceptionally(why)
        left.forEach { it.answer.completeExceptionally(why) }
        waiting.put(STOP)
    }

    /** The planner thread's side of the queue. */
    private inner class Desk : Questions {
        /** The last question handed over. It has no answer yet if the planner broke on it. */
        var current: Asked? = null
            private set

        override fun next(): ByteArray? {
            while (true) {
                val asked = waiting.take()
                if (asked === STOP) return null
                if (asked.answer.isActive) {
                    current = asked
                    return asked.question
                }
            }
        }

        override fun hear(url: String): ByteArray? = this@Planner.hear(url)

        override fun answer(text: ByteArray) {
            current?.answer?.complete(text) ?: opening.complete(text)
        }
    }

    private companion object {
        val STOP = Asked(ByteArray(0))
    }
}

@OptIn(ExperimentalSerializationApi::class)
internal val json = Json { explicitNulls = false }

internal inline fun <reified T> read(answer: ByteArray): T {
    val text = answer.decodeToString()
    if (text.startsWith("{\"error\":")) throw RefusedException(json.decodeFromString<Refused>(text).error)
    return json.decodeFromString(text)
}
