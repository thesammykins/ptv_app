package com.sammykins.ptv.widget

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.location.Location
import android.net.ConnectivityManager
import android.os.PowerManager
import android.os.Process
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import androidx.core.os.BundleCompat
import com.sammykins.ptv.MainActivity
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.R
import com.sammykins.ptv.alerts.FollowedLine
import com.sammykins.ptv.live.LiveFeeds
import com.sammykins.ptv.nearby.Whereabouts
import com.sammykins.ptv.planner.Glance
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Near
import com.sammykins.ptv.planner.Nearby
import com.sammykins.ptv.planner.PlannerException
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.timetable.Timetables
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.sqrt

/** What leaves close by, on the home screen. */
class NearWidget : BroadcastReceiver() {
    /** Android's own reasons to call, such as a new size, all need the same as the next minute does. */
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val widgets = (context.applicationContext as PtvApp).parts.widgets
        val done = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                // Android gives this a minute, and stops the app after that.
                withTimeoutOrNull(MOST) { widgets.refresh(tapped = intent.action == Widgets.UPDATE, planned = intent.getLongExtra(Widgets.MINUTE, 0)) }
            } finally {
                done.finish()
            }
        }
    }

    private companion object {
        const val MOST = 40_000L
    }
}

/**
 * Keeps the widgets right. Each minute that the phone is awake they're drawn again from what PTV last said, and PTV is
 * asked for more only while the home screen shows them, because the times of every bus are most of a megabyte.
 */
class Widgets(
    private val context: Context,
    private val timetables: Timetables,
    private val feeds: LiveFeeds,
    private val whereabouts: Whereabouts,
    private val now: () -> Long,
) {
    private val home = AppWidgetManager.getInstance(context)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val drawing = Mutex()
    private val kept = File(context.filesDir, "near.json")
    private var news: News? = null

    /** When the last question was. */
    private var asked = 0L
    private var asking = false

    /** Whether the timetable on this phone is of no use any more. */
    private var ended = false

    private val ids get() = home.getAppWidgetIds(ComponentName(context, NearWidget::class.java))

    /** Takes what the app's first screen has just heard. */
    suspend fun hear(
        here: Here,
        near: Nearby,
    ) {
        if (ids.isEmpty()) return
        keep(News(now(), here, near, near.lines.isEmpty() || near.lines.any { line -> line.ways.any { way -> way.next.any { it.late != null } } }))
        draw(now())
    }

    /** Draws them as they are at the [planned] minute or now, and asks PTV if that's worth it or the rider [tapped] the button. */
    suspend fun refresh(
        tapped: Boolean,
        planned: Long,
    ) {
        if (ids.isEmpty()) return alarms.cancel(minute(0))
        val time = maxOf(now(), planned)
        waitForNext(time)
        if (news == null) news = withContext(Dispatchers.IO) { read() }
        val asks = !asking && whereabouts.allowed && (tapped || isWorthAsking(time, woke = planned > 0 && time - planned > 60))
        if (!asks) return draw(time)
        asked = time
        asking = true
        try {
            draw(time, busy = tapped || news?.isSpent(time) != false)
            ask()?.let { keep(it) }
        } finally {
            asking = false
            draw(now())
        }
    }

    /**
     * Android brings this with the clock's own tick, and while the phone sleeps it waits. It comes in battery saver too,
     * at most seven times an hour, and then nothing counts down.
     */
    private fun waitForNext(time: Long) {
        val next = if (counts) (time / 60 + 1) * 60 else time + 600
        // The tick mustn't come first, or this would wait for the one after.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC, next * 1_000 - 200, minute(next))
    }

    /** Whether Android lets the app come back each minute, without which a countdown would stop at a wrong number. */
    private val counts get() = !context.getSystemService(PowerManager::class.java).isPowerSaveMode && !context.getSystemService(ActivityManager::class.java).isBackgroundRestricted

    /** Whether the home screen shows them. Android says so by allowing the location, which it doesn't while they're out of sight. */
    private val isSeen get() = context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(AppOpsManager.OPSTR_COARSE_LOCATION, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

    private fun isWorthAsking(
        time: Long,
        woke: Boolean,
    ): Boolean {
        if (abs(time - asked) < 120) return false
        val news = news ?: return true
        val free = !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        return when {
            news.isSpent(time) -> true
            // Someone who has just picked up their phone may be about to look, but that isn't worth their mobile data.
            !isSeen && !(woke && free) -> false
            feeds.hasLiveTimes && !news.live -> true
            whereabouts.last()?.let { it.metresTo(news.here) > MOVED } == true -> true
            else -> news.age(time) >= if (free && feeds.hasLiveTimes) 300 else News.HOLD
        }
    }

    private suspend fun ask(): News? {
        val here = (if (isSeen) whereabouts.find() else null) ?: news?.here ?: return null
        val pack = timetables.file()
        ended = pack == null
        if (pack == null) return null
        return withContext(Dispatchers.IO) {
            var live = false
            val time = now()
            try {
                val near = Glance(pack) { url -> feeds.latest(url).also { if (it != null && "/trip-updates" in url) live = true } }.near(Near(here.lat, here.lon, time))
                News(time, here, near, live || near.lines.isEmpty())
            } catch (_: PlannerException) {
                null
            } catch (_: RefusedException) {
                null
            }
        }
    }

    private suspend fun keep(new: News) {
        // Without the internet, what PTV said a few minutes ago is better than the timetable.
        news?.let { if (!new.live && it.live && !it.isOld(new.at) && it.here.metresTo(new.here) < MOVED) return }
        news = new
        withContext(Dispatchers.IO) {
            try {
                kept.writeText(Json.encodeToString(new))
            } catch (_: IOException) {
                // There's no room on the phone, so it asks again once Android has stopped the app.
            }
        }
    }

    private fun read(): News? =
        try {
            Json.decodeFromString<News>(kept.readText())
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            // Another version of the app wrote it.
            null
        }

    private suspend fun draw(
        time: Long,
        busy: Boolean = false,
    ) = drawing.withLock {
        withContext(Dispatchers.Default) {
            val news = news?.let { if (it.isOld(time) || !counts) it.timetabled() else it }
            val words =
                when {
                    !whereabouts.allowed -> "Show lines near me"
                    ended && news?.isSpent(time) != false -> "The timetable has ended"
                    news == null && !asking -> "Your phone can’t find where you are"
                    else -> null
                }
            val button = if (busy) Easel.Button.Busy else if (news != null && feeds.hasLiveTimes && (news.isOld(time) || !news.live)) Easel.Button.Due else Easel.Button.Update
            for (id in ids) {
                val sizes = sizes(id)
                val easel = Easel(context, sharpness(sizes))
                home.updateAppWidget(id, RemoteViews(sizes.associateWith { view(easel, easel.near(it, news, time, words, button), time, busy) }))
            }
        }
    }

    /** Every size that the home screen may give it, in dp. A phone has one for each way up. */
    private fun sizes(id: Int): List<SizeF> {
        val options = home.getAppWidgetOptions(id)
        BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)?.takeIf { it.isNotEmpty() }?.let { return it }
        val side = { name: String, least: Int -> options.getInt(name).coerceAtLeast(least).toFloat() }
        return listOf(SizeF(side(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250), side(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)))
    }

    /** Android takes pictures of up to one and a half screens for each widget. */
    private fun sharpness(sizes: List<SizeF>): Float {
        val screen = context.resources.displayMetrics
        val whole = sizes.sumOf { (it.width * it.height).toDouble() } * screen.density * screen.density
        return sqrt(1.4 * screen.widthPixels * screen.heightPixels / whole).coerceAtMost(1.0).toFloat()
    }

    private fun view(
        easel: Easel,
        drawn: Drawn,
        time: Long,
        busy: Boolean,
    ) = RemoteViews(context.packageName, R.layout.widget).apply {
        setColorStateList(android.R.id.background, "setBackgroundTintList", ColorStateList.valueOf(easel.ground.toArgb()))
        setOnClickPendingIntent(android.R.id.background, screen(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)))
        setImageViewBitmap(R.id.picture, drawn.picture)
        setViewPadding(R.id.rows, drawn.edge, drawn.top, drawn.edge, drawn.edge)
        removeAllViews(R.id.rows)
        for (shown in drawn.rows) {
            addView(
                R.id.rows,
                RemoteViews(context.packageName, R.layout.widget_row).apply {
                    setContentDescription(R.id.row, easel.words(shown, time))
                    setOnClickPendingIntent(R.id.row, line(shown))
                },
            )
        }
        // Only a widget with room for a heading has the button.
        setViewVisibility(R.id.update, if (drawn.top > drawn.edge) View.VISIBLE else View.GONE)
        for ((spinner, on) in listOf(R.id.busy to drawn.rows.isNotEmpty(), R.id.waiting to drawn.rows.isEmpty())) {
            setViewVisibility(spinner, if (busy && on) View.VISIBLE else View.GONE)
            setColorStateList(spinner, "setIndeterminateTintList", ColorStateList.valueOf(easel.button.toArgb()))
        }
        setOnClickPendingIntent(R.id.update, PendingIntent.getBroadcast(context, 0, Intent(context, NearWidget::class.java).setAction(UPDATE), FIXED))
    }

    /** Opens the line in the app, which looks it up again: a ride from here means nothing there. */
    private fun line(shown: Shown): PendingIntent {
        val line = shown.near.line
        val direction = shown.way.direction
        return screen(
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.NEARBY)
                .setData("ptv://nearby?id=${line.id}&direction=$direction".toUri())
                .putExtra(MainActivity.LINE_ID, Json.encodeToString(FollowedLine(line, news?.here ?: Here(0.0, 0.0))))
                .putExtra(MainActivity.DIRECTION, direction),
        )
    }

    private fun screen(intent: Intent) = PendingIntent.getActivity(context, 0, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FIXED)

    private fun minute(at: Long) = PendingIntent.getBroadcast(context, 0, Intent(context, NearWidget::class.java).setAction(MINUTE).putExtra(MINUTE, at), FIXED)

    companion object {
        const val UPDATE = "com.sammykins.ptv.UPDATE"
        const val MINUTE = "com.sammykins.ptv.MINUTE"

        private const val FIXED = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        /** How far from where PTV was last asked about is somewhere else, in metres. */
        private const val MOVED = 300f
    }
}

private fun Here.metresTo(other: Here): Float = FloatArray(1).also { Location.distanceBetween(lat, lon, other.lat, other.lon, it) }[0]
