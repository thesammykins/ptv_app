package com.sammykins.ptv.widget

import android.app.PendingIntent
import android.content.Intent
import android.util.SizeF
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.core.net.toUri
import com.sammykins.ptv.MainActivity
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Plan
import com.sammykins.ptv.planner.Trips
import com.sammykins.ptv.saved.Label
import com.sammykins.ptv.saved.Saved
import com.sammykins.ptv.trips.ACCESS_UNKNOWN
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.walk.Streets
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File

/** Where the rider said to go, and where they were. */
@Serializable
private data class Chosen(
    val to: Label,
    val spot: Here?,
)

/** Trips to home or work, in the widget with this [id]. */
class TripDesk(
    means: Means,
    private val id: Int,
    private val saved: Saved,
    private val streets: Streets,
    private val stepFree: () -> Boolean,
) : Desk<TripNews>(means, "trip-$id", TripNews.serializer()) {
    override val ids = listOf(id)
    private var chosen = means.told.getString("$id", null)?.let(::read)

    private fun place(label: Label): Place? = saved.places.find { it.label == label }?.place

    /** Where the rider was, as far as anyone knows without looking. */
    private val here get() = means.whereabouts.last() ?: news?.here

    /** Someone at home is going to work, and someone at work is going home, until they say otherwise. In between it's wherever they last went. */
    val to: Label
        get() {
            val here = here
            val said = chosen
            if (said != null && (here == null || said.spot == null || here.metresTo(said.spot) < THERE)) return said.to
            val at = Label.entries.firstOrNull { label -> place(label)?.let { here?.metresTo(it.where) }?.let { it < THERE } == true }
            return at?.other ?: said?.to ?: Label.entries.firstOrNull { place(it) != null } ?: Label.Home
        }

    fun choose(to: Label) {
        chosen = Chosen(to, here)
        means.told.edit { putString("$id", Json.encodeToString(chosen)) }
    }

    override val subject get() = Label.entries.map(::place) to stepFree()
    override val isSet get() = place(to) != null && (means.whereabouts.allowed || place(to.other) != null)

    override fun isElsewhere(news: TripNews) = news.stepFree != stepFree() || Label.entries.any { news.ways[it]?.to != place(it) }

    override fun isSame(
        old: TripNews,
        new: TripNews,
    ) = !new.stepFree && !isElsewhere(old) && (old.here == null || new.here == null || old.here.metresTo(new.here) < MOVED)

    /** From where the rider is, or from the other place when they're as good as there already or nobody knows where they are. */
    override suspend fun find(
        time: Long,
        pack: File,
    ): TripNews? {
        val here = (if (means.isSeen) means.whereabouts.find() else null) ?: here
        val stepFree = stepFree()
        val before = means.feeds.times
        val ways =
            means.timetables.glance {
                Label.entries
                    .mapNotNull { label ->
                        val to = place(label) ?: return@mapNotNull null
                        val from = if (here == null || here.metresTo(to.where) < THERE) place(label.other) ?: return@mapNotNull label to TripsTo(to, null, Trips(emptyList())) else null
                        val plan = Plan(from = from?.id.orEmpty(), here = if (from == null) here else from.spot, to = to.id, there = to.spot, leave = time, now = time, stepFree = stepFree)
                        label to TripsTo(to, from, streets.settled(PATIENCE, { said: Trips -> (said.trips + listOfNotNull(said.bused?.first)).flatMap { it.feet } }) { plan(plan.copy(walked = it)) })
                    }.toMap()
            } ?: return null
        return TripNews(time, here, ways, means.feeds.times > before || ways.values.all { it.trips.trips.isEmpty() }, stepFree)
    }

    override fun view(
        id: Int,
        size: SizeF,
        sharpness: Float,
        time: Long,
        busy: Boolean,
    ): RemoteViews = TripEasel(means.context, sharpness).let { easel ->
        val to = to
        val stepFree = stepFree()
        val cached = news
        val news = cached?.takeIf { it.stepFree == stepFree }?.ways?.get(to)?.takeIf { it.to == place(to) }?.let { if (isStale(time)) it.timetabled() else it }
        val unknown = news?.trips?.unknown.takeIf { stepFree }.orEmpty()
        val missing = if (place(to) == null) to else if (!isSet) to.other else null
        val trips = news?.ahead(time, stepFree).orEmpty()
        val words =
            when {
                missing != null -> "Set ${missing.name.lowercase()}"
                unknown.isNotEmpty() -> ACCESS_UNKNOWN
                ended && trips.isEmpty() -> ENDED
                cached?.stepFree != stepFree && (stepFree || cached != null) -> "Open Connie to plan a trip"
                news == null && !asking -> "Your phone can’t find where you are"
                news != null && news.trips.far.isNotEmpty() -> "No stop is within a 30 minute walk"
                stepFree && news?.trips?.unknown == null && (news?.trips?.trips.orEmpty().isNotEmpty() || news?.trips?.bused != null) -> "Couldn’t check step-free access"
                stepFree && news != null && trips.isEmpty() -> "No step-free trips found"
                news != null && news.trips.trips.isEmpty() && trips.isEmpty() -> "Nothing goes there soon"
                else -> null
            }
        val drawn = easel.draw(size, to, trips, time, words, button(time, busy))
        val behind = when {
            missing != null -> open(missing, null, null)
            unknown.isNotEmpty() || stepFree -> open(to, news?.from ?: place(to.other).takeIf { !means.whereabouts.allowed }, null)
            else -> means.app
        }
        val change = { label: Label -> label.name to means.tell(id, Widgets.GO, label.name) }
        val buttons = if (drawn.buttons.size == 1) listOf("${to.name}, change to ${to.other.name}" to change(to.other).second) else Label.entries.map(change)
        show(id, easel, drawn, busy, behind, { easel.words(it, to, time) }, { open(to, news?.from, it) }, buttons).apply {
            setContentDescription(android.R.id.background, unknown.takeIf { it.isNotEmpty() }?.let { "$ACCESS_UNKNOWN — $it Open Connie to check this trip." })
        }
    }

    /** Opens the trips in the app with this one open, which plans them again, or saves the place [to] first. */
    private fun open(
        to: Label,
        from: Place?,
        trip: Itinerary?,
    ): PendingIntent =
        means.screen(
            Intent(means.context, MainActivity::class.java)
                .setAction(MainActivity.TRIP)
                .setData("ptv://trip/${to.name}/${listOf(from?.key, trip?.name).hashCode()}".toUri())
                .putExtra(MainActivity.TO, to.name)
                .putExtra(MainActivity.FROM, from?.let { Json.encodeToString(it) })
                .putExtra(MainActivity.SHOWN, trip?.name),
        )

    private fun read(text: String): Chosen? =
        try {
            Json.decodeFromString<Chosen>(text)
        } catch (_: SerializationException) {
            // Another version of the app wrote it.
            null
        }

    private companion object {
        /** As good as there, in metres. */
        const val THERE = 500f

        /** How long to wait for the map that says how long each walk really is, in milliseconds. */
        const val PATIENCE = 4_000L
    }
}

private val Label.other get() = if (this == Label.Home) Label.Work else Label.Home

private val Place.where get() = Here(lat, lon)
