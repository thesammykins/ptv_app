package com.sammykins.ptv.live

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.search.Field
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.SideButtons
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PORTAL = "https://opendata.transport.vic.gov.au/"
private const val TIMETABLE_PORTAL = "https://www.vic.gov.au/public-transport-timetable-api"

/** Takes one of the rider's own keys, and keeps it only if it works. A key that's here already can be removed. */
@Composable
fun KeyScreen(
    parts: Parts,
    screens: Screens,
    screen: Screen.Key,
) {
    val live = screen.key == Screen.Key.For.LiveTimes
    val key = if (live) parts.key else parts.timetableKey
    // As it was when the screen opened, or the screen would change on its way out.
    val saved = remember { key.current.value != null }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) { Title(if (live) "Live times" else "Bus and V/Line notices") }
        when {
            saved -> {
                Text("Key saved", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = Type.body)
                Spacer(Modifier.weight(1f))
                SideButtons(
                    listOf(
                        "Remove key" to {
                            key.save(null)
                            screens.back()
                        },
                    ),
                )
            }
            live -> Entry(listOf("Your Open Data key"), PORTAL, "That key didn’t work", { parts.feeds.check(it.single()) }) {
                key.save(it.single())
                screens.back()
            }
            else -> Entry(listOf("Your developer ID", "Your Timetable API key"), TIMETABLE_PORTAL, "That ID and key didn’t work", { (id, secret) -> parts.feeds.check(TimetableKey(id, secret)) }) { (id, secret) ->
                key.save(TimetableKey(id, secret).toString())
                screens.back()
            }
        }
    }
}

/** A field for each of [names], the last of them secret, and a button that saves what [check] says works. */
@Composable
private fun ColumnScope.Entry(
    names: List<String>,
    portal: String,
    refused: String,
    check: (List<String>) -> LiveFeeds.Check,
    onWorks: (List<String>) -> Unit,
) {
    val fields = names.map { rememberTextFieldState() }
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fields.forEachIndexed { i, it -> Field(it, names[i], Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), secret = i == names.lastIndex) }
    problem?.let { Text(it, Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp), MaterialTheme.colorScheme.error, style = Type.body) }
    TextLink("Get a free key", Modifier.padding(top = 8.dp)) { links.openUri(portal) }
    Spacer(Modifier.weight(1f))
    MainButton(if (checking) "Checking" else "Save", enabled = !checking && fields.all { it.text.isNotBlank() }) {
        val typed = fields.map { it.text.trim().toString() }
        checking = true
        problem = null
        scope.launch {
            when (withContext(Dispatchers.IO) { check(typed) }) {
                LiveFeeds.Check.Works -> onWorks(typed)
                LiveFeeds.Check.Refused -> problem = refused
                LiveFeeds.Check.Offline -> problem = "Couldn’t reach Transport Victoria"
            }
            checking = false
        }
    }
}
