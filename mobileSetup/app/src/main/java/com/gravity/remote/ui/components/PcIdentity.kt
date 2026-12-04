package com.gravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.ui.theme.GravityTheme
import kotlin.math.absoluteValue

data class PcIconOption(
    val key: String,
    val icon: ImageVector,
)

object PcIdentityCatalog {
    val options: List<PcIconOption> = listOf(
        PcIconOption("desktop", Icons.Outlined.DesktopWindows),
        PcIconOption("laptop", Icons.Outlined.Laptop),
        PcIconOption("server", Icons.Outlined.Dns),
        PcIconOption("terminal", Icons.Outlined.Terminal),
        PcIconOption("memory", Icons.Outlined.Memory),
        PcIconOption("board", Icons.Outlined.DeveloperBoard),
        PcIconOption("hub", Icons.Outlined.Hub),
        PcIconOption("devices", Icons.Outlined.Devices),
    )

    fun resolveOption(pcId: String, iconKey: String = ""): PcIconOption {
        val explicit = options.firstOrNull { it.key.equals(iconKey.trim(), ignoreCase = true) }
        if (explicit != null) return explicit
        if (pcId.isBlank()) return PcIconOption("default", Icons.Outlined.Computer)
        val idx = (pcId.hashCode().absoluteValue) % options.size
        return options[idx]
    }

    /** Pick an icon key not yet used by other saved PCs so each PC is visually distinct. */
    fun pickNextUnusedIconKey(existingProfiles: List<PcProfile>): String {
        val used = existingProfiles.map { resolveOption(it.id, it.iconKey).key }.toSet()
        return options.firstOrNull { it.key !in used }?.key
            ?: options[existingProfiles.size % options.size].key
    }
}

@Composable
fun PcAvatarIcon(
    pcId: String,
    iconKey: String = "",
    isOnline: Boolean? = null,
    size: Dp = 34.dp,
    cornerRadius: Dp = 11.dp,
    showStatusDot: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val (bg, fg) = GravityTheme.desktopTagColors(pcId, palette)
    val opt = PcIdentityCatalog.resolveOption(pcId, iconKey)
    val dotSize = (size.value * 0.28f).coerceIn(7f, 10f).dp
    val dotColor: Color? = when (isOnline) {
        true -> palette.ok
        false -> palette.textMuted
        null -> null
    }

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(cornerRadius))
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = opt.icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size((size.value * 0.56f).dp),
            )
        }
        if (showStatusDot && dotColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(palette.panelSurface)
                    .border(1.5.dp, palette.panelSurface, CircleShape)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
    }
}
