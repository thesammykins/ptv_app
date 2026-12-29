package com.sammykins.ptv.nearby

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screen.MapPick
import com.sammykins.ptv.Screens
import com.sammykins.ptv.live.hasLiveTimes
import com.sammykins.ptv.map.Look
import com.sammykins.ptv.map.MovingVehicle
import com.sammykins.ptv.map.Sights
import com.sammykins.ptv.map.Spot
import com.sammykins.ptv.map.VehicleMark
import com.sammykins.ptv.map.ask
import com.sammykins.ptv.map.matches
import com.sammykins.ptv.map.rememberTrack
import com.sammykins.ptv.planner.Boardable
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Next
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RideKey
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Countdown
import com.sammykins.ptv.ui.FLOATING
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.Hero
import com.sammykins.ptv.ui.LineAnd
import com.sammykins.ptv.ui.LineAndSign
import com.sammykins.ptv.ui.LineChip
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Name
import com.sammykins.ptv.ui.Reach
import com.sammykins.ptv.ui.RoundButton
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.StopIs
import com.sammykins.ptv.ui.StopRow
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.bottomInset
import com.sammykins.ptv.ui.follow
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.late
import com.sammykins.ptv.ui.minutesTo
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.railMiddle
import com.sammykins.ptv.ui.rememberNow
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.sign
import com.sammykins.ptv.ui.word
import com.sammykins.ptv.ui.words
import com.sammykins.ptv.way.along
import kotlin.math.roundToInt

@Composable
internal fun MapScreen(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    pick: MapPick,
    sheet: AnchoredDraggableState<Height>?,
    onSee: (Sights?) -> Unit,
    onGo: () -> Unit,
) {
    val now = rememberNow(parts.now)
    val fleet = screens.network.fleet.filterNot { it.lost(now) }
    val scroll = sheet == null || sheet.settledValue == Height.Full
    Box(Modifier.fillMaxSize()) {
        if (pick is MapPick.Service) {
            val ride = pick.ride
            val here = screens.here
            val vehicle = fleet.find { it.row.ride == ride }
            var answer by remember { mutableStateOf<Boardable?>(null) }
            var refused by remember { mutableStateOf(false) }
            LaunchedEffect(ride, here, now / 30) {
                answer = parts.ask(planner) { boarding(ride, here, now) }
                refused = answer == null
            }
            val trip = answer
            val next = trip?.let { service ->
                (service.next until service.calls.size).firstOrNull { !service.calls[it].passes && service.calls[it].at >= now } ?: service.calls.size
            }
            if (trip == null || next == null || next >= trip.calls.size) {
                NearbySheet(sheet, detail = true) {
                    if (refused || trip != null) Text("This service has finished", Modifier.padding(24.dp), style = Type.title)
                }
            } else {
                val mine = trip.mine?.takeIf { it >= next && !trip.calls[it].passes }
                var on by rememberSaveable { mutableStateOf(mine) }
                var aboard by rememberSaveable { mutableStateOf(false) }
                var off by rememberSaveable { mutableStateOf<Int?>(null) }
                LaunchedEffect(next, trip) {
                    if (on?.let { it < next || trip.calls[it].passes } == true) {
                        on = null
                        off = null
                    }
                    if (off?.let { it < next || trip.calls[it].passes } == true) off = null
                }
                val from = if (aboard) (next - 1).coerceAtLeast(0) else on?.takeIf { it >= next && !trip.calls[it].passes }
                val chosen = if (from == null) null else off?.takeIf { it > from && !trip.calls[it].passes }?.let { ride.copy(on = from, off = it) }
                val track = rememberTrack(parts, planner, listOf(ride))
                val section = rememberTrack(parts, planner, listOfNotNull(chosen))
                val sights = remember(track, section, vehicle, from, off, next, here) {
                    val route = (section ?: track)?.let { it.route(trip.line, it, section != null) }
                    val stops = track?.stops.orEmpty()
                    val fit = buildList {
                        vehicle?.let { add(it.spot) }
                        from?.let { stops.getOrNull(it) }?.let { add(Spot(it)) }
                        off?.let { stops.getOrNull(it) }?.let { add(Spot(it)) }
                        if (off == null && (from == null || from != mine)) addAll(stops.drop(next).take(3).map(::Spot))
                        if (mine != null && mine == from && here != null) add(Spot(here))
                    }
                    if (fit.isEmpty()) null else Sights(Triple(ride, from, off), Look.Fit(fit), listOfNotNull(route), emptyList(), here?.let(::Spot), "Map of ${trip.line.name} to ${trip.toward}")
                }
                LaunchedEffect(sights) { onSee(sights) }
                NearbySheet(sheet, detail = true) {
                    // Once Go takes the bottom row, keep the other departures on the expanded sheet.
                    ServiceCard(trip, ride, now, mine, on, aboard, off, next, vehicle, chosen == null || scroll) { other ->
                        if (other != ride) screens.replace(MapPick.Service(other)) else {
                            on = mine
                            off = null
                        }
                    }
                    val position = trip.calls.along(now)
                    val first = minOf(position.toInt(), (next - 1).coerceAtLeast(0))
                    val glide by animateFloatAsState(position, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "vehicle")
                    val height = maxOf(48.dp, with(LocalDensity.current) { Type.body.lineHeight.toDp() } + 12.dp)
                    val list = rememberLazyListState()
                    // The sheet translates over the map. At half height part of the list is below the screen.
                    val hidden = with(LocalDensity.current) {
                        if (sheet == null || sheet.settledValue != Height.Half) 0.dp else
                            (sheet.anchors.positionOf(Height.Half) - sheet.anchors.positionOf(Height.Full)).toDp()
                    }
                    LaunchedEffect(chosen, hidden) {
                        if (chosen != null) list.follow(chosen.off - first + if (mine == null) 1 else 0)
                    }
                    val colour = trip.line.on(MaterialTheme.colorScheme.item)
                    val reach = Reach({ if (aboard || from == null) glide - first else (from - first).toFloat() }, { ((off ?: trip.calls.lastIndex) - first).toFloat() })
                    LazyColumn(Modifier.padding(horizontal = 10.dp), list, userScrollEnabled = scroll, contentPadding = PaddingValues(bottom = hidden + FLOATING + bottomInset())) {
                        if (mine == null) item {
                            Text("I’m on it", Modifier.fillMaxWidth().selectable(aboard) { aboard = !aboard; on = null; off = null }
                                .padding(start = railMiddle() + 18.dp, top = 12.dp, bottom = 12.dp), color = if (aboard) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground, style = Type.button)
                        }
                        itemsIndexed(trip.calls.drop(first)) { i, call ->
                            val index = first + i
                            val last = index == trip.calls.lastIndex
                            val what = when {
                                index < next -> StopIs.Passed
                                index == off -> StopIs.WhereTheyGetOff
                                index > (off ?: trip.calls.lastIndex) -> StopIs.Beyond
                                else -> StopIs.Ahead
                            }
                            val enabled = !call.passes && index >= next && (!last || from != null) && (!aboard || index > (from ?: 0))
                            val tap = Modifier.clip(Corners.ends(i == 0, last).shape()).background(MaterialTheme.colorScheme.item)
                                .selectable(index == on || index == off, enabled, Role.RadioButton) {
                                    when {
                                        !aboard && (from == null || index < from) -> { on = index; off = null }
                                        index == on -> if (index != mine) { on = null; off = null }
                                        else -> off = index.takeUnless { it == off }
                                    }
                                }
                            Box {
                                StopRow(call, i, last, colour, height, reach, tap, what, if (index == on) "On" else null)
                                // Draw from the later row so its background can't hide the marker as it crosses the seam.
                                if (index == minOf(first + 1, trip.calls.lastIndex)) {
                                    val middle = railMiddle() - 17.dp
                                    Box(Modifier.align(Alignment.CenterStart).offset { IntOffset(middle.roundToPx(), ((glide - index) * height.toPx()).roundToInt()) }) {
                                        VehicleMark(trip.line)
                                    }
                                }
                            }
                        }
                    }
                }
                // The low sheet has room for the departure, but Go would cover its countdown.
                val ready = chosen.takeUnless { sheet?.targetValue == Height.Low }
                BoardButton(parts, planner, screens, trip.line, ready, here.takeIf { mine != null && on == mine }, onGo)
            }
        } else {
            val line = (pick as? MapPick.Along)?.line
            val vehicles = remember(fleet, pick) {
                if (pick is MapPick.Together) pick.rides.mapNotNull { key -> fleet.find { it.row.ride == key } }
                else fleet.filter { it.line.matches(line) }.sortedBy { it.row.toward }
            }
            var rows by remember { mutableStateOf<List<Pair<MovingVehicle, Next>>?>(null) }
            LaunchedEffect(vehicles, now / 30) {
                val next = if (vehicles.isEmpty()) emptyList() else parts.ask(planner) { doing(vehicles.map { it.row.ride }, now) }.orEmpty()
                rows = vehicles.mapIndexedNotNull { i, v -> next.getOrNull(i)?.let { v to it } }
            }
            LaunchedEffect(vehicles) {
                val near = sightsNearby(screens.here)
                onSee(if (vehicles.isEmpty()) near else near.copy(of = pick, look = Look.Fit(vehicles.map { it.spot })))
            }
            NearbySheet(sheet, detail = true) {
                val showing = rows ?: return@NearbySheet
                if (line != null) Hero(line, Corners(28.dp), Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                    if (showing.isEmpty()) LineChip(line, turned = true)
                    else LineAnd(line, turned = true) { Text("${showing.size} ${if (showing.size == 1) line.kind.word() else line.kind.words()}", style = Type.sign) }
                }
                if (showing.isEmpty()) {
                    if (!hasLiveTimes(parts)) TextLink("Add live times") { screens.open(Screen.Key(Screen.Key.For.LiveTimes)) }
                    // PTV never says where coaches are, and nobody hears it with no internet, so this can't say that none are running.
                    else Text("Can’t see any ${line?.kind?.words() ?: "vehicles"} right now", Modifier.padding(24.dp), style = Type.body)
                }
                LazyColumn(Modifier.padding(horizontal = 10.dp), userScrollEnabled = scroll, contentPadding = PaddingValues(bottom = bottomInset() + 12.dp)) {
                    itemsIndexed(showing) { i, (v, stop) ->
                        Column(Modifier.padding(bottom = SEAM).clip(Corners.down(i, showing.size).shape()).background(MaterialTheme.colorScheme.item).clickable {
                            screens.open(MapPick.Service(v.row.ride))
                        }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            LineAndSign(v.line, sign(v.row.toward))
                            Row(Modifier.padding(start = 32.dp, top = 4.dp), Arrangement.spacedBy(10.dp)) {
                                val stale = v.stale(now)
                                Name(if (stale) v.age(now) else shortName(stop.stop), Type.small, Modifier.weight(1f), MaterialTheme.colorScheme.quiet, maxLines = 1)
                                val minutes = minutesTo(stop.at, now)
                                if (!stale) Text(if (minutes == 0L) "Now" else "$minutes min", style = Type.small)
                            }
                        }
                    }
                }
            }
        }
        RoundButton(Glyphs.Back, "Back", Modifier.padding(12.dp), screens::back)
    }
}

private fun MovingVehicle.age(now: Long) = "Seen ${((now - row.at) / 60f).roundToInt()} min ago"

@Composable
private fun ServiceCard(
    trip: Boardable,
    ride: RideKey,
    now: Long,
    mine: Int?,
    on: Int?,
    aboard: Boolean,
    off: Int?,
    next: Int,
    vehicle: MovingVehicle?,
    showTimes: Boolean,
    change: (RideKey) -> Unit,
) {
    val clock = LocalClock.current
    val times = trip.way?.next.orEmpty().filter { it.at >= now && it.gone == Gone.No }
    val chosen = times.indexOfFirst { it.ride.trip == ride.trip && it.ride.day == ride.day }
    val due = times.getOrNull(chosen)?.takeIf { on != null && on == mine }
    val other = showTimes && !aboard && (times.size > 1 || times.isNotEmpty() && chosen == -1)
    val corners = if (other) Corners(28.dp, 28.dp, 8.dp, 8.dp) else Corners(28.dp)
    Hero(trip.line, corners, Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
        LineAnd(trip.line, turned = true) { Name(sign(trip.toward), Type.sign) }
        val calls = trip.calls
        fun name(i: Int) = shortName(calls[i].name)
        val missed = trip.mine?.takeIf { it < next }
        val title = when {
            aboard && off != null -> "Get off at ${name(off)}"
            aboard -> "Where do you get off?"
            on == null -> "Where do you get on?"
            on != mine && off == null -> "Where do you get off?"
            else -> null
        }
        val fact = when {
            aboard && off != null -> clock.time(calls[off].at)
            aboard -> "Next stop ${name(next)}"
            on == null && missed != null -> "Left ${name(missed)} at ${clock.time(calls[missed].at)}"
            on == null -> null
            on != mine -> "On at ${name(on)}, ${clock.time(calls[on].at)}"
            else -> {
                val platform = due?.platform?.takeIf { it.isNotEmpty() }?.let { if (it.first().isDigit()) "platform $it" else it }
                val walk = trip.way?.walk()?.takeIf { it > 0 }?.let { "$it min walk" }
                listOfNotNull(name(on), platform, walk).joinToString()
            }
        }
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (title != null) Text(title, style = Type.title)
                if (fact != null) Text(fact, style = Type.body)
                late(due?.late)?.let { Text(it, style = Type.body) }
                if (vehicle != null && vehicle.stale(now)) Text(vehicle.age(now), style = Type.small)
            }
            if (on != null && on == mine) {
                if (due != null) Countdown(due, now, huge = true) else Text(clock.time(calls[on].at), style = Type.time)
            }
        }
    }
    if (other) {
        val choices = times.mapIndexed { i, due -> Choice((if (mine == null && i == 0) "Next " else "") + clock.time(due.at)) }
        TimeRow(choices, if (on == mine && mine != null) chosen else -1, true) { change(times[it].ride.copy(on = 0)) }
    }
}
