package com.sammykins.ptv.way

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.app.NotificationCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.sammykins.ptv.MainActivity
import com.sammykins.ptv.R
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.coat
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign

const val CHANNEL = "way"

/** The step that the app shows, for the lock screen. It buzzes when it's [news]. */
fun wayNotice(
    context: Context,
    following: Following,
    now: Long,
    clock: Clock,
    news: Boolean,
): Notification {
    val trip = following.itinerary
    val step = following.stepAt(now, clock)
    val stage = trip.stages.firstOrNull { now < it.arrive }
    val walk = (stage as? Stage.Walk)?.takeIf { now >= it.depart || step.line == null }
    val ride = if (walk == null) trip.rides.firstOrNull { now < it.arrive } else null
    val ahead = ride?.calls.orEmpty().filter { !it.passes && it.at > now }
    val stops = ahead.dropLast(1)
    // Android draws the points but can't label them. Keep the next stop and the gap in the text as well.
    val next = stops.firstOrNull()?.let { if (now < ride!!.depart) "From ${shortName(it.name)}" else "Next ${shortName(it.name)}" }
    val more = stops.size - DOTS
    val lines =
        listOfNotNull(
            step.line?.let { "${it.name} ${sign(step.toward)}" },
            step.brief.ifEmpty { null },
            next?.let { if (more > 0) "$it · $more more" else it },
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
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && (ride != null || walk != null)) {
        val style = NotificationCompat.ProgressStyle().setStyledByProgress(false)
        if (ride != null) {
            val line = ride.partAt(now).line
            val colour = line.fill.toArgb()
            val dots = minOf(stops.size, DOTS)
            val end = dots + if (more > 0) 2 else 1
            style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(end).setColor(colour))
            for (i in 1..dots) style.addProgressPoint(NotificationCompat.ProgressStyle.Point(i).setColor(colour))
            style.addProgressPoint(NotificationCompat.ProgressStyle.Point(end).setColor(colour))
            style.setProgressTrackerIcon(vehicle(line))
            style.setProgress(0)
        } else if (walk != null) {
            style.addProgressSegment(NotificationCompat.ProgressStyle.Segment((walk.arrive - walk.depart).toInt()))
            style.setProgress((now - walk.depart).coerceAtLeast(0).toInt())
        }
        notice.setRequestPromotedOngoing(true).setStyle(style)
    } else {
        notice.setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
    }
    return notice.build()
}

private const val DOTS = 3

/** The same filled vehicle as on the map. Notification trackers take bitmaps, not Compose vectors. */
private fun vehicle(line: Line): IconCompat {
    val bitmap = createBitmap(96, 96)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val canvas = Canvas(bitmap)
    paint.color = line.coat.toArgb()
    canvas.drawCircle(48f, 48f, 48f, paint)
    canvas.translate(12f, 12f)
    canvas.scale(3f, 3f)
    paint.color = line.coat.ink.toArgb()
    val glyph = Glyphs.of(line).root[0] as VectorPath
    val path = glyph.pathData.toPath().apply { fillType = glyph.pathFillType }
    canvas.drawPath(path.asAndroidPath(), paint)
    return IconCompat.createWithBitmap(bitmap)
}
