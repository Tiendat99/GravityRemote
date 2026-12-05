package com.gravity.remote.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme

@Composable
fun GravitySwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = GravityTheme.switchColors(),
        modifier = modifier,
    )
}

@Composable
fun GravityPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val palette = GravityTheme.colors
    val effectiveEnabled = enabled && !loading
    Button(
        onClick = onClick,
        enabled = effectiveEnabled,
        shape = RoundedCornerShape(99.dp),
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.primaryButtonBg,
            contentColor = palette.primaryButtonText,
            disabledContainerColor = palette.panelElevated,
            disabledContentColor = palette.textMuted,
        ),
        modifier = modifier.heightIn(min = 42.dp),
    ) {
        val fg = if (effectiveEnabled) palette.primaryButtonText else palette.textMuted
        CompositionLocalProvider(LocalContentColor provides fg) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = fg,
                )
                Spacer(Modifier.width(8.dp))
            }
            content()
        }
    }
}

@Composable
fun GravityTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val palette = GravityTheme.colors
    val effectiveEnabled = enabled && !loading
    Button(
        onClick = onClick,
        enabled = effectiveEnabled,
        shape = RoundedCornerShape(99.dp),
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.panelElevated,
            contentColor = palette.textPrimary,
            disabledContainerColor = palette.panelElevated.copy(alpha = 0.6f),
            disabledContentColor = palette.textMuted,
        ),
        modifier = modifier.heightIn(min = 42.dp),
    ) {
        val fg = if (effectiveEnabled) palette.textPrimary else palette.textMuted
        CompositionLocalProvider(LocalContentColor provides fg) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = fg,
                )
                Spacer(Modifier.width(8.dp))
            }
            content()
        }
    }
}

@Composable
fun GravityOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val palette = GravityTheme.colors
    val effectiveEnabled = enabled && !loading
    OutlinedButton(
        onClick = onClick,
        enabled = effectiveEnabled,
        shape = RoundedCornerShape(99.dp),
        contentPadding = contentPadding,
        border = BorderStroke(1.dp, palette.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = palette.textPrimary,
            disabledContentColor = palette.textMuted,
        ),
        modifier = modifier.heightIn(min = 42.dp),
    ) {
        val fg = if (effectiveEnabled) palette.textPrimary else palette.textMuted
        CompositionLocalProvider(LocalContentColor provides fg) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = fg,
                )
                Spacer(Modifier.width(8.dp))
            }
            content()
        }
    }
}

@Composable
fun GravityDangerButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val palette = GravityTheme.colors
    val effectiveEnabled = enabled && !loading
    OutlinedButton(
        onClick = onClick,
        enabled = effectiveEnabled,
        shape = RoundedCornerShape(99.dp),
        contentPadding = contentPadding,
        border = BorderStroke(1.dp, palette.dangerBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = palette.dangerContainer,
            contentColor = palette.onDangerContainer,
        ),
        modifier = modifier.heightIn(min = 42.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides palette.onDangerContainer) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = palette.onDangerContainer,
                )
                Spacer(Modifier.width(8.dp))
            }
            content()
        }
    }
}

@Composable
fun GravityIconLoadingButton(
    loading: Boolean,
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = GravityTheme.colors.textSecondary,
    iconSize: Dp = 18.dp,
) {
    val palette = GravityTheme.colors
    IconButton(
        onClick = onClick,
        enabled = !loading,
        modifier = modifier,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(iconSize),
                strokeWidth = 2.dp,
                color = palette.accent,
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
fun InlineLoadingBanner(
    text: String,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.panelElevated)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = palette.accent,
        )
        Text(
            text = text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ShimmerPlaceholder(
    modifier: Modifier = Modifier,
    height: Dp = 54.dp,
) {
    val palette = GravityTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.panelElevated.copy(alpha = 0.7f)),
    )
}

enum class SemanticTone {
    INFO,
    OK,
    WARN,
    DANGER,
    ACCENT,
    NEUTRAL,
}

@Composable
fun SemanticBadge(
    text: String,
    tone: SemanticTone,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val (bg, fg) = when (tone) {
        SemanticTone.INFO -> palette.infoContainer to palette.onInfoContainer
        SemanticTone.OK -> palette.okContainer to palette.onOkContainer
        SemanticTone.WARN -> palette.warnContainer to palette.onWarnContainer
        SemanticTone.DANGER -> palette.dangerContainer to palette.onDangerContainer
        SemanticTone.ACCENT -> palette.accentContainer to palette.onAccentContainer
        SemanticTone.NEUTRAL -> palette.panelElevated to palette.textSecondary
    }
    SemanticBadge(text = text, textColor = fg, containerColor = bg, modifier = modifier)
}

@Composable
fun SemanticBadge(
    text: String,
    textColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = textColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(99.dp))
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun DesktopIdentityBadge(
    pcId: String,
    pcName: String,
    isOnline: Boolean = true,
    iconKey: String = "",
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val (bg, fg) = GravityTheme.desktopTagColors(pcId, palette)
    val iconOpt = PcIdentityCatalog.resolveOption(pcId, iconKey)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = iconOpt.icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(12.dp),
        )
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(if (isOnline) palette.ok else palette.textMuted),
        )
        Text(
            text = pcName,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OriginSourceBadge(
    source: String,
    modifier: Modifier = Modifier,
    appDataDir: String = "",
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val resolvedKind = when {
        appDataDir.equals("antigravity", ignoreCase = true) ||
            source.equals("desktop", ignoreCase = true) -> "desktop"
        source.equals("pc", ignoreCase = true) ||
            source.equals("cli", ignoreCase = true) -> "cli"
        else -> "mobile"
    }
    val (label, bg, fg) = when (resolvedKind) {
        "desktop" -> Triple(strings.originLabel("desktop"), palette.infoContainer, palette.onInfoContainer)
        "cli" -> Triple(strings.originLabel("cli"), palette.panelElevated, palette.textSecondary)
        else -> Triple(strings.originLabel("mobile"), palette.okContainer, palette.onOkContainer)
    }
    SemanticBadge(text = label, textColor = fg, containerColor = bg, modifier = modifier)
}
