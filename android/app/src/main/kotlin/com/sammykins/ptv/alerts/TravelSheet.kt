package com.sammykins.ptv.alerts

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberRangeSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.field
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.springy
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** From 4 am to 1 pm, and from then to midnight, in hours. */
private val MORNING = 4f..13f
private val EVENING = 13f..24f

/** Asks when the rider travels. Closing it keeps what it shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TravelSheet(
    follows: Follows,
    onDone: () -> Unit,
) {
    var days by remember { mutableStateOf(follows.travel.days) }
    val morning = rememberHours(follows.travel.morning, MORNING)
    val evening = rememberHours(follows.travel.evening, EVENING)
    val done = {
        follows.travel(Travel(days, morning.span, evening.span))
        onDone()
    }
    ModalBottomSheet(done, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle = null) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Title("When do you travel?", Modifier.padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 14.dp))
            Row(Modifier.padding(bottom = 18.dp), Arrangement.spacedBy(SEAM)) {
                DayOfWeek.entries.forEachIndexed { i, day ->
                    Day(day, day in days, Corners.across(i, DayOfWeek.entries.size), Modifier.weight(1f)) { on -> days = if (on) days + day else days - day }
                }
            }
            Hours("Morning", morning)
            Hours("Evening", evening)
        }
        MainButton("Done", onClick = done)
    }
}

@Composable
private fun Day(
    day: DayOfWeek,
    on: Boolean,
    corners: Corners,
    modifier: Modifier,
    onChange: (Boolean) -> Unit,
) {
    val presses = rememberPresses()
    val colours = MaterialTheme.colorScheme
    Box(
        modifier
            .springy(presses, corners, Corners.ROW, if (on) colours.primary else colours.field, on)
            .toggleable(on, presses, LocalIndication.current, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 48.dp)
            .semantics { contentDescription = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH) },
        Alignment.Center,
    ) {
        Text(
            day.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
            Modifier.clearAndSetSemantics {},
            if (on) colours.onPrimary else colours.onSurface,
            style = Type.body,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberHours(
    span: Span,
    within: ClosedFloatingPointRange<Float>,
) = rememberRangeSliderState(span.from / 2f, span.to / 2f, steps = ((within.endInclusive - within.start) * 2).roundToInt() - 1, trackRange = within)

@OptIn(ExperimentalMaterial3Api::class)
private val RangeSliderState.span get() = Span((startValue * 2).roundToInt(), (endValue * 2).roundToInt())

/** Part of the day, between two ends that move in half hours. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Hours(
    name: String,
    hours: RangeSliderState,
) = Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
    val clock = LocalClock.current
    val (start, end) = remember { MutableInteractionSource() } to remember { MutableInteractionSource() }
    val span = hours.span
    Text(if (span.from < span.to) clock.between(span.from, span.to) else "None", style = Type.body)
    RangeSlider(
        hours,
        {
            hours.startValue = it.start
            hours.endValue = it.endInclusive
        },
        startThumbInteractionSource = start,
        endThumbInteractionSource = end,
        startThumb = { SliderDefaults.Thumb(start, Modifier.semantics { contentDescription = name }) },
        endThumb = { SliderDefaults.Thumb(end, Modifier.semantics { contentDescription = name }) },
        track = { SliderDefaults.Track(it, drawStopIndicator = null, drawTick = { _, _ -> }) },
    )
}
