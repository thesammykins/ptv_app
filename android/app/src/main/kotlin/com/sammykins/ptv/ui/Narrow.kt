package com.sammykins.ptv.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrain
import kotlin.math.ceil

/** A name whose letters get narrower when it's a little too long for its line, as on signs. One that's longer still wraps, or is cut off. */
@Composable
fun Name(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    colour: Color = LocalContentColor.current,
    maxLines: Int = 2,
) {
    val ruler = rememberTextMeasurer()
    val fit = remember(ruler, text, style, maxLines) { Fit(ruler, text, style, maxLines) }
    Layout(modifier.semantics { this.text = AnnotatedString(text) }.drawBehind { fit.laid?.let { drawText(it, colour) } }, fit)
}

/** The least width that holds it all on one line. */
private val TextLayoutResult.whole get() = ceil(multiParagraph.maxIntrinsicWidth)

/** [text] in letters narrow enough for one line of [room], as [Name] draws it. */
fun TextMeasurer.fitted(
    text: String,
    style: TextStyle,
    room: Constraints,
    maxLines: Int = 1,
): TextLayoutResult {
    val lay = { family: FontFamily? -> measure(text, style.copy(fontFamily = family), TextOverflow.Ellipsis, maxLines = maxLines, constraints = room) }
    val plain = lay(style.fontFamily)
    val narrowest = if (plain.whole <= room.maxWidth) return plain else lay(NARROWER.last())
    if (narrowest.whole > room.maxWidth) return if (maxLines == 1) narrowest else plain
    // Every step takes about as much off, so the widest that fits is this one or the next.
    val step = (plain.whole - narrowest.whole) / NARROWER.size
    val first = ((plain.whole - room.maxWidth) / step).toInt() - 1
    return NARROWER.drop(first.coerceAtLeast(0)).firstNotNullOf { family -> lay(family).takeIf { it.whole <= room.maxWidth } }
}

private class Fit(
    private val ruler: TextMeasurer,
    private val text: String,
    private val style: TextStyle,
    private val maxLines: Int,
) : MeasurePolicy {
    var laid by mutableStateOf<TextLayoutResult?>(null)
        private set

    private fun fitted(room: Constraints) = ruler.fitted(text, style, room, maxLines)

    /** With all the room it wants. */
    private fun lay(family: FontFamily? = style.fontFamily) = ruler.measure(text, style.copy(fontFamily = family), TextOverflow.Ellipsis, maxLines = maxLines)

    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ) = fitted(constraints.copy(minHeight = 0)).let {
        laid = it
        val size = constraints.constrain(it.size)
        layout(size.width, size.height) {}
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ) = lay().let { plain ->
        val word = ceil(plain.multiParagraph.minIntrinsicWidth)
        // One word can't wrap, but it can be narrower.
        if (word < plain.whole) word else lay(NARROWER.last()).whole
    }.toInt()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ) = lay().whole.toInt()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ) = fitted(Constraints(maxWidth = width)).size.height

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ) = fitted(Constraints(maxWidth = width)).size.height
}
