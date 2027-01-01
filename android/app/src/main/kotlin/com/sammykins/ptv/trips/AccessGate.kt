package com.sammykins.ptv.trips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.warning

internal const val ACCESS_UNKNOWN = "Step-free access unknown"

@Composable
internal fun AccessGate(detail: String, modifier: Modifier = Modifier, onReveal: () -> Unit) {
    Column(modifier, Arrangement.spacedBy(10.dp)) {
        Text(ACCESS_UNKNOWN, Modifier.semantics { heading() }, style = Type.title)
        Text(detail, style = Type.body)
        Button(onClick = onReveal) { Text("Show trips anyway", style = Type.body) }
    }
}

@Composable
internal fun AccessWarning(detail: String, modifier: Modifier = Modifier) {
    Text("$ACCESS_UNKNOWN — $detail", modifier, color = MaterialTheme.colorScheme.warning, style = Type.small)
}
