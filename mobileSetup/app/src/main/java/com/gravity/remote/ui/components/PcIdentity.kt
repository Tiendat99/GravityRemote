package com.gravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.TransportPathMode
import com.gravity.remote.data.remote.PairV2UiState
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

@Composable
fun TransportModeBadge(
    mode: TransportPathMode,
    isOnline: Boolean,
    isVietnamese: Boolean,
    rttMs: Long? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val resolved = if (isOnline) mode else TransportPathMode.OFFLINE
    val labelBase = if (compact) {
        when (resolved) {
            TransportPathMode.DIRECT_LAN -> "LAN"
            TransportPathMode.TAILSCALE -> "TS"
            TransportPathMode.IROH_P2P -> "P2P"
            TransportPathMode.IROH_RELAY -> "Relay"
            TransportPathMode.CONNECTING -> "..."
            TransportPathMode.OFFLINE -> "Off"
        }
    } else if (isVietnamese) {
        resolved.shortLabelVi
    } else {
        resolved.shortLabelEn
    }
    val text = if (isOnline && rttMs != null && rttMs > 0L) "$labelBase · ${rttMs}ms" else labelBase
    val tone = when (resolved) {
        TransportPathMode.DIRECT_LAN, TransportPathMode.IROH_P2P -> SemanticTone.OK
        TransportPathMode.IROH_RELAY, TransportPathMode.TAILSCALE -> SemanticTone.INFO
        TransportPathMode.CONNECTING -> SemanticTone.WARN
        TransportPathMode.OFFLINE -> SemanticTone.NEUTRAL
    }
    SemanticBadge(text = text, tone = tone, modifier = modifier)
}

@Composable
fun PairV2ProgressDialog(
    state: PairV2UiState,
    isVietnamese: Boolean,
    onDismiss: () -> Unit,
) {
    if (state is PairV2UiState.Idle) return
    val palette = GravityTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        title = {
            Text(
                text = when (state) {
                    is PairV2UiState.Connecting -> if (isVietnamese) "Đang bắt tay Pair v2..." else "Handshaking Pair v2..."
                    is PairV2UiState.WaitingPcConfirm -> if (isVietnamese) "Xác nhận mã SAS trên PC" else "Verify SAS on PC"
                    is PairV2UiState.Approved -> if (isVietnamese) "Đã ghép nối thành công" else "Paired Successfully"
                    is PairV2UiState.Failed -> if (isVietnamese) "Ghép nối thất bại" else "Pairing Failed"
                    PairV2UiState.Idle -> ""
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
        },
        text = {
            when (state) {
                is PairV2UiState.Connecting -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.accent)
                        Text(
                            text = if (isVietnamese) "Đang gửi chứng thực OTPT tới ${state.pcName}..." else "Sending OTPT challenge to ${state.pcName}...",
                            fontSize = 13.sp,
                            color = palette.textSecondary,
                        )
                    }
                }
                is PairV2UiState.WaitingPcConfirm -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (isVietnamese) {
                                "Đối chiếu mã SAS bên dưới khớp với cửa sổ trên ${state.pcName}, rồi bấm Chấp nhận trên PC:"
                            } else {
                                "Confirm this SAS matches ${state.pcName}'s window, then click Accept on your PC:"
                            },
                            fontSize = 13.sp,
                            color = palette.textSecondary,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.accentContainer)
                                .padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = state.sas,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = palette.onAccentContainer,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.accent)
                            Text(
                                text = if (state.overIroh) {
                                    if (isVietnamese) "Đang chờ xác nhận qua Embedded Iroh E2EE..." else "Waiting over Embedded Iroh E2EE..."
                                } else {
                                    if (isVietnamese) "Đang chờ xác nhận qua LAN..." else "Waiting over LAN..."
                                },
                                fontSize = 12.sp,
                                color = palette.textMuted,
                            )
                        }
                    }
                }
                is PairV2UiState.Approved -> {
                    Text(
                        text = if (isVietnamese) "Đã liên kết ${state.pcName} và kích hoạt đường truyền bảo mật." else "Paired ${state.pcName} with encrypted transport ready.",
                        fontSize = 13.sp,
                        color = palette.ok,
                    )
                }
                is PairV2UiState.Failed -> {
                    Text(
                        text = state.message,
                        fontSize = 13.sp,
                        color = palette.danger,
                    )
                }
                PairV2UiState.Idle -> Unit
            }
        },
        confirmButton = {
            GravityOutlinedButton(onClick = onDismiss) {
                Text(
                    text = if (state is PairV2UiState.Approved) {
                        if (isVietnamese) "Xong" else "Done"
                    } else {
                        if (isVietnamese) "Đóng" else "Close"
                    },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        },
    )
}
