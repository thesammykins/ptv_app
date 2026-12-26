package com.sammykins.ptv.way

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.text.format.DateFormat
import androidx.core.app.ServiceCompat
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.R
import com.sammykins.ptv.planner.Rescue
import com.sammykins.ptv.planner.RideKey
import com.sammykins.ptv.ui.Clock
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Keeps the trip on the lock screen until it ends or the rider stops it. */
class WayService : Service() {
    private val scope = MainScope()
    private val parts by lazy { (application as PtvApp).parts }

    private val power by lazy { getSystemService(PowerManager::class.java) }

    /** A phone in a pocket goes to sleep, and then nobody would hear that the trip has changed. */
    private val awake by lazy { power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ptv:trip").apply { setReferenceCounted(false) } }

    /** The last change that the rider has been told about. */
    private var told: Rescue? = null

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
        ServiceCompat.startForeground(this, NOTICE, notice, type)
    }

    companion object {
        const val STOP = "stop"
        private const val NOTICE = 1
        private const val EVERY = 10_000L

        /** How far off a stop has to be, in seconds, to say again that it's close. */
        private const val AGAIN = 240L

        /** How long the phone may stay awake if this stops asking. */
        private const val AWAKE = 60_000L

        /** How often to ask how the trip is running, with the screen on and off. */
        private const val SEEN = 30_000L
        private const val UNSEEN = 60_000L
    }
}
