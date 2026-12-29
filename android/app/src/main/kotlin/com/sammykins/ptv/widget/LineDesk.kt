package com.sammykins.ptv.widget

import android.content.Intent
import android.util.SizeF
import androidx.core.content.edit
import androidx.core.net.toUri
import com.sammykins.ptv.alerts.FollowedLine
import com.sammykins.ptv.planner.Glance
import com.sammykins.ptv.planner.Line
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File

/** The line that a widget shows, from the stop closest to where the rider picked it, and which way. */
@Serializable
data class Pick(
    val line: FollowedLine,
    val direction: Int,
)

/** One line, in the widget with this [id]. */
class LineDesk(
    means: Means,
    private val id: Int,
) : Desk<LineNews>(means, "line-$id", LineNews.serializer()) {
    override val ids = listOf(id)

    /** Null until the rider has picked one. */
    var pick: Pick? = means.told.getString("$id", null)?.let(::read)
        private set

    override val subject get() = pick?.line
    override val isSet get() = pick != null

    fun pick(new: Pick) {
        pick = new
        means.told.edit { putString("$id", Json.encodeToString(new)) }
    }

    /** Shows the other way. */
    fun turn() {
        val near = news?.near ?: return
        pick?.let { pick(it.copy(direction = near.turned(near.way(it.direction)).direction)) }
    }

    override fun isElsewhere(news: LineNews) = news.near.line.id != pick?.line?.line?.id

    override fun isSame(
        old: LineNews,
        new: LineNews,
    ) = old.near.line.id == new.near.line.id

    override suspend fun find(
        time: Long,
        pack: File,
    ): LineNews? {
        val (line, spot) = pick?.line ?: return null
        val before = means.feeds.times
        val near = Glance(pack, means.feeds::latest).line(line.id, spot, time)
        return LineNews(time, near, means.feeds.times > before || near.ways.isEmpty())
    }

    override fun view(
        id: Int,
        size: SizeF,
        sharpness: Float,
        time: Long,
        busy: Boolean,
    ) = LineEasel(means.context, sharpness, pick?.line?.line ?: NOTHING).let { easel ->
        val pick = pick
        val news = news?.takeIf { !isElsewhere(it) }?.let { if (isStale(time)) it.timetabled() else it }
        val words =
            when {
                pick == null -> "Pick a line"
                ended && news?.isSpent(time) != false -> ENDED
                news == null && !asking -> "Nothing leaves here soon"
                else -> null
            }
        val drawn = easel.draw(size, news?.near, pick?.direction ?: 0, time, words, button(time, busy))
        val behind = if (pick == null) means.screen(Intent(means.context, PickActivity::class.java).setData("ptv://widget/$id/pick".toUri()).putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)) else means.app
        show(id, easel, drawn, busy, behind, { easel.words(it, time) }, { means.line(it, pick?.line?.spot ?: return@show means.app) }, listOf("Turn around" to means.tell(id, Widgets.TURN)))
    }

    private fun read(text: String): Pick? =
        try {
            Json.decodeFromString<Pick>(text)
        } catch (_: SerializationException) {
            // Another version of the app wrote it.
            null
        }

    private companion object {
        /** In place of a line, for its colour. */
        val NOTHING = Line("", "", com.sammykins.ptv.planner.Kind.Train, trains = "", live = false)
    }
}
