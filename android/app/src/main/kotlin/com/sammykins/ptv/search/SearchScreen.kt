package com.sammykins.ptv.search

import android.location.Location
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.sammykins.ptv.nearby.FIND
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Matches
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.saved.icon
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.PlaceRow
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.arrives
import com.sammykins.ptv.ui.field
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.stopName
import com.sammykins.ptv.ui.travels
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** An answer, and the text that it's an answer to. */
private data class Said<T>(
    val text: String,
    val answer: T,
)

/** How long the rider has stopped typing before an address is looked up. */
private const val PAUSE = 400L

private val GAPS = Regex("""[^\p{L}\p{N}]+""")

private fun String.words() = lowercase().split(GAPS).filter { it.isNotEmpty() }

/** How PTV and riders shorten the ends of streets. */
private val SHORT =
    mapOf("st" to "street", "rd" to "road", "av" to "avenue", "ave" to "avenue", "dr" to "drive", "pde" to "parade", "hwy" to "highway", "cr" to "crescent", "cres" to "crescent", "ct" to "court", "pl" to "place", "ln" to "lane", "bvd" to "boulevard", "gr" to "grove", "tce" to "terrace", "cl" to "close", "fwy" to "freeway", "sq" to "square")

/** Whether each word that the rider typed starts one of these. */
private fun String.fits(typed: String): Boolean {
    val words = words()
    return typed.words().all { start -> words.any { it.startsWith(start) || (SHORT[it] ?: it).startsWith(SHORT[start] ?: start) } }
}

private fun Place.fits(typed: String) = "$name $suburb".fits(typed)

private fun Here.metresTo(place: Place) = FloatArray(1).also { Location.distanceBetween(lat, lon, place.lat, place.lon, it) }[0]

/** Such as `300 m` or `4 km`. */
private fun distance(metres: Float) = if (metres < 950) "${(metres / 100).roundToInt().coerceAtLeast(1) * 100} m" else "${(metres / 1_000).roundToInt()} km"

/** Finds a place to go to or from. Saved places and the last few come first, and then stops and addresses alike, the nearest first. */
@Composable
fun SearchScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    screen: Screen.Search,
) {
    val typed = rememberTextFieldState()
    var stops by remember { mutableStateOf<Said<Matches>?>(null) }
    // Null inside when nothing can look them up now.
    var addresses by remember { mutableStateOf<Said<List<Place>?>?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(planner) {
        snapshotFlow { typed.text.trim().toString() }.collectLatest { text ->
            if (text.isEmpty()) return@collectLatest
            val found = parts.timetables.ask(planner) { find(text, screens.here) } ?: return@collectLatest
            stops = Said(text, found)
            // A letter or two could be anything.
            if (found.places.isNotEmpty() && text.length < 3) return@collectLatest
            delay(PAUSE)
            addresses = Said(text, parts.addresses.find(text))
        }
    }
    val choose = { place: Place? ->
        // A saved place already has its own row.
        if (place != null && parts.saved.find(place) == null) parts.recents.add(place)
        when {
            screen.trips != null -> {
                screens.back()
                screens.replace(if (screen.from) screen.trips.copy(from = place) else screen.trips.copy(to = place))
            }
            place != null -> {
                if (screen.save != null) parts.saved.save(place, screen.save)
                screens.replace(Screen.Trips(from = null, to = place))
            }
        }
    }
    val text = typed.text.trim().toString()
    val other = if (screen.from) screen.trips?.to else screen.trips?.from
    val saved = parts.saved.places.filter { !it.place.isSame(other) && (text.isEmpty() || "${it.name} ${it.where}".fits(text)) }
    val recent = if (text.isEmpty()) parts.recents.places.filter { !it.isSame(other) && parts.saved.find(it) == null } else emptyList()
    val found = if (text.isEmpty()) emptyList() else found(text, stops?.answer, addresses, screens.here).filter { place -> !place.isSame(other) && saved.none { it.place.isSame(place) } }
    val here = text.isEmpty() && other != null
    val looked = text.isNotEmpty() && stops?.text == text && addresses?.text == text
    // A list stays at its first row when others go in above it, and hides them. Asking as the rows change, before they're laid out, is the only time that it listens.
    val list = rememberLazyListState()
    DisposableEffect(text, stops) {
        list.requestScrollToItem(0)
        onDispose {}
    }
    DisposableEffect(addresses) {
        if (!list.canScrollBackward) list.requestScrollToItem(0)
        onDispose {}
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) {
            Field(
                typed,
                if (screen.from) "Where from?" else screen.save?.let { "Where’s ${it.name.lowercase()}?" } ?: "Where to?",
                // The first screen's dock turns into it.
                Modifier.weight(1f).travels(FIND, null).focusRequester(focus),
            )
        }
        val count = (if (here) 1 else 0) + saved.size + recent.size + found.size
        val before = count - found.size - recent.size
        LazyColumn(Modifier.fillMaxSize().arrives(1), list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(SEAM)) {
            if (here) item { PlaceRow(Glyphs.Here, "Your location", "", Corners.down(0, count)) { choose(null) } }
            if (looked && count == 0) item { Text(if (addresses?.answer == null) "No stop has that name, and addresses can’t be looked up now" else "No stop or address has that name", Modifier.padding(12.dp), MaterialTheme.colorScheme.quiet, style = Type.body) }
            itemsIndexed(saved, key = { _, it -> it.place.key }) { i, it -> PlaceRow(it.label.icon, it.name, it.where, Corners.down(before - saved.size + i, count)) { choose(it.place) } }
            itemsIndexed(recent, key = { _, it -> it.key }) { i, it -> PlaceRow(Glyphs.Recent, stopName(it.name), it.suburb, Corners.down(before + i, count), "Recent") { choose(it) } }
            itemsIndexed(found, key = { _, it -> it.key }) { i, it -> PlaceRow(if (it.id.isEmpty()) Glyphs.Address else Glyphs.Stop, stopName(it.name), it.suburb, Corners.down(before + i, count), away = screens.here?.metresTo(it)?.let(::distance)) { choose(it) } }
        }
    }
}

/** The stops and addresses that fit. The last addresses stay for as long as they do. The phone also suggests some that don't, and they come last. */
private fun found(
    text: String,
    stops: Matches?,
    addresses: Said<List<Place>?>?,
    here: Here?,
): List<Place> {
    val known = stops?.places.orEmpty()
    val (fit, others) = addresses?.answer.orEmpty().partition { it.fits(text) }
    val first = if (stops?.sure == true) known else emptyList()
    val near = (known.drop(first.size) + fit).sortedBy { here?.metresTo(it) ?: 0f }
    return first + near + if (addresses?.text == text) others else emptyList()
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
