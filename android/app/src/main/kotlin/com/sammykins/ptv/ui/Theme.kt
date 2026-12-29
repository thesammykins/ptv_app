package com.sammykins.ptv.ui

import android.content.Context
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
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sammykins.ptv.R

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

/** IBM Plex Sans, the closest free type to what's on PTV's signs. Its digits are all one width, so times line up. [width] is a percentage of the usual one. */
@OptIn(ExperimentalTextApi::class)
private fun plex(width: Int) =
    FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
            Font(R.font.plex, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight), FontVariation.width(width.toFloat())))
        },
    )

private val PLEX = plex(100)

/** The same letters, each a little narrower than the last. */
val NARROWER = (97 downTo 75 step 2).map(::plex)

private fun type(
    size: Int,
    line: Int,
    weight: FontWeight = FontWeight.Normal,
) = TextStyle(fontFamily = PLEX, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

object Type {
    val body = type(15, 20)
    val small = type(13, 18)
    val tiny = type(12, 18)

    /** Whose map it is. */
    val credit = type(10, 14)
    val field = type(16, 22)
    val button = type(18, 24, FontWeight.SemiBold)
    val title = type(22, 28, FontWeight.SemiBold)

    /** Where a line goes, in a list. */
    val sign = type(16, 19, FontWeight.SemiBold)

    /** How long until something leaves, or when. Each is for a list and then for a line's own card. */
    val minutes = type(34, 36, FontWeight.Bold)
    val time = type(22, 36, FontWeight.SemiBold)
    val hugeMinutes = type(68, 64, FontWeight.Bold)
    val hugeTime = type(52, 64, FontWeight.Bold)

    /** How many stops are left. */
    val count = type(32, 32, FontWeight.Bold)
    val now = type(26, 30, FontWeight.Bold)
    val beside = type(17, 24, FontWeight.Medium)
    val detail = type(20, 26)
}

val LocalClock = staticCompositionLocalOf { Clock(hours24 = false) }

/** The colours of the phone's wallpaper. */
fun colours(
    context: Context,
    dark: Boolean,
): ColorScheme = if (dark) dynamicDarkColorScheme(context).copy(tertiary = AMBER_AT_NIGHT) else dynamicLightColorScheme(context).copy(tertiary = AMBER)

/** Material Expressive in the colours of the phone's wallpaper, and light or dark as the phone is. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Theme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colours = remember(context, dark) { colours(context, dark) }
    MaterialExpressiveTheme(colours, MotionScheme.expressive(), typography = Typography(PLEX, bodyLarge = Type.body)) {
        CompositionLocalProvider(
            LocalContentColor provides colours.onBackground,
            LocalClock provides Clock(android.text.format.DateFormat.is24HourFormat(context)),
            content = content,
        )
    }
}
