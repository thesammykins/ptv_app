package com.sammykins.ptv.map

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A square of the map. [zoom] halves its side with each step from 0, which is the whole world. */
data class Tile(
    val zoom: Int,
    val x: Int,
    val y: Int,
)

/**
 * Streets, parks and water from OpenFreeMap, which is free and needs no key. It learns which squares someone looks at,
 * so each is kept in [folder] and asked for once. Everything here waits for the disk or the internet.
 */
class Tiles(
    private val folder: File,
    private val site: String = SITE,
) {
    @Serializable
    private data class About(
        val tiles: List<String>,
    )

    /** The squares that were looked at last, because reading one takes longer than drawing it. */
    private val open =
        object : LinkedHashMap<Pair<Tile, Boolean>, Town>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<Pair<Tile, Boolean>, Town>) = size > OPEN
        }

    /** Where squares are, with `{z}`, `{x}` and `{y}` in it. It changes with every version of the map. */
    @Volatile
    private var address: String? = null

    @Synchronized
    private fun address() =
        address ?: (json.decodeFromString<About>(fetch(site).decodeToString()).tiles.firstOrNull() ?: throw IOException("the map has no address")).also { address = it }

    /** A square that needs no reading, or null. */
    fun ready(tile: Tile, forWalking: Boolean = false): Town? = synchronized(open) { open[tile to forWalking] }

    /** A square that's on this phone already, so that nobody else hears about it. Null when it isn't. */
    private fun kept(tile: Tile, forWalking: Boolean): Town? = ready(tile, forWalking) ?: read(tile, forWalking)?.also { synchronized(open) { open[tile to forWalking] = it } }

    private fun read(tile: Tile, forWalking: Boolean): Town? =
        try {
            tile.file().takeIf { it.exists() }?.let { town(it.readBytes(), tile, forWalking) }
        } catch (_: IOException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }

    private fun town(bytes: ByteArray, tile: Tile, forWalking: Boolean) = Town(bytes, forWalking, close = tile.zoom == WALK_ZOOM)

    /** Null when it can't be had. One that's [forWalking] has where someone can walk, and nothing to draw. */
    fun get(tile: Tile, forWalking: Boolean = false): Town? {
        kept(tile, forWalking)?.let { return it }
        return try {
            val bytes = fetch(address().replace("{z}", "${tile.zoom}").replace("{x}", "${tile.x}").replace("{y}", "${tile.y}"))
            town(bytes, tile, forWalking).also {
                save(tile, bytes)
                synchronized(open) { open[tile to forWalking] = it }
            }
        } catch (_: IOException) {
            // The address may be of a version that's gone.
            address = null
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    private fun Tile.file() = File(folder, "$zoom-$x-$y")

    private fun save(
        tile: Tile,
        bytes: ByteArray,
    ) {
        folder.mkdirs()
        // A square that's half written when the phone dies would stay broken.
        val part = File.createTempFile("part", null, folder)
        part.writeBytes(bytes)
        part.renameTo(tile.file())
        val oldest = System.currentTimeMillis() - KEPT
        var room = ROOM
        for (file in folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }) {
            room -= file.length()
            if (room < 0 || file.lastModified() < oldest) file.delete()
        }
    }

    private fun fetch(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("the map's address answered ${connection.responseCode}")
            val bytes = connection.inputStream.use { it.readBytes() }
            // Android unpacks what it asked to have packed, but this site can pack it either way.
            val packed = bytes.size > 1 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
            return if (packed) GZIPInputStream(bytes.inputStream()).use { it.readBytes() } else bytes
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Only the most detailed squares have the footpaths and steps. */
        const val WALK_ZOOM = 14
        private const val SITE = "https://tiles.openfreemap.org/planet"
        private const val TIMEOUT = 8_000
        private const val OPEN = 8

        /** Streets hardly change, and Android clears this folder when it needs the room. */
        private val KEPT = TimeUnit.DAYS.toMillis(90)
        private const val ROOM = 40_000_000L
        private val json = Json { ignoreUnknownKeys = true }
    }
}
