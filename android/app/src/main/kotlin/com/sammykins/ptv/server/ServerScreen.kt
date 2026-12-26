package com.sammykins.ptv.server

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.Screens
import com.sammykins.ptv.alerts.PushSheet
import com.sammykins.ptv.search.Field
import com.sammykins.ptv.settings.Setting
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.SideButtons
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.item
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/** Joins a server with the link that it gave, or shows the one that this phone has joined. */
@Composable
fun ServerScreen(
    parts: Parts,
    screens: Screens,
) {
    val now by parts.server.joined.collectAsStateWithLifecycle()
    // As it was when the screen opened, or the screen would change on its way out.
    val was = remember { now }
    Column(Modifier.fillMaxSize()) {
        TopBar(screens::back) { Title(was?.host ?: "Server") }
        if (was == null) Link { screens.invitation = it } else Member(parts, now ?: was, screens)
    }
}

@Composable
private fun ColumnScope.Link(onJoin: (Invitation) -> Unit) {
    val typed = rememberTextFieldState()
    var wrong by remember { mutableStateOf<String?>(null) }
    val text = typed.text.toString()
    Field(typed, "Link from the server", Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp))
    if (text == wrong) Text("That isn’t a link from a server", WORDS.padding(top = 12.dp), MaterialTheme.colorScheme.error, style = Type.body)
    Spacer(Modifier.weight(1f))
    MainButton("Join", enabled = text.isNotBlank()) {
        val invitation = Invitation.of(text)
        if (invitation == null) wrong = text else onJoin(invitation)
    }
}

@Composable
private fun ColumnScope.Member(
    parts: Parts,
    joined: Joined,
    screens: Screens,
) {
    val key by parts.key.current.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val soon by parts.push.on.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var hurrying by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        parts.server.check()
        parts.push.tell()
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
        val trouble =
            when (joined.standing) {
                Standing.Answers -> null
                Standing.Silent -> "Can’t reach it."
                Standing.Removed -> "This phone was removed."
            }
        if (trouble != null) {
            val instead = if (key == null) "Times are from the timetable." else "Your own key is giving live times."
            Text("$trouble $instead", Modifier.padding(bottom = 14.dp).fillMaxWidth().clip(Corners(Corners.GROUP).shape()).background(MaterialTheme.colorScheme.item).padding(horizontal = 18.dp, vertical = 14.dp), style = Type.body)
        }
        if (joined.standing != Standing.Removed) {
            val answers = joined.standing == Standing.Answers
            val alerts = if (answers && soon) "Within a minute" else if (answers || key != null) "Every 15 min" else "Planned works only"
            Setting("Alerts", alerts, 0, 1, onClick = if (joined.alerts) ({ hurrying = true }) else null)
            Setting("Add a phone", "", 0, 1) { adding = true }
        }
    }
    SideButtons(
        listOf(
            "Leave server" to {
                scope.launch { parts.server.leave() }
                screens.back()
            },
        ),
    )
    if (adding) AddPhone(parts.server) { adding = false }
    if (hurrying) PushSheet(parts.push) { hurrying = false }
}

/** Shows a code that lets one more phone join, and a new one when that runs out. */
@Composable
private fun AddPhone(
    server: Server,
    onDone: () -> Unit,
) {
    var invited by remember { mutableStateOf<Invited?>(null) }
    var failed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            invited = server.invite()
            failed = invited == null
            delay((invited?.seconds ?: AGAIN) * 1_000)
        }
    }
    ServerSheet(onDone) {
        Title(if (failed) "Can’t reach the server" else "Scan with the other phone", WORDS.padding(top = 24.dp))
        if (!failed) Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), Alignment.Center) {
            Box(Modifier.size(220.dp).clip(RoundedCornerShape(20.dp)).background(if (invited == null) MaterialTheme.colorScheme.item else Color.White)) { invited?.let { Code(it.qr) } }
        }
        val send =
            invited?.link?.let {
                "Send a link" to { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it), null)) }
            }
        SideButtons(listOfNotNull(send, "Done" to onDone))
    }
}

/** How long to wait before asking for a code again, in seconds. */
private const val AGAIN = 5L

/** A QR code has to be dark on light for some phones to read it, with room for 4 squares around it. */
@Composable
private fun Code(squares: String) =
    Canvas(
        Modifier.fillMaxSize().semantics {
            contentDescription = "QR code"
            role = Role.Image
        },
    ) {
        val side = sqrt(squares.length.toFloat()).toInt()
        // Squares of whole pixels have no gaps between them.
        val step = (size.minDimension / (side + 8)).toInt().toFloat()
        val edge = ((size.minDimension - step * side) / 2).toInt()
        squares.forEachIndexed { i, square -> if (square == '1') drawRect(Color.Black, Offset(edge + i % side * step, edge + i / side * step), Size(step, step)) }
    }
