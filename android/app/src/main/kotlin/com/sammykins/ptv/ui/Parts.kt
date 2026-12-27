package com.sammykins.ptv.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.sammykins.ptv.planner.Kind
import com.sammykins.ptv.planner.Line

val Line.fill: Color get() = colour?.let { Color(0xFF000000 or it.toLong()) } ?: Color(0xFF5F6570)

/** PTV's colour for this kind of service, as on its signs, and for the vehicle wherever it's drawn. V/Line and its coaches have theirs as their own already. */
val Line.coat: Color
    get() =
        when {
            kind == Kind.Train && live -> Color(0xFF0072CE)
            kind == Kind.Tram -> Color(0xFF78BE20)
            kind == Kind.Bus -> Color(0xFFFF8200)
            else -> fill
        }

/** This line's colour for a stroke on [ground]. Signs and cards keep PTV's own. */
fun Line.on(ground: Color): Color = fill.on(ground)

/** This colour, or a lighter one where [ground] is dark and it would get lost, such as the Lilydale line's navy. */
fun Color.on(ground: Color): Color {
    var colour = this
    if (ground.luminance() > 0.5f) return colour
    val (hue, vivid, light) = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
    var more = light
    // Each step is a little lighter and as vivid, where mixing in white would leave it grey.
    while (colour.luminance() + 0.05f < 3 * (ground.luminance() + 0.05f)) {
        more += 0.03f
        colour = Color.hsl(hue, vivid, more.coerceAtMost(1f))
    }
    return colour
}

/** Black or white, whichever is easier to read on this colour. */
val Color.ink: Color get() = if (1.05f / (luminance() + 0.05f) > (luminance() + 0.05f) / 0.05f) Color.White else Color.Black

/** A line's sign: the kind of service in a circle, then its name in its own colour. */
@Composable
fun LineChip(
    line: Line,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    /** Whether it's on the line's own colour. */
    turned: Boolean = false,
) {
    val style = if (small) Type.small else Type.body
    val space = if (small) 2.dp else 3.dp
    val side = with(LocalDensity.current) { style.lineHeight.toDp() } + space * 2
    val (coat, fill) = if (turned) line.fill.ink to line.fill.ink else line.coat to line.fill
    val (mark, ink) = if (turned) line.fill to line.fill else coat.ink to fill.ink
    Row(modifier, Arrangement.spacedBy(space), Alignment.CenterVertically) {
        Box(Modifier.size(side).clip(CircleShape).background(coat), Alignment.Center) { Icon(Glyphs.of(line.kind), line.kind.word(), Modifier.size(side * 0.6f), mark) }
        Text(
            line.name,
            Modifier.clip(RoundedCornerShape(7.dp)).background(fill).padding(horizontal = 7.dp, vertical = space),
            ink,
            style = style,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A line and where it's going. */
@Composable
fun LineAndSign(
    line: Line,
    toward: String,
    modifier: Modifier = Modifier,
    small: Boolean = false,
) = LineAnd(line, modifier, small) { Text(toward, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis) }

/** A line and its [sign], which goes below when the text is large or a word of it wouldn't fit beside the line. */
@Composable
fun LineAnd(
    line: Line,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    turned: Boolean = false,
    chipModifier: Modifier = Modifier,
    sign: @Composable () -> Unit,
) = Layout({
    LineChip(line, chipModifier, small, turned)
    sign()
}, modifier) { (chip, sign), room ->
    val loose = room.copy(minWidth = 0, minHeight = 0)
    val first = chip.measure(loose)
    val x = first.width + 8.dp.roundToPx()
    if (fontScale <= LARGE && x + sign.minIntrinsicWidth(room.maxHeight) <= room.maxWidth) {
        val second = sign.measure(loose.copy(maxWidth = room.maxWidth - x))
        val height = maxOf(first.height, second.height)
        layout(room.constrainWidth(x + second.width), height) {
            first.placeRelative(0, (height - first.height) / 2)
            second.placeRelative(x, (height - second.height) / 2)
        }
    } else {
        val second = sign.measure(loose)
        val y = first.height + 4.dp.roundToPx()
        layout(room.constrainWidth(maxOf(first.width, second.width)), y + second.height) {
            first.placeRelative(0, 0)
            second.placeRelative(0, y)
        }
    }
}

/** Text this large leaves no room for two things side by side. */
const val LARGE = 1.3f

/** Room for a time in a column of them, however large the text is. */
@Composable
fun timeWidth(): Dp = maxOf(48.dp, with(LocalDensity.current) { Type.small.fontSize.toDp() } * 2.8f)

/** The bar at the top of every screen but the first. */
@Composable
fun TopBar(
    onBack: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack), Alignment.Center) {
        Icon(Glyphs.Back, "Back", Modifier.size(22.dp))
    }
    content()
}

@Composable
fun Title(
    text: String,
    modifier: Modifier = Modifier,
) = Text(text, modifier, style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)

/** The one main thing to do on a screen. */
@Composable
fun MainButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = BigButton(text, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, modifier.then(BUTTONS).fillMaxWidth(), Corners(28.dp), enabled, onClick)

/** Things to do that aren't the point of the screen, side by side. */
@Composable
fun SideButtons(buttons: List<Pair<String, () -> Unit>>) =
    Row(BUTTONS.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(SEAM)) {
        buttons.forEachIndexed { i, (text, onClick) ->
            val start = if (i == 0) 28.dp else 8.dp
            val end = if (i == buttons.lastIndex) 28.dp else 8.dp
            BigButton(text, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, Modifier.weight(1f).fillMaxHeight(), Corners(start, end, end, start), true, onClick)
        }
    }

private val BUTTONS = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 14.dp)

@Composable
private fun BigButton(
    text: String,
    colour: Color,
    ink: Color,
    modifier: Modifier,
    corners: Corners,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.38f)
            .springy(presses, corners, 16.dp, colour)
            .clickable(presses, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp),
        Alignment.Center,
    ) { Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), ink, textAlign = TextAlign.Center, style = Type.button) }
}

@Composable
fun TextLink(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = Box(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 24.dp), Alignment.CenterStart) {
    Text(text, color = MaterialTheme.colorScheme.primary, style = Type.body, fontWeight = FontWeight.Medium)
}

/** One of a row of buttons that belong together. When they're a choice, the one that is [on] is round and coloured. */
@Composable
fun Piece(
    corners: Corners,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean? = null,
    role: Role = Role.Button,
    colour: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: @Composable BoxScope.() -> Unit,
) {
    val presses = rememberPresses()
    val surface = modifier.springy(presses, corners, Corners.ROW, if (on == true) colour else MaterialTheme.colorScheme.field, on == true)
    val press =
        if (on == null) {
            surface.clickable(presses, LocalIndication.current, role = role, onClick = onClick)
        } else {
            surface.selectable(on, presses, LocalIndication.current, role = role, onClick = onClick)
        }
    Box(press.heightIn(min = 48.dp).padding(horizontal = 14.dp), Alignment.Center, content = content)
}
