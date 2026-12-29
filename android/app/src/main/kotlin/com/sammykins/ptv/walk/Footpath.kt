package com.sammykins.ptv.walk

import com.sammykins.ptv.map.Spot
import com.sammykins.ptv.map.Tile
import com.sammykins.ptv.map.Tiles
import com.sammykins.ptv.map.Town
import com.sammykins.ptv.planner.Foot
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot

class Turn(val text: String, val at: Double, val direction: Direction) {
    enum class Direction { Ahead, Left, Right, Goal }
}

class Footpath(val path: List<Spot>, val turns: List<Turn>, val metres: Double) {
    val seconds = ceil(metres / 1.4).toInt()

    /** Distance walked and the next point. Ignore a location more than 60 metres off the path. */
    fun place(rider: Spot): Pair<Double, Int>? {
        val scale = metres / path.zipWithNext(Spot::distance).sum()
        var best = 60.0
        var gone = 0.0
        var place: Pair<Double, Int>? = null
        for (i in 1..path.lastIndex) {
            val a = path[i - 1]
            val b = path[i]
            val near = rider.on(a, b)
            val away = near.distance(rider) * scale
            if (away < best) {
                best = away
                place = gone + a.distance(near) * scale to i
            }
            gone += a.distance(b) * scale
        }
        return place
    }
}

private fun Spot.distance(b: Spot) = hypot(b.x - x, b.y - y)

private fun Spot.on(a: Spot, b: Spot): Spot {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val part = (((x - a.x) * dx + (y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
    return Spot(a.x + dx * part, a.y + dy * part)
}

/** Join shared points and T junctions, never two streets just because they cross on the map. */
internal class StreetsBetween(foot: Foot) {
    private val start = Spot(foot.start)
    private val end = Spot(foot.end)
    private val scale = 40_075_017 * cos(Math.toRadians(foot.start.lat))
    private val across = 1 shl Tiles.WALK_ZOOM
    private val margin = 0.09 / across
    private val left = minOf(start.x, end.x) - margin
    private val top = minOf(start.y, end.y) - margin
    private val right = maxOf(start.x, end.x) + margin
    private val bottom = maxOf(start.y, end.y) + margin

    fun squares(): List<Tile> = buildList {
        if (start.distance(end) * scale !in 15.0..2600.0) return@buildList
        for (x in (left * across).toInt()..(right * across).toInt()) {
            for (y in (top * across).toInt()..(bottom * across).toInt()) add(Tile(Tiles.WALK_ZOOM, x, y))
        }
    }

    private data class Edge(val to: Spot, val name: String)
    private class Segment(val a: Spot, val b: Spot, val name: String)
    private val streets = mutableMapOf<Spot, MutableList<Edge>>()
    private val roads = mutableListOf<Segment>()

    private fun join(a: Spot, b: Spot, name: String) {
        if (a == b) return
        streets.getOrPut(a) { mutableListOf() }.add(Edge(b, name))
        streets.getOrPut(b) { mutableListOf() }.add(Edge(a, name))
    }

    fun add(tile: Tile, town: Town) {
        fun segments(lines: List<Town.Name>, use: (Spot, Spot, Town.Name) -> Unit) {
            for (line in lines) {
                val points = line.along
                fun point(i: Int) = Spot((tile.x + points[i].toDouble()) / across, (tile.y + points[i + 1].toDouble()) / across)
                var a = point(0)
                for (i in 2 until points.size step 2) {
                    val b = point(i)
                    if (maxOf(a.x, b.x) >= left && minOf(a.x, b.x) <= right && maxOf(a.y, b.y) >= top && minOf(a.y, b.y) <= bottom) use(a, b, line)
                    a = b
                }
            }
        }
        val names = mutableMapOf<Pair<Spot, Spot>, String>()
        segments(town.names) { a, b, line ->
            names[a to b] = line.text
            if (line.street && a != b) roads += Segment(a, b, line.text)
        }
        val ground = mutableListOf<Segment>()
        val degree = mutableMapOf<Spot, Int>()
        segments(town.ways) { a, b, line ->
            val name = names[a to b] ?: names[b to a] ?: line.text
            if (line.ground && a != b) {
                ground += Segment(a, b, name)
                degree[a] = (degree[a] ?: 0) + 1
                degree[b] = (degree[b] ?: 0) + 1
            } else join(a, b, name)
        }
        // A straight street can lose the point where another ends. Allow for rounding to one tile unit (about 47 cm).
        val ends = degree.filterValues { it == 1 }.keys.sortedBy { it.x }
        val unit = 1.0 / (4096 * across)
        for (edge in ground) {
            val low = minOf(edge.a.x, edge.b.x) - unit
            val high = maxOf(edge.a.x, edge.b.x) + unit
            var i = ends.binarySearchBy(low) { it.x }.let { if (it < 0) -it - 1 else it }
            val junctions = mutableListOf<Spot>()
            while (i < ends.size && ends[i].x <= high) {
                val p = ends[i++]
                if (p == edge.a || p == edge.b || p.distance(p.on(edge.a, edge.b)) > unit) continue
                junctions += p
            }
            var last = edge.a
            for (point in junctions.sortedBy { it.distance(edge.a) }) {
                join(last, point, edge.name)
                last = point
            }
            join(last, edge.b, edge.name)
        }
    }

    private class Entrance(val a: Spot, val b: Spot, val at: Spot, val name: String) {
        fun same(other: Entrance) = a == other.a && b == other.b || a == other.b && b == other.a
    }

    /** A stop can sit between a short platform path and the street that serves it. */
    private fun entrances(place: Spot): List<Entrance> {
        val found = mutableListOf<Entrance>()
        for ((a, ways) in streets) for ((b, name) in ways) {
            if (a.x > b.x || a.x == b.x && a.y > b.y) continue
            val at = place.on(a, b)
            if (at.distance(place) * scale < 45) found += Entrance(a, b, at, name)
        }
        val closest = found.minOfOrNull { it.at.distance(place) } ?: return emptyList()
        return found.filter { it.at.distance(place) < closest + 10 / scale }.distinctBy { it.at }
    }

    private class Step(val at: Spot, val name: String, val metres: Double, val before: Step?)

    fun walk(): Footpath? {
        val from = entrances(start)
        val to = entrances(end)
        if (from.isEmpty() || to.isEmpty()) return null
        for (entry in from + to) {
            join(entry.a, entry.at, entry.name)
            join(entry.at, entry.b, entry.name)
        }
        for (a in from) for (b in to) if (a.same(b)) join(a.at, b.at, a.name)
        val goals = to.mapTo(mutableSetOf()) { it.at }
        val queue = PriorityQueue(compareBy<Step> { it.metres })
        val best = mutableMapOf<Spot, Double>()
        for (entry in from) {
            val metres = start.distance(entry.at) * scale
            best[entry.at] = metres
            queue.add(Step(entry.at, entry.name, metres, null))
        }
        var shortest = Double.MAX_VALUE
        var last: Step? = null
        while (queue.isNotEmpty()) {
            val step = queue.remove()
            if (step.metres >= shortest) break
            if (step.metres > best.getValue(step.at)) continue
            if (step.at in goals) {
                val length = step.metres + step.at.distance(end) * scale
                if (length < shortest) {
                    shortest = length
                    last = step
                }
            }
            for ((next, name) in streets[step.at].orEmpty()) {
                val metres = step.metres + step.at.distance(next) * scale
                if (metres >= (best[next] ?: Double.MAX_VALUE)) continue
                best[next] = metres
                queue.add(Step(next, name, metres, step))
            }
        }
        return last?.let(::directions)
    }

    /** A footpath can run on either side of a street drawn in the opposite direction. Check both ends
     * of the stretch, or a park path could pick up the name of a short street halfway along it. */
    private fun alongside(a: Spot, b: Spot): String {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = a.distance(b)
        fun nearest(point: Spot): String {
            var best = 15 / scale
            var name = ""
            for (road in roads) {
                val x = road.b.x - road.a.x
                val y = road.b.y - road.a.y
                // Within about 25 degrees of parallel, never a crossing street.
                if (abs(dx * x + dy * y) < 0.9 * length * hypot(x, y)) continue
                val distance = point.distance(point.on(road.a, road.b))
                if (distance < best) {
                    best = distance
                    name = road.name
                }
            }
            return name
        }
        val near = nearest(a.toward(b, 0.2f))
        return if (near.isNotEmpty() && near == nearest(a.toward(b, 0.8f))) near else ""
    }

    private fun directions(last: Step): Footpath? {
        val steps = generateSequence(last) { it.before }.toList().asReversed()
        val length = last.metres + last.at.distance(end) * scale
        // A large detour often means the square is missing a junction or a footpath.
        if (steps.size < 2 || length > 2 * start.distance(end) * scale + 50) return null
        val names = steps.zipWithNext { a, b -> b.name.ifEmpty { alongside(a.at, b.at) } }.toMutableList()
        // A footpath often bends away from its street for a few metres at a side road.
        for (i in 1 until names.lastIndex) {
            val street = names[i - 1]
            if (street.isEmpty() || names[i] == street) continue
            var j = i
            while (j < names.size && names[j] != street && steps[j + 1].name.isEmpty() && steps[j + 1].metres - steps[i].metres <= 20) j++
            if (names.getOrNull(j) == street) names.subList(i, j).fill(street)
        }
        val turns = mutableListOf(Turn("Along ${names.first().ifEmpty { "the footpath" }}", 0.0, Turn.Direction.Ahead))
        for (i in 1 until steps.lastIndex) {
            val a = steps[i - 1].at
            val here = steps[i]
            val b = here.at
            val next = steps[i + 1]
            val c = next.at
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val dot = (b.x - a.x) * (c.x - b.x) + (b.y - a.y) * (c.y - b.y)
            val angle = Math.toDegrees(atan2(cross, dot))
            // Keep turns at forks in unnamed paths, but give one distance for a street.
            if (names[i] == names[i - 1] && (names[i].isNotEmpty() || abs(angle) < 35 || streets.getValue(b).size == 2)) continue
            val name = names[i].ifEmpty { "the footpath" }
            val turn = when {
                angle < -35 -> Turn("Left on $name", here.metres, Turn.Direction.Left)
                angle > 35 -> Turn("Right on $name", here.metres, Turn.Direction.Right)
                else -> Turn("Straight on to $name", here.metres, Turn.Direction.Ahead)
            }
            turns += turn
        }
        val path = buildList {
            if (start != steps.first().at) add(start)
            steps.mapTo(this) { it.at }
            if (end != last.at) add(end)
        }
        return Footpath(path, turns, length)
    }
}
