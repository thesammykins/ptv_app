package com.sammykins.ptv.way

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.text.format.DateFormat
import androidx.core.app.ServiceCompat
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.R
import com.sammykins.ptv.map.Spot
import com.sammykins.ptv.planner.Foot
import com.sammykins.ptv.planner.Rescue
import com.sammykins.ptv.planner.RideKey
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.voice.Cue
import com.sammykins.ptv.voice.Detail
import com.sammykins.ptv.voice.Narrator
import com.sammykins.ptv.voice.OUT
import com.sammykins.ptv.voice.Speech
import com.sammykins.ptv.voice.Voice
import com.sammykins.ptv.voice.cues
import com.sammykins.ptv.voice.hasHeadphones
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/** Keeps the trip on the lock screen until it ends or the rider stops it. */
class WayService : Service() {
    private val scope = MainScope()
    private val parts by lazy { (application as PtvApp).parts }

    private val power by lazy { getSystemService(PowerManager::class.java) }

    /** A phone in a pocket goes to sleep, and then nobody would hear that the trip has changed. */
    private val awake by lazy { power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ptv:trip").apply { setReferenceCounted(false) } }

    private val audio by lazy { getSystemService(AudioManager::class.java) }

    /** Null until there's something to say, because a voice takes room. */
    private var voice: Voice? = null
    private val narrator = Narrator()

    /** The walk whose turns the rider wants to hear, or null. */
    private val walk = MutableStateFlow<Stage.Walk?>(null)

    /** The last change that the rider has been told about. */
    private var told: Rescue? = null

    /** Whether they've set out on their first walk, as far as the app knows. */
    private var isOut = false

    /** Where the rider last heard that they have to get off. */
    private var toldStop: RideKey? = null

    /** The notice isn't kept up to date while nobody can see it, so it's old when the screen turns on. */
    private val wake =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) = show()
        }

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, getString(R.string.trip_channel), NotificationManager.IMPORTANCE_DEFAULT)
        channel.setSound(null, null)
        channel.enableVibration(true)
        getSystemService(NotificationManager::class.java).run {
            createNotificationChannel(channel)
            // Android never lets an app change whether a channel buzzes, so this one took the place of a silent one.
            deleteNotificationChannel("trip")
        }
        scope.launch {
            combine(parts.follower.current, parts.speech.said) { trip, usual -> trip?.let { it to (it.speech ?: usual ?: Speech()) } }.collectLatest { now ->
                val (trip, speech) = now ?: return@collectLatest
                if (!speech.isHeard(audio.hasHeadphones)) voice?.stop()
                while (true) {
                    val heard = speech.isHeard(audio.hasHeadphones)
                    walk.value = if (heard && speech.detail == Detail.Turns) trip.itinerary.walkAt(parts.now()) else null
                    if (heard) say(trip.cues(parts.now(), Clock(DateFormat.is24HourFormat(this@WayService)), isOut), speech.detail)
                    delay(EVERY)
                }
            }
        }
        scope.launch {
            walk.distinctUntilChangedBy { it?.foot }.collectLatest { turns(it?.foot ?: return@collectLatest) }
        }
        registerReceiver(wake, IntentFilter(Intent.ACTION_SCREEN_ON))
        scope.launch { parts.follower.run { if (power.isInteractive) SEEN else UNSEEN } }
        scope.launch {
            parts.follower.current.collectLatest {
                if (it == null) return@collectLatest stopSelf()
                while (true) {
                    awake.acquire(AWAKE)
                    val news = isNews(it)
                    if (power.isInteractive || news) show(it, news)
                    delay(EVERY)
                }
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == STOP) parts.follower.stop() else show()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(wake)
        awake.release()
        voice?.close()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun show() {
        val following = parts.follower.current.value ?: return
        show(following, isNews(following))
    }

    /** Whether the trip has changed or the rider's stop is close. It says so once for each. */
    private fun isNews(following: Following): Boolean {
        val now = parts.now()
        val change = following.switch?.rescue
        val stop = following.ending(now)?.keys?.last()
        val news = (change != null && change !== told) || (stop != null && stop != toldStop)
        told = change
        // PTV can guess wrong about a bus. When the stop turns out to be a while away, it's worth saying again.
        toldStop = stop ?: toldStop?.takeIf { last -> following.itinerary.rides.any { it.keys.last() == last && it.arrive - now in 1..<AGAIN } }
        return news
    }

    private fun show(
        following: Following,
        news: Boolean,
    ) {
        val notice = wayNotice(this, following, parts.now(), Clock(DateFormat.is24HourFormat(this)), news)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val turns = (following.speech ?: parts.speech.said.value)?.detail == Detail.Turns && parts.whereabouts.allowed
        try {
            // Only with this does Android say where the rider is while the phone is locked.
            if (turns) return ServiceCompat.startForeground(this, NOTICE, notice, type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (_: SecurityException) {
            // It has to start with the app open.
        }
        ServiceCompat.startForeground(this, NOTICE, notice, type)
    }

    /** Says what the rider needs to hear now and hasn't heard yet. */
    private fun say(
        cues: List<Cue>,
        detail: Detail,
    ) {
        val new = narrator.next(cues, parts.now(), detail).ifEmpty { return }
        val voice = voice ?: Voice(this).also { voice = it }
        new.forEach { voice.say(it.text) }
    }

    /** Says each turn of a walk as the rider comes to it. A guess from the time would send them the wrong way, so this goes by where they are. */
    private suspend fun turns(foot: Foot) {
        isOut = false
        while (!parts.whereabouts.allowed || foot !in parts.streets.paths(listOf(foot), EVERY)) delay(EVERY)
        val path = parts.streets.paths(listOf(foot), EVERY).getValue(foot)
        parts.whereabouts.follow().collect { here ->
            val gone = path.place(Spot(here))?.first ?: return@collect
            isOut = gone >= OUT
            say(path.cues(gone, walk.value ?: return@collect), Detail.Turns)
        }
    }

    /** The walk that they're on, or that they could already have set out on. */
    private fun Itinerary.walkAt(now: Long) = (stages.firstOrNull { now < it.arrive } as? Stage.Walk)?.takeIf { now > it.depart - EARLY }

    companion object {
        const val STOP = "stop"
        private const val NOTICE = 1
        private const val EVERY = 10_000L

        /** How long before it's time to leave someone may set out, in seconds. */
        private const val EARLY = 300L

        /** How far off a stop has to be, in seconds, to say again that it's close. */
        private const val AGAIN = 240L

        /** How long the phone may stay awake if this stops asking. */
        private const val AWAKE = 60_000L

        /** How often to ask how the trip is running, with the screen on and off. */
        private const val SEEN = 30_000L
        private const val UNSEEN = 60_000L
    }
}
