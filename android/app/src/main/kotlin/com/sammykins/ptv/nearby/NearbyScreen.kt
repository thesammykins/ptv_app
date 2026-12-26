package com.sammykins.ptv.nearby

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.planner.Due
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Near
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.planner.Notice
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.Way
import com.sammykins.ptv.saved.SavedPlace
import com.sammykins.ptv.saved.icon
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LineAndSign
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Piece
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.field
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.list
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.springy
import com.sammykins.ptv.ui.street
import com.sammykins.ptv.ui.warning
import kotlinx.coroutines.delay

private const val EVERY = 30_000L

@Composable
fun NearbyScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
) {
    val key by parts.key.current.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(parts.whereabouts.allowed) }
    var lost by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { allowed = parts.whereabouts.allowed }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(planner, key, allowed) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // The rider may have changed it in Android's settings.
            allowed = parts.whereabouts.allowed
            while (allowed) {
                val here = parts.whereabouts.find()
                lost = here == null
                screens.here = here
                if (here != null) parts.timetables.ask(planner) { near(Near(here.lat, here.lon, parts.now())) }?.let { screens.nearby = it }
                delay(EVERY)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp), Arrangement.spacedBy(SEAM)) {
            SearchButton(Modifier.weight(1f)) { screens.open(Screen.Search(null)) }
            SettingsButton { screens.open(Screen.Settings) }
        }
        if (parts.saved.places.isNotEmpty()) SavedRow(parts.saved.places) { screens.open(Screen.Trips(from = null, to = it)) }
        if (key == null) TextLink("Add live times") { screens.open(Screen.Key(Screen.Key.For.LiveTimes)) }
        val lines = screens.nearby
        when {
            !allowed -> TextLink("Show lines near me") { ask.launch(PhoneWhereabouts.PERMISSIONS) }
            lines == null -> if (lost) Note("Your phone can’t find where you are")
            lines.isEmpty() -> Note("Nothing leaves near here in the next hour and a half")
            else -> Lines(lines, rememberNow(parts.now), screens)
        }
    }
}

/** One tap on a saved place shows the trips there. */
@Composable
private fun SavedRow(
    saved: List<SavedPlace>,
    onChoose: (Place) -> Unit,
) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 10.dp), Arrangement.spacedBy(SEAM)) {
    saved.forEachIndexed { i, it ->
        Piece(Corners.across(i, saved.size), { onChoose(it.place) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(it.label.icon, null, Modifier.size(18.dp), MaterialTheme.colorScheme.quiet)
                Text(it.name, Modifier.widthIn(max = 200.dp), style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SearchButton(
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    val quiet = MaterialTheme.colorScheme.quiet
    Row(
        modifier
            .springy(presses, Corners(28.dp), 16.dp, MaterialTheme.colorScheme.field)
            .clickable(presses, LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 20.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Glyphs.Search, null, Modifier.size(22.dp), quiet)
        Text("Where to?", color = quiet, style = Type.field)
    }
}

@Composable
private fun SettingsButton(onClick: () -> Unit) {
    val presses = rememberPresses()
    Box(
        Modifier
            .springy(presses, Corners(28.dp), 16.dp, MaterialTheme.colorScheme.field)
            .clickable(presses, LocalIndication.current, role = Role.Button, onClick = onClick)
            .size(56.dp),
        Alignment.Center,
    ) { Icon(Glyphs.Settings, "Settings", tint = MaterialTheme.colorScheme.quiet) }
}

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(horizontal = 24.dp, vertical = 16.dp), color = MaterialTheme.colorScheme.quiet, style = Type.body)

/** Trains, trams and buses are each a group. The planner lists them in that order. */
@Composable
private fun Lines(
    lines: List<NearbyLine>,
    now: Long,
    screens: Screens,
) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp)) {
    itemsIndexed(lines, key = { _, near -> near.line.id }) { i, near ->
        val first = lines.getOrNull(i - 1)?.group != near.group
        val last = lines.getOrNull(i + 1)?.group != near.group
        val presses = rememberPresses()
        val pages = rememberPagerState((screens.ways[near.line.id] ?: 0).coerceAtMost(near.ways.lastIndex)) { near.ways.size }
        LaunchedEffect(pages.settledPage) { screens.ways[near.line.id] = pages.settledPage }
        Column(Modifier.padding(bottom = if (last) 14.dp else SEAM).springy(presses, Corners.down(first, last), Corners.GROUP, MaterialTheme.colorScheme.item)) {
            HorizontalPager(pages, verticalAlignment = Alignment.Top) { page ->
                near.ways.getOrNull(page)?.let { way -> LineRow(near, way, now, presses) { screens.open(Screen.Line(near, page)) } }
            }
            if (near.ways.size > 1) Dots(near.ways.size, pages.currentPage)
        }
    }
}

/** The buses that stand in for a train sit under it. */
private val NearbyLine.group get() = if (line.replaces) Kind.Train else if (line.kind == Kind.Coach) Kind.Bus else line.kind

@Composable
private fun Dots(
    count: Int,
    on: Int,
) = Row(
    Modifier.fillMaxWidth().padding(bottom = 10.dp).clearAndSetSemantics {},
    Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
) {
    repeat(count) { Box(Modifier.size(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (it == on) 0.8f else 0.25f))) }
}

/** One way of one line, and what is wrong on it. */
@Composable
private fun LineRow(
    near: NearbyLine,
    way: Way,
    now: Long,
    presses: MutableInteractionSource,
    onClick: () -> Unit,
) = Column(Modifier.fillMaxWidth().clickable(presses, LocalIndication.current, onClick = onClick).heightIn(min = 76.dp).padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 8.dp)) {
    val quiet = MaterialTheme.colorScheme.quiet
    when {
        way.bus.isNotEmpty() -> Cells(near.line.asBus(), shortName(way.bus), "Replacement bus") { Text("No set times", Modifier.padding(top = 4.dp), style = Type.body, fontWeight = FontWeight.Medium) }
        near.line.replaces -> {
            val clock = LocalClock.current
            val times = way.next.map { it.at }.filter { it > now - 30 }.distinct()
            Cells(near.line, list(way.ends.map(::sign)), if (way.street.isEmpty()) "Replacement bus" else "Replacement bus on ${way.street}") {
                times.firstOrNull()?.let { Text(clock.time(it), style = Type.scheduled) }
                Text(times.drop(1).take(2).joinToString { clock.time(it) }, color = quiet, style = Type.small)
            }
        }
        else -> Departures(near, way, now)
    }
    near.trouble?.let { Text(it.title, Modifier.padding(top = 6.dp), MaterialTheme.colorScheme.warning, style = Type.small) }
}

/** A line and where it goes on the left, and when on the right. */
@Composable
private fun Cells(
    line: Line,
    toward: String,
    where: String,
    times: @Composable ColumnScope.() -> Unit,
) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Column(Modifier.weight(1f)) {
        LineAndSign(line, toward, Modifier.padding(top = 2.dp))
        Text(where, Modifier.padding(top = 6.dp), MaterialTheme.colorScheme.quiet, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Column(horizontalAlignment = Alignment.End, content = times)
}

/** Minutes are live, and a time comes from the timetable. */
@Composable
private fun Departures(
    near: NearbyLine,
    way: Way,
    now: Long,
) {
    val clock = LocalClock.current
    val running = way.next.filter { it.gone == Gone.No && it.at > now - 30 }
    val next = running.firstOrNull() ?: return
    val gone = way.next.firstOrNull { it.gone != Gone.No && it.at >= now && it.at < next.at + 600 }
    val later = running.drop(1).take(2)
    // One kind of number in a list, or "4:42, 31" reads as two times.
    val count = later.all { it.counts(now) }
    val where = next.platform.ifEmpty { null }?.let { if (it.first().isDigit()) "Platform $it" else it } ?: listOfNotNull(street(way.stop), walk(way.metres)).joinToString()
    Cells(near.line, sign(next.toward), where) {
        if (!next.counts(now)) {
            Text(clock.time(next.at), style = Type.scheduled)
        } else {
            val minutes = minutesTo(next.at, now)
            Row {
                Text(if (minutes == 0L) "Now" else "$minutes", Modifier.alignByBaseline(), style = Type.minutes)
                if (minutes > 0) Text("min", Modifier.alignByBaseline().padding(start = 3.dp), style = Type.small)
                Icon(Glyphs.Live, "live", Modifier.padding(start = 3.dp, top = 4.dp).size(11.dp))
            }
        }
        late(next.late)?.let { Text(it, color = MaterialTheme.colorScheme.warning, style = Type.small) }
            ?: gone?.let { Text("${clock.time(it.at)} ${it.gone.word()}", color = MaterialTheme.colorScheme.error, style = Type.small) }
        Text(later.joinToString { if (count) "${minutesTo(it.at, now)}" else clock.time(it.at) }, color = MaterialTheme.colorScheme.quiet, style = Type.small)
    }
}

/** What is wrong on a line now. The buses that stand in for its trains leave that to the trains' own row. */
val NearbyLine.trouble: Notice? get() = if (line.replaces) null else notices.firstOrNull { it.trouble }

/** The bus that suddenly stands in for this line's trains. */
fun Line.asBus() = copy(kind = Kind.Bus, replaces = true)

private fun Gone.word() =
    when (this) {
        Gone.Cancelled -> "cancelled"
        Gone.EndsHere -> "ends here"
        else -> "won’t stop"
    }

private fun minutesTo(
    at: Long,
    now: Long,
) = Math.floorDiv(at - now, 60L).coerceAtLeast(0)

/** Whether to count down to it. Only live times are sure enough, and past an hour a clock is easier. */
private fun Due.counts(now: Long) = late != null && at - now < 3_600

private fun walk(metres: Int) = if (metres > 100) "${Math.ceilDiv(metres, 75)} min walk" else null
