package com.sammykins.ptv.walk

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.quiet
import kotlin.math.roundToInt

/** The distance beside a turn is how far to go after it. */
@Composable
fun TurnList(walk: Footpath, goal: String, gone: Double) {
    val colours = MaterialTheme.colorScheme
    Column(Modifier.background(colours.item, Corners(28.dp).shape()).padding(horizontal = 18.dp, vertical = 10.dp)) {
        val turns = walk.turns + Turn(goal, walk.metres, Turn.Direction.Goal)
        turns.forEachIndexed { i, turn ->
            val next = turns.getOrNull(i + 1)
            val colour = if (next != null && next.at < gone) colours.quiet else colours.onSurface
            val icon = when (turn.direction) {
                Turn.Direction.Goal -> Glyphs.Address
                Turn.Direction.Left -> Glyphs.Left
                Turn.Direction.Right -> Glyphs.Right
                Turn.Direction.Ahead -> Glyphs.Ahead
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(24.dp), colour)
                Text(turn.text, Modifier.weight(1f), color = colour, style = Type.body)
                if (next != null) {
                    val metres = next.at - turn.at
                    val length = if (metres < 995) "${(metres / 10).roundToInt().coerceAtLeast(1) * 10} m" else "%.1f km".format(metres / 1000)
                    Text(length, color = colours.quiet, style = Type.small)
                }
            }
        }
    }
}
