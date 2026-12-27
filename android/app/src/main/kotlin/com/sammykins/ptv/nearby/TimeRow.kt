package com.sammykins.ptv.nearby

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.LocalRoom
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.arrives
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.toward
import kotlin.math.roundToInt

/** Something to choose from a row. It's struck out when it's [off]. */
data class Choice(
    val text: String,
    val off: Boolean = false,
)

/** How much wider the chosen one is than the others. */
private const val WIDER = 0.7f

/**
 * Choices side by side below a card, as wide as it is. The chosen one is wider and round. They scroll when there are
 * more than fit. The row at the bottom [ends] the card, and is round there.
 */
@Composable
fun TimeRow(
    choices: List<Choice>,
    chosen: Int,
    ends: Boolean,
    onChoose: (Int) -> Unit,
) {
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val on = choices.indices.map { animateFloatAsState(if (it == chosen) 1f else 0f, spring, label = "chosen") }
    val scroll = rememberScrollState()
    val room = LocalRoom.current.pane - 20.dp
    val sight = remember { BringIntoViewRequester() }
    LaunchedEffect(chosen) { sight.bringIntoView() }
    Layout(
        { choices.forEachIndexed { i, it -> Piece(it, i == chosen, on[i], corners(i, choices.size, ends), if (i == chosen) Modifier.bringIntoViewRequester(sight) else Modifier) { onChoose(i) } } },
        Modifier.arrives(1).padding(top = SEAM, start = 10.dp, end = 10.dp).fillMaxWidth().horizontalScroll(scroll),
    ) { pieces, _ ->
        val gap = SEAM.roundToPx()
        val all = room.roundToPx() - gap * (pieces.size - 1)
        // Each gets the same share, or as much as its words need.
        val share = all / (pieces.size + WIDER)
        val least = pieces.map { maxOf(share, it.maxIntrinsicWidth(Constraints.Infinity).toFloat(), 56.dp.toPx()) }
        val grown = least.mapIndexed { i, it -> it + share.coerceAtMost(it) * WIDER * on[i].value }
        // The spring goes a little past its end, and the row's own ends stay where they are.
        val fit = if (least.sum() <= all + 1) all / grown.sum() else 1f
        val placed = pieces.mapIndexed { i, it -> it.measure(Constraints.fixedWidth((grown[i] * fit).roundToInt())) }
        val at = placed.runningFold(0) { x, it -> x + it.width + gap }
        layout(at.last() - gap, placed.maxOf { it.height }) { placed.forEachIndexed { i, it -> it.place(at[i], 0) } }
    }
}

private fun corners(
    i: Int,
    count: Int,
    ends: Boolean,
) = Corners(8.dp, 8.dp, if (ends && i == count - 1) 24.dp else 8.dp, if (ends && i == 0) 24.dp else 8.dp)

@Composable
private fun Piece(
    choice: Choice,
    chosen: Boolean,
    on: State<Float>,
    corners: Corners,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val colour by animateColorAsState(if (chosen) colours.secondaryContainer else colours.item, MaterialTheme.motionScheme.fastEffectsSpec(), label = "colour")
    Box(
        modifier
            .graphicsLayer {
                shape = corners.toward(Corners(24.dp), on.value).shape()
                clip = true
            }.drawBehind { drawRect(colour) }
            .selectable(chosen, rememberPresses(), LocalIndication.current, role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
        Alignment.Center,
    ) {
        Text(
            choice.text,
            color = if (chosen) colours.onSecondaryContainer else if (choice.off) colours.quiet else colours.onBackground,
            style = if (chosen) Type.field else Type.body,
            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
            textDecoration = if (choice.off) TextDecoration.LineThrough else null,
            maxLines = 1,
        )
    }
}
