package com.sammykins.ptv.timetable

import com.sammykins.ptv.planner.Maker
import com.sammykins.ptv.planner.Piece
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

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

    fun newest(): Version {
        val connection = connect { requestMethod = "HEAD" }
        try {
            val etag = connection.getHeaderField("ETag")
            val bytes = connection.contentLengthLong
            if (connection.responseCode != HttpURLConnection.HTTP_OK || etag.isNullOrEmpty() || bytes <= 0) throw IOException("PTV answered ${connection.responseCode}")
            return Version(etag, bytes)
        } finally {
            connection.disconnect()
        }
    }

    /** Fetches what a timetable needs, and gives the pieces of [file] that are there. [progress] goes from 0 to 1. */
    suspend fun fetch(
        version: Version,
        progress: (Float) -> Unit,
    ): List<Piece> {
        folder.mkdirs()
        var have = saved()?.takeIf { it.version == version && file.exists() }?.have.orEmpty()
        if (have.isEmpty()) file.delete()
        RandomAccessFile(file, "rw").use { out ->
            out.setLength(version.bytes)
            while (true) {
                val wanted = Maker.wanted(file, version.bytes, have)
                if (wanted.isEmpty()) return have
                // What it wants first says what it wants next, so this is a little more than it has ever needed.
                val whole = maxOf(have.sumOf { it.length } + wanted.sumOf { it.length }, version.bytes * 2 / 5)
                for (piece in wanted.flatMap { it.split() }) {
                    try {
                        read(version, piece, out) {
                            have = have.with(it)
                            progress(have.sumOf { p -> p.length }.toFloat() / whole)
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
        out: RandomAccessFile,
        arrived: (Piece) -> Unit,
    ) {
        val connection =
            connect {
                setRequestProperty("Range", "bytes=${piece.from}-${piece.to - 1}")
                setRequestProperty("If-Match", version.etag)
            }
        try {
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
                    currentCoroutineContext().ensureActive()
                    val n = it.read(chunk, 0, minOf(chunk.size.toLong(), piece.to - at).toInt())
                    if (n < 0) throw IOException("the download stopped early")
                    out.seek(at)
                    out.write(chunk, 0, n)
                    arrived(Piece(at, at + n))
                    at += n
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun connect(ask: HttpURLConnection.() -> Unit) =
        (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT
            readTimeout = TIMEOUT
            // Android asks for gzip by itself, and then a piece isn't the bytes it asked for.
            setRequestProperty("Accept-Encoding", "identity")
            ask()
        }

    companion object {
        const val PTV = "https://data.ptv.vic.gov.au/downloads/gtfs.zip"

        private const val CHUNK = 65_536
        private const val TIMEOUT = 15_000

        /** The most to ask for at once. */
        private const val REQUEST = 8_388_608L

        private val Piece.length get() = to - from

        private fun Piece.split() = (from until to step REQUEST).map { Piece(it, minOf(it + REQUEST, to)) }

        /** The same pieces and one more, with those that meet made into one. */
        private fun List<Piece>.with(piece: Piece): List<Piece> {
            val (near, far) = partition { it.from <= piece.to && it.to >= piece.from }
            return far + Piece(minOf(piece.from, near.minOfOrNull { it.from } ?: piece.from), maxOf(piece.to, near.maxOfOrNull { it.to } ?: piece.to))
        }
    }
}
