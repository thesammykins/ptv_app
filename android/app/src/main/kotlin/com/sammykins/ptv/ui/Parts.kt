package com.sammykins.ptv.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Line

val Line.fill: Color get() = colour?.let { Color(0xFF000000 or it.toLong()) } ?: Color(0xFF5F6570)

/** Black or white, whichever is easier to read on this colour. */
val Color.ink: Color get() = if (1.05f / (luminance() + 0.05f) > (luminance() + 0.05f) / 0.05f) Color.White else Color.Black

/** A line's name in its own colour, with what kind of vehicle it is. */
@Composable
fun LineChip(
    line: Line,
    modifier: Modifier = Modifier,
    small: Boolean = false,
) {
    val ink = line.fill.ink
    Row(
        modifier
            .clip(RoundedCornerShape(if (small) 6.dp else 8.dp))
            .background(line.fill)
            .padding(start = if (small) 5.dp else 6.dp, end = if (small) 7.dp else 8.dp, top = if (small) 2.dp else 3.dp, bottom = if (small) 2.dp else 3.dp),
        horizontalArrangement = Arrangement.spacedBy(if (small) 4.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyphs.of(line.kind), line.kind.word(), Modifier.size(14.dp), tint = ink)
        Text(line.name, color = ink, style = if (small) Type.small else Type.body, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A line and where it's going. With large text there isn't room for both side by side. */
@Composable
fun LineAndSign(
    line: Line,
    toward: String,
    modifier: Modifier = Modifier,
    small: Boolean = false,
) {
    val sign = @Composable { Text(toward, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    if (LocalDensity.current.fontScale > LARGE) {
        Column(modifier, Arrangement.spacedBy(4.dp)) {
            LineChip(line, small = small)
            sign()
        }
    } else {
        Row(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            LineChip(line, small = small)
            sign()
        }
    }
}

private const val LARGE = 1.3f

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
) = BigButton(text, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, modifier, enabled, onClick)

/** Something to do that isn't the point of the screen. */
@Composable
fun SideButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = BigButton(text, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, modifier, true, onClick)

@Composable
private fun BigButton(
    text: String,
    colour: Color,
    ink: Color,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 14.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .springy(presses, Corners(28.dp), 16.dp, colour)
            .clickable(presses, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp),
        Alignment.Center,
    ) { Text(text, color = ink, style = Type.button) }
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
