package com.sammykins.ptv.nearby

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Screen
import com.sammykins.ptv.Screens
import com.sammykins.ptv.saved.Label
import com.sammykins.ptv.saved.Saved
import com.sammykins.ptv.saved.icon
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.FloatingRow
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LARGE
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.above
import com.sammykins.ptv.ui.arrives
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.springy
import com.sammykins.ptv.ui.travels

/** What travels between the dock and the field that it turns into. */
const val FIND = "find"

/** Where to go, at the thumb's end of the screen. Home and work are one tap away once the rider has said where they are. */
@Composable
fun Dock(
    saved: Saved,
    screens: Screens,
    modifier: Modifier = Modifier,
) = FloatingRow(modifier) {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().above(2f).travels(FIND, null, above = 3f).arrives().shadow(6.dp, CircleShape, clip = false).background(MaterialTheme.colorScheme.primaryContainer, CircleShape))
        Row(Modifier.above(4f).arrives().fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val presses = rememberPresses()
            Row(
                Modifier
                    .weight(1f)
                    .springy(presses, Corners(24.dp), 14.dp, Color.Transparent)
                    .clickable(presses, LocalIndication.current, role = Role.Button) { screens.open(Screen.Search(null)) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                // Large words need its room.
                if (LocalDensity.current.fontScale <= LARGE) Icon(Glyphs.Search, null, Modifier.size(22.dp), ink)
                Text("Where to?", color = ink, style = Type.field, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            for (label in Label.entries) {
                val place = saved.places.find { it.label == label }?.place
                Side(label.icon, label.name) { screens.open(if (place == null) Screen.Search(null, label) else Screen.Trips(null, place)) }
            }
            Side(Glyphs.Settings, "Settings") { screens.open(Screen.Settings) }
        }
    }
}

@Composable
private fun Side(
    icon: ImageVector,
    name: String,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    Box(
        Modifier
            .springy(presses, Corners(24.dp), 14.dp, Color.Transparent)
            .clickable(presses, LocalIndication.current, role = Role.Button, onClick = onClick)
            .size(48.dp),
        Alignment.Center,
    ) { Icon(icon, name, Modifier.size(24.dp), MaterialTheme.colorScheme.onPrimaryContainer) }
}
