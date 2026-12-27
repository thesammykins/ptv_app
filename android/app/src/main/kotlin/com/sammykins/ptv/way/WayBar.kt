package com.sammykins.ptv.way

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.planner.Line
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.LocalClock
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.coat
import com.sammykins.ptv.ui.ink
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.springy

/** The trip under way, below the screens that the rider looks at in the meantime. */
@Composable
fun WayBar(
    following: Following,
    now: Long,
    onClick: (Line?) -> Unit,
) {
    val step = following.stepAt(now, LocalClock.current)
    val presses = rememberPresses()
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(start = 10.dp, end = 10.dp, bottom = 12.dp)
            .fillMaxWidth()
            .shadow(6.dp, RoundedCornerShape(28.dp), clip = false)
            .springy(presses, Corners(28.dp), 16.dp, MaterialTheme.colorScheme.primaryContainer)
            .clickable(presses, LocalIndication.current, onClickLabel = "Go back to your trip", role = Role.Button) { onClick(step.line) }
            .heightIn(min = 64.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(step.todo, color = ink, style = Type.field, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (step.brief.isNotEmpty()) Text(step.brief, color = ink, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        step.line?.let { Icon(Glyphs.of(it.kind), it.name, Modifier.clip(CircleShape).background(it.coat).padding(6.dp).size(16.dp), it.coat.ink) }
    }
}
