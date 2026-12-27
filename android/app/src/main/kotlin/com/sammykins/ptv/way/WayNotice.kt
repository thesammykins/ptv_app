package com.sammykins.ptv.way

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import com.sammykins.ptv.MainActivity
import com.sammykins.ptv.R
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.sign

const val CHANNEL = "way"

/** The step that the app shows, for the lock screen. Android 16 also draws the trip as a bar. It buzzes when it's [news]. */
fun wayNotice(
    context: Context,
    following: Following,
    now: Long,
    clock: Clock,
    news: Boolean,
): Notification {
    val trip = following.itinerary
    val step = following.stepAt(now, clock)
    val lines =
        listOfNotNull(
            step.line?.let { "${it.name} ${sign(step.toward)}" },
            step.brief.ifEmpty { null },
            step.then?.takeIf { step.soon },
            step.thenWarning?.takeIf { step.soon },
        )
    val open = { action: String -> PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE) }
    val stop = Intent(context, WayService::class.java).setAction(WayService.STOP)
    val notice =
        NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_way)
            .setContentTitle(step.todo)
            .setContentText(lines.joinToString("\n"))
            .setSubText(if (trip.bused == null) "${following.destination} ${clock.on(trip.arrive, now)}" else following.destination)
            .setContentIntent(open(MainActivity.WAY))
            .apply { if (following.ways(now).size > 1) addAction(0, "Other ways", open(MainActivity.WAYS)) }
            .addAction(0, "End trip", PendingIntent.getService(context, 0, stop, PendingIntent.FLAG_IMMUTABLE))
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setSilent(!news)
            .setShowWhen(false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && trip.stages.isNotEmpty()) {
        notice.setRequestPromotedOngoing(true).setStyle(trip.bar(now))
    } else {
        notice.setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
    }
    return notice.build()
}

private const val GREY = 0xFF8A919C.toInt()

private fun Itinerary.bar(now: Long): NotificationCompat.ProgressStyle {
    val all = stretches()
    val style = NotificationCompat.ProgressStyle().setStyledByProgress(false)
    for (stretch in all) style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(stretch.seconds.toInt()).setColor(stretch.line?.fill?.toArgb() ?: GREY))
    return style.setProgress((now - depart).coerceIn(0, all.sumOf { it.seconds }).toInt())
}
