package com.sammykins.ptv.nearby

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.sammykins.ptv.planner.Near
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.Way
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LineAndSign
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Pill
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.ui.sign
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
        Pill("Where to?", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp), MaterialTheme.colorScheme.quiet) {
            screens.open(Screen.Search(null))
        }
        if (key == null) TextLink("Add live times") { screens.open(Screen.Key) }
        val lines = screens.nearby
        when {
            !allowed -> TextLink("Show lines near me") { ask.launch(PhoneWhereabouts.PERMISSIONS) }
            lines == null -> if (lost) Note("Your phone can’t find where you are")
            lines.isEmpty() -> Note("Nothing leaves near here in the next hour and a half")
            else -> Lines(lines, rememberNow(parts.now), screens)
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.quiet, style = Type.body)

@Composable
private fun Lines(
    lines: List<NearbyLine>,
    now: Long,
    screens: Screens,
) = LazyColumn(Modifier.fillMaxSize()) {
    items(lines, key = { it.line.id }) { near ->
        val pages = rememberPagerState((screens.ways[near.line.id] ?: 0).coerceAtMost(near.ways.lastIndex)) { near.ways.size }
        LaunchedEffect(pages.settledPage) { screens.ways[near.line.id] = pages.settledPage }
        Column {
            HorizontalPager(pages, verticalAlignment = Alignment.Top) { page ->
                near.ways.getOrNull(page)?.let { way -> LineRow(near, way, now) { screens.open(Screen.Line(near, page)) } }
            }
            if (near.ways.size > 1) Dots(near.ways.size, pages.currentPage)
        }
    }
}

@Composable
private fun Dots(
    count: Int,
    on: Int,
) = Row(
    Modifier.fillMaxWidth().padding(bottom = 4.dp).clearAndSetSemantics {},
    Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
) {
    repeat(count) { Box(Modifier.size(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (it == on) 0.8f else 0.25f))) }
}

/** One way of one line. Minutes are live, and a time comes from the timetable. */
@Composable
private fun LineRow(
    near: NearbyLine,
    way: Way,
    now: Long,
    onClick: () -> Unit,
) {
    val clock = LocalClock.current
    val running = way.next.filter { it.gone == Gone.No && it.at > now - 30 }
    val next = running.firstOrNull() ?: return
    val gone = way.next.firstOrNull { it.gone != Gone.No && it.at >= now && it.at < next.at + 600 }
    val later = running.drop(1).take(2)
    // One kind of number in a list, or "4:42, 31" reads as two times.
    val count = later.all { it.counts(now) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 76.dp).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            LineAndSign(near.line, sign(next.toward), Modifier.padding(top = 2.dp))
            Text(
                next.platform.ifEmpty { null }?.let { if (it.first().isDigit()) "Platform $it" else it } ?: listOfNotNull(street(way.stop), walk(way.metres)).joinToString(),
                Modifier.padding(top = 6.dp),
                MaterialTheme.colorScheme.quiet,
                style = Type.small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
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
                ?: gone?.let { Text("${clock.time(it.at)} ${if (it.gone == Gone.Cancelled) "cancelled" else "won’t stop"}", color = MaterialTheme.colorScheme.error, style = Type.small) }
            Text(later.joinToString { if (count) "${minutesTo(it.at, now)}" else clock.time(it.at) }, color = MaterialTheme.colorScheme.quiet, style = Type.small)
        }
    }
}

private fun minutesTo(
    at: Long,
    now: Long,
) = Math.floorDiv(at - now, 60L).coerceAtLeast(0)

/** Whether to count down to it. Only live times are sure enough, and past an hour a clock is easier. */
private fun Due.counts(now: Long) = late != null && at - now < 3_600

private fun walk(metres: Int) = if (metres > 100) "${Math.ceilDiv(metres, 75)} min walk" else null
