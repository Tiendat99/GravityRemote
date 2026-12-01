package com.gravity.remote.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.ThemePreference

@Immutable
data class GravityPalette(
    val isDark: Boolean,
    val bgCanvas: Color,
    val panelSurface: Color,
    val panelElevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val primaryButtonBg: Color,
    val primaryButtonText: Color,
    val userBubbleBg: Color,
    val userBubbleText: Color,
    val ok: Color,
    val warn: Color,
    val danger: Color,
    val codeBg: Color,
    val codeHeaderBg: Color,
    val diffAddBg: Color,
    val diffDelBg: Color,
    val diffHunkBg: Color,
    val diffAddText: Color,
    val diffDelText: Color,
)

val LightGravityPalette = GravityPalette(
    isDark = false,
    bgCanvas = Color(0xFFF7F7F8),
    panelSurface = Color(0xFFFFFFFF),
    panelElevated = Color(0xFFEEEEF1),
    border = Color(0xFFE3E5EA),
    textPrimary = Color(0xFF17171A),
    textSecondary = Color(0xFF525661),
    textMuted = Color(0xFF818794),
    accent = Color(0xFF2B5CE7),
    accentSoft = Color(0x162B5CE7),
    primaryButtonBg = Color(0xFF17171A),
    primaryButtonText = Color(0xFFFFFFFF),
    userBubbleBg = Color(0xFFE9EBEF),
    userBubbleText = Color(0xFF17171A),
    ok = Color(0xFF16A34A),
    warn = Color(0xFFD97706),
    danger = Color(0xFFDC2626),
    codeBg = Color(0xFFF3F4F6),
    codeHeaderBg = Color(0xFFE8EAEE),
    diffAddBg = Color(0x2016A34A),
    diffDelBg = Color(0x20DC2626),
    diffHunkBg = Color(0x182B5CE7),
    diffAddText = Color(0xFF15803D),
    diffDelText = Color(0xFFB91C1C),
)

val DarkGravityPalette = GravityPalette(
    isDark = true,
    bgCanvas = Color(0xFF141518),
    panelSurface = Color(0xFF1C1D22),
    panelElevated = Color(0xFF25272E),
    border = Color(0xFF31343D),
    textPrimary = Color(0xFFECEEF2),
    textSecondary = Color(0xFFB3B8C4),
    textMuted = Color(0xFF828895),
    accent = Color(0xFF7AA2FF),
    accentSoft = Color(0x1F7AA2FF),
    primaryButtonBg = Color(0xFFECEEF2),
    primaryButtonText = Color(0xFF141518),
    userBubbleBg = Color(0xFF2A2C34),
    userBubbleText = Color(0xFFECEEF2),
    ok = Color(0xFF4ADE80),
    warn = Color(0xFFFBBF24),
    danger = Color(0xFFF87171),
    codeBg = Color(0xFF18191E),
    codeHeaderBg = Color(0xFF22242B),
    diffAddBg = Color(0x2422C55E),
    diffDelBg = Color(0x24EF4444),
    diffHunkBg = Color(0x1E7AA2FF),
    diffAddText = Color(0xFF86EFAC),
    diffDelText = Color(0xFFFCA5A5),
)

val LocalGravityPalette = staticCompositionLocalOf { DarkGravityPalette }

object GravityTheme {
    val colors: GravityPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalGravityPalette.current
}

private fun paletteToLightScheme(p: GravityPalette) = lightColorScheme(
    primary = p.primaryButtonBg,
    onPrimary = p.primaryButtonText,
    primaryContainer = p.accentSoft,
    onPrimaryContainer = p.accent,
    secondary = p.accent,
    onSecondary = Color.White,
    background = p.bgCanvas,
    onBackground = p.textPrimary,
    surface = p.panelSurface,
    onSurface = p.textPrimary,
    surfaceVariant = p.panelElevated,
    onSurfaceVariant = p.textSecondary,
    outline = p.border,
    error = p.danger,
    onError = Color.White,
)

private fun paletteToDarkScheme(p: GravityPalette) = darkColorScheme(
    primary = p.primaryButtonBg,
    onPrimary = p.primaryButtonText,
    primaryContainer = p.accentSoft,
    onPrimaryContainer = p.accent,
    secondary = p.accent,
    onSecondary = Color(0xFF10131A),
    background = p.bgCanvas,
    onBackground = p.textPrimary,
    surface = p.panelSurface,
    onSurface = p.textPrimary,
    surfaceVariant = p.panelElevated,
    onSurfaceVariant = p.textSecondary,
    outline = p.border,
    error = p.danger,
    onError = Color.White,
)

@Composable
fun GravityRemoteTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themePreference) {
        ThemePreference.SYSTEM -> systemDark
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val palette = if (useDark) DarkGravityPalette else LightGravityPalette
    val scheme = if (useDark) paletteToDarkScheme(palette) else paletteToLightScheme(palette)
    val typography = Typography(
        titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary),
        titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary),
        bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp, color = palette.textPrimary),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, color = palette.textPrimary),
        bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, color = palette.textMuted),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.SansSerif),
    )

    CompositionLocalProvider(LocalGravityPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            content = content,
        )
    }
}
