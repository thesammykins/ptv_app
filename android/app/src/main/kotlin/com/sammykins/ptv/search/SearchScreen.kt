package com.sammykins.ptv.search

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.saved.icon
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.PlaceRow
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.field
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.stopName
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** What there is for what the rider typed. */
private sealed interface Hits {
    data object Looking : Hits

    data class Found(
        val places: List<Place>,
    ) : Hits

    data class None(
        val why: String,
    ) : Hits
}

/** How long the rider has stopped typing before an address is looked up. */
private const val PAUSE = 400L

private val GAPS = Regex("""[^\p{L}\p{N}]+""")

private fun String.words() = lowercase().split(GAPS).filter { it.isNotEmpty() }

/** Whether each word that the rider typed starts one of these. */
private fun String.fits(typed: String): Boolean {
    val words = words()
    return typed.words().all { start -> words.any { it.startsWith(start) } }
}

/** Text that no stop matches goes here when the rider pauses, and nothing else that they type leaves the phone. */
private suspend fun Addresses.look(text: String): Hits {
    delay(PAUSE)
    val found = find(text) ?: return Hits.None("No stop has that name, and addresses can’t be looked up now")
    return if (found.isEmpty()) Hits.None("No stop or address has that name") else Hits.Found(found)
}

/** Finds a place to go to or from. Saved places and the last few come first. */
@Composable
fun SearchScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    screen: Screen.Search,
) {
    val typed = rememberTextFieldState()
    var hits by remember { mutableStateOf<Hits>(Hits.Looking) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(planner) {
        snapshotFlow { typed.text.trim().toString() }.collectLatest { text ->
            val stops = if (text.isEmpty()) null else parts.timetables.ask(planner) { find(text, screens.here) }?.places
            if (stops?.isEmpty() == true) {
                // The last addresses stay for as long as they fit.
                val still = (hits as? Hits.Found)?.places.orEmpty().filter { it.spot != null && "${it.name} ${it.suburb}".fits(text) }
                hits = if (still.isEmpty()) Hits.Looking else Hits.Found(still)
                hits = parts.addresses.look(text)
            } else {
                hits = stops?.let(Hits::Found) ?: Hits.Looking
            }
        }
    }
    val choose = { place: Place? ->
        // A saved place already has its own row.
        if (place != null && parts.saved.find(place) == null) parts.recents.add(place)
        when {
            screen.trips != null -> {
                screens.back()
                screens.replace(screen.trips.copy(from = place))
            }
            place != null -> screens.replace(Screen.Trips(from = null, to = place))
        }
    }
    // The first screen's button seems to turn into the field.
    val grow = remember { Animatable(if (screen.trips == null) 1f else 0f) }
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(Unit) { grow.animateTo(0f, spring) }
    val text = typed.text.trim().toString()
    val to = screen.trips?.to
    val saved = parts.saved.places.filter { !it.place.isSame(to) && (text.isEmpty() || "${it.name} ${it.where}".fits(text)) }
    val recent = if (text.isEmpty()) parts.recents.places.filter { !it.isSame(to) && parts.saved.find(it) == null } else emptyList()
    val found = if (text.isEmpty()) emptyList() else (hits as? Hits.Found)?.places.orEmpty().filter { place -> saved.none { it.place.isSame(place) } }
    val here = text.isEmpty() && to != null
    val none = (hits as? Hits.None)?.takeIf { text.isNotEmpty() && saved.isEmpty() }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) {
            Field(
                typed,
                if (to == null) "Where to?" else "Where from?",
                Modifier.weight(1f).focusRequester(focus).graphicsLayer {
                    translationX = -48.dp.toPx() * grow.value
                    scaleX = 1 + 0.16f * grow.value
                },
            )
        }
        val count = (if (here) 1 else 0) + saved.size + recent.size + found.size
        val before = count - found.size - recent.size
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(SEAM)) {
            if (here) item { PlaceRow(Glyphs.Here, "Your location", "", Corners.down(0, count)) { choose(null) } }
            if (none != null) item { Text(none.why, Modifier.padding(12.dp), MaterialTheme.colorScheme.quiet, style = Type.body) }
            itemsIndexed(saved, key = { _, it -> it.place.key }) { i, it -> PlaceRow(it.label.icon, it.name, it.where, Corners.down(before - saved.size + i, count)) { choose(it.place) } }
            itemsIndexed(recent, key = { _, it -> it.key }) { i, it -> PlaceRow(Glyphs.Recent, stopName(it.name), it.suburb, Corners.down(before + i, count), "Recent") { choose(it) } }
            itemsIndexed(found, key = { _, it -> it.key }) { i, it -> PlaceRow(if (it.id.isEmpty()) Glyphs.Address else Glyphs.Stop, stopName(it.name), it.suburb, Corners.down(before + i, count)) { choose(it) } }
        }
    }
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
            Modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.field).heightIn(min = 56.dp).padding(horizontal = 20.dp),
            Alignment.CenterStart,
        ) {
            if (state.text.isEmpty()) Text(name, color = MaterialTheme.colorScheme.quiet, style = Type.field)
            field()
        }
    },
)
