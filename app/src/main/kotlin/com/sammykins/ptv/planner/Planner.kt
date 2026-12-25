package com.sammykins.ptv.planner

import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/** Why a question has no answer. */
class PlannerException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Finds places and plans trips in one timetable. The planner has a thread of its own and answers one question at a
 * time. It skips a question that nobody is waiting for any more.
 */
class Planner(
    pack: File,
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

    suspend fun find(text: String): Matches = ask(Question(find = Find(text)))

    suspend fun plan(plan: Plan): Trips = ask(Question(plan = plan))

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

    private inline fun <reified T> read(answer: ByteArray): T {
        val text = answer.decodeToString()
        if (text.startsWith("{\"error\":")) throw PlannerException(json.decodeFromString<Refused>(text).error)
        return json.decodeFromString(text)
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

        override fun answer(text: ByteArray) {
            current?.answer?.complete(text) ?: opening.complete(text)
        }
    }

    private companion object {
        val STOP = Asked(ByteArray(0))

        @OptIn(ExperimentalSerializationApi::class)
        val json = Json { explicitNulls = false }
    }
}
