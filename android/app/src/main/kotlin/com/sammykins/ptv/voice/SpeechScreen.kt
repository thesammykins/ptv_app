package com.sammykins.ptv.voice

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.nearby.rememberAsk
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.Glyphs
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.SEAM
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.item
import com.sammykins.ptv.ui.rememberPresses
import com.sammykins.ptv.ui.springy

const val NAME = "Spoken directions"
internal const val ONLY = "Only with headphones"
internal val CHOICES = Detail.entries - Detail.Nothing + Detail.Nothing

/** What the app says on every trip. */
@Composable
fun SpeechScreen(
    parts: Parts,
    onBack: () -> Unit,
) = Column(Modifier.fillMaxSize()) {
    val said by parts.speech.said.collectAsStateWithLifecycle()
    val ask = rememberAsk(parts.whereabouts)
    TopBar(onBack) { Title(NAME) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
        Choices(said ?: Speech()) {
            parts.speech.choose(it)
            if (it.detail == Detail.Turns) ask()
        }
    }
}

/** Asks what to say out loud, on the rider's first trip. Closing it keeps what it shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeechSheet(onDone: (Speech) -> Unit) {
    var speech by remember { mutableStateOf(Speech()) }
    val done = { onDone(speech) }
    ModalBottomSheet(done, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle = null) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Title("What should Connie say out loud?", Modifier.padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 14.dp))
            Choices(speech) { speech = it }
        }
        MainButton("Done", onClick = done)
    }
}

/** How much to say, and to whom. A tap on a choice says something of the kind, as long as it would be heard now. */
@Composable
private fun Choices(
    speech: Speech,
    onChange: (Speech) -> Unit,
) {
    val voice = rememberVoice()
    val headphones = rememberHeadphones()
    Column(Modifier.selectableGroup()) {
        CHOICES.forEachIndexed { i, it ->
            val presses = rememberPresses()
            val on = it == speech.detail
            val pick = {
                val now = speech.saying(it)
                voice.stop()
                if (now.isHeard(headphones)) voice.say(SAMPLES.getValue(it))
                onChange(now)
            }
            Choice(Modifier.springy(presses, Corners.down(i, CHOICES.size), Corners.GROUP, MaterialTheme.colorScheme.item).selectable(on, presses, LocalIndication.current, role = Role.RadioButton, onClick = pick), it.label) {
                if (on) Icon(Glyphs.Done, null, Modifier.size(22.dp), MaterialTheme.colorScheme.primary)
            }
            if (i < CHOICES.lastIndex) Spacer(Modifier.padding(top = SEAM))
        }
    }
    val presses = rememberPresses()
    val toggle = { on: Boolean ->
        if (on && !headphones) voice.stop()
        onChange(speech.copy(headphonesOnly = on))
    }
    Choice(Modifier.padding(vertical = 14.dp).springy(presses, Corners.down(0, 1), Corners.GROUP, MaterialTheme.colorScheme.item).toggleable(speech.headphonesOnly, presses, LocalIndication.current, role = Role.Switch, onValueChange = toggle), ONLY) {
        Switch(speech.headphonesOnly, null)
    }
}

@Composable
private fun Choice(
    modifier: Modifier,
    name: String,
    end: @Composable RowScope.() -> Unit,
) = Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Text(name, Modifier.weight(1f), style = Type.body)
    end()
}

private val SAMPLES =
    mapOf(
        Detail.GetOff to "Get off in 2 minutes at Clifton Hill. Then walk 5 minutes to the 86 tram.",
        Detail.Steps to "The 86 tram to Waterfront City Docklands leaves in 2 minutes.",
        Detail.Turns to "Turn left onto the path.",
    )
