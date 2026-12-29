package com.sammykins.ptv.live

import com.sammykins.ptv.server.Server
import com.sammykins.ptv.server.Standing
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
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
 * Transport Victoria's live feeds and PTV's Timetable API. The rider's [server] asks for them if there is one, and
 * otherwise the phone asks with the rider's own keys. Each feed changes every 30 seconds and allows about 24 questions a
 * minute. [clock] counts milliseconds.
 */
class LiveFeeds(
    private val server: Server,
    private val key: () -> String?,
    private val timetableKey: () -> TimetableKey?,
    private val clock: () -> Long,
    private val site: String = SITE,
    private val timetableSite: String = TIMETABLE_SITE,
) {
    private class Heard(
        val feed: ByteArray?,
        val until: Long,
    )

    private val heard = ConcurrentHashMap<String, Heard>()

    /** Until when to leave a site alone, because it said nothing. An answer takes several feeds, and would wait for each. */
    private val silent = ConcurrentHashMap<String, Long>()

    /**
     * The latest from this address, or null when it can't be had or the rider has no key for it. An address can end with
     * `?lines=` and the bus lines to hear about, but only a server can leave the others out. Waits for the internet.
     */
    fun latest(url: String): ByteArray? = find(url).also { if (it != null && "/trip-updates" in url) given.incrementAndGet() }

    private val given = AtomicInteger()

    /** How often a feed has said how services are running. */
    val times get() = given.get()

    private fun find(url: String): ByteArray? {
        val timetable = url.startsWith(TIMETABLE_SITE)
        val lasts = if (timetable) NOTICES else OTHER
        server.joined.value?.let { joined ->
            val path = if (timetable) "/v1/notices" else "/v1/live/" + url.removePrefix("$SITE/").replaceFirst('/', '-')
            kept("${joined.key} $path", lasts) { server.latest(path) }?.let { return it }
        }
        if (timetable) {
            val key = timetableKey() ?: return null
            return kept("$key $url", lasts) { answer(TIMETABLE_SITE) { askTimetable(url.removePrefix(TIMETABLE_SITE), key) } }
        }
        val key = key() ?: return null
        val whole = url.substringBefore(LINES)
        return kept("$key $whole", if (whole.endsWith("/bus/trip-updates")) BUS else lasts) { answer(SITE) { ask(whole, key) } }
    }

    /** What it said the last time, or what [ask] gives now. After a failure, answers shouldn't wait for it again at once. */
    private fun kept(
        name: String,
        lasts: Long,
        ask: () -> ByteArray?,
    ): ByteArray? {
        val now = clock()
        heard.values.removeIf { it.until <= now }
        heard[name]?.let { return it.feed }
        val feed = ask()
        heard[name] = Heard(feed, clock() + if (feed == null) FAILED else lasts)
        return feed
    }

    private fun answer(
        site: String,
        ask: () -> Pair<Int, ByteArray?>,
    ): ByteArray? {
        if (clock() < (silent[site] ?: 0)) return null
        return try {
            ask().takeIf { it.first == HttpURLConnection.HTTP_OK }?.second
        } catch (_: IOException) {
            silent[site] = clock() + FAILED
            null
        }
    }

    /** Whether the rider has a key for live times, or a server that does. */
    val hasLiveTimes get() = key() != null || server.joined.value?.let { it.live && it.standing != Standing.Removed } == true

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

    private companion object {
        const val SITE = "https://api.opendata.transport.vic.gov.au/opendata/public-transport/gtfs/realtime/v1"
        const val TIMETABLE_SITE = "https://timetableapi.ptv.vic.gov.au"
        const val CONNECT = 3_000
        const val READ = 4_000
        const val LINES = "?lines="
        const val OTHER = 25_000L

        /** The whole feed of bus times is 14 times the size of the others. */
        const val BUS = 85_000L
        const val NOTICES = 300_000L
        const val FAILED = 15_000L
    }
}
