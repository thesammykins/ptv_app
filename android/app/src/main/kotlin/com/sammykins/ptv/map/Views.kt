package com.sammykins.ptv.map

import com.sammykins.ptv.planner.Here
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.tan

/** A place on a square map of the whole world, whose side is 1. [y] grows to the south. */
data class Spot(
    val x: Double,
    val y: Double,
) {
    constructor(here: Here) : this((here.lon + 180) / 360, (1 - asinh(tan(here.lat * PI / 180)) / PI) / 2)

    fun toward(
        other: Spot,
        part: Float,
    ) = Spot(x + (other.x - x) * part, y + (other.y - y) * part)
}

/** What a map shows: the place in its [middle], and how wide a map of the whole world would be in dp. */
data class View(
    val middle: Spot,
    val world: Double,
) {
    companion object {
        /** Close enough to see each street. A square kilometre is 230 dp across in Melbourne. */
        const val CLOSE = 7_290_000.0

        /** The closest view with all of these in it, in steps, so that it doesn't change with every metre that one moves. */
        fun of(
            spots: List<Spot>,
            width: Float,
            height: Float,
            closest: Double,
        ): View {
            val (left, right) = spots.minOf { it.x } to spots.maxOf { it.x }
            val (top, bottom) = spots.minOf { it.y } to spots.maxOf { it.y }
            val fits = minOf(width / (right - left).coerceAtLeast(TINY), height / (bottom - top).coerceAtLeast(TINY), closest)
            return View(Spot((left + right) / 2, (top + bottom) / 2), closest * 2.0.pow(floor(log2(fits / closest) * 2) / 2))
        }

        private const val TINY = 1e-12
    }

    /** How far another view's middle is from this one's, in dp, along the longer of the two directions. */
    fun apart(other: View) = maxOf(abs(other.middle.x - middle.x), abs(other.middle.y - middle.y)) * world
}
