package com.sammykins.ptv.planner

import androidx.annotation.Keep

/** Where the planner's thread gets its questions and leaves its answers. */
internal interface Questions {
    /** Waits for the next question. Null means that there won't be another. */
    fun next(): ByteArray?

    /** Fetches a live feed. Null means that there are no live times to be had. */
    fun hear(url: String): ByteArray?

    fun answer(text: ByteArray)
}

/** The Blood planner in `blood/bridge`. Its C file finds these members by name. */
@Keep
internal class NativePlanner(
    private val questions: Questions,
) {
    /**
     * Opens a timetable and answers questions on this thread until there are none left. Returns false when the
     * file isn't a timetable that this version can read. Throws [IllegalStateException] when the planner breaks,
     * and then what it had in memory is never given back.
     */
    fun open(path: String): Boolean = run(path) == FINISHED

    /** Answers one question about what leaves close by, or about one line, in little memory. Returns and throws what [open] does. */
    fun glance(path: String): Boolean = look(path) == FINISHED

    /** Takes the steps of making a timetable, as [open] answers questions about one. */
    fun make() = prepare()

    private external fun run(path: String): Int

    private external fun look(path: String): Int

    private external fun prepare(): Int

    private fun next(): ByteArray? = questions.next()

    private fun hear(url: ByteArray): ByteArray? = questions.hear(url.decodeToString())

    private fun answer(text: ByteArray) = questions.answer(text)

    private companion object {
        const val FINISHED = 1

        init {
            System.loadLibrary("ptvbridge")
        }
    }
}
