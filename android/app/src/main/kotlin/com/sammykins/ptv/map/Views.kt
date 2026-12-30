package com.sammykins.ptv.map

import androidx.compose.ui.geometry.Offset
import com.sammykins.ptv.planner.Here
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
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

    fun here() = Here(atan(sinh(PI * (1 - 2 * y))) * 180 / PI, x * 360 - 180)
}

/** What a map shows: the place in its [middle], how wide a map of the whole world would be in dp, and which way is up, in degrees clockwise from north. */
data class View(
    val middle: Spot,
    val world: Double,
    val turn: Float = 0f,
) {
    companion object {
        /** Close enough to see each street. A square kilometre is 230 dp across in Melbourne. */
        const val CLOSE = 7_290_000.0

        /** For someone on foot: a phone is about 300 metres across. */
        const val WALKING = CLOSE * 5.75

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
}

/** Where a map should be: [spot] is [at] that far from its middle, in dp, and stays there while the map turns. */
data class Aim(
    val spot: Spot,
    val world: Double,
    val turn: Float = 0f,
    val at: Offset = Offset.Zero,
) {
    fun view() = at.turned(turn).let { View(Spot(spot.x - it.x / world, spot.y - it.y / world), world, turn) }
}

/** The same step after a turn of this many degrees clockwise. */
internal fun Offset.turned(degrees: Float): Offset {
    if (degrees == 0f) return this
    val angle = degrees * PI / 180
    val (sin, cos) = sin(angle).toFloat() to cos(angle).toFloat()
    return Offset(x * cos - y * sin, x * sin + y * cos)
}

/** The same angle, as the shorter way round from 0. */
internal fun shorter(degrees: Float) = (degrees % 360 + 540) % 360 - 180
