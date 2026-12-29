package com.sammykins.ptv.widget

import android.content.Context
import android.util.SizeF
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sammykins.ptv.nearby.asBus
import com.sammykins.ptv.saved.Label
import com.sammykins.ptv.saved.icon
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.trips.Scale
import com.sammykins.ptv.trips.Stage
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.label
import com.sammykins.ptv.ui.minutesTo
import com.sammykins.ptv.ui.on
import com.sammykins.ptv.ui.shortName
import com.sammykins.ptv.ui.warning
import com.sammykins.ptv.ui.word

/** When to leave for home or work. */
class TripEasel(
    context: Context,
    sharpness: Float,
) : Easel(context, sharpness) {
    /** The next [trips] to the place [to], or [words] in place of them. */
    fun draw(
        size: SizeF,
        to: Label,
        trips: List<Itinerary>,
        now: Long,
        words: String?,
        button: Button?,
    ): Drawn<Itinerary> {
        val unit = unit(size, PAD * 2 + LEAST)
        var rows = emptyList<Itinerary>()
        var top = 0f
        var headed = false
        val buttons = mutableListOf<IntRange>()
        val picture =
            draw(size, unit) {
                val narrow = this.size.width < NARROW.toPx()
                headed = this.size.height >= (PAD * 2 + HEAD + if (narrow) 76.dp else ROW).toPx()
                val left = PAD.toPx()
                val body = Rect(left, (if (headed) PAD + HEAD else PAD).toPx(), this.size.width - left, this.size.height - left)
                // One that is only a row high has no room for the switch, and keeps to the way that is likely.
                val tagged = headed || narrow
                top = if (tagged) maxOf(body.top, (PAD + HEAD).toPx()) else body.top
                if (headed) update(button, corner)
                val most = if (narrow || !headed) 1 else ((body.height + SEAM.toPx()) / (ROW + SEAM).toPx()).toInt().coerceAtLeast(1)
                rows = if (words == null) trips.take(most) else emptyList()
                if (narrow) {
                    val end = tag(to, left + 7.dp.toPx(), alone = true)
                    buttons += real(0f)..real(end + 8.dp.toPx())
                } else if (headed) {
                    var x = left + 4.dp.toPx()
                    for (label in Label.entries) {
                        val end = tag(label, x, alone = false, on = label == to)
                        buttons += real(x)..real(end)
                        x = end + 2.dp.toPx()
                    }
                }
                if (rows.isEmpty()) return@draw if (words != null) say(words, body.copy(top = top)) else Unit
                val timed = rows.filter { it.bused == null }
                val inside = (if (narrow) 7.dp else 12.dp).toPx()
                val scale = if (timed.isEmpty()) null else Scale.over(timed, body.width - inside * 2)
                if (narrow) return@draw small(rows[0], scale, now, Rect(body.left + inside, top, body.right - inside, body.bottom), headed)
                val tall = (body.height - SEAM.toPx() * (rows.size - 1)) / rows.size
                rows.forEachIndexed { i, trip ->
                    val row = Rect(Offset(body.left, body.top + (tall + SEAM.toPx()) * i), Size(body.width, tall))
                    card(row, first = i == 0, last = i == rows.lastIndex)
                    val middle = row.center.y - (BAR + 3.dp).toPx() / 2
                    val room = Rect(row.left + inside, row.top, row.right - inside, row.bottom)
                    val count = count(trip, now)
                    if (count != null) draw(count, room.right - count.width, middle)
                    // There's no switch to say which way this is.
                    val icon = if (headed) 0f else 22.dp.toPx()
                    if (!headed) glyph(to.icon, Offset(room.left + 8.5.dp.toPx(), middle), 17.dp.toPx(), strong)
                    way(trip, scale, Offset(room.left + icon, middle), room.width - icon - (count?.width ?: 0f))
                    ride(trip, scale, Offset(room.left, middle + LINE.toPx() / 2 + 3.dp.toPx()), room.width)
                }
            }
        return Drawn(picture, rows, real(top), unit.real(PAD), updates = headed && button != null, buttons = buttons)
    }

    /** What a trip's row says, for someone who can't see it. */
    fun words(
        trip: Itinerary,
        to: Label,
        now: Long,
    ): String {
        val leaves = if (counts(trip, now)) minutesTo(trip.depart, now).let { if (it == 0L) "Leave now" else "Leave in $it min" } else "Leave at ${clock.time(trip.depart)}"
        if (trip.bused != null) return "$BUSES from ${shortName(trip.bused.from)} to ${shortName(trip.bused.to)}"
        return "$leaves, ${to.name.lowercase()} at ${clock.time(trip.arrive)}, by ${trip.rides.flatMap { it.parts }.joinToString(", then ") { "${it.line.name} ${it.line.kind.word()}" }.ifEmpty { "foot" }}"
    }

    /** Only live times are sure enough to count down to. */
    private fun counts(
        trip: Itinerary,
        now: Long,
    ) = trip.bused == null && trip.rides.firstOrNull()?.late != null && trip.depart - now < 3_600

    private fun DrawScope.count(
        trip: Itinerary,
        now: Long,
        huge: Boolean = false,
    ) = if (counts(trip, now)) count(trip.depart, true, now, huge) else null

    /** The switch between home and work, and where it ends. */
    private fun DrawScope.tag(
        label: Label,
        left: Float,
        alone: Boolean,
        on: Boolean = true,
    ): Float {
        val ink = if (on) strong else quiet
        val text = ruler.measure(label.name, Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
        val (icon, gap) = 17.dp.toPx() to 5.dp.toPx()
        val (before, after) = if (alone) 0f to 0f else 8.dp.toPx() to 11.dp.toPx()
        val middle = corner.y
        val end = left + before + icon + gap + text.size.width + after
        if (on && !alone) drawRoundRect(colours.secondaryContainer, Offset(left, middle - 13.dp.toPx()), Size(end - left, 26.dp.toPx()), CornerRadius(13.dp.toPx()))
        glyph(label.icon, Offset(left + before + icon / 2, middle), icon, ink)
        drawText(text, ink, Offset(left + before + icon + gap, middle - text.size.height / 2f))
        return end
    }

    /** One trip with nothing around it. The number is beside the switch unless there's room for a huge one. */
    private fun DrawScope.small(
        trip: Itinerary,
        scale: Scale?,
        now: Long,
        room: Rect,
        tall: Boolean,
    ) {
        val bar = room.bottom - (BAR + if (tall) 6.dp else 0.dp).toPx()
        val count = count(trip, now, huge = tall)
        if (count != null) if (tall) draw(count, room.left, (room.top + bar - LINE.toPx()) / 2) else draw(count, room.right - count.width, corner.y)
        way(trip, scale, Offset(room.left, bar - (if (tall) 14.dp else 11.dp).toPx()), room.width)
        ride(trip, scale, Offset(room.left, bar), room.width)
    }

    /** When to leave and when it gets there, or why nobody knows. */
    private fun DrawScope.way(
        trip: Itinerary,
        scale: Scale?,
        at: Offset,
        width: Float,
    ) {
        val timed = scale != null && trip.bused == null
        val text = shrunk(if (timed) "${clock.time(trip.depart)} – ${clock.time(trip.arrive)}" else BUSES, width, 16 downTo 12)
        drawText(text, if (timed) strong else colours.warning, Offset(at.x, at.y - text.size.height / 2f))
    }

    /** Each ride along the time that every row shares, with its line's name when that fits, and dots for the walks. */
    private fun DrawScope.ride(
        trip: Itinerary,
        scale: Scale?,
        at: Offset,
        width: Float,
    ) {
        val middle = at.y + BAR.toPx() / 2
        if (trip.bused != null || scale == null) {
            val line = trip.bused?.line ?: return
            // The words above say that it's a bus, so the one in front of the name isn't needed.
            return beside(line.asBus(), shortName(trip.bused.to), width * 0.68f, width, Offset(at.x, middle), spare = true, sizes = 14 downTo 12)
        }
        val dot = 3.dp.toPx()
        for (walk in trip.stages.filterIsInstance<Stage.Walk>()) {
            val (from, to) = at.x + scale.x(walk.depart) + dot * 1.5f to at.x + scale.x(walk.arrive) - dot * 1.5f
            if (to > from) drawLine(quiet.copy(alpha = 0.75f), Offset(from, middle), Offset(to, middle), dot, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0f, dot * 2)))
        }
        for (part in trip.rides.flatMap { it.parts }) {
            val left = at.x + scale.x(part.depart)
            val wide = (at.x + scale.x(part.arrive) - left - 1.dp.toPx()).coerceAtLeast(4.dp.toPx())
            val fill = part.line.on(colours.item)
            drawRoundRect(fill, Offset(left, at.y), Size(wide, BAR.toPx()), CornerRadius(7.dp.toPx().coerceAtMost(wide / 2)))
            val name = shrunk(part.line.label, wide - 6.dp.toPx(), 13 downTo 13, FontWeight.Bold)
            if (!name.isCut) {
                drawText(name, fill.ink, Offset(left + (wide - name.size.width) / 2, middle - name.size.height / 2f))
            } else if (wide >= 16.dp.toPx()) {
                glyph(Glyphs.of(part.line), Offset(left + wide / 2, middle), 15.dp.toPx(), fill.ink)
            }
        }
    }

    private companion object {
        /** The least that a widget with one trip can be, and a row with others. */
        val LEAST = 72.dp
        val ROW = 60.dp

        /** How thick a ride is. */
        val BAR = 22.dp
    }
}
