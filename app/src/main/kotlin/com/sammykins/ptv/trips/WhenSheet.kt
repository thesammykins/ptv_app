package com.sammykins.ptv.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Time
import com.sammykins.ptv.planner.Opened
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.Melbourne
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.dayName
import com.sammykins.ptv.ui.dayOf
import com.sammykins.ptv.ui.quiet
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs

private const val STEP = 300L

/** The times to choose from on a day, every five minutes. Today starts from now. */
internal fun timesOn(
    day: LocalDate,
    now: Long,
): List<Long> {
    val start = day.atStartOfDay(Melbourne).toEpochSecond()
    val end = day.plusDays(1).atStartOfDay(Melbourne).toEpochSecond()
    return (start until end step STEP).filter { it > now }
}

/** Asks when to leave, or when to be there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhenSheet(
    time: Time,
    now: Long,
    opened: Opened,
    onDismiss: () -> Unit,
    onDone: (Time) -> Unit,
) {
    val clock = LocalClock.current
    val today = dayOf(now)
    val days = remember(now) { (today.toEpochDay()..opened.lastDay).map(LocalDate::ofEpochDay) }
    var arriving by remember { mutableStateOf(time is Time.Arrive) }
    // Null is now, which only makes sense for leaving today.
    var at by remember {
        mutableStateOf(
            when (time) {
                Time.Now -> null
                is Time.Leave -> time.at
                is Time.Arrive -> time.at
            },
        )
    }
    val day = at?.let(::dayOf) ?: today
    val times: List<Long?> = remember(day, arriving) { (if (!arriving && day == today) listOf(null) else emptyList()) + timesOn(day, now) }
    val nearest = at?.let { wanted -> times.indices.minByOrNull { i -> times[i]?.let { abs(it - wanted) } ?: Long.MAX_VALUE } } ?: 0
    ModalBottomSheet(onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), containerColor = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle = null) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp)) {
            for (arrive in listOf(false, true)) {
                Half(if (arrive) "Arrive by" else "Leave", arriving == arrive, Modifier.weight(1f)) {
                    arriving = arrive
                    if (arrive && at == null) at = timesOn(today, now + HALF_HOUR).firstOrNull() ?: timesOn(today.plusDays(1), now).first()
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            Wheel(days.map { dayName(it, today) }, days.indexOf(day).coerceAtLeast(0), "Day", Modifier.weight(1f)) { i ->
                if (days[i] != day) at = sameTimeOn(days[i], at ?: now, now)
            }
            Wheel(times.map { it?.let(clock::full) ?: "Now" }, nearest, "Time", Modifier.weight(1f), key = day to arriving) { i -> at = times[i] }
        }
        MainButton("Done") {
            val chosen = times.getOrNull(nearest)
            onDone(if (chosen == null) Time.Now else if (arriving) Time.Arrive(chosen) else Time.Leave(chosen))
        }
    }
}

private const val HALF_HOUR = 1_800L

/** The same time on another day, or the first time left on it. */
private fun sameTimeOn(
    day: LocalDate,
    at: Long,
    now: Long,
): Long? {
    val clock = Instant.ofEpochSecond(at).atZone(Melbourne).toLocalTime()
    val moved = day.atTime(clock).atZone(Melbourne).toEpochSecond()
    return if (moved > now) moved else timesOn(day, now).firstOrNull()
}

@Composable
private fun Half(
    text: String,
    on: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) = Box(
    modifier
        .clip(CircleShape)
        .background(if (on) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent)
        .selectable(on, role = Role.RadioButton, onClick = onClick)
        .heightIn(min = 44.dp),
    Alignment.Center,
) { Text(text, style = Type.body, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal) }

/** A list that stops with one choice in the middle. A new [key] is a new list. */
@Composable
private fun Wheel(
    choices: List<String>,
    chosen: Int,
    name: String,
    modifier: Modifier,
    key: Any = Unit,
    onChoose: (Int) -> Unit,
) = Box(modifier.height(ROW * ROWS)) {
    val list = remember(key) { LazyListState(chosen) }
    val scope = rememberCoroutineScope()
    val choose by rememberUpdatedState(onChoose)
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress to list.middle() }.collect { (moving, i) -> if (!moving) choose(i) } }
    Box(Modifier.align(Alignment.Center).fillMaxWidth().height(ROW).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer))
    LazyColumn(Modifier.fillMaxWidth(), list, PaddingValues(vertical = ROW * (ROWS / 2)), flingBehavior = rememberSnapFlingBehavior(list)) {
        items(choices.size) { i ->
            val on = i == list.middle()
            Box(Modifier.fillMaxWidth().height(ROW).selectable(on, role = Role.RadioButton) { scope.launch { list.animateScrollToItem(i) } }, Alignment.Center) {
                Text(
                    choices[i],
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.quiet,
                    style = Type.field,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

private val ROW = 44.dp
private const val ROWS = 5

/** The choice nearest the middle. */
private fun LazyListState.middle(): Int {
    val tall = layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return firstVisibleItemIndex
    return if (firstVisibleItemScrollOffset > tall / 2) firstVisibleItemIndex + 1 else firstVisibleItemIndex
}
