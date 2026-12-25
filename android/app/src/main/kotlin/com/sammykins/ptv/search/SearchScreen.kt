package com.sammykins.ptv.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.stopName
import kotlinx.coroutines.flow.collectLatest

/** Finds a stop or station as the rider types. */
@Composable
fun SearchScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    screen: Screen.Search,
) {
    val typed = rememberTextFieldState()
    var found by remember { mutableStateOf<List<Place>?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(planner) {
        snapshotFlow { typed.text.trim().toString() }.collectLatest { text ->
            found = if (text.isEmpty()) null else parts.timetables.ask(planner) { find(text, screens.here) }?.places
        }
    }
    val choose = { place: Place? ->
        when {
            screen.trips != null -> {
                screens.back()
                screens.replace(screen.trips.copy(from = place))
            }
            place != null -> screens.replace(Screen.Trips(from = null, to = place))
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) { Field(typed, if (screen.trips == null) "Where to?" else "Where from?", Modifier.weight(1f).focusRequester(focus)) }
        LazyColumn(Modifier.fillMaxSize()) {
            if (screen.trips != null && typed.text.isBlank()) item { Hit("Your location", "") { choose(null) } }
            val places = found
            if (places?.isEmpty() == true) item { Text("No stop with that name", Modifier.padding(16.dp), MaterialTheme.colorScheme.quiet, style = Type.body) }
            items(places.orEmpty(), key = { it.id }) { Hit(stopName(it.name), it.suburb) { choose(it) } }
        }
    }
}

@Composable
private fun Hit(
    name: String,
    suburb: String,
    onClick: () -> Unit,
) = Column(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
    Text(name, style = Type.body)
    if (suburb.isNotEmpty()) Text(suburb, color = MaterialTheme.colorScheme.quiet, style = Type.small)
}

/** A rounded text field whose name shows until something is typed. */
@Composable
fun Field(
    state: TextFieldState,
    name: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
) = BasicTextField(
    state,
    modifier.semantics { contentDescription = name },
    lineLimits = TextFieldLineLimits.SingleLine,
    textStyle = Type.field.copy(color = MaterialTheme.colorScheme.onBackground),
    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    outputTransformation = if (secret) { { replace(0, length, "•".repeat(length)) } } else null,
    decorator = { field ->
        Box(
            Modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).heightIn(min = 48.dp).padding(horizontal = 20.dp),
            Alignment.CenterStart,
        ) {
            if (state.text.isEmpty()) Text(name, color = MaterialTheme.colorScheme.quiet, style = Type.field)
            field()
        }
    },
)
