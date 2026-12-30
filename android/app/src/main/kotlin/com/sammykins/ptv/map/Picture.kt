package com.sammykins.ptv.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

data class Inks(
    val ground: Int,
    val road: Int,
    val quiet: Int,
    val park: Int,
    val water: Int,
    val building: Int,
    val footpath: Int,
)

/** A map that's already drawn, with [view] in its middle and north up. The [names] of its streets are apart from it, because they turn over when they would be upside down. */
class Picture(
    val bitmap: Bitmap,
    val view: View,
    /** How many pixels there are to a dp. */
    val density: Float,
    /** Whether it shows any streets, which are other people's work. */
    val hasTown: Boolean,
    val names: List<StreetName>,
    private val text: Paint,
    private val halo: Paint,
) {
    fun write(
        canvas: Canvas,
        alpha: Float,
    ) {
        for (name in names) {
            val strength = (alpha * name.fade.value * 255).roundToInt()
            if (strength == 0) continue
            for (paint in arrayOf(halo, text)) {
                paint.alpha = strength
                canvas.withRotation(if (name.over) name.turn + 180 else name.turn, name.x, name.y) { drawText(name.text, name.x, name.y + text.textSize * 0.35f, paint) }
            }
        }
    }
}

/** The [text] along a street, [x] and [y] pixels from the top left of its picture and [turn] degrees from level. */
class StreetName(
    val text: String,
    val x: Float,
    val y: Float,
    val turn: Float,
) {
    /** Whether it's the other way up than its street, so that people can read it. */
    var over by mutableStateOf(abs(turn) > 90)
        private set
    val fade = Animatable(1f)

    /** It waits a little past upright, or a name along the way that someone walks would keep turning over. */
    private fun shouldBeOver(turned: Float) = abs(shorter(turn - turned)) > if (over) 82 else 98

    fun isWrong(turned: Float) = !fade.isRunning && shouldBeOver(turned) != over

    fun start(turned: Float) = also { over = abs(shorter(turn - turned)) > 90 }

    /** Fades out one way up and in the other. */
    suspend fun turnOver(turned: () -> Float) {
        while (shouldBeOver(turned()) != over) {
            fade.animateTo(0f, tween(90))
            over = !over
            fade.animateTo(1f, tween(160))
        }
    }
}

/** The squares that a map this size needs. They have four times the area of what the zoom calls for, because most of one comes in for free. */
fun View.tiles(
    width: Float,
    height: Float,
): List<Tile> {
    val zoom = if (world > View.CLOSE * 4) Tiles.WALK_ZOOM else floor(log2(world / SQUARE)).toInt().coerceIn(0, DEEPEST)
    val across = 1 shl zoom
    val (dx, dy) = width / world / 2 to height / world / 2
    fun index(place: Double) = floor(place * across).toInt().coerceIn(0, across - 1)
    val columns = index(middle.x - dx)..index(middle.x + dx)
    val rows = index(middle.y - dy)..index(middle.y + dy)
    return rows.flatMap { y -> columns.map { x -> Tile(zoom, x, y) } }
}

private const val SQUARE = 512.0

/** Squares go one step deeper than this, and take four times the download to show the same streets. Only someone close enough to see the footpaths needs those. */
private const val DEEPEST = 13

/** Draws the streets that [view] shows, with no names under the [lines]. [density] is how many pixels there are to a dp. */
fun draw(
    view: View,
    width: Float,
    height: Float,
    density: Float,
    towns: Map<Tile, Town>,
    lines: List<List<Spot>>,
    inks: Inks,
    typeface: Typeface,
): Picture {
    val bitmap = createBitmap((width * density).toInt().coerceAtLeast(1), (height * density).toInt().coerceAtLeast(1))
    val canvas = Canvas(bitmap)
    canvas.drawColor(inks.ground)
    val world = view.world * density
    val left = view.middle.x * world - bitmap.width / 2.0
    val top = view.middle.y * world - bitmap.height / 2.0
    // Lines get thinner as the map takes in more, though not as fast as the streets get shorter. From close by they're nearly as wide as the streets.
    val near = (view.world / View.CLOSE / 2).coerceAtLeast(1.0)
    val thin = ((view.world / View.CLOSE / near).pow(0.4) * near.pow(0.8)).toFloat() * density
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
    all(fill.apply { color = inks.building }, Town::buildings)
    stroke.strokeCap = Paint.Cap.BUTT
    stroke.pathEffect = DashPathEffect(floatArrayOf(3 * density, 3.5f * density), 0f)
    all(stroke.apply { color = inks.footpath; strokeWidth = 2 * density }, Town::footpaths)
    stroke.strokeCap = Paint.Cap.ROUND
    stroke.pathEffect = null
    stroke.color = inks.road
    if (view.world > View.CLOSE / 5) all(stroke.apply { strokeWidth = 2.2f * thin }, Town::streets)
    all(stroke.apply { strokeWidth = 4.4f * thin }, Town::roads)
    all(stroke.apply { strokeWidth = 6f * thin }, Town::mainRoads)

    fun List<Spot>.pixels() = FloatArray(size * 2) { i -> (if (i % 2 == 0) this[i / 2].x * world - left else this[i / 2].y * world - top).toFloat() }
    val names = Names(bitmap.width, bitmap.height, density, inks, typeface, lines.map { it.pixels() })
    return Picture(bitmap, view, density, towns.isNotEmpty(), names.along(placed), names.text, names.halo)
}

/** Finds room for each street's name along it, beside the line and the other names. A map that turns takes them all with it, so they still fit. */
private class Names(
    private val width: Int,
    private val height: Int,
    private val density: Float,
    inks: Inks,
    typeface: Typeface,
    lines: List<FloatArray>,
) {
    private val names = mutableListOf<StreetName>()
    private val taken = mutableListOf<RectF>()
    private val written = mutableMapOf<String, MutableList<Pair<Float, Float>>>()
    val text =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = 11 * density
            textAlign = Paint.Align.CENTER
            color = inks.quiet
        }
    val halo =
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

    fun along(placed: List<Pair<Town, Matrix>>): List<StreetName> {
        for ((town, matrix) in placed) {
            for (name in town.names) place(name.text, name.along.copyOf().also(matrix::mapPoints))
        }
        return names
    }

    private fun place(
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
                names += StreetName(name, x, y, atan2(by - ay, bx - ax) * 180 / PI.toFloat())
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
