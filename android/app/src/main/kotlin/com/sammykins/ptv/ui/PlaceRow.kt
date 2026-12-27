package com.sammykins.ptv.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** A place to choose, with where it is and how far [away]. [what] says aloud what the icon means, when that isn't in the words. */
@Composable
fun PlaceRow(
    icon: ImageVector,
    name: String,
    where: String,
    corners: Corners,
    what: String? = null,
    away: String? = null,
    onClick: () -> Unit,
) {
    val presses = rememberPresses()
    Row(
        Modifier
            .fillMaxWidth()
            .springy(presses, corners, Corners.GROUP, MaterialTheme.colorScheme.item)
            .clickable(presses, LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, what, Modifier.size(22.dp), MaterialTheme.colorScheme.quiet)
        val large = LocalDensity.current.fontScale > LARGE
        val distance = @Composable { if (away != null) Text(away, color = MaterialTheme.colorScheme.quiet, style = Type.small) }
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.body)
            if (where.isNotEmpty()) Text(where, color = MaterialTheme.colorScheme.quiet, style = Type.small)
            if (large) distance()
        }
        if (!large) distance()
    }
}
