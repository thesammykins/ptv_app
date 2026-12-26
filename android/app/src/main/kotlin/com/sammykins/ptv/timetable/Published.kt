package com.sammykins.ptv.timetable

import com.sammykins.ptv.planner.Maker
import com.sammykins.ptv.planner.Piece
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/** How much of a [version] is on this phone, and the [most] that it can come to, in bytes. */
data class Loaded(
    val version: Published.Version,
    val have: Long,
    val most: Long,
)

/** The rest would take the rider's mobile data, and they haven't said that it may. */
class MobileDataException(
    val loaded: Loaded,
) : IOException("the rider hasn't said that this may use mobile data")

/**
 * PTV's own timetable, at [address]. It's about 290 MB, and a phone needs a third of that. What has come so far stays
 * in [folder], so that a download that stops can carry on another day.
 */
class Published(
    private val folder: File,
    private val address: String,
) {
    /** A file that PTV has published. Each has an [etag] of its own. */
    @Serializable
    data class Version(
        val etag: String,
        val bytes: Long,
    )

    @Serializable
    private data class Notes(
        val version: Version,
        val have: List<Piece>,
    )

    /** PTV published another one while this one was coming. */
    private class Replaced : IOException("PTV has a newer timetable")

    /** Each piece is at its own place in this file, and the rest takes no room. */
    val file = File(folder, "gtfs.part")
    private val notes = File(folder, "gtfs.json")

    suspend fun newest(link: Link): Version =
        ask(link, { requestMethod = "HEAD" }) { connection ->
            val etag = connection.getHeaderField("ETag")
            val bytes = connection.contentLengthLong
            if (connection.responseCode != HttpURLConnection.HTTP_OK || etag.isNullOrEmpty() || bytes <= 0) throw IOException("PTV answered ${connection.responseCode}")
            Version(etag, bytes)
        }

    /** What came the last time, or null when there's nothing. */
    fun loaded(): Loaded? = saved()?.let { it.version.loaded(it.have.length, 0) }

    /**
     * Fetches what a timetable needs, and gives the pieces of [file] that are there. When [link] isn't free, it stops
     * with [MobileDataException] rather than go past what the rider [allowed].
     */
    suspend fun fetch(
        version: Version,
        link: Link,
        allowed: Loaded?,
        progress: (Loaded) -> Unit,
    ): List<Piece> {
        folder.mkdirs()
        var have = saved()?.takeIf { it.version == version && file.exists() }?.have.orEmpty()
        if (have.isEmpty()) file.delete()
        RandomAccessFile(file, "rw").use { out ->
            out.setLength(version.bytes)
            while (true) {
                val wanted = Maker.wanted(file, version.bytes, have)
                if (wanted.isEmpty()) {
                    progress(Loaded(version, have.length, have.length))
                    return have
                }
                val loaded = version.loaded(have.length, wanted.length)
                if (!link.free && (allowed?.version != version || loaded.most > allowed.most)) throw MobileDataException(loaded)
                for (piece in wanted.flatMap { it.split() }) {
                    try {
                        read(version, piece, link, out) {
                            have = have.with(it)
                            progress(loaded.copy(have = have.length))
                        }
                    } finally {
                        notes.writeText(Json.encodeToString(Notes(version, have)))
                    }
                }
            }
        }
    }

    fun clear() {
        file.delete()
        notes.delete()
    }

    private fun saved() = if (notes.exists()) runCatching { Json.decodeFromString<Notes>(notes.readText()) }.getOrNull() else null

    private suspend fun read(
        version: Version,
        piece: Piece,
        link: Link,
        out: RandomAccessFile,
        arrived: (Piece) -> Unit,
    ) {
        val question: HttpURLConnection.() -> Unit = {
            setRequestProperty("Range", "bytes=${piece.from}-${piece.to - 1}")
            setRequestProperty("If-Match", version.etag)
        }
        ask(link, question) { connection ->
            when (connection.responseCode) {
                HttpURLConnection.HTTP_PARTIAL -> Unit
                HttpURLConnection.HTTP_PRECON_FAILED -> throw Replaced()
                else -> throw IOException("PTV answered ${connection.responseCode}")
            }
            if (connection.getHeaderField("Content-Range") != "bytes ${piece.from}-${piece.to - 1}/${version.bytes}") throw IOException("PTV sent another piece")
            val chunk = ByteArray(CHUNK)
            var at = piece.from
            connection.inputStream.use {
                while (at < piece.to) {
                    ensureActive()
                    val n = it.read(chunk, 0, minOf(chunk.size.toLong(), piece.to - at).toInt())
                    if (n < 0) throw IOException("the download stopped early")
                    out.seek(at)
                    out.write(chunk, 0, n)
                    arrived(Piece(at, at + n))
                    at += n
                }
            }
        }
    }

    private suspend fun <T> ask(
        link: Link,
        question: HttpURLConnection.() -> Unit,
        answer: suspend CoroutineScope.(HttpURLConnection) -> T,
    ): T =
        coroutineScope {
            val connection = link.open(URL(address)) as HttpURLConnection
            // One that has gone quiet holds its thread until it times out, unless something else hangs up.
            val watch =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        connection.disconnect()
                    }
                }
            try {
                connection.connectTimeout = TIMEOUT
                connection.readTimeout = TIMEOUT
                // Android asks for gzip by itself, and then a piece isn't the bytes it asked for.
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.question()
                answer(connection)
            } finally {
                watch.cancel()
            }
        }

    companion object {
        const val PTV = "https://data.ptv.vic.gov.au/downloads/gtfs.zip"

        private const val CHUNK = 65_536
        private const val TIMEOUT = 15_000

        /** The most to ask for at once. */
        private const val REQUEST = 8_388_608L

        private const val STEP = 10_000_000L

        /**
         * What it wants first says what it wants next, so nobody knows how much a version takes until it's here. Two
         * fifths of the file is a little more than any has needed, and [wanted] is what's known so far.
         */
        private fun Version.loaded(
            have: Long,
            wanted: Long,
        ) = Loaded(this, have, (maxOf(have + wanted, bytes * 2 / 5) + STEP - 1) / STEP * STEP)

        private val Piece.length get() = to - from

        private val List<Piece>.length get() = sumOf { it.length }

        private fun Piece.split() = (from until to step REQUEST).map { Piece(it, minOf(it + REQUEST, to)) }

        /** The same pieces and one more, with those that meet made into one. */
        private fun List<Piece>.with(piece: Piece): List<Piece> {
            val (near, far) = partition { it.from <= piece.to && it.to >= piece.from }
            return far + Piece(minOf(piece.from, near.minOfOrNull { it.from } ?: piece.from), maxOf(piece.to, near.maxOfOrNull { it.to } ?: piece.to))
        }
    }
}
