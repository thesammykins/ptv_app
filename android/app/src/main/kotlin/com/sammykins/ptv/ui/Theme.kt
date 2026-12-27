package com.sammykins.ptv.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Android has no colour for a warning. These are as light or dark as Material's red, so they read as well on every wallpaper's colours. */
private val AMBER = Color(0xFF914B1A)
private val AMBER_AT_NIGHT = Color(0xFFFFB780)

/** Late, tight, or otherwise worth a second look. */
val ColorScheme.warning get() = tertiary

/** Behind everything. */
val ColorScheme.ground get() = surfaceContainer

/** Something in a group, such as a line or a trip. */
val ColorScheme.item get() = if (isDark) surfaceContainerHigh else surfaceBright

/** Something to type in or choose from. */
val ColorScheme.field get() = if (isDark) surfaceContainerHighest else surfaceBright

private val ColorScheme.isDark get() = surface.luminance() < 0.5f

/** Less important than what it sits beside. */
val ColorScheme.quiet get() = onSurfaceVariant

/** Digits of one width, so times line up and don't jump as they count down. */
private const val TABULAR = "tnum"

object Type {
    val body = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontFeatureSettings = TABULAR)
    val small = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = TABULAR)

    /** Whose map it is. */
    val credit = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    val field = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
    val button = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    val title = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR)

    /** Where a line goes, in a list. */
    val sign = TextStyle(fontSize = 16.sp, lineHeight = 19.sp)

    /** How long until something leaves, or when. Each is for a list and then for a line's own card. */
    val minutes = TextStyle(fontSize = 34.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR)
    val time = TextStyle(fontSize = 22.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR)
    val hugeMinutes = TextStyle(fontSize = 68.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR)
    val hugeTime = TextStyle(fontSize = 52.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR)

    /** How many stops are left. */
    val count = TextStyle(fontSize = 32.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, fontFeatureSettings = TABULAR)
    val now = TextStyle(fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
    val beside = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR)
    val detail = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontFeatureSettings = TABULAR)
}

val LocalClock = staticCompositionLocalOf { Clock(hours24 = false) }

/** Material Expressive in the colours of the phone's wallpaper, and light or dark as the phone is. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Theme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colours =
        remember(context, dark) {
            if (dark) dynamicDarkColorScheme(context).copy(tertiary = AMBER_AT_NIGHT) else dynamicLightColorScheme(context).copy(tertiary = AMBER)
        }
    MaterialExpressiveTheme(colours, MotionScheme.expressive(), typography = Typography(bodyLarge = Type.body)) {
        CompositionLocalProvider(
            LocalContentColor provides colours.onBackground,
            LocalClock provides Clock(android.text.format.DateFormat.is24HourFormat(context)),
            content = content,
        )
    }
}
