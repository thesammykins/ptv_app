package com.sammykins.ptv

import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.viewModels
import com.sammykins.ptv.alerts.FollowedLine
import com.sammykins.ptv.alerts.Said
import com.sammykins.ptv.alerts.WatchJob
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.saved.Label
import com.sammykins.ptv.server.Invitation
import com.sammykins.ptv.ui.Theme
import com.sammykins.ptv.way.WayService
import com.sammykins.ptv.widget.NearWidget
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class MainActivity : ComponentActivity() {
    private val askToNotify = registerForActivityResult(RequestPermission()) { watch(changed = true) }
    private val screens: Screens by viewModels()
    private val parts by lazy { (application as PtvApp).parts }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Android opens the app from its list of recent ones with the intent that it had before.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            if (intent.action == WAYS) screens.otherWays = true
            if (intent.action == LINE) openLine(intent)
            if (intent.action == NEARBY) openNearby(intent)
            if (intent.action == TRIP) openTrip(intent)
            if (intent.action == Intent.ACTION_VIEW) openLink(intent)
        }
        watch(changed = false)
        setContent { Theme { AppScreen(parts, screens, ::showOnLockScreen, ::mayNotify) } }
    }

    /** The rider tapped an alert, or the trip on the lock screen. A new activity shows the trip by itself. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == LINE) openLine(intent)
        if (intent.action == NEARBY) openNearby(intent)
        if (intent.action == TRIP) openTrip(intent)
        if (intent.action == Intent.ACTION_VIEW) openLink(intent)
        if (intent.action != WAY && intent.action != WAYS || parts.follower.current.value == null) return
        screens.otherWays = intent.action == WAYS
        screens.openWay()
    }

    /** A server invitation, or a line link from ntfy. A link can't follow a new line. */
    private fun openLink(intent: Intent) {
        val link = intent.dataString ?: return
        parts.follows.lines.find { link == "ptv://line?id=${it.line.id}" }?.let { return screens.openLine(it) }
        screens.invitation = Invitation.of(link) ?: return
    }

    private fun openLine(intent: Intent) {
        val followed = parts.follows.lines.find { it.line.id == intent.getStringExtra(LINE_ID) } ?: return
        screens.openLine(followed, intent.getStringArrayExtra(SAID)?.let { (title, text) -> Said(title, text) })
    }

    /** A line on the home screen's widget. */
    private fun openNearby(intent: Intent) {
        val line =
            try {
                Json.decodeFromString<FollowedLine>(intent.getStringExtra(LINE_ID) ?: return)
            } catch (_: SerializationException) {
                // Another version of the app drew the widget.
                return
            }
        screens.directions[line.line.id] = intent.getIntExtra(DIRECTION, 0)
        screens.openLine(line)
    }

    /** A trip to home or work on the widget, or a place that it needs. */
    private fun openTrip(intent: Intent) {
        val to = Label.entries.find { it.name == intent.getStringExtra(TO) } ?: return
        val place = parts.saved.places.find { it.label == to }?.place ?: return screens.show(Screen.Search(trips = null, save = to))
        val from =
            try {
                intent.getStringExtra(FROM)?.let { Json.decodeFromString<Place>(it) }
            } catch (_: SerializationException) {
                // Another version of the app drew the widget.
                null
            }
        screens.show(Screen.Trips(from, place, shown = intent.getStringExtra(SHOWN)))
    }

    /** Whoever goes back to the home screen may have changed what its widgets show. */
    override fun onStop() {
        super.onStop()
        sendBroadcast(Intent(this, NearWidget::class.java))
    }

    private fun watch(changed: Boolean) = WatchJob.schedule(this, parts.follows, parts.now(), changed)

    private fun mayNotify() {
        // Someone who said no once is asked no more.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !shouldShowRequestPermissionRationale(POST_NOTIFICATIONS)) askToNotify.launch(POST_NOTIFICATIONS)
    }

    private fun showOnLockScreen() {
        mayNotify()
        startService(Intent(this, WayService::class.java))
    }

    companion object {
        /** Shows a line that the rider follows, and what an alert [SAID] about it. */
        const val LINE = "com.sammykins.ptv.LINE"
        const val LINE_ID = "line"
        const val SAID = "said"

        /** Shows a line from a widget, facing the same [DIRECTION]. */
        const val NEARBY = "com.sammykins.ptv.NEARBY"
        const val DIRECTION = "direction"

        /** Shows trips from [FROM], or from where the rider is, with the one open that has the name in [SHOWN]. */
        const val TRIP = "com.sammykins.ptv.TRIP"
        const val TO = "to"
        const val FROM = "from"
        const val SHOWN = "shown"

        const val WAY = "com.sammykins.ptv.WAY"

        /** Shows the other ways to go as well. */
        const val WAYS = "com.sammykins.ptv.WAYS"
    }
}
