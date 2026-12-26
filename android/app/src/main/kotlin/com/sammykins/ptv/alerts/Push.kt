package com.sammykins.ptv.alerts

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationManagerCompat
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.live.LiveKey
import com.sammykins.ptv.planner.Troubles
import com.sammykins.ptv.server.Letterbox
import com.sammykins.ptv.server.Server
import com.sammykins.ptv.server.Standing
import com.sammykins.ptv.ui.dayOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * Has the server send trouble through a push app, such as ntfy, which wakes this one within about a minute. The phone
 * goes on looking for itself every 15 minutes, so nothing is lost when a message is.
 */
class Push(
    private val context: Context,
    private val kept: LiveKey,
    private val server: Server,
    private val follows: Follows,
    private val watcher: Watcher,
    private val now: () -> Long,
) {
    @Serializable
    private data class State(
        /** Where messages go, once the push app has said. */
        val box: Letterbox? = null,
        /** Whether one has arrived there. */
        val works: Boolean = false,
        val told: Told? = null,
    )

    /** What a server has heard. It hears again the next day, in case it has stopped sending. */
    @Serializable
    private data class Told(
        val phone: String,
        val box: Letterbox,
        val lines: List<String>,
        val day: Long,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val turn = Mutex()
    private val state = MutableStateFlow(kept.current.value?.let { read<State>(it) } ?: State())

    /** Whether trouble arrives within a minute. */
    val on: StateFlow<Boolean> =
        combine(state, server.joined) { it, joined -> it.works && it.told?.phone == joined?.key && joined?.standing != Standing.Removed }
            .stateIn(scope, SharingStarted.Eagerly, false)

    init {
        scope.launch {
            combine(server.joined, snapshotFlow { follows.lines }) { joined, lines -> joined?.key to lines.map { it.line.id } }
                .distinctUntilChanged()
                .collect { tell() }
        }
    }

    /** The name of the app that can wake this one, or null when the rider hasn't one. */
    fun app(): String? {
        val apps = UnifiedPush.getDistributors(context)
        val app = UnifiedPush.getAckDistributor(context) ?: apps.singleOrNull() ?: return if (apps.isEmpty()) null else "a push app"
        val packages = context.packageManager
        return try {
            packages.getApplicationLabel(packages.getApplicationInfo(app, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** Asks the push app for somewhere to send messages. When there are several, Android has the rider choose. */
    fun start(activity: Activity) = UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { if (it) UnifiedPush.register(context) }

    fun stop() {
        UnifiedPush.unregister(context)
        move(null)
    }

    /** The push app has another place for messages, or none. */
    fun move(box: Letterbox?) {
        if (box != state.value.box) keep { it.copy(box = box, works = false) }
        scope.launch { tell() }
    }

    /** A message arrived. The first has no trouble in it, and shows that they do. */
    fun hear(message: ByteArray) {
        val troubles = read<Troubles>(message.decodeToString())?.troubles ?: return
        keep { it.copy(works = it.box != null) }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        for (alert in watcher.news(troubles)) {
            alert.show(context)
            follows.hear(alert.ids)
        }
    }

    /** Tells the server what has changed since it last heard. */
    suspend fun tell() =
        turn.withLock {
            val phone = server.joined.value?.key
            // Whoever leaves a server has no use for the push app, and one that's gone sends nothing.
            if (state.value.box != null && (phone == null || UnifiedPush.getAckDistributor(context) == null)) {
                UnifiedPush.unregister(context)
                keep { it.copy(box = null, works = false) }
            }
            val (box, _, told) = state.value
            when {
                phone == null -> keep { State() }
                box != null -> {
                    val news = Told(phone, box, follows.lines.map { it.line.id }, dayOf(now()).toEpochDay())
                    if (told?.phone != phone) keep { it.copy(works = false) }
                    if (news != told && server.alert(box, news.lines)) keep { it.copy(told = news) }
                }
                told != null -> if (told.phone != phone || server.alert(null, emptyList())) keep { it.copy(told = null) }
            }
        }

    private fun keep(how: (State) -> State) {
        val before = state.value
        state.update(how)
        if (state.value != before) kept.save(Json.encodeToString(state.value))
    }

    private inline fun <reified T> read(text: String): T? =
        try {
            json.decodeFromString<T>(text)
        } catch (_: SerializationException) {
            // Another version of the app or the server wrote it.
            null
        }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Hears from the push app, which starts this one when it has to. */
class PushNews : PushService() {
    private val push get() = (application as PtvApp).parts.push

    override fun onNewEndpoint(
        endpoint: PushEndpoint,
        instance: String,
    ) = push.move(endpoint.pubKeySet?.let { Letterbox(endpoint.url, it.pubKey, it.auth) })

    /** Only the server has the keys to lock a message, so one that isn't locked came from someone else. */
    override fun onMessage(
        message: PushMessage,
        instance: String,
    ) {
        if (message.decrypted) push.hear(message.content)
    }

    /** Whoever asked stops waiting by themselves. */
    override fun onRegistrationFailed(
        reason: FailedReason,
        instance: String,
    ) = Unit

    override fun onUnregistered(instance: String) = push.move(null)
}
