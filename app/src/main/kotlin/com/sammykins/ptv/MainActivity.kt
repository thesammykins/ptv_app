package com.sammykins.ptv

import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import com.sammykins.ptv.ui.Theme
import com.sammykins.ptv.way.WayService

class MainActivity : ComponentActivity() {
    private val askToNotify = registerForActivityResult(RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val parts = (application as PtvApp).parts
        setContent { Theme { AppScreen(parts, onGo = ::showOnLockScreen) } }
    }

    private fun showOnLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askToNotify.launch(POST_NOTIFICATIONS)
        startService(Intent(this, WayService::class.java))
    }
}
