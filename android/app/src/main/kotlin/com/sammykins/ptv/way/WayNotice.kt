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
import com.sammykins.ptv.ui.sign

const val CHANNEL = "trip"

/** The step that the app shows, for the lock screen. Android 16 also draws the trip as a bar. */
fun wayNotice(
    context: Context,
    following: Following,
    now: Long,
    clock: Clock,
): Notification {
    val trip = following.itinerary
    val step = trip.stepAt(now, following.destination, clock)
    val lines =
        listOfNotNull(
            step.line?.let { "${it.name} ${sign(step.toward)}" },
            listOfNotNull(step.detail.ifEmpty { null }, step.warning).joinToString(". ").ifEmpty { null },
            step.then?.takeIf { step.soon },
            step.thenWarning?.takeIf { step.soon },
        )
    val open = Intent(context, MainActivity::class.java).setAction(MainActivity.WAY).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val stop = Intent(context, WayService::class.java).setAction(WayService.STOP)
    val notice =
        NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_way)
            .setContentTitle(step.todo)
            .setContentText(lines.joinToString("\n"))
            .setSubText("${following.destination} ${clock.time(trip.arrive)}")
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, "End trip", PendingIntent.getService(context, 0, stop, PendingIntent.FLAG_IMMUTABLE))
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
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
    for (stretch in all) style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(stretch.seconds.toInt()).setColor(stretch.colour?.toArgb() ?: GREY))
    return style.setProgress((now - depart).coerceIn(0, all.sumOf { it.seconds }).toInt())
}
