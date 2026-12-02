package com.gravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.data.remote.SessionKey
import com.gravity.remote.ui.components.DesktopIdentityBadge
import com.gravity.remote.ui.components.OriginSourceBadge
import com.gravity.remote.ui.components.SemanticBadge
import com.gravity.remote.ui.components.SemanticTone
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun QuotaSessionsScreen(
    coordinator: MultiPcCoordinator,
    onJumpToChat: () -> Unit,
    onJumpToPcs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val activePcId by coordinator.activePcId.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val settings by coordinator.settings.collectAsState()

    val pcState = activePcId?.let { pcStates[it] }
    var showRawUsage by remember { mutableStateOf(false) }
    var showAllDesktopSessions by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    val activeSessions = remember(pcStates, showAllDesktopSessions, activePcId) {
        pcStates.values
            .filter { showAllDesktopSessions || it.profile.id == activePcId }
            .flatMap { pc -> pc.sessions.map { sess -> pc to sess } }
            .distinctBy { (pc, sess) -> "${pc.profile.id}:${sess.id}" }
    }

    LaunchedEffect(activePcId) {
        activePcId?.let {
            coordinator.refreshUsage(it)
            coordinator.refreshModels(it)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pcState == null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.panelSurface)
                        .border(1.dp, palette.border, RoundedCornerShape(16.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Chưa chọn PC đang kết nối", fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Button(
                        onClick = onJumpToPcs,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primaryButtonBg,
                            contentColor = palette.primaryButtonText,
                        ),
                    ) {
                        Text("Quét & Chọn PC")
                    }
                }
            }
            return@LazyColumn
        }

        // Token & CLI Status
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.panelSurface)
                    .border(1.dp, palette.border, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DesktopIdentityBadge(
                        pcId = pcState.profile.id,
                        pcName = pcState.profile.displayName,
                        isOnline = pcState.isOnline,
                    )
                    SemanticBadge(
                        text = if (pcState.tokenExpired) "CẦN GHÉP LẠI" else "ĐÃ XÁC THỰC",
                        tone = if (pcState.tokenExpired) SemanticTone.DANGER else SemanticTone.OK,
                    )
                }
                Text(
                    text = "Antigravity CLI: ${pcState.agyVersion.ifBlank { "unknown" }}",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                )
                Text(
                    text = "Token hết hạn: ${pcState.profile.tokenExpiresAt.ifBlank { "Không rõ" }}",
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textMuted,
                )
            }
        }

        // Active ACP Sessions across Desktops
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Phiên ACP đang mở (${activeSessions.size})",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
                Text(
                    text = if (showAllDesktopSessions) "Tất cả PC" else "Chỉ PC này",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onInfoContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(palette.infoContainer)
                        .border(1.dp, palette.infoBorder, RoundedCornerShape(99.dp))
                        .clickable { showAllDesktopSessions = !showAllDesktopSessions }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        if (activeSessions.isEmpty()) {
            item {
                Text(
                    text = "Không có phiên ACP nào đang chạy.",
                    fontSize = 12.5.sp,
                    color = palette.textMuted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.panelSurface)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                )
            }
        } else {
            items(activeSessions, key = { (pc, sess) -> "${pc.profile.id}:${sess.id}" }) { (pc, sess) ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.panelSurface)
                        .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            DesktopIdentityBadge(
                                pcId = pc.profile.id,
                                pcName = pc.profile.displayName,
                                isOnline = pc.isOnline,
                            )
                            OriginSourceBadge(
                                source = sess.source,
                                appDataDir = sess.app_data_dir,
                            )
                        }
                        SemanticBadge(
                            text = if (sess.status == "running") "Đang chạy" else sess.status,
                            tone = if (sess.status == "running") SemanticTone.WARN else SemanticTone.OK,
                        )
                    }
                    Text(
                        text = sess.title.ifBlank { sess.project_name.ifBlank { "Phiên ACP" } },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Project: ${sess.project_name.ifBlank { sess.project_id }} · ${sess.model.ifBlank { "default" }} (${sess.mode})",
                        fontSize = 11.5.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = {
                                coordinator.closeSession(pc.profile.id, sess.id)
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = null, tint = palette.danger, modifier = Modifier.padding(end = 4.dp))
                            Text("Đóng phiên", fontSize = 11.5.sp, color = palette.danger)
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                coordinator.selectSession(SessionKey(pc.profile.id, sess.id))
                                onJumpToChat()
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.primaryButtonBg,
                                contentColor = palette.primaryButtonText,
                            ),
                        ) {
                            Text("Mở Chat", fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        // Model Quota / Token Usage
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Hạn mức Quota (/usage)", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                IconButton(onClick = { coordinator.refreshUsage(pcState.profile.id) }) {
                    Icon(Icons.Outlined.Refresh, "Cập nhật Usage", tint = palette.accent)
                }
            }
        }

        val usage = pcState.usage
        val groups = usage?.parsed?.groups.orEmpty()
        if (groups.isNotEmpty()) {
            items(groups) { group ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.panelSurface)
                        .border(1.dp, palette.border, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(group.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    for (b in group.buckets) {
                        val pct = (b.remaining_fraction * 100.0).roundToInt().coerceIn(0, 100)
                        val barColor = when {
                            b.disabled -> palette.textMuted
                            pct >= 50 -> palette.ok
                            pct >= 20 -> palette.warn
                            else -> palette.danger
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(b.name, fontSize = 13.sp, color = palette.textPrimary)
                                Text(
                                    text = if (b.disabled) "Disabled" else "$pct%",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = barColor,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { if (b.disabled) 0f else (pct / 100f) },
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                                color = barColor,
                                trackColor = palette.panelElevated,
                            )
                            b.effectiveResetTime?.let { rt ->
                                Text("Làm mới: $rt", fontSize = 11.sp, color = palette.textMuted)
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.panelSurface)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        text = usage?.raw_text?.ifBlank { "Chưa có dữ liệu usage." } ?: "Đang tải dữ liệu usage...",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                }
            }
        }

        if (!usage?.raw_text.isNullOrBlank()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.panelElevated)
                        .clickable { showRawUsage = !showRawUsage }
                        .padding(12.dp),
                ) {
                    Text(
                        text = if (showRawUsage) "Ẩn chi tiết /usage thô ▲" else "Xem chi tiết /usage thô ▼",
                        fontSize = 12.sp,
                        color = palette.accent,
                    )
                    if (showRawUsage) {
                        Text(
                            text = usage?.raw_text.orEmpty(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = palette.textPrimary,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }

        // Available Models
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Models khả dụng (${pcState.models.size})", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                IconButton(onClick = { coordinator.refreshModels(pcState.profile.id) }) {
                    Icon(Icons.Outlined.Refresh, "Tải lại models", tint = palette.accent)
                }
            }
        }

        items(pcState.models, key = { it.id }) { m ->
            val isDefault = m.id == pcState.defaultModel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.panelSurface)
                    .border(1.dp, if (isDefault) palette.accent else palette.border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(m.name.ifBlank { m.id }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text(m.id, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
                }
                OutlinedButton(
                    onClick = {
                        val projId = activeProjectId ?: pcState.projects.firstOrNull()?.id ?: return@OutlinedButton
                        scope.launch {
                            coordinator.createSession(pcState.profile.id, projId, m.id, settings.defaultMode)
                            onJumpToChat()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(if (isDefault) "Mặc định" else "Chat ngay", fontSize = 12.sp, color = palette.accent)
                }
            }
        }
    }
}
