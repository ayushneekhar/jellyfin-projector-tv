package com.neekhar.jellyfinprojectortv.core.theme

import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme

/**
 * Restrained dark TV design tokens.
 * True black canvas (#000000), crisp #141414 cards, mint #3DDC97 accent.
 * Hard rule: no blue, purple, or indigo; no gradients or glow.
 */
@Immutable
object TvColors {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF141414)
    val surfaceRaised = Color(0xFF1F1F1F)
    val surfaceFocused = Color(0xFF242424)
    val hairline = Color(0xFF262626)
    val meterTrack = Color(0xFF2C2C2C)

    val text = Color(0xFFF5F5F5)
    val textDim = Color(0xFFA8A8A8)
    val textFaint = Color(0xFF707070)

    val accent = Color(0xFF3DDC97)
    val accentSoft = Color(0x293DDC97) // 16% mint
    val onAccent = Color(0xFF000000)

    val ok = Color(0xFF3DDC97)
    val okSoft = Color(0x293DDC97)
    val warn = Color(0xFFF2B544)
    val warnSoft = Color(0x26F2B544)
    val bad = Color(0xFFF2685A)
    val badSoft = Color(0x26F2685A)

    val scrim = Color(0xCC000000)
    val overlay = Color(0xB3000000)
    val hudPanel = Color(0xE60D0D0D)
}

val TabularNumStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum",
)

val MonoCodeStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
)

private val AppM3ColorScheme = m3DarkColorScheme(
    primary = TvColors.accent,
    onPrimary = TvColors.onAccent,
    primaryContainer = TvColors.accentSoft,
    onPrimaryContainer = TvColors.accent,
    secondary = TvColors.textDim,
    onSecondary = TvColors.bg,
    secondaryContainer = TvColors.surfaceRaised,
    onSecondaryContainer = TvColors.text,
    tertiary = TvColors.warn,
    onTertiary = TvColors.bg,
    background = TvColors.bg,
    onBackground = TvColors.text,
    surface = TvColors.surface,
    onSurface = TvColors.text,
    surfaceVariant = TvColors.surfaceRaised,
    onSurfaceVariant = TvColors.textDim,
    outline = TvColors.hairline,
    outlineVariant = TvColors.hairline,
    error = TvColors.bad,
    onError = TvColors.bg,
)

private val AppTvColorScheme = tvDarkColorScheme(
    primary = TvColors.accent,
    onPrimary = TvColors.onAccent,
    primaryContainer = TvColors.accentSoft,
    onPrimaryContainer = TvColors.accent,
    secondary = TvColors.textDim,
    onSecondary = TvColors.bg,
    secondaryContainer = TvColors.surfaceRaised,
    onSecondaryContainer = TvColors.text,
    tertiary = TvColors.warn,
    onTertiary = TvColors.bg,
    background = TvColors.bg,
    onBackground = TvColors.text,
    surface = TvColors.surface,
    onSurface = TvColors.text,
    surfaceVariant = TvColors.surfaceRaised,
    onSurfaceVariant = TvColors.textDim,
    border = TvColors.hairline,
    borderVariant = TvColors.hairline,
    error = TvColors.bad,
    onError = TvColors.bg,
)

private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun JellyfinTvTheme(content: @Composable () -> Unit) {
    TvMaterialTheme(colorScheme = AppTvColorScheme) {
        M3MaterialTheme(
            colorScheme = AppM3ColorScheme,
            typography = AppTypography,
            content = content,
        )
    }
}
