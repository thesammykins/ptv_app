package com.sammykins.ptv.saved

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Place
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.PlaceRow
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.stopName

val Label?.icon: ImageVector
    get() =
        when (this) {
            Label.Home -> Glyphs.Home
            Label.Work -> Glyphs.Work
            null -> Glyphs.Star
        }

/** Saves a place as home, as work or by its own name, or forgets it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveSheet(
    saved: Saved,
    place: Place,
    onDismiss: () -> Unit,
) = ModalBottomSheet(onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle = null) {
    val had = saved.find(place)
    Title(had?.name ?: "Save as", Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 14.dp))
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 14.dp), Arrangement.spacedBy(SEAM)) {
        if (had != null) {
            PlaceRow(Glyphs.Remove, "Remove", "", Corners.down(0, 1)) {
                saved.remove(place)
                onDismiss()
            }
        } else {
            val choices = Label.entries + null
            choices.forEachIndexed { i, label ->
                val now = label?.let { saved.places.find { it.label == label } }?.place
                PlaceRow(label.icon, label?.name ?: stopName(place.name), now?.let { "Now ${stopName(it.name)}" }.orEmpty(), Corners.down(i, choices.size)) {
                    saved.save(place, label)
                    onDismiss()
                }
            }
        }
    }
}
