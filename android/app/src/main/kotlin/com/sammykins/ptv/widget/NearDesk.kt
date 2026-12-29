package com.sammykins.ptv.widget

import android.content.Intent
import android.util.SizeF
import androidx.core.net.toUri
import com.sammykins.ptv.MainActivity
import com.sammykins.ptv.alerts.FollowedLine
import com.sammykins.ptv.planner.Glance
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Near
import com.sammykins.ptv.planner.Nearby
import kotlinx.serialization.json.Json
import java.io.File

/** What leaves close by. Every widget of this kind shows the same. */
class NearDesk(
    means: Means,
) : Desk<NearNews>(means, "near", NearNews.serializer()) {
    override var ids = emptyList<Int>()
    override val subject get() = null
    override val isSet get() = means.whereabouts.allowed

    override fun isSame(
        old: NearNews,
        new: NearNews,
    ) = old.here.metresTo(new.here) < MOVED

    override suspend fun find(
        time: Long,
        pack: File,
    ): NearNews? {
        val here = (if (means.isSeen) means.whereabouts.find() else null) ?: news?.here ?: return null
        val before = means.feeds.times
        val near = Glance(pack, means.feeds::latest).near(Near(here.lat, here.lon, time))
        return NearNews(time, here, near, means.feeds.times > before || near.lines.isEmpty())
    }

    /** Takes what the app's first screen has just heard. */
    suspend fun hear(
        time: Long,
        here: Here,
        near: Nearby,
    ) {
        keep(NearNews(time, here, near, near.lines.isEmpty() || near.lines.any { line -> line.ways.any { way -> way.next.any { it.late != null } } }))
        draw(time)
    }

    override fun view(
        id: Int,
        size: SizeF,
        sharpness: Float,
        time: Long,
        busy: Boolean,
    ) = NearEasel(means.context, sharpness).let { easel ->
        val news = news?.let { if (isStale(time)) it.timetabled() else it }
        val words =
            when {
                !means.whereabouts.allowed -> "Show lines near me"
                ended && news?.isSpent(time) != false -> ENDED
                news == null && !asking -> "Your phone can’t find where you are"
                else -> null
            }
        val drawn = easel.draw(size, news, time, words, button(time, busy))
        show(id, easel, drawn, busy, means.app, { easel.words(it, time) }, { means.line(it, news?.here ?: Here(0.0, 0.0)) })
    }
}

const val ENDED = "The timetable has ended"

/** Opens a line in the app, which looks it up again from this [spot]: a ride from here means nothing there. */
fun Means.line(
    shown: Shown,
    spot: Here,
) = shown.near.line.let { line ->
    val direction = shown.way.direction
    screen(
        Intent(context, MainActivity::class.java)
            .setAction(MainActivity.NEARBY)
            .setData("ptv://nearby?id=${line.id}&direction=$direction".toUri())
            .putExtra(MainActivity.LINE_ID, Json.encodeToString(FollowedLine(line, spot)))
            .putExtra(MainActivity.DIRECTION, direction),
    )
}
