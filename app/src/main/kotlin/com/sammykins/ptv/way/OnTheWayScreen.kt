package com.sammykins.ptv.way

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.LineAndSign
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.warning

/** What to do now, and what comes next. */
@Composable
fun OnTheWayScreen(
    following: Following,
    now: Long,
    onStop: () -> Unit,
) {
    val clock = LocalClock.current
    val trip = following.itinerary
    val step = trip.stepAt(now, following.destination, clock)
    Column(Modifier.fillMaxSize()) {
        TopBar(onStop) {
            Title(following.destination, Modifier.weight(1f))
            Text(clock.time(trip.arrive), style = Type.title)
        }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp)) {
            step.line?.let { LineAndSign(it, sign(step.toward)) }
            Text(step.todo, Modifier.padding(top = 14.dp, bottom = 10.dp), style = Type.todo)
            if (step.detail.isNotEmpty()) Text(step.detail, style = Type.detail)
            step.warning?.let { Text(it, color = MaterialTheme.colorScheme.warning, style = Type.detail) }
            step.then?.let { Text(it, Modifier.padding(top = 28.dp), MaterialTheme.colorScheme.quiet, style = Type.body) }
            step.thenWarning?.let { Text(it, color = MaterialTheme.colorScheme.warning, style = Type.body) }
        }
        Spacer(Modifier.weight(1f))
        Progress(trip, now, Modifier.padding(20.dp))
    }
}

/** A length of the trip in one colour, or none for walking and waiting. */
data class Stretch(
    val seconds: Long,
    val colour: Color?,
)

fun Itinerary.stretches(): List<Stretch> =
    buildList {
        var at = depart
        for (stage in stages) {
            if (stage.depart - at > 30) add(Stretch(stage.depart - at, null))
            when (stage) {
                is Stage.Walk -> add(Stretch(stage.arrive - stage.depart, null))
                is Stage.Ride -> stage.parts.forEach { add(Stretch(it.arrive - it.depart, it.line.fill)) }
            }
            at = stage.arrive
        }
    }.filter { it.seconds > 0 }

@Composable
private fun Progress(
    trip: Itinerary,
    now: Long,
    modifier: Modifier,
) {
    val grey = MaterialTheme.colorScheme.quiet.copy(alpha = 0.4f)
    val ink = MaterialTheme.colorScheme.onBackground
    val ground = MaterialTheme.colorScheme.background
    Canvas(modifier.fillMaxWidth().height(22.dp).clearAndSetSemantics {}) {
        val all = trip.stretches()
        val gap = 3.dp.toPx()
        val total = all.sumOf { it.seconds }.toFloat()
        val room = size.width - gap * (all.size - 1)
        val tall = 8.dp.toPx()
        var x = 0f
        for (stretch in all) {
            val wide = room * stretch.seconds / total
            drawRoundRect(stretch.colour ?: grey, Offset(x, (size.height - tall) / 2), Size(wide.coerceAtLeast(gap), tall), CornerRadius(tall / 2))
            x += wide + gap
        }
        val done = ((now - trip.depart).toFloat() / (trip.arrive - trip.depart).coerceAtLeast(1)).coerceIn(0f, 1f)
        val at = Offset((size.width * done).coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2)
        drawCircle(ground, 11.dp.toPx(), at)
        drawCircle(ink, 8.dp.toPx(), at)
    }
}
