package com.sammykins.ptv.map

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import com.sammykins.ptv.Screen.MapPick
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.coat
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.on

/** Drawing and tapping use the same corners, including the gap between parallel lines. All distances here are dp. */
internal class Traffic(
    network: Network,
    view: View,
    size: Size,
    height: Float,
    pick: MapPick?,
    private val dim: Boolean,
    now: Long,
) {
    private val zoom = view.zoom
    private val width = (1.2f + 2.2f * zoom).coerceIn(1.5f, 4f)
    private val along = (pick as? MapPick.Along)?.line
    private val service = (pick as? MapPick.Service)?.ride
    private val lines = mutableListOf<StrokeOnMap>()
    private val marks = mutableListOf<Mark>()

    private class StrokeOnMap(val line: Line, val points: List<Offset>, val width: Float, val alpha: Float)
    private class Mark(val vehicle: MovingVehicle, val at: Offset, val radius: Float, val chosen: Boolean, val stale: Boolean)

    init {
        fun at(spot: Spot) = size.center + Offset(((spot.x - view.middle.x) * view.world).toFloat(), ((spot.y - view.middle.y) * view.world).toFloat())
        val dx = (size.width / 2 + 48) / view.world
        val dy = (height / 2 + 48) / view.world
        for (trace in network.buses + network.rail.orEmpty()) {
            val line = trace.line
            val own = line == along
            val near = line.id in network.nearby
            val strength = when {
                own || !line.bus -> 1f
                near -> if (zoom > 0.45f) 0.9f else 0f
                else -> ((zoom - 0.52f) * 8).coerceIn(0f, 1f) * 0.55f
            }
            if (strength == 0f) continue
            val thick = when {
                own -> 6f
                !line.bus -> width
                near -> width * 0.75f
                else -> (1.5f * zoom + 0.8f).coerceIn(1.6f, 2.6f)
            }
            for (piece in trace.pieces) if (piece.visible(view, dx, dy)) {
                val points = piece.points.map { at(it.at) + it.offset * (width + 0.5f) }
                lines += StrokeOnMap(line, points, thick, if (dim && !own) strength * 0.2f else strength)
            }
        }
        val bounds = Rect(0f, size.center.y - height / 2, size.width, size.center.y + height / 2).inflate(28f)
        for (v in network.fleet) {
            val point = at(v.spot)
            if (point !in bounds || now - v.row.at >= 600) continue
            val chosen = v.row.ride == service
            val own = chosen || v.line == along
            if (v.line.bus && !own && zoom <= (if (v.line.id in network.nearby) 0.45f else 0.52f)) continue
            val radius = if (zoom < 0.4f && !own) 3.4f else (7 + zoom * 6).coerceIn(9.5f, 14f) * if (chosen) 1.3f else 1f
            marks += Mark(v, point, radius, chosen, v.stale(now))
        }
        if (along != null) lines.sortBy { it.line == along }
        marks.sortBy { if (it.chosen || it.vehicle.line == along) 2 else if (it.vehicle.line.id in network.nearby) 1 else 0 }
    }

    fun pick(point: Offset): MapPick? {
        val close = marks.map { it to (it.at - point).getDistance() }.filter { (mark, d) -> d < maxOf(24f, mark.radius + 10) }.sortedBy { it.second }
        if (close.isNotEmpty()) {
            val rides = close.takeWhile { it.second < close.first().second + 13 }.take(8).map { it.first.vehicle.row.ride }
            return if (rides.size > 1) MapPick.Together(rides) else MapPick.Service(rides.single())
        }
        var nearest = 11f
        var found: Line? = null
        for (stroke in lines) for (i in 1 until stroke.points.size) {
            val a = stroke.points[i - 1]
            val side = stroke.points[i] - a
            val p = point - a
            val t = ((side.x * p.x + side.y * p.y) / side.getDistanceSquared().coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
            val distance = (p - side * t).getDistance()
            if (distance < nearest) {
                nearest = distance
                found = stroke.line
            }
        }
        return found?.let { MapPick.Along(it) }
    }

    fun DrawScope.traces(ground: Color) {
        val path = Path()
        for (stroke in lines) {
            path.rewind()
            stroke.points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
            drawPath(path, stroke.line.on(ground), stroke.alpha, Stroke(stroke.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    fun DrawScope.vehicles(ground: Color, grey: Color, text: Paint) {
        val occupied = marks.mapTo(mutableListOf()) { Rect(it.at, it.radius + 1) }
        for (mark in marks) {
            val line = mark.vehicle.line
            val alpha = if (dim && !mark.chosen && line != along) 0.38f else 1f
            val r = mark.radius
            val point = mark.at
            val colour = if (mark.stale) grey else line.coat
            val dot = r < 5
            translate(point.x, point.y) {
                mark.vehicle.row.bearing?.takeUnless { dot }?.let { angle ->
                    rotate(angle.toFloat(), Offset.Zero) {
                        val arrow = Path().apply {
                            moveTo(0f, -r - 6.5f)
                            lineTo(-r * 0.52f, -r + 1.5f)
                            lineTo(r * 0.52f, -r + 1.5f)
                            close()
                        }
                        drawPath(arrow, ground, alpha, Stroke(4f, join = StrokeJoin.Round))
                        drawPath(arrow, colour, alpha)
                    }
                }
                drawCircle(ground, r + if (dot) 1.4f else 2f, Offset.Zero, alpha)
                drawCircle(colour, r, Offset.Zero, alpha)
                if (!dot) scale(r * 1.3f / 24f, Offset.Zero) {
                    translate(-12f, -12f) { drawPath(glyphs.getValue(Glyphs.of(line)), colour.ink, alpha) }
                }
            }
            if (!mark.chosen && (alpha < 1f || zoom <= 0.85f || line.kind == Kind.Train)) continue
            val w = text.measureText(line.name) / 2 + 5
            val label = Rect(point.x - w, point.y + r + 3, point.x + w, point.y + r + 18)
            if (!mark.chosen && occupied.any { it.overlaps(label) }) continue
            occupied += label
            val canvas = drawContext.canvas.nativeCanvas
            text.color = (if (mark.stale) grey else line.fill).toArgb()
            canvas.drawRoundRect(label.left, label.top, label.right, label.bottom, 4f, 4f, text)
            text.color = (if (mark.stale) grey else line.fill).ink.toArgb()
            canvas.drawText(line.name, point.x, label.center.y - (text.ascent() + text.descent()) / 2, text)
        }
    }

    companion object {
        private val glyphs = Glyphs.vehicles.associateWith {
            val glyph = it.root[0] as VectorPath
            glyph.pathData.toPath().apply { fillType = glyph.pathFillType }
        }

        fun lettering(plex: Typeface) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 11f
            typeface = Typeface.create(plex, 700, false)
        }
    }
}
