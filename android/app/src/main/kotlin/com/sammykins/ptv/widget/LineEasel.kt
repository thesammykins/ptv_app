package com.sammykins.ptv.widget

import android.content.Context
import android.util.SizeF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sammykins.ptv.nearby.Inks
import com.sammykins.ptv.nearby.ahead
import com.sammykins.ptv.nearby.best
import com.sammykins.ptv.nearby.toward
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.NearbyLine
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.counts
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.ink

/** One [line] on its own colour, as its screen in the app is. */
class LineEasel(
    context: Context,
    sharpness: Float,
    private val line: Line,
) : Easel(context, sharpness) {
    override val ground get() = line.fill
    override val button get() = line.fill.ink
    override val onButton get() = line.fill
    override val strong get() = line.fill.ink
    override val quiet get() = Inks.on(line).quiet
    override val turned get() = true

    override fun inks(
        line: Line,
        ground: Color,
    ) = Inks.on(this.line)

    /** The way of the line that goes in this [direction], and the other below it when there's room. */
    fun draw(
        size: SizeF,
        near: NearbyLine?,
        direction: Int,
        now: Long,
        words: String?,
        button: Button?,
    ): Drawn<Shown> {
        var rows = emptyList<Shown>()
        var headed = false
        var turn = emptyList<IntRange>()
        val picture =
            draw(size, unit(size, LEAST)) {
                val body = Rect(PAD.toPx(), PAD.toPx(), this.size.width - PAD.toPx(), this.size.height - PAD.toPx())
                val narrow = this.size.width < NARROW.toPx()
                val say = words ?: "Nothing leaves here soon".takeIf { near?.ways?.isEmpty() == true }
                headed = this.size.height >= (PAD * 2 + ONE + if (narrow) TOWARD else 0.dp).toPx()
                if (say != null) {
                    say(say, body)
                    if (headed) update(button, corner)
                }
                if (say != null || near == null) return@draw
                val way = near.way(direction) ?: return@draw
                rows = if (this.size.height >= BOTH.toPx() && near.ways.size > 1) listOf(way, near.turned(way)).map { Shown(near, it) } else listOf(Shown(near, way))
                if (!headed) return@draw if (narrow) small(rows[0], now, body) else row(rows[0], now, body, Layout.Beside)
                update(button, corner)
                val tools = mutableListOf(corner.x - 17.dp.toPx())
                if (rows.size == 1 && near.ways.size > 1) {
                    val x = corner.x - 34.dp.toPx()
                    glyph(Glyphs.Turn, Offset(x, corner.y), 18.dp.toPx(), strong)
                    tools += x - 17.dp.toPx()
                    turn = listOf(real(x - 20.dp.toPx())..real(x + 14.dp.toPx()))
                }
                val tall = this.size.height / rows.size
                rows.forEachIndexed { i, shown -> one(shown, now, Rect(body.left + 10.dp.toPx(), tall * i, body.right - 10.dp.toPx(), tall * (i + 1)), if (i == 0) tools.last() else body.right, narrow) }
            }
        return Drawn(picture, rows, top = 0, edge = 0, updates = headed && button != null, buttons = turn)
    }

    /** One way with a huge number. Its sign stops before the buttons, which start at [tools]. */
    private fun DrawScope.one(
        shown: Shown,
        now: Long,
        room: Rect,
        tools: Float,
        narrow: Boolean,
    ) {
        val (near, way) = shown
        val due = way.best(now)
        var top = room.top + (PAD + HEAD / 2 + LINE / 2).toPx()
        val middle = top - LINE.toPx() / 2
        val toward = near.toward(way, due)
        // The strip has the same vehicle, so the one in front of the name goes when that needs its room.
        if (narrow) {
            val most = tools - room.left
            draw(sign(line, most, circled = true).let { if (it.name.isCut) sign(line, most, circled = false) else it }, room.left, middle)
            drawText(shrunk(toward, room.width, 15 downTo 11), strong, Offset(room.left, top))
            top += TOWARD.toPx()
        } else {
            beside(line, toward, room.width * 0.68f, tools - room.left, Offset(room.left, middle), spare = true)
        }
        if (way.bus.isNotEmpty()) {
            val text = ruler.measure(BUSES, Type.body.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold), maxLines = 3, constraints = upTo(room.width))
            return drawText(text, strong, Offset(room.left, (top + room.bottom - text.size.height) / 2))
        }
        val road = room.bottom - (PAD + 5.dp + STRIP_SMALL).toPx()
        strip(line, strip(way, now, room.width), now, Offset(room.left, road), room.width, inks(line))
        if (due == null) return
        val count = count(due.at, due.counts(now), now, huge = true)
        val level = (top + road) / 2
        draw(count, room.left, level)
        val times =
            way
                .ahead(now)
                .filter { it.gone == Gone.No && it.at > due.at }
                .distinctBy { clock.time(it.at) }
                .take(3)
                .map { ruler.measure(clock.time(it.at), Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)) to if (it.counts(now)) strong else quiet }
        val gap = 14.dp.toPx()
        val fit = times.indices.lastOrNull { i -> times.take(i + 1).sumOf { it.first.size.width + gap.toDouble() } <= room.width - count.width } ?: return
        var right = room.right
        for ((text, ink) in times.take(fit + 1).reversed()) {
            right -= text.size.width
            drawText(text, ink, Offset(right, level - text.size.height / 2f))
            right -= gap
        }
    }

    private companion object {
        /** The least that says anything. */
        val LEAST = 78.dp

        /** The least height for a way with a huge number, and for both of a line's ways. */
        val ONE = 112.dp
        val BOTH = 256.dp
    }
}
