package com.sammykins.ptv.walk

import com.sammykins.ptv.map.Spot
import com.sammykins.ptv.map.Tile
import com.sammykins.ptv.map.Tiles
import com.sammykins.ptv.map.Town
import com.sammykins.ptv.planner.Foot
import com.sammykins.ptv.planner.Here
import com.sammykins.ptv.planner.Walked
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Only the numbers of map squares leave the phone. The streets and the routes through them stay here. */
class Streets(private val tiles: Tiles) {
    private val downloads = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(3))
    private val pending = mutableMapOf<Tile, Deferred<Town?>>()
    private val known = linkedMapOf<Pair<Here, Here>, Footpath?>()

    /** A slow square can finish after planning has given up and still help the map or the next question. */
    @Synchronized
    private fun square(tile: Tile): Deferred<Town?> {
        pending[tile]?.let { return it }
        val job = downloads.async { tiles.get(tile, forWalking = true) }
        pending[tile] = job
        job.invokeOnCompletion { synchronized(this) { pending.remove(tile) } }
        return job
    }

    suspend fun paths(feet: List<Foot>, wait: Long): Map<Foot, Footpath> {
        val paths = mutableMapOf<Foot, Footpath>()
        val missing = feet.distinct().filter { foot ->
            val key = foot.start to foot.end
            synchronized(known) {
                known[key]?.let { paths[foot] = it }
                key !in known
            }
        }
        if (missing.isEmpty()) return paths
        withTimeoutOrNull(wait) {
            val walks = missing.associateWith(::StreetsBetween)
            val towns = walks.values.flatMap { it.squares() }.distinct().associateWith(::square)
            for ((foot, walk) in walks) {
                val squares = walk.squares()
                val found = squares.map { towns.getValue(it) }.awaitAll()
                if (found.any { it == null }) continue
                val path = withContext(Dispatchers.Default) {
                    squares.forEachIndexed { i, tile -> walk.add(tile, checkNotNull(found[i])) }
                    walk.walk()
                }
                synchronized(known) {
                    known[foot.start to foot.end] = path
                    if (known.size > 128) known.remove(known.keys.first())
                }
                if (path != null) paths[foot] = path
            }
        }
        return paths
    }

    /** A different stop can win once a walk is measured. Ask again for the walks that only that answer has. */
    suspend fun <T> settled(wait: Long, feet: (T) -> List<Foot>, ask: suspend (List<Walked>) -> T): T {
        var answer = ask(emptyList())
        val start = TimeSource.Monotonic.markNow()
        val asked = mutableSetOf<Foot>()
        val walked = mutableListOf<Walked>()
        while (true) {
            val left = wait - start.elapsedNow().inWholeMilliseconds
            if (left <= 0) break
            val found = paths(feet(answer).filter(asked::add), left)
            if (found.isEmpty()) break
            for ((foot, path) in found) walked += Walked(foot.from, foot.to, path.seconds)
            answer = ask(walked)
        }
        return answer
    }
}

fun Foot.path(paths: Map<Foot, Footpath>) = paths[this]?.path ?: listOf(Spot(start), Spot(end))
