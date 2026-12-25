package com.gravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.ProjectCapabilitiesResponse
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.ProviderStatusDto
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.security.BiometricLockHelper
import com.gravity.remote.security.StepUpReason
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.launch

/**
 * Remote MCP & Rules Studio (Sprint 33 · EC-135).
 * Lets users inspect per-CLI MCP servers, AGENTS.md / rules, skills & commands from mobile
 * and approve project .mcp.json with fail-closed Step-Up Biometric confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpStudioSheet(
    coordinator: MultiPcCoordinator,
    pcId: String,
    project: ProjectDto,
    initialProviderId: String,
    providers: List<ProviderStatusDto> = emptyList(),
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val availableProviders = remember(providers) {
        val ready = providers.filter { it.enabled && it.installed }.map { AiProvider.fromId(it.id) }.distinct()
        ready.ifEmpty { AiProvider.entries }
    }
    var selectedProvider by remember(availableProviders, initialProviderId) {
        val preferred = AiProvider.fromId(initialProviderId)
        mutableStateOf(if (preferred in availableProviders) preferred else availableProviders.first())
    }
    var caps by remember { mutableStateOf<ProjectCapabilitiesResponse?>(null) }
    var loading by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    fun loadCaps(pid: AiProvider) {
        scope.launch {
            loading = true
            statusMsg = null
            coordinator.fetchProjectCapabilities(pcId, project.id, pid.id)
                .onSuccess { caps = it }
                .onFailure { statusMsg = it.message }
            loading = false
        }
    }

    LaunchedEffect(pcId, project.id, selectedProvider) {
        loadCaps(selectedProvider)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (strings.isVietnamese) "MCP & Rules Studio" else "MCP & Rules Studio",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = project.name,
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                    )
                }
                IconButton(onClick = { loadCaps(selectedProvider) }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = palette.textSecondary)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close", tint = palette.textSecondary)
                }
            }

            if (availableProviders.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableProviders.forEach { p ->
                        val active = p == selectedProvider
                        Text(
                            text = "${p.shortBadge} · ${p.displayName}",
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) palette.bgCanvas else palette.textPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) palette.accent else palette.panelElevated)
                                .clickable { selectedProvider = p }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            statusMsg?.let { Text(text = it, fontSize = 12.sp, color = palette.accent) }

            if (loading && caps == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            } else {
                val c = caps
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.panelElevated)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (c?.has_agents_md == true) {
                                "AGENTS.md / Rules: OK"
                            } else {
                                if (strings.isVietnamese) "Chưa thấy AGENTS.md" else "No AGENTS.md detected"
                            },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = "${c?.mcp_servers?.size ?: 0} MCP · ${c?.skills?.size ?: 0} Skills · ${c?.acp_commands?.size ?: 0} Commands",
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                        )
                    }
                    GravityPrimaryButton(
                        onClick = {
                            BiometricLockHelper.authenticateStepUp(
                                context = context,
                                reason = StepUpReason.UNTRUSTED_MCP,
                                isVietnamese = strings.isVietnamese,
                                detailHint = project.name,
                                onApproved = {
                                    scope.launch {
                                        loading = true
                                        coordinator.approveProjectMcp(pcId, project.id)
                                            .onSuccess {
                                                statusMsg = if (strings.isVietnamese) {
                                                    "Đã phê duyệt .mcp.json của dự án"
                                                } else {
                                                    "Project .mcp.json approved"
                                                }
                                                loadCaps(selectedProvider)
                                            }
                                            .onFailure { statusMsg = it.message }
                                        loading = false
                                    }
                                },
                                onCancelled = { msg -> statusMsg = msg },
                            )
                        },
                    ) {
                        Icon(Icons.Outlined.VerifiedUser, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (strings.isVietnamese) "Duyệt MCP" else "Approve MCP",
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val servers = c?.mcp_servers.orEmpty()
                    if (servers.isNotEmpty()) {
                        items(servers, key = { "mcp:${it.name}" }) { s ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.panelElevated)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Outlined.Extension, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                Text(text = s.name, fontSize = 12.5.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                Text(
                                    text = if (s.enabled) "ON" else "OFF",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (s.enabled) palette.accent else palette.textMuted,
                                )
                            }
                        }
                    }
                    val skills = c?.skills.orEmpty()
                    if (skills.isNotEmpty()) {
                        items(skills, key = { "skill:${it.name}" }) { sk ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.panelElevated)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = "${sk.name} (${sk.source})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary,
                                )
                                if (sk.description.isNotBlank()) {
                                    Text(text = sk.description, fontSize = 11.sp, color = palette.textSecondary, maxLines = 2)
                                }
                            }
                        }
                    }
                    if (servers.isEmpty() && skills.isEmpty()) {
                        item {
                            Text(
                                text = if (strings.isVietnamese) {
                                    "Chưa có MCP server hoặc skill nào cho ${selectedProvider.displayName}."
                                } else {
                                    "No MCP servers or skills found for ${selectedProvider.displayName}."
                                },
                                fontSize = 12.sp,
                                color = palette.textMuted,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
