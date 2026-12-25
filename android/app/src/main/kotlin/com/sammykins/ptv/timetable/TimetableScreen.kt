package com.sammykins.ptv.timetable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sammykins.ptv.ui.MainButton
import com.sammykins.ptv.ui.Type

/** While there is no timetable, nothing else can work. */
@Composable
fun TimetableScreen(
    timetable: Timetable,
    onRetry: () -> Unit,
) = Column(Modifier.fillMaxSize(), Arrangement.Center) {
    val sides = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    when (timetable) {
        is Timetable.Downloading -> {
            Text("Getting the timetable", sides, style = Type.title)
            LinearProgressIndicator({ timetable.part }, sides.padding(top = 20.dp), MaterialTheme.colorScheme.onBackground, MaterialTheme.colorScheme.surfaceContainer)
        }
        is Timetable.Missing -> {
            Text(if (timetable.why == Timetable.Why.Offline) "Connect to the internet to get the timetable" else "The timetable didn’t open", sides, style = Type.title)
            MainButton("Try again", onClick = onRetry)
        }
        Timetable.Opening, is Timetable.Ready -> Unit
    }
}
