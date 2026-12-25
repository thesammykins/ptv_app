package com.sammykins.ptv

import android.app.Application
import android.os.SystemClock
import com.sammykins.ptv.live.LiveFeeds
import com.sammykins.ptv.live.LiveKey
import com.sammykins.ptv.live.SealedLiveKey
import com.sammykins.ptv.nearby.PhoneWhereabouts
import com.sammykins.ptv.nearby.Whereabouts
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.search.Recents
import com.sammykins.ptv.timetable.Timetables
import com.sammykins.ptv.ui.Melbourne
import com.sammykins.ptv.way.Follower
import java.io.File
import java.time.LocalDate

class PtvApp : Application() {
    /** Made when first needed, which is always on the main thread. */
    val parts by lazy(LazyThreadSafetyMode.NONE) { Parts.of(this) }
}

/** Everything that outlives a screen. */
class Parts(
    val key: LiveKey,
    val feeds: LiveFeeds,
    val timetables: Timetables,
    val whereabouts: Whereabouts,
    val follower: Follower,
    val recents: Recents,
    /** Unix time. */
    val now: () -> Long,
) {
    companion object {
        fun of(app: Application): Parts {
            val key = SealedLiveKey(app)
            val feeds = LiveFeeds(key.current::value, SystemClock::elapsedRealtime)
            val now = { System.currentTimeMillis() / 1000 }
            val timetables =
                Timetables(File(app.filesDir, "timetable"), Timetables.NEWEST, { LocalDate.now(Melbourne) }) { Planner(it, feeds::latest) }
            return Parts(key, feeds, timetables, PhoneWhereabouts(app), Follower(timetables, now), Recents(app), now)
        }
    }
}
