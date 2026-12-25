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
import com.sammykins.ptv.ui.Theme
import com.sammykins.ptv.way.WayService

class MainActivity : ComponentActivity() {
    private val askToNotify = registerForActivityResult(RequestPermission()) {}
    private val screens: Screens by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val parts = (application as PtvApp).parts
        if (savedInstanceState == null && intent.action == WAYS) screens.otherWays = true
        setContent { Theme { AppScreen(parts, screens, ::showOnLockScreen) } }
    }

    /** The rider tapped the trip on the lock screen. A new activity shows it by itself. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != WAY && intent.action != WAYS || (application as PtvApp).parts.follower.current.value == null) return
        screens.otherWays = intent.action == WAYS
        screens.openWay()
    }

    private fun showOnLockScreen() {
        // Someone who said no once is asked no more.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !shouldShowRequestPermissionRationale(POST_NOTIFICATIONS)) askToNotify.launch(POST_NOTIFICATIONS)
        startService(Intent(this, WayService::class.java))
    }

    companion object {
        const val WAY = "com.sammykins.ptv.WAY"

        /** Shows the other ways to go as well. */
        const val WAYS = "com.sammykins.ptv.WAYS"
    }
}
