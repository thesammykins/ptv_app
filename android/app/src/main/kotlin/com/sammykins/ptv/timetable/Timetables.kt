package com.sammykins.ptv.timetable

import com.sammykins.ptv.planner.Maker
import com.sammykins.ptv.planner.Opened
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.PlannerException
import com.sammykins.ptv.planner.RefusedException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate

sealed interface Timetable {
    data object Opening : Timetable

    /** [part] of the download has arrived, from 0 to 1. */
    data class Downloading(
        val part: Float,
    ) : Timetable

    /** There is no timetable to answer from. */
    data class Missing(
        val why: Why,
    ) : Timetable

    /** Trips from one [planner] mean nothing to another. */
    data class Ready(
        val planner: Planner,
        val opened: Opened,
    ) : Timetable

    enum class Why { Offline, Unusable }
}

/** What `about.json` says of the timetable beside it. `blood/pack` writes the one that comes with the app. */
@Serializable
data class Origin(
    /** Which of PTV's files it came from. */
    val etag: String = "",
    /** Unix time. */
    @SerialName("made_at") val madeAt: Long = 0,
    /** Counted from 1 January 1970. */
    @SerialName("last_day") val lastDay: Long = 0,
    val places: Int = 0,
    /** A newer file that no timetable could be made from, so that it's fetched only once. */
    val refused: String = "",
)

/**
 * The timetable on this phone. One comes with the app, in the files that [inside] opens, and [update] makes a newer
 * one from what PTV publishes. [today] is the date in Melbourne, and [open] makes a planner.
 */
class Timetables(
    private val folder: File,
    private val published: Published,
    private val inside: (String) -> InputStream,
    private val today: () -> LocalDate,
    private val open: (File) -> Planner,
) {
    private val turn = Mutex()
    private val making = Mutex()
    private val shown = MutableStateFlow<Timetable>(Timetable.Opening)
    private val pack = File(folder, PACK)
    private val about = File(folder, ABOUT)

    /** Of the file that's open. */
    private var changed = 0L

    val state: StateFlow<Timetable> = shown.asStateFlow()

    /**
     * Opens the timetable, and changes to a newer one that [update] has made unless [busy] says that someone is using
     * this one. When the one on this phone has run out, it fetches another.
     */
    suspend fun refresh(busy: () -> Boolean = { false }) {
        turn.withLock {
            withContext(Dispatchers.IO) {
                if (shown.value is Timetable.Ready) {
                    if (!busy() && pack.lastModified() != changed) openSaved()
                } else {
                    unpack()
                    openSaved()
                    // One from another version of the app doesn't open, and is gone now.
                    if (!pack.exists()) {
                        unpack()
                        openSaved()
                    }
                }
            }
        }
        if (shown.value is Timetable.Ready) return
        shown.value = Timetable.Downloading(0f)
        val why =
            try {
                update { shown.value = Timetable.Downloading(it.coerceAtMost(1f)) }
                turn.withLock { withContext(Dispatchers.IO) { openSaved() } }
                Timetable.Why.Unusable
            } catch (_: IOException) {
                Timetable.Why.Offline
            } catch (_: PlannerException) {
                Timetable.Why.Unusable
            }
        if (shown.value !is Timetable.Ready) shown.value = Timetable.Missing(why)
    }

    /** Asks a question, or gives null when the planner stops on it. Then the rider has to open the timetable again. */
    suspend fun <T> ask(
        planner: Planner,
        question: suspend Planner.() -> T,
    ): T? =
        try {
            planner.question()
        } catch (_: PlannerException) {
            shown.update { if ((it as? Timetable.Ready)?.planner === planner) Timetable.Missing(Timetable.Why.Unusable) else it }
            null
        }

    /**
     * Makes a timetable from PTV's newest file, unless this one came from that. It fetches about 100 MB, and works for
     * a minute or so. [refresh] opens it the next time that nobody is using the old one.
     */
    suspend fun update(progress: (Float) -> Unit = {}) =
        making.withLock {
            withContext(Dispatchers.IO) {
                // The app may have been updated and not opened since, and then the newest could be inside it.
                turn.withLock { unpack() }
                val newest = published.newest()
                val before = origin()
                if (newest.etag == before.etag || newest.etag == before.refused) return@withContext
                val made = File(folder, "made")
                val lent = File(folder, "lent")
                try {
                    val have = published.fetch(newest, progress)
                    // The one inside the app has the lines of works that have since ended.
                    if (within().etag != before.etag) inside(PACK).use { from -> lent.outputStream().use(from::copyTo) }
                    val now = System.currentTimeMillis() / 1000
                    val opened = Maker.make(published.file, have, made, listOf(pack, lent).filter { it.exists() }, now)
                    if (!opened.isBetter(before)) throw RefusedException("it covers the wrong days, or too few places")
                    turn.withLock {
                        if (!made.renameTo(pack)) throw IOException("there's nowhere to keep the timetable")
                        about.writeText(Json.encodeToString(Origin(newest.etag, now, opened.lastDay, opened.places)))
                    }
                } catch (_: RefusedException) {
                    about.writeText(Json.encodeToString(before.copy(refused = newest.etag)))
                } finally {
                    made.delete()
                    lent.delete()
                }
                published.clear()
            }
        }

    /** PTV has published timetables that start next month, or leave out most of the state. */
    private fun Opened.isBetter(old: Origin): Boolean {
        val day = today().toEpochDay()
        // Anything that covers today beats having none.
        return day in firstDay..lastDay && (old.lastDay < day || (lastDay >= minOf(day + 7, old.lastDay) && places >= old.places / 2))
    }

    /** Puts the timetable inside the app in place of an older one. */
    private fun unpack() {
        if (pack.exists() && origin().madeAt >= within().madeAt) return
        folder.mkdirs()
        val part = File(folder, "part")
        inside(PACK).use { from -> part.outputStream().use(from::copyTo) }
        if (part.renameTo(pack)) inside(ABOUT).use { from -> about.outputStream().use(from::copyTo) }
    }

    private suspend fun openSaved() {
        if (!pack.exists()) return
        val planner = open(pack)
        val opened =
            try {
                planner.opened()
            } catch (_: PlannerException) {
                planner.close()
                pack.delete()
                about.delete()
                return
            }
        if (opened.lastDay < today().toEpochDay()) {
            planner.close()
            return
        }
        changed = pack.lastModified()
        val before = shown.value
        shown.value = Timetable.Ready(planner, opened)
        if (before is Timetable.Ready) before.planner.close()
    }

    /** Unknown when the phone died while writing it. */
    private fun origin(): Origin = if (about.exists()) read(about.readText()) else Origin()

    private fun within(): Origin = read(inside(ABOUT).use { it.readBytes().decodeToString() })

    private fun read(text: String) = runCatching { json.decodeFromString<Origin>(text) }.getOrDefault(Origin())

    private companion object {
        const val PACK = "victoria.pack"
        const val ABOUT = "about.json"
        val json = Json { ignoreUnknownKeys = true }
    }
}
