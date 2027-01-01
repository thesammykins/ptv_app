package com.sammykins.ptv

import android.app.Application
import android.os.SystemClock
import com.sammykins.ptv.alerts.Follows
import com.sammykins.ptv.alerts.Push
import com.sammykins.ptv.alerts.WatchJob
import com.sammykins.ptv.alerts.Watcher
import com.sammykins.ptv.live.LiveFeeds
import com.sammykins.ptv.live.LiveKey
import com.sammykins.ptv.live.SealedLiveKey
import com.sammykins.ptv.live.TimetableKey
import com.sammykins.ptv.map.Compass
import com.sammykins.ptv.map.Tiles
import com.sammykins.ptv.nearby.PhoneWhereabouts
import com.sammykins.ptv.nearby.Whereabouts
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.saved.Saved
import com.sammykins.ptv.search.Addresses
import com.sammykins.ptv.search.PhoneAddresses
import com.sammykins.ptv.search.Recents
import com.sammykins.ptv.server.Server
import com.sammykins.ptv.settings.StepFree
import com.sammykins.ptv.timetable.PhoneInternet
import com.sammykins.ptv.timetable.Published
import com.sammykins.ptv.timetable.Timetables
import com.sammykins.ptv.timetable.UpdateJob
import com.sammykins.ptv.ui.Melbourne
import com.sammykins.ptv.voice.SpeechChoice
import com.sammykins.ptv.walk.Streets
import com.sammykins.ptv.way.Follower
import com.sammykins.ptv.widget.Means
import com.sammykins.ptv.widget.Widgets
import java.io.File
import java.time.LocalDate

class PtvApp : Application() {
    /** Made when first needed, which is always on the main thread. */
    val parts by lazy(LazyThreadSafetyMode.NONE) { Parts.of(this) }

    override fun onCreate() {
        super.onCreate()
        UpdateJob.schedule(this)
    }
}

/** Everything that outlives a screen. */
class Parts(
    /** For live times, and notices about trains and trams. */
    val key: LiveKey,
    /** For notices about buses and V/Line. */
    val timetableKey: LiveKey,
    val server: Server,
    val feeds: LiveFeeds,
    val timetables: Timetables,
    val whereabouts: Whereabouts,
    val recents: Recents,
    val saved: Saved,
    val follows: Follows,
    val watcher: Watcher,
    val push: Push,
    val widgets: Widgets,
    val addresses: Addresses,
    val tiles: Tiles,
    val streets: Streets,
    val speech: SpeechChoice,
    val compass: Compass,
    /** Unix time. */
    val now: () -> Long,
    val stepFree: StepFree,
) {
    val follower = Follower(timetables, streets, now) { stepFree.enabled.value }

    companion object {
        fun of(app: Application): Parts {
            val key = SealedLiveKey(app, "key")
            val timetableKey = SealedLiveKey(app, "timetable")
            val server = Server(SealedLiveKey(app, "server"), SystemClock::elapsedRealtime)
            val feeds = LiveFeeds(server, key.current::value, { timetableKey.current.value?.let(TimetableKey::of) }, SystemClock::elapsedRealtime)
            val now = { System.currentTimeMillis() / 1000 }
            val folder = File(app.filesDir, "timetable")
            val timetables =
                Timetables(folder, Published(folder, Published.PTV), server, app.assets::open, { LocalDate.now(Melbourne) }, PhoneInternet(app)) { Planner(it, feeds::latest) { server.joined.value != null } }
            val follows = Follows(app) { WatchJob.schedule(app, it, now(), changed = true) }
            val watcher = Watcher(follows, timetables, now)
            val whereabouts = PhoneWhereabouts(app)
            val push = Push(app, SealedLiveKey(app, "push"), server, follows, watcher, now)
            val saved = Saved(app)
            val tiles = Tiles(File(app.cacheDir, "map"))
            val streets = Streets(tiles)
            val stepFree = StepFree(app)
            val widgets = Widgets(Means(app, timetables, feeds, whereabouts, now), saved, streets) { stepFree.enabled.value }
            return Parts(key, timetableKey, server, feeds, timetables, whereabouts, Recents(app), saved, follows, watcher, push, widgets, PhoneAddresses(app), tiles, streets, SpeechChoice(app), Compass(app), now, stepFree)
        }
    }
}
