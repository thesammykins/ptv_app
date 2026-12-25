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
import android.text.format.DateFormat
import androidx.core.app.ServiceCompat
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.R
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

    /** The phone sleeps between glances, so the notice may be old when the screen turns on. */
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
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        registerReceiver(wake, IntentFilter(Intent.ACTION_SCREEN_ON))
        scope.launch { parts.follower.run() }
        scope.launch {
            parts.follower.current.collectLatest {
                if (it == null) return@collectLatest stopSelf()
                while (true) {
                    show()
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
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun show() {
        val following = parts.follower.current.value ?: return
        val notice = wayNotice(this, following, parts.now(), Clock(DateFormat.is24HourFormat(this)))
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTICE, notice, type)
    }

    companion object {
        const val STOP = "stop"
        private const val NOTICE = 1
        private const val EVERY = 10_000L
    }
}
