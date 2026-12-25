package com.sammykins.ptv.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Light =
    lightColorScheme(
        background = Color.White,
        surface = Color.White,
        surfaceContainerLow = Color.White,
        onBackground = Color(0xFF16181D),
        onSurface = Color(0xFF16181D),
        surfaceContainer = Color(0xFFF1F2F4),
        onSurfaceVariant = Color(0xFF5F6570),
        primary = Color(0xFF0B5BD3),
        error = Color(0xFFC0261C),
        tertiary = Color(0xFF9A5B00),
    )

private val Dark =
    darkColorScheme(
        background = Color(0xFF0F1114),
        surface = Color(0xFF0F1114),
        surfaceContainerLow = Color(0xFF16191D),
        onBackground = Color(0xFFECEEF1),
        onSurface = Color(0xFFECEEF1),
        surfaceContainer = Color(0xFF22262C),
        onSurfaceVariant = Color(0xFFA0A7B2),
        primary = Color(0xFF7FB2FF),
        error = Color(0xFFFF8A80),
        tertiary = Color(0xFFFFB95C),
    )

/** Late, tight, or otherwise worth a second look. */
val ColorScheme.warning get() = tertiary

/** Less important than what it sits beside. */
val ColorScheme.quiet get() = onSurfaceVariant

/** Digits of one width, so times line up and don't jump as they count down. */
private const val TABULAR = "tnum"

object Type {
    val body = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontFeatureSettings = TABULAR)
    val small = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = TABULAR)
    val field = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
    val title = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR)
    val minutes = TextStyle(fontSize = 28.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR)
    val scheduled = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontFeatureSettings = TABULAR)
    val todo = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium)
    val detail = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontFeatureSettings = TABULAR)
}

val LocalClock = staticCompositionLocalOf { Clock(hours24 = false) }

@Composable
fun Theme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colours = if (isSystemInDarkTheme()) Dark else Light
    MaterialTheme(colours, typography = Typography(bodyLarge = Type.body)) {
        CompositionLocalProvider(
            LocalContentColor provides colours.onBackground,
            LocalClock provides Clock(android.text.format.DateFormat.is24HourFormat(context)),
            content = content,
        )
    }
}
