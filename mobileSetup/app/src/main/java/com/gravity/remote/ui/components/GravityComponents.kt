package com.gravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        fontWeight = FontWeight.SemiBold,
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
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val (bg, fg) = GravityTheme.desktopTagColors(pcId, palette)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (isOnline) palette.ok else palette.textMuted),
        )
        Text(
            text = pcName,
            fontSize = 10.5.sp,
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
    val resolvedKind = when {
        appDataDir.equals("antigravity", ignoreCase = true) ||
            source.equals("desktop", ignoreCase = true) -> "desktop"
        source.equals("pc", ignoreCase = true) ||
            source.equals("cli", ignoreCase = true) -> "cli"
        else -> "mobile"
    }
    val (label, bg, fg) = when (resolvedKind) {
        "desktop" -> Triple("Desktop", palette.infoContainer, palette.onInfoContainer)
        "cli" -> Triple("CLI", palette.panelElevated, palette.textSecondary)
        else -> Triple("Mobile", palette.okContainer, palette.onOkContainer)
    }
    SemanticBadge(text = label, textColor = fg, containerColor = bg, modifier = modifier)
}
