package com.sammykins.ptv.server

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.SideButtons
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.Type
import kotlinx.coroutines.launch

/** Asks before joining, because any web page can open the app with an invitation. */
@Composable
fun JoinSheet(
    server: Server,
    invitation: Invitation,
    onDone: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var joining by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    ServerSheet({ onDone(false) }) {
        Title("Join ${invitation.host}?", WORDS.padding(top = 24.dp))
        Text("Whoever runs it can see which lines you look up, so roughly where you go.", WORDS.padding(top = 4.dp, bottom = 10.dp), style = Type.body)
        problem?.let { Text(it, WORDS.padding(bottom = 4.dp), MaterialTheme.colorScheme.error, style = Type.body) }
        MainButton(if (joining) "Joining" else "Join", enabled = !joining) {
            joining = true
            problem = null
            scope.launch {
                when (server.join(invitation, Build.MODEL)) {
                    Server.Answer.Joined -> onDone(true)
                    Server.Answer.Spent -> problem = "That link has been used, or is too old"
                    Server.Answer.Unreachable -> problem = "Couldn’t reach it"
                }
                joining = false
            }
        }
        SideButtons(listOf("Not now" to { onDone(false) }))
    }
}

internal val WORDS = Modifier.padding(horizontal = 24.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle = null) {
    Column(Modifier.verticalScroll(rememberScrollState()), content = content)
}
