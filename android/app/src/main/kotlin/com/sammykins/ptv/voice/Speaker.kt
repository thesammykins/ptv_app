package com.sammykins.ptv.voice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CheckableDropdownMenuItem
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.SideIcon
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.field

/** Shows whether the app would talk now. A tap opens the choices for this trip, and holding it stops the talking or starts it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Speaker(
    speech: Speech,
    usual: Speech,
    modifier: Modifier = Modifier,
    onChange: (Speech) -> Unit,
) {
    val headphones = rememberHeadphones()
    val heard = speech.isHeard(headphones)
    val motion = MaterialTheme.motionScheme
    var open by remember { mutableStateOf(false) }
    val change = { it: Speech ->
        open = false
        onChange(it)
    }
    // The tick says it already.
    val plain = MenuDefaults.selectableItemColors(containerColor = Color.Transparent, selectedContainerColor = Color.Transparent)
    Box(modifier) {
        SideIcon("$NAME, ${if (heard) speech.detail.label else "silent"}", if (heard) "Mute" else "Speak", onHold = { change(speech.held(usual, headphones)) }, onClick = { open = true }) {
            AnimatedContent(heard, transitionSpec = { fadeIn(motion.fastEffectsSpec()) + scaleIn(motion.fastSpatialSpec(), 0.6f) togetherWith fadeOut(motion.fastEffectsSpec()) }, label = "speaker") {
                Icon(if (it) Glyphs.Loud else Glyphs.Silent, null, Modifier.size(24.dp))
            }
        }
        DropdownMenuPopup(open, { open = false }) {
            DropdownMenuGroup(MenuDefaults.groupShape(0, 1), containerColor = MaterialTheme.colorScheme.field, shadowElevation = 10.dp) {
                CHOICES.forEachIndexed { i, it ->
                    SelectableDropdownMenuItem(it == speech.detail, { change(speech.saying(it)) }, { Words(it.label) }, MenuDefaults.itemShape(i, CHOICES.size), colors = plain, trailingContent = { Tick(it == speech.detail) })
                }
                Spacer(Modifier.height(12.dp))
                CheckableDropdownMenuItem(speech.headphonesOnly, { change(speech.copy(headphonesOnly = it)) }, { Words(ONLY) }, MenuDefaults.itemShape(0, 1), colors = plain, trailingContent = { Tick(speech.headphonesOnly) })
            }
        }
    }
}

@Composable
private fun Words(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurface, style = Type.body)

@Composable
private fun Tick(on: Boolean) {
    if (on) Icon(Glyphs.Done, null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
}
