package com.gravity.remote.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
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
import kotlin.math.absoluteValue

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
    val accentContainer: Color,
    val onAccentContainer: Color,
    val accentBorder: Color,
    val primaryButtonBg: Color,
    val primaryButtonText: Color,
    val userBubbleBg: Color,
    val userBubbleText: Color,
    val ok: Color,
    val okContainer: Color,
    val onOkContainer: Color,
    val okBorder: Color,
    val warn: Color,
    val warnContainer: Color,
    val onWarnContainer: Color,
    val warnBorder: Color,
    val danger: Color,
    val dangerContainer: Color,
    val onDangerContainer: Color,
    val dangerBorder: Color,
    val infoContainer: Color,
    val onInfoContainer: Color,
    val infoBorder: Color,
    val snackbarBg: Color,
    val snackbarText: Color,
    val snackbarAction: Color,
    val switchCheckedTrack: Color,
    val switchCheckedThumb: Color,
    val switchUncheckedTrack: Color,
    val switchUncheckedThumb: Color,
    val switchUncheckedBorder: Color,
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
    bgCanvas = Color(0xFFF6F7F9),
    panelSurface = Color(0xFFFFFFFF),
    panelElevated = Color(0xFFECEEF3),
    border = Color(0xFFD2D7E2),
    textPrimary = Color(0xFF13151B),
    textSecondary = Color(0xFF404654),
    textMuted = Color(0xFF5A6171),
    accent = Color(0xFF1E4ED8),
    accentSoft = Color(0x181E4ED8),
    accentContainer = Color(0xFFE0E7FF),
    onAccentContainer = Color(0xFF1E3A8A),
    accentBorder = Color(0xFF818CF8),
    primaryButtonBg = Color(0xFF14161D),
    primaryButtonText = Color(0xFFFFFFFF),
    userBubbleBg = Color(0xFFE7EAF1),
    userBubbleText = Color(0xFF13151B),
    ok = Color(0xFF15803D),
    okContainer = Color(0xFFDCFCE7),
    onOkContainer = Color(0xFF14532D),
    okBorder = Color(0xFF86EFAC),
    warn = Color(0xFFB45309),
    warnContainer = Color(0xFFFEF3C7),
    onWarnContainer = Color(0xFF78350F),
    warnBorder = Color(0xFFF59E0B),
    danger = Color(0xFFB91C1C),
    dangerContainer = Color(0xFFFEE2E2),
    onDangerContainer = Color(0xFF7F1D1D),
    dangerBorder = Color(0xFFF87171),
    infoContainer = Color(0xFFDBEAFE),
    onInfoContainer = Color(0xFF1E3A8A),
    infoBorder = Color(0xFF93C5FD),
    snackbarBg = Color(0xFF1B1F2A),
    snackbarText = Color(0xFFF8FAFC),
    snackbarAction = Color(0xFF93C5FD),
    switchCheckedTrack = Color(0xFF1E4ED8),
    switchCheckedThumb = Color(0xFFFFFFFF),
    switchUncheckedTrack = Color(0xFFCFD5E2),
    switchUncheckedThumb = Color(0xFF474E5E),
    switchUncheckedBorder = Color(0xFF7B8396),
    codeBg = Color(0xFFF2F4F8),
    codeHeaderBg = Color(0xFFE5E8F0),
    diffAddBg = Color(0x2616A34A),
    diffDelBg = Color(0x24DC2626),
    diffHunkBg = Color(0x1C1E4ED8),
    diffAddText = Color(0xFF14532D),
    diffDelText = Color(0xFF991B1B),
)

val DarkGravityPalette = GravityPalette(
    isDark = true,
    bgCanvas = Color(0xFF12141A),
    panelSurface = Color(0xFF1A1D25),
    panelElevated = Color(0xFF242834),
    border = Color(0xFF363D4E),
    textPrimary = Color(0xFFF1F3F8),
    textSecondary = Color(0xFFC2C8D6),
    textMuted = Color(0xFF969EB0),
    accent = Color(0xFF7BA4FF),
    accentSoft = Color(0x247BA4FF),
    accentContainer = Color(0xFF1E2D52),
    onAccentContainer = Color(0xFFC7D7FE),
    accentBorder = Color(0xFF4F74D6),
    primaryButtonBg = Color(0xFFF1F3F8),
    primaryButtonText = Color(0xFF12141A),
    userBubbleBg = Color(0xFF292E3B),
    userBubbleText = Color(0xFFF1F3F8),
    ok = Color(0xFF4ADE80),
    okContainer = Color(0xFF133322),
    onOkContainer = Color(0xFF86EFAC),
    okBorder = Color(0xFF22C55E),
    warn = Color(0xFFFBBF24),
    warnContainer = Color(0xFF38290F),
    onWarnContainer = Color(0xFFFDE68A),
    warnBorder = Color(0xFFD97706),
    danger = Color(0xFFF87171),
    dangerContainer = Color(0xFF3B181C),
    onDangerContainer = Color(0xFFFECACA),
    dangerBorder = Color(0xFFDC2626),
    infoContainer = Color(0xFF1B2B4B),
    onInfoContainer = Color(0xFFBFDBFE),
    infoBorder = Color(0xFF3B82F6),
    snackbarBg = Color(0xFFECEFF6),
    snackbarText = Color(0xFF12141A),
    snackbarAction = Color(0xFF1E4ED8),
    switchCheckedTrack = Color(0xFF3B6EF6),
    switchCheckedThumb = Color(0xFFFFFFFF),
    switchUncheckedTrack = Color(0xFF2D3342),
    switchUncheckedThumb = Color(0xFFD6DCE8),
    switchUncheckedBorder = Color(0xFF68728B),
    codeBg = Color(0xFF161920),
    codeHeaderBg = Color(0xFF212531),
    diffAddBg = Color(0x2922C55E),
    diffDelBg = Color(0x29EF4444),
    diffHunkBg = Color(0x247BA4FF),
    diffAddText = Color(0xFF86EFAC),
    diffDelText = Color(0xFFFCA5A5),
)

val LocalGravityPalette = staticCompositionLocalOf { DarkGravityPalette }

object GravityTheme {
    val colors: GravityPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalGravityPalette.current

    @Composable
    fun switchColors(): SwitchColors {
        val p = colors
        return SwitchDefaults.colors(
            checkedThumbColor = p.switchCheckedThumb,
            checkedTrackColor = p.switchCheckedTrack,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = p.switchUncheckedThumb,
            uncheckedTrackColor = p.switchUncheckedTrack,
            uncheckedBorderColor = p.switchUncheckedBorder,
            disabledCheckedThumbColor = p.switchCheckedThumb.copy(alpha = 0.6f),
            disabledCheckedTrackColor = p.switchCheckedTrack.copy(alpha = 0.45f),
            disabledUncheckedThumbColor = p.switchUncheckedThumb.copy(alpha = 0.5f),
            disabledUncheckedTrackColor = p.switchUncheckedTrack.copy(alpha = 0.5f),
            disabledUncheckedBorderColor = p.switchUncheckedBorder.copy(alpha = 0.45f),
        )
    }

    /** Deterministic high-contrast (container, text) badge pair per Desktop PC ID. */
    fun desktopTagColors(pcId: String, palette: GravityPalette): Pair<Color, Color> {
        val idx = (pcId.hashCode().absoluteValue) % 5
        return if (palette.isDark) {
            when (idx) {
                0 -> Color(0xFF1B2B4B) to Color(0xFF93C5FD) // Blue
                1 -> Color(0xFF133327) to Color(0xFF6EE7B7) // Emerald
                2 -> Color(0xFF2D2148) to Color(0xFFC4B5FD) // Violet
                3 -> Color(0xFF3A2712) to Color(0xFFFCD34D) // Amber
                else -> Color(0xFF15323A) to Color(0xFF67E8F9) // Cyan
            }
        } else {
            when (idx) {
                0 -> Color(0xFFDBEAFE) to Color(0xFF1E3A8A)
                1 -> Color(0xFFD1FAE5) to Color(0xFF065F46)
                2 -> Color(0xFFEDE9FE) to Color(0xFF4C1D95)
                3 -> Color(0xFFFEF3C7) to Color(0xFF78350F)
                else -> Color(0xFFCFFAFE) to Color(0xFF155E75)
            }
        }
    }
}

private fun paletteToLightScheme(p: GravityPalette) = lightColorScheme(
    primary = p.accent,
    onPrimary = Color.White,
    primaryContainer = p.infoContainer,
    onPrimaryContainer = p.onInfoContainer,
    secondary = p.accent,
    onSecondary = Color.White,
    secondaryContainer = p.panelElevated,
    onSecondaryContainer = p.textPrimary,
    background = p.bgCanvas,
    onBackground = p.textPrimary,
    surface = p.panelSurface,
    onSurface = p.textPrimary,
    surfaceVariant = p.panelElevated,
    onSurfaceVariant = p.textSecondary,
    surfaceContainerLowest = p.panelSurface,
    surfaceContainerLow = p.bgCanvas,
    surfaceContainer = p.panelSurface,
    surfaceContainerHigh = p.panelElevated,
    surfaceContainerHighest = p.panelElevated,
    outline = p.border,
    outlineVariant = p.border,
    inverseSurface = p.snackbarBg,
    inverseOnSurface = p.snackbarText,
    inversePrimary = p.snackbarAction,
    error = p.danger,
    onError = Color.White,
    errorContainer = p.dangerContainer,
    onErrorContainer = p.onDangerContainer,
)

private fun paletteToDarkScheme(p: GravityPalette) = darkColorScheme(
    primary = p.accent,
    onPrimary = Color(0xFF0D1426),
    primaryContainer = p.infoContainer,
    onPrimaryContainer = p.onInfoContainer,
    secondary = p.accent,
    onSecondary = Color(0xFF0D1426),
    secondaryContainer = p.panelElevated,
    onSecondaryContainer = p.textPrimary,
    background = p.bgCanvas,
    onBackground = p.textPrimary,
    surface = p.panelSurface,
    onSurface = p.textPrimary,
    surfaceVariant = p.panelElevated,
    onSurfaceVariant = p.textSecondary,
    surfaceContainerLowest = p.bgCanvas,
    surfaceContainerLow = p.panelSurface,
    surfaceContainer = p.panelSurface,
    surfaceContainerHigh = p.panelElevated,
    surfaceContainerHighest = p.panelElevated,
    outline = p.border,
    outlineVariant = p.border,
    inverseSurface = p.snackbarBg,
    inverseOnSurface = p.snackbarText,
    inversePrimary = p.snackbarAction,
    error = p.danger,
    onError = Color(0xFF2D0A0E),
    errorContainer = p.dangerContainer,
    onErrorContainer = p.onDangerContainer,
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
