package com.sammykins.ptv.widget

import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateFormat
import android.util.SizeF
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.sammykins.ptv.nearby.STRIP
import com.sammykins.ptv.nearby.ahead
import com.sammykins.ptv.nearby.best
import com.sammykins.ptv.nearby.soon
import com.sammykins.ptv.nearby.strip
import com.sammykins.ptv.nearby.toward
import com.sammykins.ptv.nearby.words
import com.sammykins.ptv.planner.Due
import com.sammykins.ptv.planner.Gone
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.planner.Way
import com.sammykins.ptv.ui.Clock
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.coat
import com.sammykins.ptv.ui.colours
import com.sammykins.ptv.ui.counts
import com.sammykins.ptv.ui.fill
import com.sammykins.ptv.ui.fitted
import com.sammykins.ptv.ui.ground
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.minutesTo
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.warning
import com.sammykins.ptv.ui.word
import kotlin.math.roundToInt

/** A widget as it looks now, with what is on each of its rows, which share the height below [top]. Both are in pixels from the edge. */
class Drawn(
    val picture: Bitmap,
    val rows: List<Shown>,
    val top: Int,
    val edge: Int,
)

/** Draws widgets with the app's own signs, strips and type. A home screen uses none of an app's fonts, so each widget is a picture. */
class Easel(
    context: Context,
    /** Less than 1 for a picture that would otherwise take more memory than Android allows. */
    private val sharpness: Float,
) {
    private val colours = colours(context, context.resources.configuration.isNightModeActive)
    private val clock = Clock(DateFormat.is24HourFormat(context))
    private val screen = Density(context).let { Density(it.density * sharpness, it.fontScale) }

    private val fonts = createFontFamilyResolver(context)
    private val locales = LocaleList(context.resources.configuration.locales.toLanguageTags())

    /** Of the widget, which differs between phones. */
    private val corner = context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) * sharpness

    /** Set for each widget that it draws. */
    private var ruler = TextMeasurer(fonts, locales, screen, LayoutDirection.Ltr)

    val ground = colours.ground
    val button = colours.primary

    /** What leaves close by, in a widget of this [size] in dp, or [words] in place of it. */
    fun near(
        size: SizeF,
        news: News?,
        now: Long,
        words: String?,
        button: Button,
    ): Drawn {
        val whole = Size(size.width * screen.density, size.height * screen.density)
        // Everything grows with the rider's text, up to where too little would fit.
        val larger = screen.fontScale.coerceAtMost(LARGEST).coerceAtMost(size.height / (PAD * 2 + ROW).value).coerceAtLeast(SMALLEST)
        val unit = Density(screen.density * larger, 1f)
        var rows = emptyList<Shown>()
        var top = 0f
        val picture =
            draw(whole, unit) {
                val narrow = whole.width < NARROW.toPx()
                val headed = whole.height >= (PAD * 2 + HEAD + ROW).toPx()
                val body = Rect(PAD.toPx(), (if (headed) PAD + HEAD else PAD).toPx(), whole.width - PAD.toPx(), whole.height - PAD.toPx())
                top = body.top
                if (headed) head(news?.near?.suburb.orEmpty(), button)
                val layout = if (narrow) Layout.Below else if (headed && larger > LARGE) Layout.Between else Layout.Beside
                val least = if (layout == Layout.Between) ROW + TOWARD else ROW
                val most = if (headed) ((body.height + SEAM.toPx()) / (least + SEAM).toPx()).toInt().coerceAtLeast(1) else 1
                rows = if (words == null) news?.near?.lines.orEmpty().closest(most, now) else emptyList()
                val say = words ?: "Nothing leaves here soon".takeIf { news?.near?.lines?.isEmpty() == true }
                if (say != null) {
                    val text = ruler.measure(say, Type.body, constraints = Constraints(maxWidth = (body.width - 16.dp.toPx()).toInt().coerceAtLeast(0)))
                    drawText(text, colours.quiet, body.center - Offset(text.size.width / 2f, text.size.height / 2f))
                }
                if (!headed && narrow) {
                    rows.firstOrNull()?.let { small(it, now, body) }
                } else {
                    val tall = (body.height - SEAM.toPx() * (rows.size - 1)) / rows.size
                    rows.forEachIndexed { i, shown ->
                        val row = Rect(Offset(body.left, body.top + (tall + SEAM.toPx()) * i), Size(body.width, tall))
                        card(row, first = i == 0, last = i == rows.lastIndex)
                        row(shown, now, row, layout)
                    }
                }
            }
        return Drawn(picture, rows, (top / sharpness).roundToInt(), (with(unit) { PAD.toPx() } / sharpness).roundToInt())
    }

    /** What a row says, for someone who can't see it. */
    fun words(
        shown: Shown,
        now: Long,
    ): String {
        val (near, way) = shown
        val due = way.best(now)
        val time = if (way.bus.isNotEmpty()) BUSES else due?.let { if (it.counts(now)) "${minutesTo(it.at, now)} min" else clock.time(it.at) }
        return listOfNotNull("${near.line.name} ${near.line.kind.word()} to ${near.toward(way, due)}", time, words(way, due, now, clock).takeIf { it.isNotEmpty() }).joinToString()
    }

    private fun draw(
        size: Size,
        unit: Density,
        on: DrawScope.() -> Unit,
    ): Bitmap {
        ruler = TextMeasurer(fonts, locales, unit, LayoutDirection.Ltr)
        val picture = createBitmap(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
        CanvasDrawScope().draw(unit, LayoutDirection.Ltr, Canvas(picture.asImageBitmap()), size) {
            drawRect(ground)
            on()
        }
        return picture
    }

    private fun DrawScope.head(
        name: String,
        button: Button,
    ) {
        val middle = Offset(size.width - (PAD + 16.dp).toPx(), (PAD + HEAD / 2).toPx())
        val text = ruler.fitted(name, Type.small.copy(fontWeight = FontWeight.Medium), upTo(middle.x - (PAD + 32.dp).toPx()))
        drawText(text, colours.quiet, Offset((PAD + 10.dp).toPx(), middle.y - text.size.height / 2f))
        if (button == Button.Busy) return
        if (button == Button.Due) drawCircle(colours.primary, 14.dp.toPx(), middle)
        glyph(Glyphs.Again, middle, 18.dp.toPx(), if (button == Button.Due) colours.onPrimary else colours.quiet)
    }

    private fun DrawScope.card(
        at: Rect,
        first: Boolean,
        last: Boolean,
    ) {
        val (above, below) = listOf(first, last).map { CornerRadius((if (it) corner - PAD.toPx() else 0f).coerceAtLeast(SQUARE.toPx())) }
        drawPath(Path().apply { addRoundRect(RoundRect(at, above, above, below, below)) }, colours.item)
    }

    /** Where a row says where its line goes: beside its sign, on a line of its own between that and the strip when the text is large, or below it with no strip. */
    private enum class Layout { Beside, Between, Below }

    /** A line, where it goes and how long until it leaves, with its next half hour below that. */
    private fun DrawScope.row(
        shown: Shown,
        now: Long,
        card: Rect,
        layout: Layout,
    ) {
        val (near, way) = shown
        val due = way.best(now)
        val room = Rect(card.left + 12.dp.toPx(), card.top, card.right - 12.dp.toPx(), card.bottom)
        val strip = strip(way, now, room.width)
        val hasStrip = layout != Layout.Below && (says(way, strip, now) != null || strip.next.isNotEmpty())
        val toward = near.toward(way, due)
        val whole = LINE + (if (layout == Layout.Beside) 0.dp else TOWARD) + if (hasStrip) STRIP_SMALL + 3.dp else 0.dp
        var y = room.center.y - whole.toPx() / 2
        val middle = y + LINE.toPx() / 2
        val left = due?.let { count(it, now, room.right, middle) } ?: room.right
        y += LINE.toPx()

        val most = minOf(room.width * if (layout == Layout.Between) 1f else 0.68f, left - room.left - 7.dp.toPx())
        val beside = { sign: Sign -> shrunk(toward, left - room.left - sign.width - 14.dp.toPx(), 15 downTo 12) }
        // The strip has the same vehicle, so the one beside the name goes when the words need its room.
        val sign = sign(near.line, most, circled = layout != Layout.Below).let { if (layout != Layout.Beside || strip.next.isEmpty() || !beside(it).isCut) it else sign(near.line, most, circled = false) }
        draw(sign, room.left, middle)
        if (layout == Layout.Beside) {
            val text = beside(sign)
            drawText(text, colours.onBackground, Offset(room.left + sign.width + 7.dp.toPx(), middle - text.size.height / 2f))
        } else {
            drawText(shrunk(toward, room.width, 14 downTo 12), colours.onBackground, Offset(room.left, y))
            y += TOWARD.toPx()
        }
        if (hasStrip) ahead(near.line, way, strip, now, Offset(room.left, y + 3.dp.toPx()), room.width, colours.item)
    }

    /** One line with nothing around it. */
    private fun DrawScope.small(
        shown: Shown,
        now: Long,
        body: Rect,
    ) {
        val (near, way) = shown
        val due = way.best(now)
        val room = Rect(body.left + 7.dp.toPx(), body.top, body.right - 7.dp.toPx(), body.bottom)
        val whole = 28.dp + 19.dp + STRIP_SMALL
        val fits = room.height >= whole.toPx()
        val first = if (fits) room.center.y - whole.toPx() / 2 else room.center.y - 23.dp.toPx()
        val middle = first + 14.dp.toPx()
        val left = due?.let { count(it, now, room.right, middle) } ?: room.right
        draw(sign(near.line, left - room.left - 7.dp.toPx(), circled = false), room.left, middle)
        drawText(shrunk(near.toward(way, due), room.width, 15 downTo 12), colours.onBackground, Offset(room.left, first + 28.dp.toPx()))
        if (fits) ahead(near.line, way, strip(way, now, room.width), now, Offset(room.left, room.bottom - STRIP_SMALL.toPx()), room.width, colours.ground)
    }

    /** [way] with only the ones that a strip this [width] has room for. In the app the last one comes in from the edge, and here it would stay cut in half. */
    private fun Density.strip(
        way: Way,
        now: Long,
        width: Float,
    ) = way.copy(next = way.soon(now).filter { (it.at - now) / 1_800f <= 1 - STRIP_SMALL.toPx() / width })

    /** What stands in for the [strip] when there is nothing to draw on it. */
    private fun says(
        way: Way,
        strip: Way,
        now: Long,
    ): String? =
        when {
            way.bus.isNotEmpty() -> BUSES
            strip.next.isNotEmpty() -> null
            else -> way.ahead(now).filter { it.gone == Gone.No }.map { clock.time(it.at) }.distinct().drop(1).take(3).takeIf { it.isNotEmpty() }?.joinToString(prefix = "Then ")
        }

    private fun DrawScope.ahead(
        line: Line,
        way: Way,
        strip: Way,
        now: Long,
        at: Offset,
        width: Float,
        on: Color,
    ) {
        val say = says(way, strip, now)
        if (say != null) return drawText(ruler.fitted(say, Type.small, upTo(width)), if (say == BUSES) colours.warning else colours.quiet, at + Offset(0f, 2.dp.toPx()))
        if (strip.next.isEmpty()) return
        val smaller = STRIP_SMALL / STRIP
        inset(at.x, at.y, size.width - at.x - width / smaller, size.height - at.y - STRIP.toPx()) {
            scale(smaller, Offset.Zero) { strip(line, strip, now, colours, on, Drawing(Glyphs.of(line)), Drawing(Glyphs.Remove)) }
        }
    }

    /** A name in one of these [sizes]. When its narrowest letters don't fit either, they get smaller, then it leaves out the way there, and at last it's cut off. */
    private fun shrunk(
        text: String,
        width: Float,
        sizes: IntProgression,
        weight: FontWeight = FontWeight.SemiBold,
    ): TextLayoutResult {
        val all = sizes.asSequence().map { ruler.fitted(text, Type.body.copy(fontSize = it.sp, fontWeight = weight), upTo(width)) }
        return all.firstOrNull { !it.isCut } ?: VIA.replace(text, "").takeIf { it != text }?.let { shrunk(it, width, sizes, weight) } ?: all.first()
    }

    /** Draws up to [right] how long until it leaves, or when it does, and says where that starts. */
    private fun DrawScope.count(
        due: Due,
        now: Long,
        right: Float,
        middle: Float,
    ): Float {
        val minutes = if (due.counts(now)) minutesTo(due.at, now) else null
        val style = if (minutes == null) Type.time.copy(fontSize = 19.sp, lineHeight = 26.sp) else Type.minutes.copy(fontSize = 26.sp, lineHeight = 26.sp)
        val number = ruler.measure(if (minutes == null) clock.time(due.at) else if (minutes == 0L) "Now" else "$minutes", style, maxLines = 1)
        val unit = if (minutes != null && minutes > 0) ruler.measure("min", Type.tiny.copy(fontWeight = FontWeight.Medium), maxLines = 1) else null
        val left = right - number.size.width - (unit?.let { it.size.width + 3.dp.toPx() } ?: 0f)
        val top = middle - number.size.height / 2f
        drawText(number, colours.onBackground, Offset(left, top))
        if (unit != null) drawText(unit, colours.onBackground, Offset(right - unit.size.width, top + number.firstBaseline - unit.firstBaseline))
        return left
    }

    /** A line's name in its own colour, after its vehicle in a circle when it's [circled]. */
    private class Sign(
        val line: Line,
        val name: TextLayoutResult,
        val circled: Boolean,
        val width: Float,
    )

    /** A line's sign, up to [most] wide. */
    private fun DrawScope.sign(
        line: Line,
        most: Float,
        circled: Boolean,
    ): Sign {
        val around = (EDGE * 2 + if (circled) CIRCLE + GAP else 0.dp).toPx()
        val name = shrunk(line.name, most - around, 14 downTo 11, FontWeight.Bold)
        return Sign(line, name, circled, around + name.size.width)
    }

    private fun DrawScope.draw(
        sign: Sign,
        left: Float,
        middle: Float,
    ) {
        val side = CIRCLE.toPx()
        val start = if (sign.circled) left + side + GAP.toPx() else left
        if (sign.circled) {
            val centre = Offset(left + side / 2, middle)
            drawCircle(sign.line.coat, side / 2, centre)
            glyph(Glyphs.of(sign.line), centre, side * 0.65f, sign.line.coat.ink)
        }
        drawRoundRect(sign.line.fill, Offset(start, middle - side / 2), Size(left + sign.width - start, side), CornerRadius(6.dp.toPx()))
        drawText(sign.name, sign.line.fill.ink, Offset(start + EDGE.toPx(), middle - sign.name.size.height / 2f))
    }

    private val TextLayoutResult.isCut get() = isLineEllipsized(0)

    private fun DrawScope.glyph(
        icon: ImageVector,
        middle: Offset,
        side: Float,
        ink: Color,
    ) = translate(middle.x - side / 2, middle.y - side / 2) { with(Drawing(icon)) { draw(Size(side, side), colorFilter = ColorFilter.tint(ink)) } }

    private fun upTo(width: Float) = Constraints(maxWidth = width.toInt().coerceAtLeast(0))

    enum class Button { Update, Due, Busy }

    private companion object {
        const val LARGEST = 1.3f
        const val SMALLEST = 0.8f

        /** Text this large leaves no room for where a line goes beside its sign. */
        const val LARGE = 1.1f
        const val BUSES = "Buses are replacing trains"

        /** The way that a line goes, after where it goes, such as `via Altona Loop`. */
        val VIA = Regex(" via .+$", RegexOption.IGNORE_CASE)
        val PAD = 8.dp
        val HEAD = 30.dp
        val SEAM = 3.dp
        val SQUARE = 6.dp
        val LINE = 26.dp

        /** Of a sign: its circle, the space after that, and the space around its name. */
        val CIRCLE = 24.dp
        val GAP = 4.dp
        val EDGE = 7.dp

        /** Where a line goes, on a line of its own. */
        val TOWARD = 20.dp

        /** The least that a row can be. */
        val ROW = 62.dp
        val STRIP_SMALL = 24.dp

        /** Less than this has no room for where a line goes beside its sign. */
        val NARROW = 230.dp
    }
}

/** One of the app's icons, where there's no composition to make a painter in. */
private class Drawing(
    private val icon: ImageVector,
) : Painter() {
    override val intrinsicSize get() = Size(icon.viewportWidth, icon.viewportHeight)

    override fun DrawScope.onDraw() =
        scale(size.width / icon.viewportWidth, size.height / icon.viewportHeight, Offset.Zero) {
            for (part in icon.root) {
                if (part !is VectorPath) continue
                val path = part.pathData.toPath().apply { fillType = part.pathFillType }
                part.fill?.let { drawPath(path, it) }
                part.stroke?.let { drawPath(path, it, style = Stroke(part.strokeLineWidth, part.strokeLineMiter, part.strokeLineCap, part.strokeLineJoin)) }
            }
        }
}
