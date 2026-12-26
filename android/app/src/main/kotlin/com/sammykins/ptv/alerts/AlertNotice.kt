package com.sammykins.ptv.alerts

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sammykins.ptv.MainActivity
import com.sammykins.ptv.R
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.list
import com.sammykins.ptv.ui.word

private const val TROUBLE = "trouble"
private const val WORKS = "works"

/** Trouble buzzes, and works that PTV planned arrive in silence. The trip's own notice has the number 1. */
private const val NOTICE = 2

/** Letters that fit across a small phone. */
private const val TITLE = 40

@SuppressLint("MissingPermission") // No job runs without it.
fun Alert.show(context: Context) {
    val notices = NotificationManagerCompat.from(context)
    val channel =
        if (planned) {
            NotificationChannel(WORKS, context.getString(R.string.works_channel), NotificationManager.IMPORTANCE_LOW)
        } else {
            NotificationChannel(TROUBLE, context.getString(R.string.trouble_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(true)
            }
        }
    notices.createNotificationChannel(channel)
    notices.notify(ids.first(), NOTICE, notice(context, channel.id))
}

private fun Alert.notice(
    context: Context,
    channel: String,
): Notification {
    val line = lines.first().line
    val open =
        Intent(context, MainActivity::class.java)
            .setAction(MainActivity.LINE)
            // Android takes two that differ only in what they carry for the same one.
            .setData(Uri.fromParts("ptv", ids.first(), null))
            .putExtra(MainActivity.LINE_ID, line.id)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (planned) open.putExtra(MainActivity.SAID, arrayOf(said.title, said.text))
    val names = list(lines.map { it.line.spoken })
    // Android cuts a title off after one line, and never shows the rest.
    val fits = said.title.length <= TITLE
    val text = if (fits) said.text else listOf(said.title.removeSuffix("."), said.text).filter { it.isNotEmpty() }.joinToString(". ")
    return NotificationCompat
        .Builder(context, channel)
        .setSmallIcon(R.drawable.ic_way)
        .setSubText(names.takeIf { fits })
        .setContentTitle(if (fits) said.title else names)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setColor(line.fill.toArgb())
        .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(true)
        .build()
}

/** Such as `Belgrave`, or `Tram 86` where a number says too little by itself. */
private val Line.spoken get() = if (kind == Kind.Train || !name.first().isDigit()) name else "${kind.word().replaceFirstChar { it.uppercase() }} $name"
