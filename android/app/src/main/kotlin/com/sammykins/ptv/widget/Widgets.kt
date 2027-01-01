package com.sammykins.ptv.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Nearby
import com.sammykins.ptv.saved.Label
import com.sammykins.ptv.saved.Saved
import com.sammykins.ptv.walk.Streets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Something on the home screen. Android's own reasons to call, such as a new size, all need the same as the next minute does. */
sealed class Widget : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val widgets = (context.applicationContext as PtvApp).parts.widgets
        val done = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                // Android gives this a minute, and stops the app after that.
                withTimeoutOrNull(MOST) { widgets.hear(intent) }
            } finally {
                done.finish()
            }
        }
    }

    private companion object {
        const val MOST = 40_000L
    }
}

/** What leaves close by. */
class NearWidget : Widget()

/** One line that the rider picked. */
class LineWidget : Widget()

/** When to leave for home or work. */
class TripWidget : Widget()

/**
 * Keeps the widgets right. Each minute that the phone is awake they're drawn again from what PTV last said, and PTV is
 * asked for more only while the home screen shows them, because the times of every bus are most of a megabyte.
 */
class Widgets(
    private val means: Means,
    private val saved: Saved,
    private val streets: Streets,
    private val stepFree: () -> Boolean,
) {
    private val alarms = means.context.getSystemService(AlarmManager::class.java)
    private val near = NearDesk(means)
    private val lines = mutableMapOf<Int, LineDesk>()
    private val trips = mutableMapOf<Int, TripDesk>()

    /** Those with a widget on the home screen now. */
    private fun desks(): List<Desk<*>> {
        near.ids = ids(NearWidget::class.java)
        return listOfNotNull(near.takeIf { it.ids.isNotEmpty() }) + ids(LineWidget::class.java).map(::line) + tripDesks()
    }

    private fun tripDesks() = ids(TripWidget::class.java).map { id -> trips.getOrPut(id) { TripDesk(means, id, saved, streets, stepFree) } }

    /** Redraw on a preference change without asking PTV while the widget is out of sight. */
    fun redrawTrips() {
        CoroutineScope(Dispatchers.Main).launch {
            for (desk in tripDesks()) {
                desk.open()
                desk.draw(means.now())
            }
        }
    }

    private fun ids(kind: Class<out Widget>) = means.home.getAppWidgetIds(ComponentName(means.context, kind)).toList()

    private fun line(id: Int) = lines.getOrPut(id) { LineDesk(means, id) }

    /** Takes what the app's first screen has just heard. */
    suspend fun hear(
        here: Here,
        new: Nearby,
    ) {
        if (near in desks()) near.hear(means.now(), here, new)
    }

    /** Does what a tap, the clock or Android asks for. */
    suspend fun hear(intent: Intent) {
        val id = intent.data?.pathSegments?.firstOrNull()?.toIntOrNull()
        desks()
        when (intent.action) {
            AppWidgetManager.ACTION_APPWIDGET_DELETED -> return forget(intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0))
            UPDATE -> return refresh(tapped = id)
            TURN -> lines[id ?: 0]?.run {
                open()
                turn()
            }
            GO -> trips[id ?: 0]?.choose(Label.valueOf(intent.data?.lastPathSegment ?: return))
        }
        refresh(planned = intent.getLongExtra(MINUTE, 0))
    }

    /** Shows this line in the widget with this [id] from now on. */
    fun pick(
        id: Int,
        pick: Pick,
    ) = line(id).pick(pick)

    fun picked(id: Int): Pick? = line(id).pick

    private fun forget(id: Int) {
        listOfNotNull(lines.remove(id), trips.remove(id)).forEach { it.close() }
        means.told.edit { remove("$id") }
    }

    /** Draws them as they are at the [planned] minute or now, and asks PTV if that's worth it or the rider [tapped] the button on this one. */
    suspend fun refresh(
        tapped: Int? = null,
        planned: Long = 0,
    ) {
        val desks = desks()
        if (desks.isEmpty()) return alarms.cancel(minute(0))
        val time = maxOf(means.now(), planned)
        waitForNext(time)
        for (desk in desks) desk.open()
        val ask = desks.filter { it.isWorthAsking(time, tapped in it.ids, woke = planned > 0 && time - planned > 60) }
        for (desk in desks - ask.take(1)) desk.draw(time)
        // One at a time, because each opens a timetable.
        for (desk in ask) desk.ask(time, tapped in desk.ids)
    }

    /**
     * Android brings this with the clock's own tick, and while the phone sleeps it waits. It comes in battery saver too,
     * at most seven times an hour, and then nothing counts down.
     */
    private fun waitForNext(time: Long) {
        val next = if (means.counts) (time / 60 + 1) * 60 else time + 600
        // The tick mustn't come first, or this would wait for the one after.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC, next * 1_000 - 200, minute(next))
    }

    private fun minute(at: Long) = PendingIntent.getBroadcast(means.context, 0, Intent(means.context, NearWidget::class.java).setAction(MINUTE).putExtra(MINUTE, at), Means.FIXED)

    companion object {
        const val UPDATE = "com.sammykins.ptv.UPDATE"
        const val TURN = "com.sammykins.ptv.TURN"

        /** Changes where trips go, to what the address ends with. */
        const val GO = "com.sammykins.ptv.GO"
        const val MINUTE = "com.sammykins.ptv.MINUTE"
    }
}
