package com.sammykins.ptv.nearby

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screens
import com.sammykins.ptv.map.LOOK_EVERY
import com.sammykins.ptv.map.Look
import com.sammykins.ptv.map.Route
import com.sammykins.ptv.map.Sights
import com.sammykins.ptv.map.Spot
import com.sammykins.ptv.map.Vehicle
import com.sammykins.ptv.map.View
import com.sammykins.ptv.map.about
import com.sammykins.ptv.map.ago
import com.sammykins.ptv.map.ask
import com.sammykins.ptv.map.isFresh
import com.sammykins.ptv.map.rememberRider
import com.sammykins.ptv.map.rememberSeen
import com.sammykins.ptv.map.rememberTrack
import com.sammykins.ptv.planner.Due
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Planner
import com.sammykins.ptv.planner.RideKey
import com.sammykins.ptv.planner.Track
import kotlinx.coroutines.delay

/** One service of a line on the map, from where the rider would get on. That's near [spot]. [off] is how many stops they ride, or null before they've said. */
@Composable
fun sightsOf(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    line: Line,
    due: Due?,
    off: Int?,
    away: Boolean,
    spot: Here?,
    now: Long,
): Sights? {
    val runs = due?.takeIf { it.gone != Gone.Cancelled }
    val all = remember(runs) { listOfNotNull(runs?.ride) }
    val part = remember(runs, off) { if (off == null) all else all.map { it.copy(off = it.on + off) } }
    val track = rememberTrack(parts, planner, all)
    val chosen = rememberTrack(parts, planner, part)
    val seen = rememberSeen(parts, planner, all, now)
    val rider = rememberRider(parts, screens.here, wanted = !away)?.takeIf { !away }?.let(::Spot)
    // Until the planner has said where the new part ends, the old one is still there.
    var route by remember { mutableStateOf<Route?>(null) }
    LaunchedEffect(track, chosen) { if (track != null && chosen != null) route = track.route(line, chosen, off != null) }
    // Without a departure there's still where the rider would get on.
    if (due == null) return spot?.let(::Spot)?.let { Sights("line" to line.id, Look.Around(it, emptyList(), Look.closest(line.kind)), emptyList(), emptyList(), rider, "Map of the streets around the stop") }
    val shown = route ?: return null
    val ride = shown.ride ?: return null
    val stop = ride.stops.firstOrNull() ?: return null
    val vehicle = seen?.let { Vehicle(all, line, Spot(it.here)) }
    val ago = seen?.ago(now)
    return Sights(
        of = "line" to line.id,
        look = Look.Around(stop, listOfNotNull(rider, vehicle?.spot), Look.closest(line.kind)),
        routes = remember(shown) { listOf(shown) },
        vehicles = listOfNotNull(vehicle),
        rider = rider,
        about = about(line, ago),
        note = ago,
    )
}

/** All of the line, with the ride on it drawn as far as [chosen] goes. */
fun Track.route(
    line: Line,
    chosen: Track,
    ends: Boolean,
): Route? = if (whole.isEmpty() || chosen.stops.isEmpty()) null else Route(line, whole.map(::Spot), Route.Ride(ride.map(::Spot), chosen.ride.map(::Spot), chosen.stops.map(::Spot), ends))

/** Flinders Street Station, for when nobody knows where the rider is. */
private val CITY = Here(-37.8183, 144.9671)

/** Every line near the rider, and the next vehicle on each. */
@Composable
fun sightsNearby(
    parts: Parts,
    planner: Planner,
    screens: Screens,
    now: Long,
): Sights? {
    val here = screens.here?.let(::Spot) ?: return Sights("city", Look.Around(Spot(CITY), emptyList(), View.CLOSE / 16), emptyList(), emptyList(), null, "Map of Melbourne")
    val routes = remember(planner) { mutableStateMapOf<RideKey, Route>() }
    val vehicles = remember(planner) { mutableStateMapOf<RideKey, Vehicle>() }
    val lines = screens.nearby.orEmpty()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val next = lines.mapNotNull { near -> near.ways.getOrNull(screens.ways[near.line.id] ?: 0)?.best(now)?.let { near.line to it.ride } }
    LaunchedEffect(planner, next) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val rides = next.map { it.second }.toSet()
            routes.keys.retainAll(rides)
            vehicles.keys.retainAll(rides)
            for ((line, ride) in next) if (ride !in routes) parts.ask(planner) { track(listOf(ride)) }?.takeIf { it.whole.isNotEmpty() }?.let { routes[ride] = Route(line, it.whole.map(::Spot)) }
            while (true) {
                for ((line, ride) in next) {
                    val seen = parts.ask(planner) { seen(listOf(ride)) }?.takeIf { it.isFresh(parts.now()) }
                    if (seen == null) vehicles -= ride else vehicles[ride] = Vehicle(ride, line, Spot(seen.here))
                }
                delay(LOOK_EVERY)
            }
        }
    }
    return Sights(
        of = "near",
        look = Look.Around(here, emptyList(), View.CLOSE * 0.6),
        // A line that comes later in the list is less often the one that people want.
        routes = next.mapNotNull { routes[it.second] }.asReversed(),
        vehicles = next.mapNotNull { vehicles[it.second] }.asReversed(),
        rider = here,
        about = "Map of the lines near you",
    )
}
