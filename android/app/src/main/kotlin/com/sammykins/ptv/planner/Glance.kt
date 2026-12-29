package com.sammykins.ptv.planner

import java.io.File

/**
 * Answers one question at a time for a widget. It opens only the part of the timetable that the answer needs, which takes
 * about a tenth of a [Planner]'s memory. A [RideKey] from here means nothing to a [Planner]. [hear] is as it is there.
 */
class Glance(
    private val pack: File,
    private val hear: (String) -> ByteArray?,
) {
    /** Waits for the internet. */
    fun near(near: Near): Nearby = ask(Question(near = near))

    /** As [Planner.line] is. Waits for the internet. */
    fun line(
        id: String,
        spot: Here,
        now: Long,
    ): NearbyLine = ask(Question(line = LineAt(id, spot.lat, spot.lon, now)))

    private inline fun <reified T> ask(question: Question): T {
        val once = Once(json.encodeToString(question).encodeToByteArray())
        val opened =
            try {
                NativePlanner(once).glance(pack.path)
            } catch (broken: IllegalStateException) {
                throw PlannerException(broken.message ?: "the planner stopped", broken)
            } catch (missing: LinkageError) {
                throw PlannerException("this phone can't run the planner", missing)
            }
        return read(once.said.takeIf { opened } ?: throw PlannerException("the timetable is damaged, or from another version"))
    }

    private inner class Once(
        private val question: ByteArray,
    ) : Questions {
        var said: ByteArray? = null
            private set

        override fun next() = question

        override fun hear(url: String) = this@Glance.hear(url)

        override fun answer(text: ByteArray) {
            said = text
        }
    }
}
