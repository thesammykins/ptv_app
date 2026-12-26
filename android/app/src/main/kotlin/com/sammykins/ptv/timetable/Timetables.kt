package com.sammykins.ptv.timetable

import com.sammykins.ptv.planner.Opened
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.PlannerException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.GZIPInputStream

/** What `timetable-FORMAT.json` says about the newest timetable. */
@Serializable
data class About(
    val url: String,
    val bytes: Long,
    val sha256: String,
    @SerialName("unpacked_bytes") val unpackedBytes: Long,
    @SerialName("last_day") val lastDay: String,
    @SerialName("built_at") val builtAt: String,
)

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

/**
 * The timetable on this phone. `ptv_cli` publishes a new one whenever PTV does, and [refresh] looks for it once a
 * day. [address] says where the newest is, [today] is the date in Melbourne, and [open] makes a planner.
 */
class Timetables(
    private val folder: File,
    private val address: String,
    private val today: () -> LocalDate,
    private val open: (File) -> Planner,
) {
    private val turn = Mutex()
    private val shown = MutableStateFlow<Timetable>(Timetable.Opening)
    private val pack = File(folder, "victoria.pack")
    private val about = File(folder, "about.json")
    private val checked = File(folder, "checked")

    /** Of the open timetable. */
    private var builtAt: String? = null

    val state: StateFlow<Timetable> = shown.asStateFlow()

    /**
     * Opens the saved timetable, or downloads the first one. Then it looks for a newer one, and changes to it unless
     * [busy] says that someone is using this one.
     */
    suspend fun refresh(busy: () -> Boolean = { false }) =
        turn.withLock {
            withContext(Dispatchers.IO) {
                if (shown.value !is Timetable.Ready) openSaved()
                if (shown.value !is Timetable.Ready) {
                    download(first = true)
                } else {
                    // When this fails, the open timetable is still right.
                    if (checked.readDay() != today()) download(first = false)
                    if (!busy() && saved()?.builtAt != builtAt) openSaved()
                }
            }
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
        builtAt = saved()?.builtAt
        val before = shown.value
        shown.value = Timetable.Ready(planner, opened)
        if (before is Timetable.Ready) before.planner.close()
    }

    /** Null as well when the phone died while writing it, and then the timetable is downloaded again. */
    private fun saved(): About? = if (about.exists()) runCatching { json.decodeFromString<About>(about.readText()) }.getOrNull() else null

    /** Saves the newest timetable, unless it's here already. The [first] one shows its progress. */
    private suspend fun download(first: Boolean) {
        if (first) shown.value = Timetable.Downloading(0f)
        val why =
            try {
                val newest = json.decodeFromString<About>(connect(address).use { it.readBytes().decodeToString() })
                if (!pack.exists() || saved()?.builtAt != newest.builtAt) save(newest) { if (first) shown.value = Timetable.Downloading(it) }
                checked.writeText(today().toString())
                if (first) openSaved()
                Timetable.Why.Unusable
            } catch (_: Damaged) {
                Timetable.Why.Unusable
            } catch (_: IllegalArgumentException) {
                Timetable.Why.Unusable
            } catch (_: IOException) {
                Timetable.Why.Offline
            }
        if (first && shown.value !is Timetable.Ready) shown.value = Timetable.Missing(why)
    }

    /** Unpacks the download beside the old timetable, and swaps them only when every byte is right. */
    private suspend fun save(
        newest: About,
        progress: (Float) -> Unit,
    ) {
        folder.mkdirs()
        val part = File(folder, "part")
        try {
            val read = Counted(connect(newest.url), MessageDigest.getInstance("SHA-256"))
            var unpacked = 0L
            read.use {
                part.outputStream().use { out ->
                    val gzip = GZIPInputStream(it, CHUNK)
                    val chunk = ByteArray(CHUNK)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = gzip.read(chunk)
                        if (n < 0) break
                        unpacked += n
                        if (unpacked > newest.unpackedBytes) throw Damaged()
                        out.write(chunk, 0, n)
                        progress((read.count.toFloat() / newest.bytes).coerceAtMost(1f))
                    }
                }
                // The checksum covers the whole file, and gzip can stop short of its end.
                val rest = ByteArray(CHUNK)
                do {
                    val n = it.read(rest)
                } while (n >= 0)
            }
            val right = unpacked == newest.unpackedBytes && read.count == newest.bytes && read.sum() == newest.sha256
            if (!right || !part.renameTo(pack)) throw Damaged()
            about.writeText(json.encodeToString(newest))
        } finally {
            part.delete()
        }
    }

    private fun connect(url: String): InputStream {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT
        connection.readTimeout = TIMEOUT
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            throw IOException("the timetable's address answered ${connection.responseCode}")
        }
        return connection.inputStream
    }

    private fun File.readDay() = if (exists()) runCatching { LocalDate.parse(readText()) }.getOrNull() else null

    private class Damaged : IOException("the download is damaged")

    private class Counted(
        from: InputStream,
        private val digest: MessageDigest,
    ) : FilterInputStream(from) {
        var count = 0L
            private set

        fun sum() = digest.digest().joinToString("") { "%02x".format(it) }

        override fun read(): Int {
            val one = super.read()
            if (one >= 0) {
                digest.update(one.toByte())
                count++
            }
            return one
        }

        override fun read(
            into: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            val n = super.read(into, offset, length)
            if (n > 0) {
                digest.update(into, offset, n)
                count += n
            }
            return n
        }
    }

    companion object {
        /** The app reads this pack format and no other. It has to match `FORMAT` in the core it was built with. */
        const val NEWEST = "https://github.com/thesammykins/ptv_cli/releases/download/timetable/timetable-7.json"

        private const val CHUNK = 65_536
        private const val TIMEOUT = 15_000
        private val json = Json { ignoreUnknownKeys = true }
    }
}
