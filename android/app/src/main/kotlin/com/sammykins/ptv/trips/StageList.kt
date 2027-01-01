package com.sammykins.ptv.trips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.ui.LineAndSign
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.some
import com.sammykins.ptv.ui.street
import com.sammykins.ptv.ui.timeWidth
import com.sammykins.ptv.ui.walkMinutes
import com.sammykins.ptv.ui.warning
import com.sammykins.ptv.ui.word
import com.sammykins.ptv.way.trouble

/** Every step of a trip [from] one of its stages on. Nobody has times for a bus that suddenly replaces a train, or for what comes after it. */
@Composable
fun StageList(
    trip: Itinerary,
    goal: String,
    from: Int = 0,
) = Column(Modifier.padding(bottom = 8.dp)) {
    trip.stages.forEachIndexed { i, stage ->
        if (i < from) return@forEachIndexed
        when (stage) {
            is Stage.Walk -> WalkRow(trip, stage, trip.stages.getOrNull(i + 1) as Stage.Ride?, goal)
            is Stage.Ride -> RideRow(stage, afterWalk = trip.stages.getOrNull(i - 1) is Stage.Walk)
        }
    }
    trip.bused?.let { bused ->
        LooseRow(bused.line, shortName(bused.to), "Replacement bus from ${shortName(bused.from)}, no set times")
        bused.after?.let(::Itinerary)?.stages?.forEach {
            when (it) {
                is Stage.Ride -> LooseRow(it.line, sign(it.toward), "From ${shortName(it.from.name)}, off at ${shortName(it.to.name)}")
                is Stage.Walk -> if (it.via.isNotEmpty()) Text(it.via, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = Type.small)
            }
        }
    }
}

@Composable
private fun LooseRow(
    line: Line,
    toward: String,
    how: String,
) {
    val colour = line.on(MaterialTheme.colorScheme.item)
    StageRow(null, quiet = false, { drawRoundRect(colour, cornerRadius = CornerRadius(4.dp.toPx())) }) {
        LineAndSign(line, toward, small = true)
        Text(how, Modifier.padding(top = 3.dp), MaterialTheme.colorScheme.quiet, style = Type.small)
    }
}

@Composable
private fun WalkRow(
    trip: Itinerary,
    walk: Stage.Walk,
    next: Stage.Ride?,
    goal: String,
) = StageRow(walk.depart, quiet = true, {
    val dots = PathEffect.dashPathEffect(floatArrayOf(0f, 5.dp.toPx()))
    val x = size.width / 2
    drawLine(it, Offset(x, 2.dp.toPx()), Offset(x, size.height - 2.dp.toPx()), 2.dp.toPx(), StrokeCap.Round, dots)
}) {
    val to = next?.let { listOfNotNull(trip.elsewhere(it), it.place.replace("the bus on", "the replacement bus on")).joinToString() } ?: if (trip.bused == null) goal else "the replacement bus"
    val minutes = walkMinutes(walk.arrive - walk.depart)
    Text(walk.via.takeIf { it.isNotEmpty() }?.let { "$it · $minutes min" } ?: "Walk $minutes min to $to", color = MaterialTheme.colorScheme.quiet, style = Type.small)
    next?.trouble(LocalClock.current)?.let { Warning(it) }
}

@Composable
private fun RideRow(
    ride: Stage.Ride,
    afterWalk: Boolean,
) {
    val clock = LocalClock.current
    val colour = ride.line.on(MaterialTheme.colorScheme.item)
    StageRow(ride.depart, quiet = false, { drawRoundRect(colour, cornerRadius = CornerRadius(4.dp.toPx())) }) {
        LineAndSign(ride.line, sign(ride.toward), small = true)
        val start =
            when {
                ride.line.replaces -> if (afterWalk) "" else "Replacement bus, "
                ride.platform.isNotEmpty() -> "${ride.place.replaceFirstChar { it.uppercase() }}, "
                afterWalk -> ""
                else -> "${street(ride.from.name)}, "
            }
        Text(
            "$start${some(ride.calls.size - 1, "stop")}, off at ${shortName(ride.to.name)} ${clock.time(ride.arrive)}",
            Modifier.padding(top = 3.dp),
            MaterialTheme.colorScheme.quiet,
            style = Type.small,
        )
        for (stay in ride.stays) {
            val becomes = stay.becomes?.let { ", where it becomes the ${it.name} ${it.kind.word()}" }.orEmpty()
            Text("Stay on at ${shortName(stay.at)}$becomes", style = Type.small)
        }
        // A walk before the ride has already said so.
        if (!afterWalk) ride.trouble(clock)?.let { Warning(it) }
        late(ride.depart, ride.late, clock)?.let { Warning(it) }
    }
}

@Composable
private fun Warning(text: String) = Text(text, color = MaterialTheme.colorScheme.warning, style = Type.small)

@Composable
private fun StageRow(
    at: Long?,
    quiet: Boolean,
    rail: DrawScope.(Color) -> Unit,
    content: @Composable () -> Unit,
) {
    val grey = MaterialTheme.colorScheme.quiet
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 48.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Text(at?.let(LocalClock.current::time).orEmpty(), Modifier.width(timeWidth()).padding(top = 3.dp), if (quiet) grey else MaterialTheme.colorScheme.onBackground, style = Type.small)
        Box(Modifier.width(8.dp).fillMaxHeight().drawBehind { rail(grey) })
        Column(Modifier.weight(1f).padding(top = 3.dp, bottom = 9.dp)) { content() }
    }
}
