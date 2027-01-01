package com.sammykins.ptv.way

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.trips.AccessWarning
import com.sammykins.ptv.trips.Itinerary
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.quiet
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.springy
import com.sammykins.ptv.ui.warning

/** The ways that the rider can still go, for one who'd rather not go the way the app chose. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OtherWays(
    following: Following,
    ways: List<Itinerary>,
    now: Long,
    onDismiss: () -> Unit,
    onTake: (Itinerary) -> Unit,
) {
    val switch = following.switch ?: return
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismiss, sheetState = sheet, shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle = null) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 14.dp), Arrangement.spacedBy(SEAM)) {
            ways.forEachIndexed { i, way -> Option(way, switch.name(way, ways, now), now, Corners.down(i, ways.size), on = way === following.itinerary) { onTake(way) } }
        }
    }
}

@Composable
private fun Option(
    way: Itinerary,
    name: Pair<String, String>,
    now: Long,
    corners: Corners,
    on: Boolean,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .springy(presses, corners, Corners.GROUP, if (on) colours.secondaryContainer else colours.item, on)
            .selectable(on, presses, LocalIndication.current, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        if (way.bused == null) Text(LocalClock.current.on(way.arrive, now), Modifier.widthIn(min = 68.dp), style = Type.title)
        Column(Modifier.weight(1f)) {
            Text(name.first, style = Type.body)
            if (name.second.isNotEmpty()) Text(name.second, color = colours.quiet, style = Type.small)
            way.tight?.let { Text(it.replaceFirstChar(Char::uppercase), color = colours.warning, style = Type.small) }
            if (way.unknown.isNotEmpty()) AccessWarning(way.unknown)
        }
    }
}
