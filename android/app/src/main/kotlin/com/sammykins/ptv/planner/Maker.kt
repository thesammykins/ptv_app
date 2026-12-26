package com.sammykins.ptv.planner

import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * Makes a timetable from the parts of PTV's that are on this phone. Everything here waits for the disk and the
 * processor. It throws [RefusedException] when PTV's file is broken, [PlannerException] when the planner is, and
 * [IOException] when there's no room.
 */
object Maker {
    /** What to fetch next of PTV's [file], which is [bytes] long, or nothing once there's enough. */
    fun wanted(
        file: File,
        bytes: Long,
        have: List<Piece>,
    ): List<Piece> = take<Pieces>(Step(wanted = Wanted(file.path, bytes, have))).pieces

    /**
     * Saves the timetable [to] a file. The lines on a map stay with PTV, so they come from [lines], which are other
     * timetables with the one that counts most first.
     */
    fun make(
        file: File,
        have: List<Piece>,
        to: File,
        lines: List<File>,
        now: Long,
    ): Opened = take(Step(make = Make(file.path, have, to.path, lines.map { it.path }, now)))

    private inline fun <reified T> take(step: Step): T {
        val desk = Desk(Json.encodeToString(step).encodeToByteArray())
        try {
            NativePlanner(desk).make()
        } catch (broken: IllegalStateException) {
            throw PlannerException(broken.message ?: "the planner stopped", broken)
        }
        val answer = desk.answer ?: throw PlannerException("the planner said nothing")
        if (answer.startsWith("{\"error\":")) throw RefusedException(Json.decodeFromString<Refused>(answer).error)
        if (answer.startsWith("{\"stuck\":")) throw IOException(Json.decodeFromString<Stuck>(answer).stuck)
        return Json.decodeFromString(answer)
    }

    private class Desk(
        private var step: ByteArray?,
    ) : Questions {
        var answer: String? = null
            private set

        override fun next() = step.also { step = null }

        override fun hear(url: String): ByteArray? = null

        override fun answer(text: ByteArray) {
            answer = text.decodeToString()
        }
    }
}
