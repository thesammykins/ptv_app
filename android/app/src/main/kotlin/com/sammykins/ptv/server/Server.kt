package com.sammykins.ptv.server

import com.sammykins.ptv.live.LiveKey
import com.sammykins.ptv.timetable.Link
import com.sammykins.ptv.timetable.Loaded
import com.sammykins.ptv.timetable.MobileDataException
import com.sammykins.ptv.timetable.Published
import com.sammykins.ptv.timetable.ask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.util.zip.GZIPInputStream

/** The server that this phone has joined, with a [key] of its own. */
@Serializable
data class Joined(
    val host: String,
    val key: String,
    /** Whether it has a key for live times. */
    val live: Boolean = false,
    /** Whether it has one for notices about buses and V/Line. */
    val notices: Boolean = false,
    /** Whether it sends alerts to phones that have a push app. */
    val alerts: Boolean = false,
    val standing: Standing = Standing.Answers,
)

@Serializable
enum class Standing {
    @SerialName("answers")
    Answers,

    @SerialName("silent")
    Silent,

    /** Whoever runs it has taken this phone off its list. */
    @SerialName("removed")
    Removed,
}

/** Where a push app takes messages for this phone, and the keys to lock them with, as Web Push has them. */
@Serializable
data class Letterbox(
    val endpoint: String,
    val p256dh: String,
    val auth: String,
)

/** One more phone can join with this [link], which [qr] also holds: the squares of a QR code, row by row, 1 for dark. */
@Serializable
data class Invited(
    val link: String,
    val qr: String,
    val seconds: Long,
)

/**
 * Asks PTV for this phone, once the rider has joined one. The app works without a server, so whatever this one can't
 * answer is null, and then the phone asks PTV itself. [clock] counts milliseconds, and [site] is the address of a host.
 */
class Server(
    private val kept: LiveKey,
    private val clock: () -> Long,
    private val site: (String) -> String = { "https://$it" },
) {
    @Serializable
    private data class Joining(
        val code: String,
        val name: String,
    )

    @Serializable
    private data class Key(
        val key: String,
    )

    @Serializable
    private data class Offer(
        val live: Boolean,
        val notices: Boolean,
        val alerts: Boolean = false,
    )

    @Serializable
    private data class Alerts(
        val to: Letterbox,
        val lines: List<String>,
    )

    private class Said(
        val status: Int,
        val body: ByteArray,
    )

    enum class Answer { Joined, Spent, Unreachable }

    private val shown = MutableStateFlow(kept.current.value?.let { read<Joined>(it.encodeToByteArray()) })

    val joined: StateFlow<Joined?> = shown.asStateFlow()

    /** After it says nothing, answers shouldn't wait for it again at once. */
    @Volatile
    private var quietUntil = 0L

    /** What PTV said about [path], such as `/v1/notices`. Waits for the internet. */
    fun latest(path: String): ByteArray? {
        val me = shown.value?.takeIf { it.standing != Standing.Removed } ?: return null
        val began = clock()
        if (began < quietUntil) return null
        while (true) {
            val said = ask("GET", me, path)
            when (said?.status) {
                HttpURLConnection.HTTP_OK -> change(me) { it.copy(standing = Standing.Answers) }
                // It's asking PTV.
                HttpURLConnection.HTTP_ACCEPTED -> {
                    if (clock() - began > PATIENCE) return null
                    Thread.sleep(MOMENT)
                    continue
                }
                HttpURLConnection.HTTP_UNAUTHORIZED -> change(me) { it.copy(standing = Standing.Removed) }
                null -> isSilent(me)
            }
            return said?.takeIf { it.status == HttpURLConnection.HTTP_OK }?.body
        }
    }

    /** Asks what the server has, and whether it still knows this phone. */
    suspend fun check() {
        val me = shown.value ?: return
        withContext(Dispatchers.IO) {
            val said = ask("GET", me, "/v1/server")
            val offer = said?.takeIf { it.status == HttpURLConnection.HTTP_OK }?.let { read<Offer>(it.body) }
            when {
                offer != null -> {
                    quietUntil = 0
                    change(me) { it.copy(live = offer.live, notices = offer.notices, alerts = offer.alerts, standing = Standing.Answers) }
                }
                said?.status == HttpURLConnection.HTTP_UNAUTHORIZED -> change(me) { it.copy(standing = Standing.Removed) }
                else -> isSilent(me)
            }
        }
    }

    /** Joins with the name of this phone, and leaves the server that it had. An invitation works once, so this always finishes. */
    suspend fun join(
        invitation: Invitation,
        name: String,
    ): Answer =
        withContext(Dispatchers.IO + NonCancellable) {
            val said = send("POST", invitation.host, "/v1/phones", null, Json.encodeToString(Joining(invitation.code, name)))
            val key = said?.takeIf { it.status == HttpURLConnection.HTTP_OK }?.let { read<Key>(it.body) }
            when {
                key != null -> {
                    val before = shown.value
                    keep(Joined(invitation.host, key.key))
                    check()
                    if (before != null) ask("DELETE", before, "/v1/phones/me")
                    Answer.Joined
                }
                said?.status == HttpURLConnection.HTTP_GONE || said?.status == HttpURLConnection.HTTP_BAD_REQUEST -> Answer.Spent
                else -> Answer.Unreachable
            }
        }

    suspend fun invite(): Invited? {
        val me = shown.value ?: return null
        return withContext(Dispatchers.IO) { ask("POST", me, "/v1/invitations")?.takeIf { it.status == HttpURLConnection.HTTP_OK }?.let { read<Invited>(it.body) } }
    }

    /** Has the server send trouble on [lines] there, or stop when [to] is null. Says whether it will. */
    suspend fun alert(
        to: Letterbox?,
        lines: List<String>,
    ): Boolean {
        val me = shown.value?.takeIf { it.standing != Standing.Removed } ?: return false
        val said = withContext(Dispatchers.IO) { if (to == null) ask("DELETE", me, "/v1/phones/me/alerts") else ask("PUT", me, "/v1/phones/me/alerts", Json.encodeToString(Alerts(to, lines))) }
        if (said?.status == HttpURLConnection.HTTP_UNAUTHORIZED) change(me) { it.copy(standing = Standing.Removed) }
        return said?.status == HttpURLConnection.HTTP_NO_CONTENT
    }

    /** Leaves even when the server can't be told. */
    suspend fun leave() {
        val me = shown.value ?: return
        keep(null)
        withContext(Dispatchers.IO + NonCancellable) { ask("DELETE", me, "/v1/phones/me") }
    }

    /**
     * Puts the timetable that the server made in [to], and gives the `ETag` of the file of PTV's that it came from. When
     * that's one of those [known], it fetches nothing. When [link] isn't free, it stops with [MobileDataException] unless
     * the rider [allowed] it.
     */
    suspend fun timetable(
        format: Int,
        known: List<String>,
        link: Link,
        allowed: Loaded?,
        to: File,
        progress: (Loaded) -> Unit,
    ): String? {
        val me = shown.value?.takeIf { it.standing != Standing.Removed } ?: return null
        val question: HttpURLConnection.() -> Unit = {
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer ${me.key}")
            setRequestProperty("If-None-Match", known.first())
            // Android unzips by itself only when it was the one to ask, and then it can't say how much there is.
            setRequestProperty("Accept-Encoding", "gzip")
        }
        return try {
            link.ask("${site(me.host)}/v1/timetable/$format", question) { connection ->
                if (connection.responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) return@ask known.first()
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@ask null
                // A proxy may say that it has zipped the timetable another way.
                val etag = connection.getHeaderField("ETag")?.removePrefix("W/") ?: return@ask null
                if (etag in known) return@ask etag
                val bytes = connection.contentLengthLong
                if (bytes <= 0) return@ask null
                val loaded = Loaded(Published.Version(etag, bytes), 0, (bytes + MEGABYTE - 1) / MEGABYTE * MEGABYTE)
                if (!link.free && allowed?.version != loaded.version) throw MobileDataException(loaded)
                to.parentFile?.mkdirs()
                val arriving = Counted(connection.inputStream) { progress(loaded.copy(have = it)) }
                (if (connection.contentEncoding == "gzip") GZIPInputStream(arriving, CHUNK) else arriving).use { from -> to.outputStream().use(from::copyTo) }
                etag
            }
        } catch (asks: MobileDataException) {
            throw asks
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            null
        }
    }

    private class Counted(
        from: InputStream,
        private val arrived: (Long) -> Unit,
    ) : FilterInputStream(from) {
        private var have = 0L

        override fun read() = super.read().also { if (it >= 0) arrived(++have) }

        override fun read(
            to: ByteArray,
            at: Int,
            most: Int,
        ) = super.read(to, at, most).also {
            if (it > 0) {
                have += it
                arrived(have)
            }
        }
    }

    private fun isSilent(me: Joined) {
        quietUntil = clock() + REST
        change(me) { it.copy(standing = Standing.Silent) }
    }

    /** Changes what's known of the server, unless the rider has left it since. */
    @Synchronized
    private fun change(
        me: Joined,
        how: (Joined) -> Joined,
    ) {
        val now = shown.value ?: return
        if (now.key == me.key && how(now) != now) keep(how(now))
    }

    @Synchronized
    private fun keep(joined: Joined?) {
        kept.save(joined?.let(Json::encodeToString))
        shown.value = joined
    }

    private fun ask(
        method: String,
        me: Joined,
        path: String,
        body: String? = null,
    ) = send(method, me.host, path, me.key, body)

    /** Null when there's no answer, or something in the way gives its own. */
    private fun send(
        method: String,
        host: String,
        path: String,
        key: String?,
        body: String?,
    ): Said? =
        try {
            val connection = URL(site(host) + path).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = CONNECT
                connection.readTimeout = READ
                // A proxy that wants a password sends people to its own page.
                connection.instanceFollowRedirects = false
                if (key != null) connection.setRequestProperty("Authorization", "Bearer $key")
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.encodeToByteArray()) }
                }
                val status = connection.responseCode
                val foreign = connection.getHeaderField("WWW-Authenticate") != null || connection.contentType?.startsWith("text/html") == true || status in REDIRECTS
                if (foreign) null else Said(status, if (status == HttpURLConnection.HTTP_OK) connection.inputStream.use { it.readBytes() } else ByteArray(0))
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            null
        }

    private inline fun <reified T> read(text: ByteArray): T? = runCatching { json.decodeFromString<T>(text.decodeToString()) }.getOrNull()

    private companion object {
        const val CONNECT = 3_000
        const val READ = 4_000

        /** How long to wait while the server asks PTV, and between looks. */
        const val PATIENCE = 5_000L
        const val MOMENT = 250L
        const val REST = 30_000L
        const val CHUNK = 65_536
        const val MEGABYTE = 1_000_000L
        val REDIRECTS = 300..399
        val json = Json { ignoreUnknownKeys = true }
    }
}
