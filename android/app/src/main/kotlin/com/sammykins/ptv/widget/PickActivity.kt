package com.sammykins.ptv.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.Parts
import com.sammykins.ptv.PtvApp
import com.sammykins.ptv.alerts.FollowedLine
import com.sammykins.ptv.nearby.PhoneWhereabouts
import com.sammykins.ptv.nearby.best
import com.sammykins.ptv.nearby.toward
import com.sammykins.ptv.planner.Near
import com.sammykins.ptv.planner.RefusedException
import com.sammykins.ptv.ui.Corners
import com.sammykins.ptv.ui.LineAndSign
import com.sammykins.ptv.ui.Piece
import com.sammykins.ptv.ui.TextLink
import com.sammykins.ptv.ui.Theme
import com.sammykins.ptv.ui.Title
import com.sammykins.ptv.ui.TopBar
import com.sammykins.ptv.ui.Type
import com.sammykins.ptv.ui.ground
import com.sammykins.ptv.ui.quiet

/** Picks the line that a widget shows. Android opens it for a new widget, and again when the rider changes one. */
class PickActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val answer = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        // Someone who leaves without picking doesn't want the widget.
        setResult(Activity.RESULT_CANCELED, answer)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        enableEdgeToEdge()
        val parts = (application as PtvApp).parts
        setContent {
            Theme {
                PickScreen(parts, parts.widgets.picked(id), ::finish) { pick ->
                    parts.widgets.pick(id, pick)
                    // Android leaves it to the app to draw one that has just been picked for.
                    sendBroadcast(Intent(this, LineWidget::class.java))
                    setResult(Activity.RESULT_OK, answer)
                    finish()
                }
            }
        }
    }
}

/** A line and a way that it goes, and where that is. */
private data class Choice(
    val pick: Pick,
    val toward: String,
)

/** Each way of the lines that the rider follows, and then of those close by. */
@Composable
private fun PickScreen(
    parts: Parts,
    picked: Pick?,
    onBack: () -> Unit,
    onPick: (Pick) -> Unit,
) {
    var allowed by remember { mutableStateOf(parts.whereabouts.allowed) }
    var choices by remember { mutableStateOf<List<Choice>?>(null) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { allowed = parts.whereabouts.allowed }
    LaunchedEffect(allowed) { choices = choices(parts, picked) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.ground).safeDrawingPadding()) {
        TopBar(onBack) { Title("Line") }
        if (!allowed) TextLink("Show lines near me") { ask.launch(PhoneWhereabouts.PERMISSIONS) }
        val all = choices
        when {
            all == null -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), MaterialTheme.colorScheme.primary, 2.dp) }
            all.isEmpty() && allowed -> Text("Nothing leaves near here soon", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), MaterialTheme.colorScheme.quiet, style = Type.body)
            else ->
                LazyColumn(Modifier.fillMaxSize().selectableGroup(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    itemsIndexed(all) { i, (pick, toward) ->
                        val on = picked?.direction == pick.direction && picked.line.line.id == pick.line.line.id
                        Piece(Corners.down(i, all.size), { onPick(pick) }, Modifier.fillMaxWidth(), on, Role.RadioButton) {
                            LineAndSign(pick.line.line, toward, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        }
                    }
                }
        }
    }
}

private suspend fun choices(
    parts: Parts,
    picked: Pick?,
): List<Choice> {
    val now = parts.now()
    val here = parts.whereabouts.find()
    val known = (listOfNotNull(picked?.line) + parts.follows.lines).distinctBy { it.line.id }
    val found =
        parts.timetables.glance {
            val followed =
                known.mapNotNull {
                    try {
                        it.spot to line(it.line.id, it.spot, now)
                    } catch (_: RefusedException) {
                        // PTV has taken it out of the timetable.
                        null
                    }
                }
            followed + here?.let { spot -> near(Near(spot.lat, spot.lon, now)).lines.map { spot to it } }.orEmpty()
        }
    return found
        .orEmpty()
        // The buses that stand in for trains come and go, and the trains' own row has them when they do.
        .filter { (_, near) -> !near.line.replaces }
        .distinctBy { (_, near) -> near.line.id }
        .flatMap { (spot, near) -> near.ways.map { way -> Choice(Pick(FollowedLine(near.line, spot), way.direction), near.toward(way, way.best(now))) } }
}
