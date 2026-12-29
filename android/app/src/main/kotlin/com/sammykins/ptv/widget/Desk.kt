package com.sammykins.ptv.widget

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.location.Location
import android.net.ConnectivityManager
import android.os.PowerManager
import android.os.Process
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import androidx.core.os.BundleCompat
import com.sammykins.ptv.MainActivity
import com.sammykins.ptv.R
import com.sammykins.ptv.live.LiveFeeds
import com.sammykins.ptv.nearby.Whereabouts
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.PlannerException
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.timetable.Timetables
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.sqrt

/** What every widget needs. */
class Means(
    val context: Context,
    val timetables: Timetables,
    val feeds: LiveFeeds,
    val whereabouts: Whereabouts,
    val now: () -> Long,
) {
    val home: AppWidgetManager = AppWidgetManager.getInstance(context)

    /** Whether the home screen shows a widget. Android says so by allowing the location, which it doesn't while they're all out of sight. Without that nobody can tell. */
    val isSeen get() = !whereabouts.allowed || context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(AppOpsManager.OPSTR_COARSE_LOCATION, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

    /** Whether Android lets the app come back each minute, without which a countdown would stop at a wrong number. */
    val counts get() = !context.getSystemService(PowerManager::class.java).isPowerSaveMode && !context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
    val isFree get() = !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    /** What each widget was last told, by its ID and what that's about. */
    val told = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun screen(intent: Intent): PendingIntent = PendingIntent.getActivity(context, 0, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FIXED)

    /** Tells the widget with this [id] to do something. */
    fun tell(
        id: Int,
        action: String,
        what: String = "",
    ): PendingIntent = PendingIntent.getBroadcast(context, 0, Intent(context, NearWidget::class.java).setAction(action).setData("ptv://widget/$id/$what".toUri()), FIXED)

    /** Just the app. */
    val app get() = screen(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))

    companion object {
        const val FIXED = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

/** One question for PTV, and the widgets that show the answer. It keeps the last answer in a file called [name], because Android often stops the app. */
abstract class Desk<N : News>(
    protected val means: Means,
    name: String,
    private val kind: KSerializer<N>,
) {
    private val drawing = Mutex()
    private val kept = File(means.context.filesDir, "$name.json")
    protected var news: N? = null
        private set

    /** When the last question was, and what it was about. */
    private var asked = 0L
    private var about: Any? = null
    protected var asking = false
        private set

    /** Whether the timetable on this phone is of no use any more. */
    protected var ended = false
        private set

    abstract val ids: List<Int>

    /** What the rider wants to know about, which they can change. */
    protected abstract val subject: Any?

    /** Whether there is anything to ask yet. */
    protected abstract val isSet: Boolean

    /** Asks PTV, or gives null when nobody can say. */
    protected abstract suspend fun find(
        time: Long,
        pack: File,
    ): N?

    /** Whether [new] is about the same thing as [old]. */
    protected abstract fun isSame(
        old: N,
        new: N,
    ): Boolean

    /** The widget with this [id] in one of its sizes. */
    protected abstract fun view(
        id: Int,
        size: SizeF,
        sharpness: Float,
        time: Long,
        busy: Boolean,
    ): RemoteViews

    suspend fun open() {
        if (news == null) news = withContext(Dispatchers.IO) { read() }
    }

    fun close() {
        kept.delete()
    }

    fun isWorthAsking(
        time: Long,
        tapped: Boolean,
        woke: Boolean,
    ): Boolean {
        if (asking || !isSet) return false
        if (tapped || subject != about) return true
        if (abs(time - asked) < 120) return false
        val news = news ?: return true
        val (feeds, free) = means.feeds to means.isFree
        return when {
            news.isSpent(time) || isElsewhere(news) -> true
            // Someone who has just picked up their phone may be about to look, but that isn't worth their mobile data.
            !means.isSeen && !(woke && free) -> false
            feeds.hasLiveTimes && !news.live -> true
            news.here?.let { was -> means.whereabouts.last()?.let { it.metresTo(was) > MOVED } } == true -> true
            else -> news.age(time) >= if (free && feeds.hasLiveTimes) 300 else News.HOLD
        }
    }

    /** Whether the rider has asked about something else since this [news]. */
    protected open fun isElsewhere(news: N) = false

    suspend fun ask(
        time: Long,
        tapped: Boolean,
    ) {
        asked = time
        about = subject
        asking = true
        try {
            draw(time, busy = tapped || news?.let { it.isSpent(time) || isElsewhere(it) } != false)
            val pack = means.timetables.file()
            ended = pack == null
            // The rider can change what it's about before the answer is there.
            while (pack != null) {
                val found =
                    withContext(Dispatchers.IO) {
                        try {
                            find(means.now(), pack)
                        } catch (_: PlannerException) {
                            null
                        } catch (_: RefusedException) {
                            null
                        }
                    } ?: break
                keep(found)
                if (subject == about) break
                about = subject
            }
        } finally {
            asking = false
            draw(means.now())
        }
    }

    suspend fun keep(new: N) {
        // Without the internet, what PTV said a few minutes ago is better than the timetable.
        news?.let { if (!new.live && it.live && !it.isOld(new.at) && isSame(it, new)) return }
        news = new
        withContext(Dispatchers.IO) {
            try {
                kept.writeText(Json.encodeToString(kind, new))
            } catch (_: IOException) {
                // There's no room on the phone, so it asks again once Android has stopped the app.
            }
        }
    }

    private fun read(): N? =
        try {
            Json.decodeFromString(kind, kept.readText())
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            // Another version of the app wrote it.
            null
        }

    suspend fun draw(
        time: Long,
        busy: Boolean = false,
    ) = drawing.withLock {
        withContext(Dispatchers.Default) {
            for (id in ids) {
                val sizes = sizes(id)
                val sharpness = sharpness(sizes)
                means.home.updateAppWidget(id, RemoteViews(sizes.associateWith { view(id, it, sharpness, time, busy) }))
            }
        }
    }

    /** Whether to show clock times instead of counting down. */
    protected fun isStale(time: Long) = news?.isOld(time) == true || !means.counts

    /** Null when there's nothing to ask. */
    protected fun button(
        time: Long,
        busy: Boolean,
    ) = if (!isSet) null else if (busy) Easel.Button.Busy else if (news?.let { means.feeds.hasLiveTimes && (it.isOld(time) || !it.live) } == true) Easel.Button.Due else Easel.Button.Update

    /** Every size that the home screen may give it, in dp. A phone has one for each way up. */
    private fun sizes(id: Int): List<SizeF> {
        val options = means.home.getAppWidgetOptions(id)
        BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)?.takeIf { it.isNotEmpty() }?.let { return it }
        val side = { name: String, least: Int -> options.getInt(name).coerceAtLeast(least).toFloat() }
        return listOf(SizeF(side(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250), side(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)))
    }

    /** Android takes pictures of up to one and a half screens for each widget. */
    private fun sharpness(sizes: List<SizeF>): Float {
        val screen = means.context.resources.displayMetrics
        val whole = sizes.sumOf { (it.width * it.height).toDouble() } * screen.density * screen.density
        return sqrt(1.4 * screen.widthPixels * screen.heightPixels / whole).coerceAtMost(1.0).toFloat()
    }

    /** A picture with places to tap on it. Whatever isn't in a row or a button opens [behind]. Each of [buttons] is what it says and what it does. */
    protected fun <Row> show(
        id: Int,
        easel: Easel,
        drawn: Drawn<Row>,
        busy: Boolean,
        behind: PendingIntent,
        words: (Row) -> String,
        open: (Row) -> PendingIntent,
        buttons: List<Pair<String, PendingIntent>> = emptyList(),
    ) = RemoteViews(means.context.packageName, R.layout.widget).apply {
        setColorStateList(android.R.id.background, "setBackgroundTintList", ColorStateList.valueOf(easel.ground.toArgb()))
        setOnClickPendingIntent(android.R.id.background, behind)
        setImageViewBitmap(R.id.picture, drawn.picture)
        setViewPadding(R.id.rows, drawn.edge, drawn.top, drawn.edge, drawn.edge)
        removeAllViews(R.id.rows)
        for (row in drawn.rows) {
            addView(
                R.id.rows,
                RemoteViews(means.context.packageName, R.layout.widget_row).apply {
                    setContentDescription(R.id.row, words(row))
                    setOnClickPendingIntent(R.id.row, open(row))
                },
            )
        }
        for ((i, button) in listOf(R.id.first, R.id.second).withIndex()) {
            val at = drawn.buttons.getOrNull(i)
            setViewVisibility(button, if (at == null) View.GONE else View.VISIBLE)
            if (at == null) continue
            setViewLayoutMargin(button, RemoteViews.MARGIN_START, at.first.toFloat(), TypedValue.COMPLEX_UNIT_PX)
            setViewLayoutWidth(button, (at.last - at.first).toFloat(), TypedValue.COMPLEX_UNIT_PX)
            setContentDescription(button, buttons[i].first)
            setOnClickPendingIntent(button, buttons[i].second)
        }
        setViewVisibility(R.id.update, if (drawn.updates) View.VISIBLE else View.GONE)
        for ((spinner, on) in listOf(R.id.busy to drawn.rows.isNotEmpty(), R.id.waiting to drawn.rows.isEmpty())) {
            setViewVisibility(spinner, if (busy && on) View.VISIBLE else View.GONE)
            setColorStateList(spinner, "setIndeterminateTintList", ColorStateList.valueOf(easel.button.toArgb()))
        }
        setOnClickPendingIntent(R.id.update, means.tell(id, Widgets.UPDATE))
    }

    companion object {
        /** How far from where PTV was last asked about is somewhere else, in metres. */
        const val MOVED = 300f
    }
}

fun Here.metresTo(other: Here): Float = FloatArray(1).also { Location.distanceBetween(lat, lon, other.lat, other.lon, it) }[0]
