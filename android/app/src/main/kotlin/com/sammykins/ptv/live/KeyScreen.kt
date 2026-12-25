package com.sammykins.ptv.live

import androidx.compose.foundation.layout.Column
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
import com.sammykins.ptv.Screens
import com.sammykins.ptv.search.Field
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PORTAL = "https://opendata.transport.vic.gov.au/"

/** Takes the rider's own key, and keeps it only if Transport Victoria does. */
@Composable
fun KeyScreen(
    parts: Parts,
    screens: Screens,
) {
    val typed = rememberTextFieldState()
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) { Title("Live times") }
        Field(typed, "Your Open Data key", Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), secret = true)
        problem?.let { Text(it, Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp), MaterialTheme.colorScheme.error, style = Type.body) }
        TextLink("Get a free key") { links.openUri(PORTAL) }
        Spacer(Modifier.weight(1f))
        MainButton(if (checking) "Checking" else "Save", enabled = !checking && typed.text.isNotBlank()) {
            val key = typed.text.trim().toString()
            checking = true
            problem = null
            scope.launch {
                when (withContext(Dispatchers.IO) { parts.feeds.check(key) }) {
                    LiveFeeds.Check.Works -> {
                        parts.key.save(key)
                        screens.back()
                    }
                    LiveFeeds.Check.Refused -> problem = "That key didn’t work"
                    LiveFeeds.Check.Offline -> problem = "Couldn’t reach Transport Victoria"
                }
                checking = false
            }
        }
    }
}
