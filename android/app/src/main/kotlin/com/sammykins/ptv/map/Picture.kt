package com.sammykins.ptv.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow

/** Everything on a map that stays where it is. */
data class Drawn(
    /** All of the line, and the part that the rider is on it for. */
    val whole: List<Spot>,
    val ride: List<Spot>,
    val stops: List<Spot>,
)

data class Inks(
    val ground: Int,
    val road: Int,
    val quiet: Int,
    val strong: Int,
    val park: Int,
    val water: Int,
    val line: Int,
)

/** A map that's already drawn. Its [view] is [width] by [height] dp. */
class Picture(
    val bitmap: Bitmap,
    val view: View,
    val width: Float,
    val height: Float,
    /** Whether it shows any streets, which are other people's work. */
    val hasTown: Boolean,
)

/** The squares that a map this size needs. They have four times the area of what the zoom calls for, because most of one comes in for free. */
fun View.tiles(
    width: Float,
    height: Float,
): List<Tile> {
    val zoom = floor(log2(world / SQUARE)).toInt().coerceIn(0, DEEPEST)
    val across = 1 shl zoom
    val (dx, dy) = width / world / 2 to height / world / 2
    val columns = floor((middle.x - dx) * across).toInt()..floor((middle.x + dx) * across).toInt()
    val rows = floor((middle.y - dy) * across).toInt()..floor((middle.y + dy) * across).toInt()
    return rows.flatMap { y -> columns.map { x -> Tile(zoom, x, y) } }
}

private const val SQUARE = 512.0

/** Squares go one step deeper than this, and take four times the download to show the same streets. */
private const val DEEPEST = 13

/** Draws a map of what [view] shows. [density] is how many pixels there are to a dp. */
fun draw(
    view: View,
    width: Float,
    height: Float,
    density: Float,
    towns: Map<Tile, Town>,
    drawn: Drawn,
    inks: Inks,
): Picture {
    val bitmap = createBitmap((width * density).toInt().coerceAtLeast(1), (height * density).toInt().coerceAtLeast(1))
    val canvas = Canvas(bitmap)
    canvas.drawColor(inks.ground)
    val world = view.world * density
    val left = view.middle.x * world - bitmap.width / 2.0
    val top = view.middle.y * world - bitmap.height / 2.0
    // Lines get thinner as the map takes in more, though not as fast as the streets get shorter.
    val thin = (view.world / View.CLOSE).pow(0.4).toFloat() * density
    val placed =
        towns.map { (tile, town) ->
            val side = world / (1 shl tile.zoom)
            town to
                Matrix().apply {
                    setScale(side.toFloat(), side.toFloat())
                    postTranslate((tile.x * side - left).toFloat(), (tile.y * side - top).toFloat())
                }
        }
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    val moved = Path()

    fun all(
        paint: Paint,
        what: (Town) -> Path,
    ) = placed.forEach { (town, matrix) ->
        what(town).transform(matrix, moved)
        canvas.drawPath(moved, paint)
    }
    all(fill.apply { color = inks.park }, Town::parks)
    all(fill.apply { color = inks.water }, Town::water)
    stroke.color = inks.road
    if (view.world > View.CLOSE / 5) all(stroke.apply { strokeWidth = 2.2f * thin }, Town::streets)
    all(stroke.apply { strokeWidth = 4.4f * thin }, Town::roads)
    all(stroke.apply { strokeWidth = 6f * thin }, Town::mainRoads)
    stroke.color = inks.quiet
    all(stroke.apply { strokeWidth = 1.2f * thin }, Town::railways)

    fun List<Spot>.pixels() = FloatArray(size * 2) { i -> (if (i % 2 == 0) this[i / 2].x * world - left else this[i / 2].y * world - top).toFloat() }
    val whole = drawn.whole.pixels()
    val ride = drawn.ride.pixels()
    Names(canvas, bitmap.width, bitmap.height, density, inks, listOf(whole, ride)).draw(placed)

    stroke.color = inks.line
    stroke.alpha = 90
    canvas.drawPath(line(whole), stroke.apply { strokeWidth = 4.4f * density })
    stroke.alpha = 255
    canvas.drawPath(line(ride), stroke.apply { strokeWidth = 6f * density })
    val stops = drawn.stops.pixels()
    // Dots that would touch each other say nothing.
    val apart = (2 until stops.size step 2).map { hypot(stops[it] - stops[it - 2], stops[it + 1] - stops[it - 1]) }.sorted()
    if (apart.isNotEmpty() && apart[apart.size / 2] > 14 * density) {
        for (i in 0 until stops.size - 2 step 2) canvas.dot(stops[i], stops[i + 1], 3f * density, inks.line, inks.ground, 1.7f * density)
    } else if (stops.size >= 2) {
        canvas.dot(stops[0], stops[1], 3f * density, inks.line, inks.ground, 1.7f * density)
    }
    if (stops.size >= 2) canvas.dot(stops[stops.size - 2], stops[stops.size - 1], 6f * density, inks.ground, inks.strong, 2.6f * density)
    return Picture(bitmap, view, width, height, towns.isNotEmpty())
}

private fun line(at: FloatArray) =
    Path().apply {
        for (i in at.indices step 2) if (i == 0) moveTo(at[0], at[1]) else lineTo(at[i], at[i + 1])
    }

private fun Canvas.dot(
    x: Float,
    y: Float,
    radius: Float,
    edge: Int,
    middle: Int,
    border: Float,
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    drawCircle(x, y, radius + border / 2, paint.apply { color = edge })
    drawCircle(x, y, radius - border / 2, paint.apply { color = middle })
}

/** Writes each street's name along it, where there's room beside the line and the other names. */
private class Names(
    private val canvas: Canvas,
    private val width: Int,
    private val height: Int,
    private val density: Float,
    inks: Inks,
    lines: List<FloatArray>,
) {
    private val taken = mutableListOf<RectF>()
    private val written = mutableMapOf<String, MutableList<Pair<Float, Float>>>()
    private val text =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11 * density
            textAlign = Paint.Align.CENTER
            color = inks.quiet
        }
    private val halo =
        Paint(text).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3 * density
            strokeJoin = Paint.Join.ROUND
            color = inks.ground
        }

    init {
        val step = 10 * density
        for (line in lines) {
            for (i in 2 until line.size step 2) {
                val (dx, dy) = line[i] - line[i - 2] to line[i + 1] - line[i - 1]
                val steps = (hypot(dx, dy) / step).toInt().coerceAtMost(500) + 1
                for (n in 0..steps) take(line[i - 2] + dx * n / steps, line[i - 1] + dy * n / steps, step, step)
            }
        }
    }

    private fun take(
        x: Float,
        y: Float,
        across: Float,
        down: Float,
    ) {
        if (x > -across && x < width + across && y > -down && y < height + down) taken += RectF(x - across / 2, y - down / 2, x + across / 2, y + down / 2)
    }

    fun draw(placed: List<Pair<Town, Matrix>>) {
        for ((town, matrix) in placed) {
            for (name in town.names) write(name.text, name.along.copyOf().also(matrix::mapPoints))
        }
    }

    private fun write(
        name: String,
        along: FloatArray,
    ) {
        val room = text.measureText(name) + 8 * density
        val far = FloatArray(along.size / 2)
        for (i in 1 until far.size) far[i] = far[i - 1] + hypot(along[2 * i] - along[2 * i - 2], along[2 * i + 1] - along[2 * i - 1])
        var start = 0f
        while (start + room <= far.last()) {
            val (ax, ay) = at(along, far, start)
            val (bx, by) = at(along, far, start + room)
            val (x, y) = (ax + bx) / 2 to (ay + by) / 2
            val straight = hypot(bx - ax, by - ay) > room * 0.96f
            if (straight && inside(ax, ay) && inside(bx, by) && fits(name, x, y, ax, ay, bx, by, room)) {
                val angle = atan2(by - ay, bx - ax) * 180 / PI.toFloat()
                canvas.withRotation(if (abs(angle) > 90) angle + 180 else angle, x, y) {
                    drawText(name, x, y + text.textSize * 0.35f, halo)
                    drawText(name, x, y + text.textSize * 0.35f, text)
                }
            }
            start += room / 2
        }
    }

    private fun inside(
        x: Float,
        y: Float,
    ) = x in 0f..width.toFloat() && y in 0f..height.toFloat()

    private fun fits(
        name: String,
        x: Float,
        y: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        room: Float,
    ): Boolean {
        val before = written.getOrPut(name) { mutableListOf() }
        if (before.any { (px, py) -> hypot(px - x, py - y) < SPREAD * density }) return false
        // The name covers a slanting strip, so look at it a letter's height at a time.
        val high = 13 * density
        val pieces = (room / high).toInt() + 1
        val strip = (0..pieces).map { n -> (ax + (bx - ax) * n / pieces to ay + (by - ay) * n / pieces).let { (px, py) -> RectF(px - high / 2, py - high / 2, px + high / 2, py + high / 2) } }
        if (strip.any { a -> taken.any { RectF.intersects(it, a) } }) return false
        taken += strip
        before += x to y
        return true
    }

    private fun at(
        along: FloatArray,
        far: FloatArray,
        distance: Float,
    ): Pair<Float, Float> {
        val i = (1 until far.size).first { far[it] >= distance || it == far.lastIndex }
        val part = (distance - far[i - 1]) / (far[i] - far[i - 1]).coerceAtLeast(0.001f)
        return along[2 * i - 2] + (along[2 * i] - along[2 * i - 2]) * part to along[2 * i - 1] + (along[2 * i + 1] - along[2 * i - 1]) * part
    }

    private companion object {
        /** How far apart one street's name comes again, in dp. */
        const val SPREAD = 220
    }
}
