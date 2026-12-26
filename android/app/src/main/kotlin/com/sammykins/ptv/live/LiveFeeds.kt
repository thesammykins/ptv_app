package com.sammykins.ptv.live

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The rider's own ID and key for PTV's Timetable API, which has the notices about buses and V/Line. */
data class TimetableKey(
    val id: String,
    val secret: String,
) {
    /** To keep as one string. Neither part has a space in it. */
    override fun toString() = "$id $secret"

    companion object {
        fun of(saved: String): TimetableKey? = saved.split(' ').takeIf { it.size == 2 }?.let { (id, secret) -> TimetableKey(id, secret) }
    }
}

/**
 * Transport Victoria's live feeds and PTV's Timetable API, asked with the rider's own keys. Each feed changes every 30
 * seconds and allows about 24 questions a minute. [clock] counts milliseconds.
 */
class LiveFeeds(
    private val key: () -> String?,
    private val timetableKey: () -> TimetableKey?,
    private val clock: () -> Long,
    private val site: String = SITE,
    private val timetableSite: String = TIMETABLE_SITE,
) {
    private class Heard(
        val feed: ByteArray?,
        val at: Long,
    )

    private val heard = ConcurrentHashMap<String, Heard>()

    /** The latest from this address, or null when it can't be had or the rider has no key for it. Waits for the internet. */
    fun latest(url: String): ByteArray? {
        val timetable = url.startsWith(TIMETABLE_SITE)
        val key = (if (timetable) timetableKey()?.toString() else key()) ?: return null
        val now = clock()
        heard["$key $url"]?.let { if (now - it.at < it.lasts(url)) return it.feed }
        val feed =
            try {
                (if (timetable) askTimetable(url.removePrefix(TIMETABLE_SITE), TimetableKey.of(key) ?: return null) else ask(url, key))
                    .takeIf { it.first == HttpURLConnection.HTTP_OK }
                    ?.second
            } catch (_: IOException) {
                null
            }
        heard["$key $url"] = Heard(feed, clock())
        return feed
    }

    enum class Check { Works, Refused, Offline }

    /** Whether Transport Victoria takes this key. */
    fun check(key: String): Check = check { ask("$site/metro/trip-updates", key) }

    /** Whether the Timetable API takes this ID and key. */
    fun check(key: TimetableKey): Check = check { askTimetable("/v3/route_types", key) }

    private fun check(ask: () -> Pair<Int, ByteArray?>): Check =
        try {
            when (ask().first) {
                HttpURLConnection.HTTP_OK -> Check.Works
                HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN -> Check.Refused
                else -> Check.Offline
            }
        } catch (_: IOException) {
            Check.Offline
        }

    /** The gateway refuses the names for the key that its own documents give. */
    private fun ask(
        url: String,
        key: String,
    ) = fetch(url.replace(SITE, site)) { setRequestProperty("KeyID", key) }

    /** Anyone who sees a signed address can ask the same thing again, so it's never kept or logged. */
    private fun askTimetable(
        path: String,
        key: TimetableKey,
    ): Pair<Int, ByteArray?> {
        val asked = "$path${if ('?' in path) '&' else '?'}devid=${URLEncoder.encode(key.id, "UTF-8")}"
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key.secret.encodeToByteArray(), algorithm)) }
        val signature = mac.doFinal(asked.encodeToByteArray()).joinToString("") { "%02X".format(it) }
        return fetch("$timetableSite$asked&signature=$signature")
    }

    /** A refusal repeats the key in its headers, so nothing from one is kept or logged. */
    private fun fetch(
        url: String,
        prepare: HttpURLConnection.() -> Unit = {},
    ): Pair<Int, ByteArray?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT
            connection.readTimeout = READ
            connection.prepare()
            val status = connection.responseCode
            return status to if (status == HttpURLConnection.HTTP_OK) connection.inputStream.use { it.readBytes() } else null
        } finally {
            connection.disconnect()
        }
    }

    /** The feed of bus times is 14 times the size of the others. After a failure, answers shouldn't wait for it again at once. */
    private fun Heard.lasts(url: String) =
        when {
            feed == null -> FAILED
            url.endsWith("/bus/trip-updates") -> BUS
            url.startsWith(TIMETABLE_SITE) -> NOTICES
            else -> OTHER
        }

    private companion object {
        const val SITE = "https://api.opendata.transport.vic.gov.au/opendata/public-transport/gtfs/realtime/v1"
        const val TIMETABLE_SITE = "https://timetableapi.ptv.vic.gov.au"
        const val CONNECT = 3_000
        const val READ = 4_000
        const val OTHER = 25_000L
        const val BUS = 85_000L
        const val NOTICES = 300_000L
        const val FAILED = 15_000L
    }
}
