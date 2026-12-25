package com.sammykins.ptv.live

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Transport Victoria's live feeds, fetched with the rider's own key. Each one changes every 30 seconds and allows
 * about 24 questions a minute. [clock] counts milliseconds.
 */
class LiveFeeds(
    private val key: () -> String?,
    private val clock: () -> Long,
    private val site: String = SITE,
) {
    private class Heard(
        val feed: ByteArray?,
        val at: Long,
    )

    private val heard = ConcurrentHashMap<String, Heard>()

    /** The latest from the feed at this address, or null when there are no live times. Waits for the internet. */
    fun latest(url: String): ByteArray? {
        val key = key() ?: return null
        val now = clock()
        heard["$key $url"]?.let { if (now - it.at < it.lasts(url)) return it.feed }
        val feed =
            try {
                ask(url, key).takeIf { it.first == HttpURLConnection.HTTP_OK }?.second
            } catch (_: IOException) {
                null
            }
        heard["$key $url"] = Heard(feed, clock())
        return feed
    }

    enum class Check { Works, Refused, Offline }

    /** Whether Transport Victoria takes this key. */
    fun check(key: String): Check =
        try {
            when (ask("$site/metro/trip-updates", key).first) {
                HttpURLConnection.HTTP_OK -> Check.Works
                HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN -> Check.Refused
                else -> Check.Offline
            }
        } catch (_: IOException) {
            Check.Offline
        }

    /** A refusal repeats the key in its headers, so nothing from one is kept or logged. */
    private fun ask(
        url: String,
        key: String,
    ): Pair<Int, ByteArray?> {
        val connection = URL(url.replace(SITE, site)).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT
            connection.readTimeout = READ
            // The gateway refuses the names that its own documents give.
            connection.setRequestProperty("KeyID", key)
            val status = connection.responseCode
            return status to if (status == HttpURLConnection.HTTP_OK) connection.inputStream.use { it.readBytes() } else null
        } finally {
            connection.disconnect()
        }
    }

    /** The bus feed is 14 times the size of the others. After a failure, answers shouldn't wait for it again at once. */
    private fun Heard.lasts(url: String) =
        when {
            feed == null -> FAILED
            "/bus/" in url -> BUS
            else -> OTHER
        }

    private companion object {
        const val SITE = "https://api.opendata.transport.vic.gov.au/opendata/public-transport/gtfs/realtime/v1"
        const val CONNECT = 3_000
        const val READ = 4_000
        const val OTHER = 25_000L
        const val BUS = 85_000L
        const val FAILED = 15_000L
    }
}
