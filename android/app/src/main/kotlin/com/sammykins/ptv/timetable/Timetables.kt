package com.sammykins.ptv.timetable

import com.sammykins.ptv.planner.Glance
import com.sammykins.ptv.planner.Maker
import com.sammykins.ptv.planner.Opened
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.PlannerException
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.server.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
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

    /** [loaded] is null until the phone knows what there is to fetch. When it isn't [free], the rider said yes. */
    data class Downloading(
        val loaded: Loaded?,
        val free: Boolean,
    ) : Timetable

    /** The one on this phone went up to [day], and only the rider's mobile data can fetch another. */
    data class Ended(
        val day: LocalDate,
        val loaded: Loaded?,
    ) : Timetable

    /** It ended, and there's no internet. */
    data class Offline(
        val loaded: Loaded?,
    ) : Timetable

    /** There is no timetable to answer from, and only trying again can help. */
    data class Missing(
        val why: Why,
    ) : Timetable

    /** Trips from one [planner] mean nothing to another. */
    data class Ready(
        val planner: Planner,
        val opened: Opened,
    ) : Timetable

    enum class Why { Unanswered, Unusable }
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
    /** Another file that no use could be made of, so that it's fetched only once. */
    val refused: String = "",
    /** What kind of timetable the app reads. Only the one that comes with it says. */
    val format: Int = 0,
)

/**
 * The timetable on this phone. One comes with the app, in the files that [inside] opens, and [update] gets a newer one
 * from the rider's [server], or makes it from what PTV publishes. [today] is the date in Melbourne, and [open] makes a planner.
 */
class Timetables(
    private val folder: File,
    private val published: Published,
    private val server: Server,
    private val inside: (String) -> InputStream,
    private val today: () -> LocalDate,
    private val internet: Internet,
    private val open: (File) -> Planner,
) {
    private val turn = Mutex()
    private val making = Mutex()
    private val shown = MutableStateFlow<Timetable>(Timetable.Opening)
    private val pack = File(folder, PACK)
    private val about = File(folder, ABOUT)

    /** Of the file that was opened last, whether or not it had ended. */
    private var changed = 0L

    /** What the rider said may come with their mobile data. */
    private val allowed = MutableStateFlow<Loaded?>(null)

    val state: StateFlow<Timetable> = shown.asStateFlow()

    /**
     * Opens the timetable, and changes to a newer one that [update] has made unless [busy] says that someone is using
     * this one. When the one on this phone has ended, it fetches another, and goes on until it has: the connection may
     * come and go, and the rider may [allow] it their mobile data.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun refresh(busy: () -> Boolean = { false }) {
        turn.withLock {
            withContext(Dispatchers.IO) {
                if (shown.value is Timetable.Ready) {
                    if (!busy()) openNewer()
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
        combine(internet.link, allowed) { link, allowed -> link to allowed }.mapLatest { (link, allowed) -> replace(link, allowed) }.first { it }
    }

    /** The rider said yes to what [loaded] can come to, or no when it's null. */
    fun allow(loaded: Loaded?) {
        allowed.value = loaded
    }

    /** Fetches a timetable in place of one that has ended, and says whether there's one to use now. */
    private suspend fun replace(
        link: Link?,
        allowed: Loaded?,
    ): Boolean {
        // The connection may have gone while the last one was being made.
        if (isReady()) return true
        val (day, before) = withContext(Dispatchers.IO) { LocalDate.ofEpochDay(newest().lastDay) to published.loaded() }
        shown.value =
            when {
                link == null -> Timetable.Offline(before)
                link.free || allowed != null -> Timetable.Downloading(before, link.free)
                else -> Timetable.Ended(day, before)
            }
        if (link == null) return false
        try {
            update(link, allowed) { shown.value = Timetable.Downloading(it, link.free) }
            if (isReady()) return true
            shown.value = Timetable.Missing(Timetable.Why.Unusable)
        } catch (asks: MobileDataException) {
            shown.value = Timetable.Ended(day, asks.loaded)
        } catch (_: IOException) {
            // When the connection has just gone, Android says so in a moment, and this starts again.
            delay(MOMENT)
            shown.value = Timetable.Missing(Timetable.Why.Unanswered)
        } catch (_: PlannerException) {
            shown.value = Timetable.Missing(Timetable.Why.Unusable)
        }
        return false
    }

    private suspend fun isReady(): Boolean {
        turn.withLock { withContext(Dispatchers.IO) { openNewer() } }
        return shown.value is Timetable.Ready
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

    /** Asks a question with nothing on the screen, or gives null when there's no timetable for today. */
    suspend fun <T> glance(question: suspend Planner.() -> T): T? {
        (shown.value as? Timetable.Ready)?.let { return ask(it.planner, question) }
        return withContext(Dispatchers.IO) {
            try {
                turn.withLock { unpack() }
                open(pack).use { if (it.opened().lastDay < today().toEpochDay()) null else it.question() }
            } catch (_: PlannerException) {
                null
            } catch (_: IOException) {
                // There's no room on the phone for the timetable.
                null
            }
        }
    }

    /** The timetable's file, for a [Glance], or null when there's none for today. */
    suspend fun file(): File? =
        withContext(Dispatchers.IO) {
            try {
                turn.withLock { unpack() }
                pack.takeIf { it.exists() && newest().lastDay >= today().toEpochDay() }
            } catch (_: IOException) {
                null
            }
        }

    /** Whether the timetable ends within two weeks, which is no time to wait for a charger. */
    suspend fun endsSoon(): Boolean = withContext(Dispatchers.IO) { newest().lastDay <= today().toEpochDay() + SOON }

    /**
     * Gets a newer timetable if there is one, and never with mobile data. Without a server, that fetches about 100 MB
     * and works for a minute or so. [refresh] opens it the next time that nobody is using the old one.
     */
    suspend fun update() = update(internet.link.first()?.takeIf { it.free } ?: throw IOException("there's no Wi-Fi"), null) {}

    private suspend fun update(
        link: Link,
        allowed: Loaded?,
        progress: (Loaded) -> Unit,
    ) = making.withLock {
        withContext(Dispatchers.IO) {
            // The app may have been updated and not opened since, and then the newest could be inside it.
            turn.withLock { unpack() }
            if (borrow(link, allowed, progress)) return@withContext published.clear()
            val newest = published.newest(link)
            val before = origin()
            if (newest.etag == before.etag || newest.etag == before.refused) return@withContext
            val made = File(folder, "made")
            val lent = File(folder, "lent")
            try {
                val have = published.fetch(newest, link, allowed, progress)
                // It's all here, so losing the connection now is no reason to stop.
                withContext(NonCancellable) {
                    // The one inside the app has the lines of works that have since ended.
                    if (within().etag != before.etag) inside(PACK).use { from -> lent.outputStream().use(from::copyTo) }
                    val now = System.currentTimeMillis() / 1000
                    val opened = Maker.make(published.file, have, made, listOf(pack, lent).filter { it.exists() }, now)
                    if (!opened.isBetter(before)) throw RefusedException("it covers the wrong days, or too few places")
                    keep(made, Origin(newest.etag, now, opened.lastDay, opened.places))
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

    /** Takes the timetable that the server made, and says whether there's no need to ask PTV. */
    private suspend fun borrow(
        link: Link,
        allowed: Loaded?,
        progress: (Loaded) -> Unit,
    ): Boolean {
        val before = origin()
        val made = File(folder, "made")
        try {
            val etag = server.timetable(within().format, listOf(before.etag, before.refused), link, allowed, made, progress) ?: return false
            // PTV may have a newer one that the server couldn't use.
            if (etag == before.etag) return before.lastDay > today().toEpochDay() + SOON
            if (etag == before.refused) return false
            return withContext(NonCancellable) {
                val opened = open(made).use { it.opened() }
                // One that was made earlier came from an earlier file.
                val better = opened.builtAt > before.madeAt && opened.isBetter(before)
                if (better) keep(made, Origin(etag, opened.builtAt, opened.lastDay, opened.places)) else about.writeText(Json.encodeToString(before.copy(refused = etag)))
                better
            }
        } catch (_: PlannerException) {
            return false
        } finally {
            made.delete()
        }
    }

    private suspend fun keep(
        made: File,
        origin: Origin,
    ) = turn.withLock {
        if (!made.renameTo(pack)) throw IOException("there's nowhere to keep the timetable")
        about.writeText(Json.encodeToString(origin))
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

    private suspend fun openNewer() {
        if (pack.lastModified() != changed) openSaved()
    }

    private suspend fun openSaved() {
        if (!pack.exists()) return
        changed = pack.lastModified()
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
        val before = shown.value
        shown.value = Timetable.Ready(planner, opened)
        if (before is Timetable.Ready) before.planner.close()
    }

    /** Unknown when the phone died while writing it. */
    private fun origin(): Origin = if (about.exists()) read(about.readText()) else Origin()

    /** The one that [unpack] leaves on this phone. */
    private fun newest(): Origin = maxOf(within(), origin(), compareBy { it.madeAt })

    private fun within(): Origin = read(inside(ABOUT).use { it.readBytes().decodeToString() })

    private fun read(text: String) = runCatching { json.decodeFromString<Origin>(text) }.getOrDefault(Origin())

    private companion object {
        const val PACK = "victoria.pack"
        const val ABOUT = "about.json"
        const val SOON = 14
        const val MOMENT = 2_000L
        val json = Json { ignoreUnknownKeys = true }
    }
}
