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
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.sammykins.ptv.nearby.Inks
import com.sammykins.ptv.nearby.STRIP
import com.sammykins.ptv.nearby.ahead
import com.sammykins.ptv.nearby.best
import com.sammykins.ptv.nearby.soon
import com.sammykins.ptv.nearby.strip
import com.sammykins.ptv.nearby.toward
import com.sammykins.ptv.nearby.words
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
import kotlin.math.ceil
import kotlin.math.roundToInt

/** A widget as it looks now. All of these are in pixels. */
class Drawn<Row>(
    val picture: Bitmap,
    /** What is on each of its rows, which share the height below [top]. */
    val rows: List<Row>,
    val top: Int,
    val edge: Int,
    /** Whether it has the button that asks PTV again. */
    val updates: Boolean,
    /** Where its other buttons start and end, from the left. */
    val buttons: List<IntRange> = emptyList(),
)

/** Draws widgets with the app's own signs, strips and type. A home screen uses none of an app's fonts, so each widget is a picture. */
abstract class Easel(
    context: Context,
    /** Less than 1 for a picture that would otherwise take more memory than Android allows. */
    protected val sharpness: Float,
) {
    protected val colours = colours(context, context.resources.configuration.isNightModeActive)
    protected val clock = Clock(DateFormat.is24HourFormat(context))
    protected val screen = Density(context).let { Density(it.density * sharpness, it.fontScale) }

    private val fonts = createFontFamilyResolver(context)
    private val locales = LocaleList(context.resources.configuration.locales.toLanguageTags())

    /** Of the widget, which differs between phones. */
    protected val round = context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) * sharpness

    /** Set for each widget that it draws. */
    protected var ruler = TextMeasurer(fonts, locales, screen, LayoutDirection.Ltr)

    /** How much larger everything is for the rider's text. */
    private var grown = 1f

    /** Behind everything. */
    open val ground get() = colours.ground

    /** The button that asks PTV again, when it's worth a tap. */
    open val button get() = colours.primary
    protected open val onButton get() = colours.onPrimary
    protected open val strong get() = colours.onBackground
    protected open val quiet get() = colours.quiet

    /** Whether everything is in black or white, on a line's own colour. */
    protected open val turned get() = false

    protected open fun inks(
        line: Line,
        ground: Color = colours.item,
    ) = Inks.of(line, colours, ground)

    /** Everything grows with the rider's text, up to where the [least] height that says anything wouldn't fit, or a line's name beside how long until it leaves. */
    protected fun unit(
        size: SizeF,
        least: Dp,
    ) = Density(screen.density * screen.fontScale.coerceAtMost(LARGEST).coerceAtMost(size.height / least.value).coerceAtMost(size.width / LEAST_WIDTH).coerceAtLeast(SMALLEST), 1f)

    /** In pixels of the widget, which is larger than the picture when that would take too much memory. */
    protected fun Density.real(length: Dp) = real(length.toPx())

    protected fun real(length: Float) = (length / sharpness).roundToInt()

    protected fun draw(
        size: SizeF,
        unit: Density,
        on: DrawScope.() -> Unit,
    ): Bitmap {
        val size = Size(size.width * screen.density, size.height * screen.density)
        ruler = TextMeasurer(fonts, locales, unit, LayoutDirection.Ltr)
        grown = (unit.density / screen.density).coerceAtLeast(1f)
        val picture = createBitmap(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
        CanvasDrawScope().draw(unit, LayoutDirection.Ltr, Canvas(picture.asImageBitmap()), size) {
            drawRect(ground)
            on()
        }
        return picture
    }

    /** The [button] that asks PTV again, if there's anything to ask. Android draws the one that goes around. */
    protected fun DrawScope.update(
        button: Button?,
        middle: Offset,
    ) {
        if (button == null || button == Button.Busy) return
        if (button == Button.Due) drawCircle(this@Easel.button, 14.dp.toPx(), middle)
        glyph(Glyphs.Again, middle, 18.dp.toPx(), if (button == Button.Due) onButton else quiet)
    }

    /** The middle of that button. Android's own layout has it there too. */
    protected val DrawScope.corner get() = Offset(size.width - (PAD + 16.dp).toPx(), (PAD + HEAD / 2).toPx())

    /** What it says in place of anything else, on up to three lines. */
    protected fun DrawScope.say(
        words: String,
        room: Rect,
    ) {
        val text = ruler.measure(words, Type.body.copy(textAlign = TextAlign.Center), TextOverflow.Ellipsis, maxLines = 3, constraints = upTo(room.width - 16.dp.toPx()))
        drawText(text, quiet, room.center - Offset(text.size.width / 2f, text.size.height / 2f))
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

    /** Where a row says where its line goes: beside its sign, on a line of its own between that and the strip when the text is large, or below it with no strip. */
    protected enum class Layout { Beside, Between, Below }

    /** A line, where it goes and how long until it leaves, with its next half hour below that. */
    protected fun DrawScope.row(
        shown: Shown,
        now: Long,
        card: Rect,
        layout: Layout,
    ) {
        val (near, way) = shown
        val due = way.best(now)
        val side = (if (layout == Layout.Below) 9.dp else 12.dp).toPx()
        val room = Rect(card.left + side, card.top, card.right - side, card.bottom)
        val strip = strip(way, now, room.width)
        val hasStrip = layout != Layout.Below && (says(way, strip, now) != null || strip.next.isNotEmpty())
        val toward = near.toward(way, due)
        val whole = LINE + (if (layout == Layout.Beside) 0.dp else TOWARD) + if (hasStrip) STRIP_SMALL + 3.dp else 0.dp
        var y = room.center.y - whole.toPx() / 2
        val middle = y + LINE.toPx() / 2
        val count = due?.let { count(it.at, it.counts(now), now) }
        val left = room.right - (count?.width ?: 0f)
        if (count != null) draw(count, left, middle)
        y += LINE.toPx()

        val most = minOf(room.width * if (layout == Layout.Between) 1f else 0.68f, left - room.left - 7.dp.toPx())
        if (layout == Layout.Beside) {
            beside(near.line, toward, most, left - room.left - 7.dp.toPx(), Offset(room.left, middle), spare = strip.next.isNotEmpty())
        } else {
            draw(sign(near.line, most, circled = layout != Layout.Below), room.left, middle)
            drawText(shrunk(toward, room.width, 14 downTo 12), strong, Offset(room.left, y))
            y += TOWARD.toPx()
        }
        if (hasStrip) ahead(near.line, way, strip, now, Offset(room.left, y + 3.dp.toPx()), room.width, inks(near.line))
    }

    /** One line with nothing around it. */
    protected fun DrawScope.small(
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
        val count = due?.let { count(it.at, it.counts(now), now) }
        val left = room.right - (count?.width ?: 0f)
        if (count != null) draw(count, left, middle)
        draw(sign(near.line, left - room.left - 7.dp.toPx(), circled = false), room.left, middle)
        drawText(shrunk(near.toward(way, due), room.width, 15 downTo 12), strong, Offset(room.left, first + 28.dp.toPx()))
        if (fits) ahead(near.line, way, strip(way, now, room.width), now, Offset(room.left, room.bottom - STRIP_SMALL.toPx()), room.width, inks(near.line, ground))
    }

    protected fun DrawScope.card(
        at: Rect,
        first: Boolean,
        last: Boolean,
    ) {
        val (above, below) = listOf(first, last).map { CornerRadius((if (it) round - PAD.toPx() else 0f).coerceAtLeast(SQUARE.toPx())) }
        drawPath(Path().apply { addRoundRect(RoundRect(at, above, above, below, below)) }, colours.item)
    }

    /** [way] with only the ones that a strip this [width] has room for. In the app the last one comes in from the edge, and here it would stay cut in half. */
    protected fun Density.strip(
        way: Way,
        now: Long,
        width: Float,
    ) = way.copy(next = way.soon(now).filter { (it.at - now) / 1_800f <= 1 - STRIP_SMALL.toPx() / width })

    /** What stands in for the [strip] when there is nothing to draw on it. */
    protected fun says(
        way: Way,
        strip: Way,
        now: Long,
    ): String? =
        when {
            way.bus.isNotEmpty() -> BUSES
            strip.next.isNotEmpty() -> null
            else -> way.ahead(now).filter { it.gone == Gone.No }.map { clock.time(it.at) }.distinct().drop(1).take(3).takeIf { it.isNotEmpty() }?.joinToString(prefix = "Then ")
        }

    protected fun DrawScope.ahead(
        line: Line,
        way: Way,
        strip: Way,
        now: Long,
        at: Offset,
        width: Float,
        inks: Inks,
    ) {
        val say = says(way, strip, now)
        if (say != null) return drawText(ruler.fitted(say, Type.small, upTo(width)), if (say != BUSES) quiet else if (turned) strong else colours.warning, at + Offset(0f, 2.dp.toPx()))
        if (strip.next.isNotEmpty()) strip(line, strip, now, at, width, inks)
    }

    protected fun DrawScope.strip(
        line: Line,
        way: Way,
        now: Long,
        at: Offset,
        width: Float,
        inks: Inks,
    ) {
        val smaller = STRIP_SMALL / STRIP
        inset(at.x, at.y, size.width - at.x - width / smaller, size.height - at.y - STRIP.toPx()) {
            scale(smaller, Offset.Zero) { strip(way, now, inks, Drawing(Glyphs.of(line)), Drawing(Glyphs.Remove)) }
        }
    }

    /** A name in the first of these [sizes] that fits, with narrower letters if need be and at last without the way there. */
    private fun whole(
        text: String,
        width: Float,
        sizes: IntProgression,
        weight: FontWeight = FontWeight.SemiBold,
    ): TextLayoutResult? = listOf(text, VIA.replace(text, "")).distinct().firstNotNullOfOrNull { name -> sizes.firstNotNullOfOrNull { size -> name(name, width, size, weight).takeIf { !it.isCut } } }

    private fun name(
        text: String,
        width: Float,
        size: Int,
        weight: FontWeight,
    ) = ruler.fitted(text, Type.body.copy(fontSize = size.sp, fontWeight = weight), upTo(width))

    /** A name in one of these [sizes]. When that doesn't fit it grows no larger than others see it, and then it's cut off. */
    protected fun shrunk(
        text: String,
        width: Float,
        sizes: IntProgression,
        weight: FontWeight = FontWeight.SemiBold,
    ): TextLayoutResult {
        val least = ceil(sizes.last / grown).toInt()
        return whole(text, width, sizes, weight) ?: whole(text, width, sizes.last - 1 downTo least, weight) ?: name(VIA.replace(text, ""), width, least, weight)
    }

    /**
     * A line's sign, up to [most] wide, and where it goes beside that, in this [width] from [at]. The vehicle in front of
     * the name goes when the words need its room, if it's there to [spare].
     */
    protected fun DrawScope.beside(
        line: Line,
        toward: String,
        most: Float,
        width: Float,
        at: Offset,
        spare: Boolean,
        sizes: IntProgression = 15 downTo 12,
    ) {
        val room = { sign: Sign -> width - sign.width - 7.dp.toPx() }
        val sign = sign(line, most, circled = true).let { if (spare && (it.name.isCut || whole(toward, room(it), sizes) == null)) sign(line, most, circled = false) else it }
        draw(sign, at.x, at.y)
        val text = shrunk(toward, room(sign), sizes)
        drawText(text, strong, Offset(at.x + sign.width + 7.dp.toPx(), at.y - text.size.height / 2f))
    }

    /** How long until something leaves, or when it does. */
    protected class Count(
        val number: TextLayoutResult,
        val unit: TextLayoutResult?,
        val width: Float,
    )

    /** Only what [counts] down is in minutes. A [huge] one is for a widget with little else on it. */
    protected fun DrawScope.count(
        at: Long,
        counts: Boolean,
        now: Long,
        huge: Boolean = false,
    ): Count {
        val minutes = if (counts) minutesTo(at, now) else null
        val style = if (minutes == null) Type.time.copy(fontSize = if (huge) 36.sp else 19.sp) else Type.minutes.copy(fontSize = if (huge) 46.sp else 26.sp)
        val number = ruler.measure(if (minutes == null) clock.time(at) else if (minutes == 0L) "Now" else "$minutes", style.copy(lineHeight = if (huge) 46.sp else 26.sp), maxLines = 1)
        val unit = if (minutes != null && minutes > 0) ruler.measure("min", Type.tiny.copy(fontSize = if (huge) 16.sp else 12.sp, fontWeight = FontWeight.Medium), maxLines = 1) else null
        return Count(number, unit, number.size.width + (unit?.let { it.size.width + 3.dp.toPx() } ?: 0f))
    }

    protected fun DrawScope.draw(
        count: Count,
        left: Float,
        middle: Float,
    ) {
        val top = middle - count.number.size.height / 2f
        drawText(count.number, strong, Offset(left, top))
        if (count.unit != null) drawText(count.unit, strong, Offset(left + count.width - count.unit.size.width, top + count.number.firstBaseline - count.unit.firstBaseline))
    }

    /** A line's name in its own colour, after its vehicle in a circle when it's [circled]. */
    protected class Sign(
        val line: Line,
        val name: TextLayoutResult,
        val circled: Boolean,
        val width: Float,
    )

    /** A line's sign, up to [most] wide. */
    protected fun DrawScope.sign(
        line: Line,
        most: Float,
        circled: Boolean,
    ): Sign {
        val around = (EDGE * 2 + if (circled) CIRCLE + GAP else 0.dp).toPx()
        val name = shrunk(line.name, most - around, 14 downTo 10, FontWeight.Bold)
        return Sign(line, name, circled, around + name.size.width)
    }

    protected fun DrawScope.draw(
        sign: Sign,
        left: Float,
        middle: Float,
    ) {
        val fill = sign.line.fill
        val coat = if (turned) fill.ink else sign.line.coat
        val side = CIRCLE.toPx()
        val start = if (sign.circled) left + side + GAP.toPx() else left
        if (sign.circled) {
            val centre = Offset(left + side / 2, middle)
            drawCircle(coat, side / 2, centre)
            glyph(Glyphs.of(sign.line), centre, side * 0.65f, if (turned) fill else coat.ink)
        }
        drawRoundRect(if (turned) fill.ink else fill, Offset(start, middle - side / 2), Size(left + sign.width - start, side), CornerRadius(6.dp.toPx()))
        drawText(sign.name, if (turned) fill else fill.ink, Offset(start + EDGE.toPx(), middle - sign.name.size.height / 2f))
    }

    protected val TextLayoutResult.isCut get() = isLineEllipsized(0)

    protected fun DrawScope.glyph(
        icon: ImageVector,
        middle: Offset,
        side: Float,
        ink: Color,
    ) = translate(middle.x - side / 2, middle.y - side / 2) { with(Drawing(icon)) { draw(Size(side, side), colorFilter = ColorFilter.tint(ink)) } }

    protected fun upTo(width: Float) = Constraints(maxWidth = width.toInt().coerceAtLeast(0))

    enum class Button { Update, Due, Busy }

    protected companion object {
        const val LARGEST = 1.3f
        const val SMALLEST = 0.8f

        /** What a line's name and how long until it leaves need beside each other, in dp. */
        const val LEAST_WIDTH = 165f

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

        val STRIP_SMALL = 24.dp

        /** Where a line goes, on a line of its own. */
        val TOWARD = 20.dp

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
