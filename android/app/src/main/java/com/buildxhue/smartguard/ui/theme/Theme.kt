package com.buildxhue.smartguard.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.buildxhue.smartguard.data.prefs.ThemeMode

// Brand palette
val Navy = Color(0xFF081321)
val Charcoal = Color(0xFF142334)
val CharcoalHigh = Color(0xFF1C2F44)
val Emerald = Color(0xFF35D6A6)
val Amber = Color(0xFFFFB547)
val DangerRed = Color(0xFFEF4444)
val CriticalRed = Color(0xFFDC2626)
val OffWhite = Color(0xFFEEF2F7)
val BlueGray = Color(0xFF8B9AB0)

@Immutable
data class SgColors(
    val normal: Color, val warning: Color, val danger: Color, val critical: Color,
    val neutral: Color, val surfaceHigh: Color, val divider: Color, val textMuted: Color, val onStatus: Color,
)

private val DarkSg = SgColors(Emerald, Amber, DangerRed, CriticalRed, BlueGray, CharcoalHigh, Color(0xFF22364D), BlueGray, Navy)
private val LightSg = SgColors(Color(0xFF0E9F75), Color(0xFFB86E00), Color(0xFFD32F2F), Color(0xFFB71C1C), Color(0xFF5B6B82),
    Color(0xFFE9EEF5), Color(0xFFD5DDE8), Color(0xFF5B6B82), Color.White)

val LocalSgColors = staticCompositionLocalOf { DarkSg }

private val DarkScheme = darkColorScheme(
    primary = Emerald, onPrimary = Navy, secondary = Amber, onSecondary = Navy, error = DangerRed,
    background = Navy, onBackground = OffWhite, surface = Charcoal, onSurface = OffWhite,
    surfaceVariant = CharcoalHigh, onSurfaceVariant = BlueGray, outline = Color(0xFF2A3D55), surfaceContainer = Charcoal,
)
private val LightScheme = lightColorScheme(
    primary = Color(0xFF0E9F75), onPrimary = Color.White, secondary = Color(0xFFB86E00), error = Color(0xFFD32F2F),
    background = Color(0xFFF4F6FA), onBackground = Color(0xFF0D1B2A), surface = Color.White, onSurface = Color(0xFF0D1B2A),
    surfaceVariant = Color(0xFFE9EEF5), onSurfaceVariant = Color(0xFF5B6B82), outline = Color(0xFFCAD3DF), surfaceContainer = Color.White,
)

private val base = FontFamily.SansSerif
val SgTypography = Typography(
    displaySmall = TextStyle(fontFamily = base, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = base, fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
    titleLarge = TextStyle(fontFamily = base, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontFamily = base, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontFamily = base, fontWeight = FontWeight.Medium, fontSize = 14.sp),
    bodyLarge = TextStyle(fontFamily = base, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = base, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = base, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = base, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = base, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.6.sp),
    labelSmall = TextStyle(fontFamily = base, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.8.sp),
)

/** Tabular numerals for readings so values do not jump while updating. */
val NumberStyle = TextStyle(fontFamily = base, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, fontFeatureSettings = "tnum")

val SgShapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp),
)

@Composable
fun SmartGuardTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalSgColors provides if (dark) DarkSg else LightSg) {
        MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, typography = SgTypography, shapes = SgShapes, content = content)
    }
}

object Sg {
    val colors: SgColors @Composable get() = LocalSgColors.current
}
