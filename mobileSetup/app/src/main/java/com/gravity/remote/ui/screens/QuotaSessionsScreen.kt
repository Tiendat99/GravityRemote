package com.gravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.gravity.remote.ui.components.GravityDangerButton
import com.gravity.remote.ui.components.GravityIconLoadingButton
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.GravityTonalButton
import com.gravity.remote.ui.components.InlineLoadingBanner
import com.gravity.remote.ui.components.OriginSourceBadge
import com.gravity.remote.ui.components.PcAvatarIcon
import com.gravity.remote.ui.components.SemanticBadge
import com.gravity.remote.ui.components.SemanticTone
import com.gravity.remote.ui.components.ShimmerPlaceholder
import com.gravity.remote.ui.i18n.GravityStrings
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
    val strings = GravityStrings.current
    val activePcId by coordinator.activePcId.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val busyActions by coordinator.busyActions.collectAsState()

    val pcState = activePcId?.let { pcStates[it] }
    var showRawUsage by remember { mutableStateOf(false) }
    var launchingModelId by remember { mutableStateOf<String?>(null) }
    var confirmCloseSession by remember { mutableStateOf<Pair<String, String>?>(null) }
    val scope = rememberCoroutineScope()

    val activeSessions = remember(pcState?.sessions) {
        pcState?.sessions.orEmpty().distinctBy { it.id }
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
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pcState == null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(palette.panelSurface)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(strings.noConnectedPcTitle, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    GravityPrimaryButton(onClick = onJumpToPcs) {
                        Text(strings.scanAndSelectPc, maxLines = 1, softWrap = false)
                    }
                }
            }
            return@LazyColumn
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.panelSurface)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = strings.tokenSectionTitle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        PcAvatarIcon(
                            pcId = pcState.profile.id,
                            iconKey = pcState.profile.iconKey,
                            isOnline = pcState.isOnline,
                            size = 34.dp,
                            cornerRadius = 10.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pcState.profile.displayName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = pcState.profile.hostName,
                                fontSize = 11.5.sp,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    SemanticBadge(
                        text = if (pcState.tokenExpired || !pcState.profile.hasValidToken) strings.needsRepairBadge else strings.authenticatedBadge,
                        tone = if (pcState.tokenExpired || !pcState.profile.hasValidToken) SemanticTone.DANGER else SemanticTone.OK,
                    )
                }
                Text(
                    text = strings.antigravityCliLabel(pcState.agyVersion.ifBlank { strings.unknownLabel }),
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                )
                Text(
                    text = strings.tokenExpiryLabel(pcState.profile.tokenExpiresAt.ifBlank { strings.unknownLabel }),
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textMuted,
                )
                if (pcState.tokenExpired || !pcState.profile.hasValidToken) {
                    GravityTonalButton(onClick = onJumpToPcs) {
                        Text(strings.repairPinBtn, fontSize = 12.5.sp, color = palette.accent, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        item {
            Text(
                text = strings.openAcpSessions(activeSessions.size),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
        }

        if (activeSessions.isEmpty()) {
            item {
                Text(
                    text = strings.noRunningAcpSessions,
                    fontSize = 13.sp,
                    color = palette.textMuted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.panelSurface)
                        .padding(14.dp),
                )
            }
        } else {
            items(activeSessions, key = { it.id }) { sess ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.panelSurface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OriginSourceBadge(
                            source = sess.source,
                            appDataDir = sess.app_data_dir,
                        )
                        SemanticBadge(
                            text = strings.sessionStatusLabel(sess.status),
                            tone = if (sess.status == "running") SemanticTone.WARN else SemanticTone.OK,
                        )
                    }
                    Text(
                        text = sess.title.ifBlank { sess.project_name.ifBlank { strings.defaultSessionTitle } },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${sess.project_name.ifBlank { sess.project_id }} · ${sess.model.ifBlank { "-" }} (${sess.mode})",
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
                        GravityDangerButton(
                            loading = busyActions.contains("delete_conv:${sess.id}"),
                            onClick = { confirmCloseSession = pcState.profile.id to sess.id },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.closeSessionBtn, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        Spacer(Modifier.width(8.dp))
                        GravityPrimaryButton(
                            onClick = {
                                coordinator.selectSession(SessionKey(pcState.profile.id, sess.id))
                                onJumpToChat()
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(strings.openChatAction, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        val isUsageLoading = busyActions.contains("refresh_usage:${pcState.profile.id}")
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(strings.modelQuotaTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                GravityIconLoadingButton(
                    loading = isUsageLoading,
                    icon = Icons.Outlined.Refresh,
                    contentDescription = strings.refreshUsageCd,
                    tint = palette.accent,
                    onClick = { coordinator.refreshUsage(pcState.profile.id) },
                )
            }
        }

        val usage = pcState.usage
        val nearLimitAlerts = usage?.near_limit.orEmpty()
        if (nearLimitAlerts.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.danger.copy(alpha = 0.12f))
                        .border(1.dp, palette.danger.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (strings.isVietnamese) "Cảnh báo Near-Limit Triage" else "Near-Limit Triage",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.danger,
                    )
                    for (alert in nearLimitAlerts) {
                        Text(
                            text = alert.message.ifBlank { "${alert.provider} ${alert.bucket}: ${alert.remaining_pct.roundToInt()}%" },
                            fontSize = 12.sp,
                            color = palette.textPrimary,
                        )
                    }
                    val runningList = activeSessions.filter { it.status == "running" || it.status == "cancelling" }
                    for (rs in runningList) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = rs.title.ifBlank { rs.id },
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            GravityDangerButton(
                                loading = busyActions.contains("triage_stop:${rs.id}"),
                                onClick = { coordinator.triageStopSession(pcState.profile.id, rs.id) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(if (strings.isVietnamese) "Dừng ngay" else "Stop", fontSize = 11.5.sp)
                            }
                        }
                    }
                }
            }
        }

        val engineBuckets = usage?.buckets.orEmpty()
        if (engineBuckets.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.panelSurface)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (strings.isVietnamese) "Headroom 3 CLI Engines" else "3-CLI Engine Headroom",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                    )
                    for (eb in engineBuckets) {
                        val pct = eb.remaining_pct.roundToInt().coerceIn(0, 100)
                        val barColor = when {
                            pct >= 50 -> palette.ok
                            pct >= 15 -> palette.warn
                            else -> palette.danger
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${eb.provider} · ${eb.bucket} (${eb.plan_tier})", fontSize = 12.5.sp, color = palette.textPrimary)
                                Text("$pct%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = barColor)
                            }
                            LinearProgressIndicator(
                                progress = { pct / 100f },
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                                color = barColor,
                                trackColor = palette.panelElevated,
                            )
                        }
                    }
                }
            }
        }

        pcState.costInsights?.let { ins ->
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.panelSurface)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (strings.isVietnamese) "Warm / Cold Cost Insights" else "Warm / Cold Cost Insights",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                        )
                        SemanticBadge(
                            text = "Cache ${ins.cache_hit_pct.roundToInt()}%",
                            tone = if (ins.cache_hit_pct >= 60.0) SemanticTone.OK else SemanticTone.WARN,
                        )
                    }
                    Text(
                        text = String.format(
                            java.util.Locale.US,
                            "Warm: $%.3f · Cold: $%.3f · Out: $%.3f",
                            ins.warm_usd,
                            ins.cold_usd,
                            ins.output_usd,
                        ),
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textPrimary,
                    )
                    if (ins.guardrails_saved_tokens > 0L) {
                        Text(
                            text = if (strings.isVietnamese) {
                                "Auto-Compact tiết kiệm ~${ins.guardrails_saved_tokens / 1000}k token"
                            } else {
                                "Auto-Compact saved ~${ins.guardrails_saved_tokens / 1000}k tokens"
                            },
                            fontSize = 11.5.sp,
                            color = palette.ok,
                        )
                    }
                    if (ins.hourly_heatmap.isNotEmpty()) {
                        val maxHit = (ins.hourly_heatmap.maxOrNull() ?: 1).coerceAtLeast(1)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            for (cnt in ins.hourly_heatmap.take(24)) {
                                val hDp = (4f + (cnt.toFloat() / maxHit.toFloat()) * 20f).dp
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(hDp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(if (cnt > 0) palette.accent else palette.panelElevated),
                                )
                            }
                        }
                    }
                }
            }
        }

        val groups = usage?.parsed?.groups.orEmpty()
        if (groups.isNotEmpty()) {
            items(groups) { group ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.panelSurface)
                        .padding(16.dp),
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
                                    text = if (b.disabled) strings.disabledLabel else "$pct%",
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
                                Text(strings.resetLabel(rt), fontSize = 11.sp, color = palette.textMuted)
                            }
                        }
                    }
                }
            }
        } else {
            item {
                if (isUsageLoading && usage == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        InlineLoadingBanner(strings.loadingUsageData)
                        ShimmerPlaceholder(height = 76.dp)
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.panelSurface)
                            .padding(14.dp),
                    ) {
                        Text(
                            text = usage?.raw_text?.ifBlank { strings.noUsageData } ?: strings.loadingUsageData,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = palette.textMuted,
                        )
                    }
                }
            }
        }

        if (!usage?.raw_text.isNullOrBlank()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.panelElevated)
                        .clickable { showRawUsage = !showRawUsage }
                        .padding(12.dp),
                ) {
                    Text(
                        text = if (showRawUsage) "${strings.hideRawUsage} ▲" else "${strings.showRawUsage} ▼",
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

        val isModelsLoading = busyActions.contains("refresh_models:${pcState.profile.id}")
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(strings.availableModelsTitle(pcState.models.size), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                GravityIconLoadingButton(
                    loading = isModelsLoading,
                    icon = Icons.Outlined.Refresh,
                    contentDescription = strings.reloadModelsCd,
                    tint = palette.accent,
                    onClick = { coordinator.refreshModels(pcState.profile.id) },
                )
            }
        }

        items(pcState.models, key = { it.id }) { m ->
            val isDefault = m.id == pcState.defaultModel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.panelSurface)
                    .let { mod ->
                        if (isDefault) mod.border(1.dp, palette.accentBorder, RoundedCornerShape(16.dp))
                        else mod
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(m.name.ifBlank { m.id }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text(m.id, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
                }
                GravityTonalButton(
                    loading = launchingModelId == m.id,
                    enabled = launchingModelId == null,
                    onClick = {
                        val projId = activeProjectId ?: pcState.projects.firstOrNull()?.id ?: return@GravityTonalButton
                        launchingModelId = m.id
                        scope.launch {
                            try {
                                coordinator.createSession(pcState.profile.id, projId, m.id, settings.defaultMode)
                                onJumpToChat()
                            } finally { launchingModelId = null }
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(if (isDefault) strings.defaultBadge else strings.chatNowBtn, fontSize = 12.sp, color = palette.accent, maxLines = 1, softWrap = false)
                }
            }
        }
    }

    confirmCloseSession?.let { (pcId, sessId) ->
        AlertDialog(
            onDismissRequest = { confirmCloseSession = null },
            containerColor = palette.panelSurface,
            title = {
                Text(
                    if (strings.isVietnamese) "Đóng phiên trò chuyện?" else "Close session?",
                    color = palette.textPrimary,
                )
            },
            text = {
                Text(
                    if (strings.isVietnamese) {
                        "Thao tác này sẽ dừng phiên đang chạy trên máy tính."
                    } else {
                        "This will stop the active session on your computer."
                    },
                    color = palette.textSecondary,
                )
            },
            confirmButton = {
                GravityDangerButton(
                    onClick = {
                        coordinator.closeSession(pcId, sessId)
                        confirmCloseSession = null
                    },
                ) { Text(strings.closeSessionBtn, maxLines = 1, softWrap = false) }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { confirmCloseSession = null }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }
}
