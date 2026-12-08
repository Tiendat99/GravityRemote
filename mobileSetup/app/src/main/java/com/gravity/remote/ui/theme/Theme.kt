package com.gravity.remote.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextFieldColors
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
import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.ui.i18n.LocalAppStrings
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
    bgCanvas = Color(0xFFFFFFFF),
    panelSurface = Color(0xFFF3F6FC),
    panelElevated = Color(0xFFE9EEF6),
    border = Color(0xFFD8E0EC),
    textPrimary = Color(0xFF1F1F1F),
    textSecondary = Color(0xFF444746),
    textMuted = Color(0xFF747775),
    accent = Color(0xFF0B57D0),
    accentSoft = Color(0x140B57D0),
    accentContainer = Color(0xFFD3E3FD),
    onAccentContainer = Color(0xFF041E49),
    accentBorder = Color(0xFFA8C7FA),
    primaryButtonBg = Color(0xFF0B57D0),
    primaryButtonText = Color(0xFFFFFFFF),
    userBubbleBg = Color(0xFFE9EEF6),
    userBubbleText = Color(0xFF1F1F1F),
    ok = Color(0xFF146C2E),
    okContainer = Color(0xFFDDF5E4),
    onOkContainer = Color(0xFF0A3818),
    okBorder = Color(0xFFA6E3B7),
    warn = Color(0xFFB06000),
    warnContainer = Color(0xFFFEF0D9),
    onWarnContainer = Color(0xFF5D3100),
    warnBorder = Color(0xFFF6C46B),
    danger = Color(0xFFB3261E),
    dangerContainer = Color(0xFFFCE8E6),
    onDangerContainer = Color(0xFF5F1410),
    dangerBorder = Color(0xFFF2B8B5),
    infoContainer = Color(0xFFE1ECFE),
    onInfoContainer = Color(0xFF0842A0),
    infoBorder = Color(0xFFA8C7FA),
    snackbarBg = Color(0xFF303030),
    snackbarText = Color(0xFFF2F2F2),
    snackbarAction = Color(0xFFA8C7FA),
    switchCheckedTrack = Color(0xFF0B57D0),
    switchCheckedThumb = Color(0xFFFFFFFF),
    switchUncheckedTrack = Color(0xFFDADCE0),
    switchUncheckedThumb = Color(0xFF444746),
    switchUncheckedBorder = Color(0xFF747775),
    codeBg = Color(0xFFF5F7FB),
    codeHeaderBg = Color(0xFFE9EEF6),
    diffAddBg = Color(0x22146C2E),
    diffDelBg = Color(0x22B3261E),
    diffHunkBg = Color(0x1A0B57D0),
    diffAddText = Color(0xFF0A3818),
    diffDelText = Color(0xFF7A140F),
)

val DarkGravityPalette = GravityPalette(
    isDark = true,
    bgCanvas = Color(0xFF131314),
    panelSurface = Color(0xFF1E1F20),
    panelElevated = Color(0xFF282A2C),
    border = Color(0xFF34363A),
    textPrimary = Color(0xFFE3E3E3),
    textSecondary = Color(0xFFC4C7C5),
    textMuted = Color(0xFF8E918F),
    accent = Color(0xFFA8C7FA),
    accentSoft = Color(0x1EA8C7FA),
    accentContainer = Color(0xFF004A77),
    onAccentContainer = Color(0xFFC2E7FF),
    accentBorder = Color(0xFF4D77B3),
    primaryButtonBg = Color(0xFFA8C7FA),
    primaryButtonText = Color(0xFF062E6F),
    userBubbleBg = Color(0xFF282A2C),
    userBubbleText = Color(0xFFE3E3E3),
    ok = Color(0xFF6DD58C),
    okContainer = Color(0xFF123221),
    onOkContainer = Color(0xFFA6F4C5),
    okBorder = Color(0xFF266642),
    warn = Color(0xFFFBC02D),
    warnContainer = Color(0xFF34270F),
    onWarnContainer = Color(0xFFFDE68A),
    warnBorder = Color(0xFF8D6517),
    danger = Color(0xFFF2B8B5),
    dangerContainer = Color(0xFF411819),
    onDangerContainer = Color(0xFFF9DEDC),
    dangerBorder = Color(0xFF8C3638),
    infoContainer = Color(0xFF1A2B45),
    onInfoContainer = Color(0xFFC2E7FF),
    infoBorder = Color(0xFF3C639B),
    snackbarBg = Color(0xFFE3E3E3),
    snackbarText = Color(0xFF1F1F1F),
    snackbarAction = Color(0xFF0B57D0),
    switchCheckedTrack = Color(0xFFA8C7FA),
    switchCheckedThumb = Color(0xFF062E6F),
    switchUncheckedTrack = Color(0xFF2D2F33),
    switchUncheckedThumb = Color(0xFFC4C7C5),
    switchUncheckedBorder = Color(0xFF6E7278),
    codeBg = Color(0xFF17181A),
    codeHeaderBg = Color(0xFF222427),
    diffAddBg = Color(0x286DD58C),
    diffDelBg = Color(0x28F2B8B5),
    diffHunkBg = Color(0x24A8C7FA),
    diffAddText = Color(0xFFA6F4C5),
    diffDelText = Color(0xFFF9DEDC),
)

val LocalGravityPalette = staticCompositionLocalOf { DarkGravityPalette }

object GravityTheme {
    val colors: GravityPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalGravityPalette.current

    /** WCAG AA semantic badge colors `(container, onContainer, border)` for each AI CLI provider. */
    fun providerBadgeColors(provider: AiProvider, isDark: Boolean): Triple<Color, Color, Color> =
        when (provider) {
            AiProvider.ANTIGRAVITY -> if (isDark) {
                Triple(Color(0xFF2B1F4A), Color(0xFFD8B4FE), Color(0xFF6B46C1))
            } else {
                Triple(Color(0xFFF3E8FF), Color(0xFF4C1D95), Color(0xFFC4B5FD))
            }
            AiProvider.CLAUDE_CODE -> if (isDark) {
                Triple(Color(0xFF3E2311), Color(0xFFFDBA74), Color(0xFF9A3412))
            } else {
                Triple(Color(0xFFFFEDD5), Color(0xFF7C2D12), Color(0xFFFDBA74))
            }
            AiProvider.CODEX -> if (isDark) {
                Triple(Color(0xFF103324), Color(0xFF86EFAC), Color(0xFF166534))
            } else {
                Triple(Color(0xFFDCFCE7), Color(0xFF14532D), Color(0xFF86EFAC))
            }
        }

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

    @Composable
    fun textFieldColors(): TextFieldColors {
        val p = colors
        return OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.textPrimary,
            unfocusedTextColor = p.textPrimary,
            focusedContainerColor = p.bgCanvas,
            unfocusedContainerColor = p.bgCanvas,
            focusedBorderColor = p.accent,
            unfocusedBorderColor = p.border,
            focusedLabelColor = p.accent,
            unfocusedLabelColor = p.textMuted,
            focusedPlaceholderColor = p.textMuted,
            unfocusedPlaceholderColor = p.textMuted,
            cursorColor = p.accent,
        )
    }

    /** Deterministic high-contrast (container, text) badge pair per Desktop PC ID. */
    fun desktopTagColors(pcId: String, palette: GravityPalette): Pair<Color, Color> {
        val idx = (pcId.hashCode().absoluteValue) % 5
        return if (palette.isDark) {
            when (idx) {
                0 -> Color(0xFF1B2B4B) to Color(0xFFC2E7FF)
                1 -> Color(0xFF133327) to Color(0xFFA6F4C5)
                2 -> Color(0xFF2D2148) to Color(0xFFD7C8FF)
                3 -> Color(0xFF3A2712) to Color(0xFFFDE68A)
                else -> Color(0xFF15323A) to Color(0xFFA5F3FC)
            }
        } else {
            when (idx) {
                0 -> Color(0xFFD3E3FD) to Color(0xFF041E49)
                1 -> Color(0xFFDDF5E4) to Color(0xFF0A3818)
                2 -> Color(0xFFEDE9FE) to Color(0xFF3B0764)
                3 -> Color(0xFFFEF0D9) to Color(0xFF5D3100)
                else -> Color(0xFFCFFAFE) to Color(0xFF155E75)
            }
        }
    }
}

private fun paletteToLightScheme(p: GravityPalette) = lightColorScheme(
    primary = p.primaryButtonBg,
    onPrimary = p.primaryButtonText,
    primaryContainer = p.accentContainer,
    onPrimaryContainer = p.onAccentContainer,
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
    onError = Color.White,
    errorContainer = p.dangerContainer,
    onErrorContainer = p.onDangerContainer,
)

private fun paletteToDarkScheme(p: GravityPalette) = darkColorScheme(
    primary = p.primaryButtonBg,
    onPrimary = p.primaryButtonText,
    primaryContainer = p.accentContainer,
    onPrimaryContainer = p.onAccentContainer,
    secondary = p.accent,
    onSecondary = Color(0xFF062E6F),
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
    onError = Color(0xFF410E0B),
    errorContainer = p.dangerContainer,
    onErrorContainer = p.onDangerContainer,
)

/**
 * NOTE: Typography deliberately omits hardcoded `color` values so Material3
 * components (Button, Snackbar, AlertDialog) properly propagate `LocalContentColor`.
 */
val GravityTypography = Typography(
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.SansSerif),
)

@Composable
fun GravityRemoteTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    language: AppLanguage = AppLanguage.SYSTEM,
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
    val strings = AppStrings.resolve(language)

    CompositionLocalProvider(
        LocalGravityPalette provides palette,
        LocalAppStrings provides strings,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = GravityTypography,
            content = content,
        )
    }
}
