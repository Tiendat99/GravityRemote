package com.gravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickSwitcherSheet(
    coordinator: MultiPcCoordinator,
    onDismiss: () -> Unit,
    onOpenProjectManager: (pcId: String?) -> Unit,
    onOpenConversation: (ConversationRecord) -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val pcStates by coordinator.pcStates.collectAsState()
    val activePcId by coordinator.activePcId.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val activeConversationId by coordinator.activeConversationId.collectAsState()
    val activeSessionKey by coordinator.activeSessionKey.collectAsState()
    val conversations by coordinator.conversations.collectAsState()

    var query by remember { mutableStateOf("") }
    var pcFilterId by remember { mutableStateOf<String?>(null) }

    val filteredConversations = remember(conversations, query, pcFilterId) {
        val q = query.trim().lowercase()
        conversations
            .distinctBy { "${it.pcId}:${it.id}" }
            .filter { c ->
                (pcFilterId == null || c.pcId == pcFilterId) &&
                    (q.isEmpty() ||
                        c.title.lowercase().contains(q) ||
                        c.projectName.lowercase().contains(q) ||
                        c.pcName.lowercase().contains(q))
            }
            .take(40)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.Bolt, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                Text(
                    text = strings.quickSwitcherTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(strings.quickSwitcherPlaceholder, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = GravityTheme.textFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )

            if (pcStates.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(strings.desktopSection, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textMuted)
                    Text(
                        text = if (pcFilterId == null) strings.filteringAllPcs else strings.showAllPcs,
                        fontSize = 11.5.sp,
                        color = palette.accent,
                        modifier = Modifier.clickable { pcFilterId = null },
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pcStates.values.forEach { pc ->
                        val isActivePc = pc.profile.id == activePcId
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isActivePc) palette.accentContainer.copy(alpha = 0.45f) else palette.panelElevated)
                                .let { m ->
                                    if (isActivePc) m.border(1.dp, palette.accentBorder, RoundedCornerShape(14.dp))
                                    else m
                                }
                                .clickable {
                                    coordinator.selectPc(pc.profile.id)
                                    pcFilterId = pc.profile.id
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DesktopIdentityBadge(
                                pcId = pc.profile.id,
                                pcName = pc.profile.displayName,
                                isOnline = pc.isOnline,
                            )
                            Text(
                                text = strings.pcProjectsCount(pc.projects.size),
                                fontSize = 11.sp,
                                color = palette.textMuted,
                            )
                        }
                    }
                }
            }

            val focusedPc = (pcFilterId ?: activePcId)?.let { pcStates[it] }
            if (focusedPc != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = strings.projectsOnPcShort(focusedPc.profile.displayName),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textMuted,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .clickable { onOpenProjectManager(focusedPc.profile.id) }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Icon(Icons.Outlined.Settings, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                        Text(strings.manageProjectsShort, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    }
                }

                if (focusedPc.projects.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        focusedPc.projects.forEach { proj ->
                            val isSel = focusedPc.profile.id == activePcId && proj.id == activeProjectId
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (isSel) palette.accentContainer else palette.panelElevated)
                                    .clickable {
                                        coordinator.selectProject(focusedPc.profile.id, proj.id)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.Folder,
                                    null,
                                    tint = if (isSel) palette.onAccentContainer else palette.textSecondary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = proj.name,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSel) palette.onAccentContainer else palette.textPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (proj.dirty) {
                                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.warn))
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.6f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.conversationsCount(filteredConversations.size),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textMuted,
                )
                GravityTonalButton(
                    onClick = {
                        coordinator.startNewChat()
                        onDismiss()
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.Add, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.newChatButton, fontSize = 12.sp, color = palette.accent, maxLines = 1, softWrap = false)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 310.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (filteredConversations.isEmpty()) {
                    item {
                        Text(
                            text = strings.noMatchingConversations,
                            fontSize = 13.sp,
                            color = palette.textMuted,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                }
                items(filteredConversations, key = { "${it.pcId}:${it.id}" }) { conv ->
                    val isCurrent = (conv.pcId == activePcId) &&
                        (conv.id == activeConversationId || conv.activeSessionId == activeSessionKey?.sessionId)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isCurrent) palette.accentContainer.copy(alpha = 0.45f) else palette.panelElevated)
                            .clickable { onOpenConversation(conv) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = conv.title.ifBlank { conv.projectName },
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 6.dp),
                            )
                            if (conv.status == "running") {
                                SemanticBadge(strings.runningBadge, palette.onOkContainer, palette.okContainer)
                            } else if (!conv.inAllowedRoots && conv.cwd.isNotBlank()) {
                                SemanticBadge(strings.notImportedBadge, palette.onWarnContainer, palette.warnContainer)
                            }
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DesktopIdentityBadge(
                                pcId = conv.pcId,
                                pcName = conv.pcName,
                                isOnline = pcStates[conv.pcId]?.isOnline == true,
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(palette.panelSurface)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Outlined.Folder, null, tint = palette.textSecondary, modifier = Modifier.size(12.dp))
                                Text(
                                    text = conv.projectName,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                )
                            }
                            OriginSourceBadge(source = conv.source, appDataDir = conv.appDataDir)
                        }
                    }
                }
            }
        }
    }
}
