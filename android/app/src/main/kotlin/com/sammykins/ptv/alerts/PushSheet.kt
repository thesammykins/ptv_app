package com.sammykins.ptv.alerts

import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.server.ServerSheet
import com.sammykins.ptv.server.WORDS
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.SideButtons
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.Type
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Turns sooner alerts on or off. They need a push app, so without one it offers ntfy. */
@Composable
fun PushSheet(
    push: Push,
    onDone: () -> Unit,
) {
    val was = remember { push.on.value }
    if (was) {
        ServerSheet(onDone) {
            Title("Alerts come within a minute", WORDS.padding(top = 24.dp, bottom = 14.dp))
            SideButtons(
                listOf(
                    "Check every 15 min instead" to {
                        push.stop()
                        onDone()
                    },
                ),
            )
        }
        return
    }
    var app by remember { mutableStateOf(push.app()) }
    var waiting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val activity = LocalActivity.current
    // The rider may come back from getting one.
    LaunchedEffect(Unit) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { app = push.app() } }
    LaunchedEffect(waiting) {
        if (!waiting) return@LaunchedEffect
        if (withTimeoutOrNull(PATIENCE) { push.on.first { it } } != null) return@LaunchedEffect onDone()
        push.stop()
        failed = true
        waiting = false
    }
    ServerSheet(onDone) {
        Title("${if (app == null) "Get ntfy" else "Use $app"} for sooner alerts", WORDS.padding(top = 24.dp))
        Text(if (app == null) "It’s a free app that wakes this one when the server has news." else "It wakes this app when the server has news.", WORDS.padding(top = 4.dp, bottom = 10.dp), style = Type.body)
        if (failed) Text("No answer from $app. Open it once, then try again.", WORDS.padding(bottom = 4.dp), MaterialTheme.colorScheme.error, style = Type.body)
        MainButton(if (waiting) "Waiting for $app" else if (app == null) "Get ntfy" else "Use $app", enabled = !waiting) {
            when {
                activity == null -> Unit
                app == null -> activity.startActivity(Intent(Intent.ACTION_VIEW, NTFY.toUri()))
                else -> {
                    failed = false
                    waiting = true
                    push.start(activity)
                }
            }
        }
        SideButtons(listOf("Not now" to onDone))
    }
}

/** Long enough for a push app to connect, and for the server to try a second and a third time. */
private const val PATIENCE = 30_000L

private const val NTFY = "https://play.google.com/store/apps/details?id=io.heckel.ntfy"
