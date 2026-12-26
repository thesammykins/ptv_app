package com.sammykins.ptv.timetable

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.SideButtons
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.dayAndMonth
import com.sammykins.ptv.ui.quiet

/** While there is no timetable, nothing else can work. Only [onAllow] lets the next one use the rider's mobile data. */
@Composable
fun TimetableScreen(
    timetable: Timetable,
    onAllow: (Loaded?) -> Unit,
    onRetry: () -> Unit,
) = Column(Modifier.fillMaxSize(), Arrangement.Center) {
    when (timetable) {
        is Timetable.Downloading -> {
            val loaded = timetable.loaded
            Heading("Getting the timetable")
            Progress(loaded)
            // Once it's all here, there's nothing left to stop.
            if (loaded != null && !timetable.free && loaded.have < loaded.most) {
                Text("${loaded.have.megabytes} of ${loaded.most.megabytes} MB", SIDES.padding(top = 10.dp, bottom = 10.dp), MaterialTheme.colorScheme.quiet, style = Type.body)
                SideButtons(listOf("Stop" to { onAllow(null) }))
            }
        }
        is Timetable.Ended -> {
            val loaded = timetable.loaded
            val context = LocalContext.current
            Heading("The timetable ended on ${dayAndMonth(timetable.day)}")
            if (loaded != null) {
                if (loaded.have > 0) Progress(loaded)
                // Each has room below it, which is too much between two that belong together.
                Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy((-14).dp)) {
                    MainButton("Use up to ${loaded.most.megabytes - loaded.have.megabytes} MB of mobile data") { onAllow(loaded) }
                    SideButtons(listOf("Connect to Wi-Fi" to { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) }))
                }
            }
        }
        is Timetable.Offline -> {
            Heading("Connect to the internet to get the timetable")
            if (timetable.loaded != null) Progress(timetable.loaded)
        }
        is Timetable.Missing -> {
            Heading(if (timetable.why == Timetable.Why.Unanswered) "The timetable didn’t arrive" else "The timetable didn’t open")
            MainButton("Try again", onClick = onRetry)
        }
        Timetable.Opening, is Timetable.Ready -> Unit
    }
}

@Composable
private fun Heading(text: String) = Text(text, SIDES, style = Type.title.copy(lineBreak = LineBreak.Heading))

@Composable
private fun Progress(loaded: Loaded?) =
    LinearProgressIndicator({ if (loaded == null) 0f else loaded.have.toFloat() / loaded.most }, SIDES.padding(top = 20.dp), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondaryContainer)

private val SIDES = Modifier.fillMaxWidth().padding(horizontal = 24.dp)

private val Long.megabytes get() = this / 1_000_000
