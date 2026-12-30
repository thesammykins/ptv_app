package com.sammykins.ptv.way

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screens
import com.sammykins.ptv.map.Going
import com.sammykins.ptv.map.Look
import com.sammykins.ptv.map.Route
import com.sammykins.ptv.map.Sights
import com.sammykins.ptv.map.Spot
import com.sammykins.ptv.map.Vehicle
import com.sammykins.ptv.map.View
import com.sammykins.ptv.map.about
import com.sammykins.ptv.map.ago
import com.sammykins.ptv.map.rememberRider
import com.sammykins.ptv.map.rememberSeen
import com.sammykins.ptv.map.rememberTrack
import com.sammykins.ptv.nearby.route
import com.sammykins.ptv.planner.Foot
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.walk.Footpath
import com.sammykins.ptv.walk.path
import kotlin.math.hypot

/**
 * The [ride] that the rider is on or waiting for, on the map: the vehicle coming to them, and then taking them along.
 * After the last one it's the walk to where they're going.
 */
@Composable
fun sightsOf(
    parts: Parts,
    screens: Screens,
    following: Following,
    ride: Stage.Ride?,
    paths: Map<Foot, Footpath>,
    now: Long,
): Sights? {
    val rides = ride?.keys.orEmpty()
    val track = rememberTrack(parts, following.planner, rides)
    val seen = rememberSeen(parts, following.planner, rides, now)
    val rider = rememberRider(parts, screens.here, wanted = ride == null || now < ride.depart || seen == null, each = ride == null || now < ride.depart)?.let(::Spot)
    val trip = following.itinerary
    val remaining = trip.stages.dropWhile { it.arrive <= now }
    val foot = (remaining.firstOrNull() as? Stage.Walk)?.foot
    val walks = remaining.filterIsInstance<Stage.Walk>().mapNotNull { it.foot?.path(paths) }
    // Someone who looks at the trip from somewhere else sees all of the walk.
    val ahead = foot?.let { it.path(paths).let { path -> if (rider != null && rider.isNear(path)) Look.On(rider) else Look.Fit(path) } }
    val to = Spot(Here(following.to.lat, following.to.lon)).takeIf { trip.bused == null }
    if (ride == null) {
        val goal = to ?: foot?.let { Spot(it.end) } ?: rider ?: return null
        return Sights(foot ?: goal, ahead ?: Look.Around(goal, listOfNotNull(rider), View.CLOSE), emptyList(), emptyList(), rider, "Map of the way there", end = goal, walks = walks, going = Going.OnFoot)
    }
    // The ride before stays until the planner has said where this one goes.
    var route by remember { mutableStateOf<Route?>(null) }
    LaunchedEffect(track) { track?.route(ride.line, track, ends = true)?.let { route = it } }
    val shown = route ?: return null
    val stops = shown.ride?.stops?.ifEmpty { null } ?: return null
    val line = ride.partAt(now).line
    val vehicle = seen?.let { Vehicle(rides, line, Spot(it.here)) }
    val along = ride.along(now)
    val look =
        if (along == null) {
            Look.Around(stops.first(), listOfNotNull(rider, vehicle?.spot), Look.closest(ride.line.kind))
        } else {
            val stop = along.toInt().coerceAtMost(stops.lastIndex)
            val next = stops[minOf(stop + 1, stops.lastIndex)]
            Look.Along(vehicle?.spot ?: rider ?: stops[stop].toward(next, along - stop), next, Look.closest(ride.line.kind))
        }
    val ago = seen?.ago(now)
    return Sights(
        of = foot ?: rides,
        look = ahead ?: look,
        routes = remember(shown) { listOf(shown) },
        vehicles = listOfNotNull(vehicle),
        rider = rider.takeIf { along == null || vehicle == null },
        about = about(line, ago),
        note = ago,
        end = to.takeIf { trip.stages.lastOrNull() is Stage.Walk },
        walks = walks,
        going = if (along == null) Going.OnFoot else Going.OnBoard,
    )
}

/** Whether a walk along this [path] is about half a kilometre away at most. */
private fun Spot.isNear(path: List<Spot>) = path.any { hypot(it.x - x, it.y - y) * View.WALKING < 700 }
