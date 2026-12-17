package com.gravity.remote.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import com.gravity.remote.data.model.SearchHitDto
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.CrossPcAlert
import com.gravity.remote.data.model.DrawerViewMode
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.remote.PcRuntimeState
import com.gravity.remote.service.NeedsYouPriority
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ProjectConversationGroup(
    val projectId: String,
    val projectName: String,
    val latestEpochMs: Long,
    val items: List<ConversationRecord>,
)

@Composable
fun HistoryDrawerContent(
    conversations: List<ConversationRecord>,
    activeConversationId: String?,
    activePc: PcRuntimeState?,
    pcStates: Map<String, PcRuntimeState> = emptyMap(),
    onSelectPc: (String) -> Unit = {},
    activeProviderId: String = AiProvider.ANTIGRAVITY.id,
    drawerScopeAllProviders: Boolean = false,
    onSelectSubAccount: (String, String) -> Unit = { _, _ -> },
    onToggleDrawerScopeAllProviders: (Boolean) -> Unit = {},
    themePreference: ThemePreference,
    dirtyFilesCount: Int,
    onNewChat: () -> Unit,
    onSelectConversation: (ConversationRecord) -> Unit,
    onDeleteConversation: (ConversationRecord) -> Unit,
    onRefreshSync: () -> Unit,
    onCycleTheme: () -> Unit,
    onOpenPcs: () -> Unit,
    onOpenDiff: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenSettings: () -> Unit,
    activeProjectId: String? = null,
    pendingApprovals: List<CrossPcAlert> = emptyList(),
    onOpenProjectManager: (() -> Unit)? = null,
    drawerViewMode: DrawerViewMode = DrawerViewMode.BY_PROJECT,
    collapsedProjectIds: Set<String> = emptySet(),
    busyActions: Set<String> = emptySet(),
    onChangeViewMode: (DrawerViewMode) -> Unit = {},
    onToggleProjectCollapsed: (String) -> Unit = {},
    onToggleAllProjectsCollapsed: (Set<String>, Boolean) -> Unit = { _, _ -> },
    onNewChatInProject: ((String) -> Unit)? = null,
    fullTextSearchHits: List<SearchHitDto> = emptyList(),
    searchDurationMs: Long = 0L,
    onSearchQueryChanged: ((String, String?) -> Unit)? = null,
    onOpenSchedules: (() -> Unit)? = null,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val isVi = strings.newChatButton.contains("Cuộc", ignoreCase = true)
    var searchQuery by remember { mutableStateOf("") }
    var accountSwitcherExpanded by remember { mutableStateOf(false) }
    var pendingDeleteRunning by remember { mutableStateOf<ConversationRecord?>(null) }

    val activePcId = activePc?.profile?.id
    val isSyncingConvs = activePcId != null && busyActions.contains("sync_convs:$activePcId")
    val syncRotation = if (isSyncingConvs) {
        val inf = rememberInfiniteTransition(label = "drawer_sync_spin")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "drawer_sync_angle",
        ).value
    } else 0f

    val availableProviders = remember(activePc?.providers) {
        activePc?.providers?.filter { it.enabled && it.installed }.orEmpty()
    }
    val hasMultiProviders = availableProviders.size > 1

    val pcConversations = remember(
        conversations,
        activePcId,
        activeProviderId,
        drawerScopeAllProviders,
        hasMultiProviders,
        searchQuery,
    ) {
        if (activePcId.isNullOrBlank()) {
            emptyList()
        } else {
            val q = searchQuery.trim().lowercase()
            conversations
                .asSequence()
                .filter { it.pcId == activePcId }
                .filter { conv ->
                    !hasMultiProviders || drawerScopeAllProviders || conv.provider.equals(activeProviderId, ignoreCase = true)
                }
                .distinctBy { it.id }
                .filter { conv ->
                    q.isEmpty() ||
                        conv.title.lowercase().contains(q) ||
                        conv.projectName.lowercase().contains(q)
                }
                .toList()
        }
    }

    val needsYouConversations = remember(pcConversations, pendingApprovals) {
        pcConversations
            .filter { NeedsYouPriority.isNeedsYou(it, pendingApprovals) }
            .sortedBy { NeedsYouPriority.waitStartEpochMs(it, pendingApprovals) ?: Long.MAX_VALUE }
    }
    val needsYouIds = remember(needsYouConversations) {
        needsYouConversations.map { it.id }.toSet()
    }

    val runningConversations = remember(pcConversations, needsYouIds) {
        pcConversations
            .filter {
                it.status == "running" ||
                    it.status == "initializing" ||
                    it.status == "cancelling" ||
                    needsYouIds.contains(it.id)
            }
            .sortedWith(
                compareByDescending<ConversationRecord> { needsYouIds.contains(it.id) }
                    .thenByDescending { parseConversationEpochMs(it.updatedAt) }
            )
    }

    val recentGrouped = remember(pcConversations, strings.dateToday, strings.dateYesterday, strings.dateLast7Days, strings.dateOlder, needsYouIds) {
        groupConversationsByDate(
            list = pcConversations.sortedWith(
                compareByDescending<ConversationRecord> { needsYouIds.contains(it.id) }
                    .thenByDescending { parseConversationEpochMs(it.updatedAt) }
            ),
            todayLabel = strings.dateToday,
            yesterdayLabel = strings.dateYesterday,
            weekLabel = strings.dateLast7Days,
            olderLabel = strings.dateOlder,
        )
    }

    val grouped = remember(pcConversations, activeProjectId, strings.freeLabel, needsYouIds) {
        groupPcConversationsByProjectAndTime(
            list = pcConversations,
            activeProjectId = activeProjectId,
            fallbackGeneral = strings.freeLabel,
            needsYouIds = needsYouIds,
        )
    }

    val drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    Box(
        modifier = Modifier
            .width(304.dp)
            .fillMaxHeight()
            .background(palette.panelSurface, drawerShape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            // PC Account Header (replaces generic Antigravity header)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            if (pcStates.isNotEmpty()) {
                                accountSwitcherExpanded = !accountSwitcherExpanded
                            } else {
                                onOpenPcs()
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (activePc != null) {
                        PcAvatarIcon(
                            pcId = activePc.profile.id,
                            iconKey = activePc.profile.iconKey,
                            isOnline = activePc.isOnline,
                            size = 34.dp,
                            cornerRadius = 11.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activePc.profile.displayName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subText = when {
                                activePc.tokenExpired -> strings.pcNeedsRepair
                                activePc.isOnline -> {
                                    val lat = if (activePc.latencyMs > 0) " · ${activePc.latencyMs}ms" else ""
                                    val gm = if (activePc.gamingMode) (if (isVi) " · Game" else " · Gaming") else ""
                                    "${strings.statusOnline}$lat$gm"
                                }
                                else -> strings.statusOffline
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = subText,
                                    fontSize = 11.sp,
                                    color = when {
                                        activePc.tokenExpired -> palette.danger
                                        activePc.isOnline -> palette.ok
                                        else -> palette.textMuted
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (activePc.isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(10.dp),
                                        strokeWidth = 1.5.dp,
                                        color = palette.accent,
                                    )
                                }
                            }
                        }
                        Icon(
                            imageVector = if (accountSwitcherExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = strings.switchAccountCd,
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        PcAvatarIcon(
                            pcId = "",
                            isOnline = null,
                            size = 34.dp,
                            cornerRadius = 11.dp,
                            showStatusDot = false,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.noPcSelected,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = strings.selectPcAccountHint,
                                fontSize = 11.sp,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefreshSync,
                        enabled = !isSyncingConvs,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Sync,
                            contentDescription = strings.syncHistoryCd,
                            tint = if (isSyncingConvs) palette.accent else palette.textSecondary,
                            modifier = Modifier.size(18.dp).rotate(syncRotation),
                        )
                    }
                    IconButton(onClick = onCycleTheme, modifier = Modifier.size(34.dp)) {
                        val icon = when (themePreference) {
                            ThemePreference.LIGHT -> Icons.Outlined.LightMode
                            ThemePreference.DARK -> Icons.Outlined.DarkMode
                            ThemePreference.SYSTEM -> Icons.Outlined.BrightnessAuto
                        }
                        Icon(
                            icon,
                            contentDescription = strings.toggleThemeCd,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // 2-tier CLI Sub-Account Switcher strip (PC -> CLI) when multiple engines are installed
            if (activePc != null && hasMultiProviders) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    availableProviders.forEach { pDto ->
                        val prov = AiProvider.fromId(pDto.id)
                        val selected = !drawerScopeAllProviders && prov.id.equals(activeProviderId, ignoreCase = true)
                        val (bg, fg, brd) = GravityTheme.providerBadgeColors(prov, palette.isDark)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (selected) bg else palette.panelElevated)
                                .border(
                                    width = if (selected) 1.2.dp else 0.7.dp,
                                    color = if (selected) brd else palette.border,
                                    shape = RoundedCornerShape(99.dp),
                                )
                                .clickable {
                                    onToggleDrawerScopeAllProviders(false)
                                    onSelectSubAccount(activePc.profile.id, prov.id)
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = prov.shortBadge,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) fg else palette.textSecondary,
                            )
                            Text(
                                text = prov.displayName,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) fg else palette.textPrimary,
                            )
                        }
                    }
                    Text(
                        text = if (isVi) "Tất cả CLI" else "All CLIs",
                        fontSize = 11.sp,
                        fontWeight = if (drawerScopeAllProviders) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (drawerScopeAllProviders) palette.onAccentContainer else palette.textSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (drawerScopeAllProviders) palette.accentContainer else palette.panelElevated)
                            .clickable { onToggleDrawerScopeAllProviders(!drawerScopeAllProviders) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            // Inline PC Account Switcher (when header tapped)
            AnimatedVisibility(
                visible = accountSwitcherExpanded && pcStates.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.panelElevated)
                        .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    pcStates.values.forEach { pc ->
                        val isCurrent = pc.profile.id == activePcId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isCurrent) palette.accentContainer else Color.Transparent)
                                .clickable {
                                    onSelectPc(pc.profile.id)
                                    accountSwitcherExpanded = false
                                }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            PcAvatarIcon(
                                pcId = pc.profile.id,
                                iconKey = pc.profile.iconKey,
                                isOnline = pc.isOnline,
                                size = 28.dp,
                                cornerRadius = 9.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pc.profile.displayName,
                                    fontSize = 13.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isCurrent) palette.onAccentContainer else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val pcMeta = when {
                                    pc.tokenExpired -> strings.pcNeedsRepair
                                    pc.isOnline -> "${strings.statusOnline} · ${strings.pcProjectsCount(pc.projects.size)}"
                                    else -> strings.statusOffline
                                }
                                Text(
                                    text = pcMeta,
                                    fontSize = 10.5.sp,
                                    color = if (isCurrent) palette.onAccentContainer.copy(alpha = 0.8f) else palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isCurrent) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = palette.onAccentContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    HorizontalDivider(
                        color = palette.border.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                accountSwitcherExpanded = false
                                onOpenPcs()
                            }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = strings.manageOrAddPcsAction,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.accent,
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // New Chat pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drawer_new_chat")
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.accentContainer)
                    .clickable(onClick = onNewChat)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = null,
                    tint = palette.onAccentContainer,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.newChatButton,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onAccentContainer,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            Spacer(Modifier.height(6.dp))

            // Clean Search Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.panelElevated)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(16.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = strings.searchHistoryPlaceholder,
                            fontSize = 13.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            onSearchQueryChanged?.invoke(it, if (drawerScopeAllProviders) null else activeProviderId)
                        },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 13.sp, color = palette.textPrimary),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // 3-Mode Segmented View Switcher (Theo dự án / Đang chạy / Gần đây)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.panelElevated)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val modes = listOf(
                    Triple(DrawerViewMode.BY_PROJECT, if (isVi) "Theo dự án" else "Projects", "drawer_mode_project"),
                    Triple(
                        DrawerViewMode.RUNNING_ONLY,
                        if (runningConversations.isNotEmpty()) {
                            (if (isVi) "Đang chạy" else "Running") + " · ${runningConversations.size}"
                        } else {
                            if (isVi) "Đang chạy" else "Running"
                        },
                        "drawer_mode_running",
                    ),
                    Triple(DrawerViewMode.RECENT, if (isVi) "Gần đây" else "Recent", "drawer_mode_recent"),
                )
                modes.forEach { (mode, label, tag) ->
                    val selected = drawerViewMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .testTag(tag)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) palette.accentContainer else Color.Transparent)
                            .clickable { onChangeViewMode(mode) }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) palette.onAccentContainer else palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (drawerViewMode == DrawerViewMode.BY_PROJECT && grouped.size > 2) {
                val allProjectIds = grouped.map { it.projectId }.toSet()
                val allCollapsed = allProjectIds.all { collapsedProjectIds.contains(it) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .testTag("drawer_toggle_all_projects")
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onToggleAllProjectsCollapsed(allProjectIds, !allCollapsed) }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (allCollapsed) Icons.Outlined.UnfoldMore else Icons.Outlined.UnfoldLess,
                            contentDescription = null,
                            tint = palette.textMuted,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (allCollapsed) {
                                if (isVi) "Mở rộng tất cả" else "Expand all"
                            } else {
                                if (isVi) "Thu gọn tất cả" else "Collapse all"
                            },
                            fontSize = 11.sp,
                            color = palette.textMuted,
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(4.dp))
            }

            // Conversations list supporting Needs You priority + 3 modes + Expand/Collapse per project
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (searchQuery.trim().length >= 2 && fullTextSearchHits.isNotEmpty()) {
                    item(key = "fulltext_search_hdr") {
                        Text(
                            text = if (isVi) "Tìm toàn văn 3 CLI (${fullTextSearchHits.size} · ${searchDurationMs}ms)" else "3-CLI Full Search (${fullTextSearchHits.size} · ${searchDurationMs}ms)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    items(fullTextSearchHits.take(10), key = { "fts_${it.provider}:${it.session_id}:${it.path}" }) { hit ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.panelElevated)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "[${hit.provider}] ${hit.title.ifBlank { hit.session_id }}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = hit.snippet,
                                fontSize = 11.sp,
                                color = palette.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (needsYouConversations.isNotEmpty()) {
                    item(key = "needs_you_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drawer_needs_you_section")
                                .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.warn),
                            )
                            Text(
                                text = if (isVi) "Cần bạn duyệt (${needsYouConversations.size})" else "Needs You (${needsYouConversations.size})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.warn,
                            )
                        }
                    }
                    items(needsYouConversations, key = { "ny_${it.pcId}:${it.id}" }) { conv ->
                        val waitLabel = NeedsYouPriority.formatWaitLabel(
                            sinceEpochMs = NeedsYouPriority.waitStartEpochMs(conv, pendingApprovals),
                            isVietnamese = isVi,
                        )
                        DrawerConversationRow(
                            conv = conv,
                            isSelected = conv.id == activeConversationId || conv.activeSessionId == activeConversationId,
                            showProjectPill = true,
                            isBusy = busyActions.contains("open_conv:${conv.id}") || busyActions.contains("delete_conv:${conv.id}"),
                            waitBadge = waitLabel,
                            onSelect = { onSelectConversation(conv) },
                            onDelete = {
                                if (conv.status == "running") pendingDeleteRunning = conv
                                else onDeleteConversation(conv)
                            },
                        )
                    }
                }
                when (drawerViewMode) {
                    DrawerViewMode.RUNNING_ONLY -> {
                        if (runningConversations.isEmpty()) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = if (isVi) "Không có phiên nào đang chạy" else "No active running sessions",
                                        fontSize = 12.5.sp,
                                        color = palette.textMuted,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(palette.panelElevated)
                                            .clickable { onChangeViewMode(DrawerViewMode.RECENT) }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = if (isVi) "Xem tất cả gần đây" else "View all recent",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.accent,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(runningConversations, key = { "run_${it.pcId}:${it.id}" }) { conv ->
                                DrawerConversationRow(
                                    conv = conv,
                                    isSelected = conv.id == activeConversationId || conv.activeSessionId == activeConversationId,
                                    showProjectPill = true,
                                    isBusy = busyActions.contains("open_conv:${conv.id}") || busyActions.contains("delete_conv:${conv.id}"),
                                    onSelect = { onSelectConversation(conv) },
                                    onDelete = {
                                        if (conv.status == "running") pendingDeleteRunning = conv
                                        else onDeleteConversation(conv)
                                    },
                                )
                            }
                        }
                    }

                    DrawerViewMode.RECENT -> {
                        if (recentGrouped.isEmpty()) {
                            item {
                                Text(
                                    text = if (activePc == null) strings.emptyHistoryNoPc else strings.emptyHistoryForPc,
                                    fontSize = 12.5.sp,
                                    color = palette.textMuted,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                                )
                            }
                        } else {
                            recentGrouped.forEach { (dateLabel, itemsInBucket) ->
                                item(key = "date_$dateLabel") {
                                    Text(
                                        text = dateLabel,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textMuted,
                                        modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
                                    )
                                }
                                items(itemsInBucket, key = { "rec_${it.pcId}:${it.id}" }) { conv ->
                                    DrawerConversationRow(
                                        conv = conv,
                                        isSelected = conv.id == activeConversationId || conv.activeSessionId == activeConversationId,
                                        showProjectPill = true,
                                        isBusy = busyActions.contains("open_conv:${conv.id}") || busyActions.contains("delete_conv:${conv.id}"),
                                        onSelect = { onSelectConversation(conv) },
                                        onDelete = {
                                            if (conv.status == "running") pendingDeleteRunning = conv
                                            else onDeleteConversation(conv)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    DrawerViewMode.BY_PROJECT -> {
                        if (grouped.isEmpty()) {
                            item {
                                Text(
                                    text = if (activePc == null) strings.emptyHistoryNoPc else strings.emptyHistoryForPc,
                                    fontSize = 12.5.sp,
                                    color = palette.textMuted,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                                )
                            }
                        }

                        grouped.forEach { group ->
                            val isActiveProjGroup = !activeProjectId.isNullOrBlank() && group.projectId == activeProjectId
                            val hasRunningInGroup = group.items.any { it.status == "running" || it.status == "initializing" }
                            val isCollapsed = searchQuery.isBlank() && collapsedProjectIds.contains(group.projectId)

                            item(key = "hdr_${group.projectId}") {
                                val chevronDeg by animateFloatAsState(
                                    targetValue = if (isCollapsed) 0f else 90f,
                                    animationSpec = tween(180),
                                    label = "proj_chevron_${group.projectId}",
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("drawer_proj_hdr_${group.projectId}")
                                        .padding(top = 6.dp, bottom = 2.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onToggleProjectCollapsed(group.projectId) }
                                        .padding(start = 6.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = if (isActiveProjGroup) palette.accent else palette.textMuted,
                                        modifier = Modifier.size(16.dp).rotate(chevronDeg),
                                    )
                                    Icon(
                                        Icons.Outlined.Folder,
                                        contentDescription = null,
                                        tint = if (isActiveProjGroup) palette.accent else palette.textMuted,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = group.projectName,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isActiveProjGroup) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (hasRunningInGroup) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(palette.ok),
                                        )
                                    }
                                    Text(
                                        text = "${group.items.size}",
                                        fontSize = 10.5.sp,
                                        color = palette.textMuted,
                                        modifier = Modifier.padding(horizontal = 2.dp),
                                    )
                                    if (onNewChatInProject != null) {
                                        IconButton(
                                            onClick = { onNewChatInProject(group.projectId) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.Add,
                                                contentDescription = strings.newChatButton,
                                                tint = palette.textMuted,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            if (!isCollapsed) {
                                items(group.items, key = { "${it.pcId}:${it.id}" }) { conv ->
                                    DrawerConversationRow(
                                        conv = conv,
                                        isSelected = conv.id == activeConversationId || conv.activeSessionId == activeConversationId,
                                        showProjectPill = false,
                                        isBusy = busyActions.contains("open_conv:${conv.id}") || busyActions.contains("delete_conv:${conv.id}"),
                                        onSelect = { onSelectConversation(conv) },
                                        onDelete = {
                                            if (conv.status == "running") pendingDeleteRunning = conv
                                            else onDeleteConversation(conv)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp))

            if (onOpenProjectManager != null) {
                val projCount = activePc?.projects?.size ?: 0
                DrawerFooterItem(
                    icon = Icons.Outlined.FolderOpen,
                    title = strings.navProjects,
                    badgeText = if (projCount > 0) "$projCount" else null,
                    onClick = onOpenProjectManager,
                )
            }
            DrawerFooterItem(
                icon = Icons.Outlined.Computer,
                title = strings.navPcs,
                badgeText = if (pcStates.size > 1) "${pcStates.size}" else null,
                testTag = "drawer_nav_pcs",
                onClick = onOpenPcs,
            )
            DrawerFooterItem(
                icon = Icons.Outlined.Code,
                title = strings.navDiff,
                badgeText = if (dirtyFilesCount > 0) "$dirtyFilesCount" else null,
                testTag = "drawer_nav_diff",
                onClick = onOpenDiff,
            )
            if (onOpenSchedules != null) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    DrawerFooterItem(
                        icon = Icons.Outlined.DataUsage,
                        title = strings.navUsage,
                        testTag = "drawer_nav_usage",
                        onClick = onOpenUsage,
                        modifier = Modifier.weight(1f),
                    )
                    DrawerFooterItem(
                        icon = Icons.Outlined.Schedule,
                        title = if (isVi) "Lịch /loop" else "Schedules",
                        testTag = "drawer_nav_schedules",
                        onClick = onOpenSchedules,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                DrawerFooterItem(
                    icon = Icons.Outlined.DataUsage,
                    title = strings.navUsage,
                    testTag = "drawer_nav_usage",
                    onClick = onOpenUsage,
                )
            }
            DrawerFooterItem(
                icon = Icons.Outlined.Settings,
                title = strings.navSettings,
                testTag = "drawer_nav_settings",
                onClick = onOpenSettings,
            )
        }

        val toConfirm = pendingDeleteRunning
        if (toConfirm != null) {
            AlertDialog(
                onDismissRequest = { pendingDeleteRunning = null },
                containerColor = palette.panelSurface,
                titleContentColor = palette.textPrimary,
                textContentColor = palette.textSecondary,
                title = {
                    Text(if (isVi) "Xóa phiên đang chạy?" else "Delete running session?")
                },
                text = {
                    Text(
                        if (isVi) "Cuộc trò chuyện \"${toConfirm.title}\" đang thực thi. Bạn có chắc muốn dừng và xóa không?"
                        else "\"${toConfirm.title}\" is currently running. Stop and delete it?"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingDeleteRunning = null
                        onDeleteConversation(toConfirm)
                    }) {
                        Text(if (isVi) "Xóa" else "Delete", color = palette.danger)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteRunning = null }) {
                        Text(if (isVi) "Hủy" else "Cancel", color = palette.textSecondary)
                    }
                },
            )
        }
    }
}

@Composable
private fun DrawerConversationRow(
    conv: ConversationRecord,
    isSelected: Boolean,
    showProjectPill: Boolean,
    isBusy: Boolean,
    waitBadge: String? = null,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val src = when {
        conv.appDataDir.equals("antigravity", true) || conv.source.equals("desktop", true) -> strings.originDesktop
        conv.source.equals("pc", true) || conv.source.equals("cli", true) -> strings.originCli
        else -> strings.originMobile
    }
    val timeLabel = formatConversationTimeLabel(conv.updatedAt, strings)
    val metaLine = buildString {
        if (showProjectPill && conv.projectName.isNotBlank()) {
            append(conv.projectName)
            append(" · ")
        }
        if (timeLabel.isNotBlank()) {
            append(timeLabel)
            append(" · ")
        }
        append(src)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSelected) palette.accentContainer else Color.Transparent)
            .clickable(enabled = !isBusy, onClick = onSelect)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = conv.title.ifBlank { conv.projectName.ifBlank { strings.defaultConvTitle } },
                fontSize = 13.5.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) palette.onAccentContainer else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = metaLine,
                fontSize = 11.sp,
                color = if (isSelected) palette.onAccentContainer.copy(alpha = 0.78f) else palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!waitBadge.isNullOrBlank()) {
                Text(
                    text = waitBadge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onWarnContainer,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(palette.warnContainer)
                        .padding(horizontal = 7.dp, vertical = 1.5.dp),
                )
            }
        }
        if (conv.status == "running" || conv.status == "initializing") {
            Box(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(palette.ok),
            )
        }
        if (isBusy) {
            Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = if (isSelected) palette.onAccentContainer else palette.accent,
                )
            }
        } else {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = strings.deleteConvCd,
                    tint = if (isSelected) palette.onAccentContainer.copy(alpha = 0.75f) else palette.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun DrawerFooterItem(
    icon: ImageVector,
    title: String,
    badgeText: String? = null,
    testTag: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val palette = GravityTheme.colors
    Row(
        modifier = modifier
            .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it }
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(19.dp))
        Text(
            text = title,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!badgeText.isNullOrBlank()) {
            Text(
                text = badgeText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.onAccentContainer,
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.accentContainer)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

fun parseConversationEpochMs(updatedAt: String): Long {
    if (updatedAt.isBlank()) return 0L
    return runCatching { Instant.parse(updatedAt).toEpochMilli() }.getOrDefault(0L)
}

fun formatConversationTimeLabel(
    updatedAt: String,
    strings: AppStrings,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (updatedAt.isBlank()) return ""
    val instant = runCatching { Instant.parse(updatedAt) }.getOrNull() ?: return ""
    val zoned = instant.atZone(zone)
    val date = zoned.toLocalDate()
    return when {
        date >= today -> zoned.format(DateTimeFormatter.ofPattern("HH:mm"))
        date == today.minusDays(1) -> strings.dateYesterday
        date >= today.minusDays(7) -> zoned.format(DateTimeFormatter.ofPattern("dd/MM"))
        else -> zoned.format(DateTimeFormatter.ofPattern("dd/MM"))
    }
}

/**
 * Auto-sorts a single PC's conversations by newest timestamp descending and groups them by project,
 * ordering project groups by most recent activity descending (active project breaks ties).
 */
fun groupPcConversationsByProjectAndTime(
    list: List<ConversationRecord>,
    activeProjectId: String? = null,
    fallbackGeneral: String = "Chung",
    needsYouIds: Set<String> = emptySet(),
): List<ProjectConversationGroup> {
    if (list.isEmpty()) return emptyList()
    val sorted = list.sortedWith(
        compareByDescending<ConversationRecord> { needsYouIds.contains(it.id) }
            .thenByDescending { parseConversationEpochMs(it.updatedAt) }
            .thenByDescending { it.status == "running" }
            .thenBy { it.title }
    )
    val buckets = linkedMapOf<String, MutableList<ConversationRecord>>()
    for (item in sorted) {
        val key = item.projectId.ifBlank { item.projectName.ifBlank { fallbackGeneral } }
        buckets.getOrPut(key) { mutableListOf() }.add(item)
    }
    return buckets.entries
        .map { (projKey, items) ->
            val displayName = items.firstOrNull { it.projectName.isNotBlank() }?.projectName ?: fallbackGeneral
            val latest = items.maxOfOrNull { parseConversationEpochMs(it.updatedAt) } ?: 0L
            ProjectConversationGroup(
                projectId = projKey,
                projectName = displayName,
                latestEpochMs = latest,
                items = items,
            )
        }
        .sortedWith(
            compareByDescending<ProjectConversationGroup> { grp ->
                grp.items.any { needsYouIds.contains(it.id) }
            }
                .thenByDescending { it.latestEpochMs }
                .thenByDescending { !activeProjectId.isNullOrBlank() && it.projectId == activeProjectId }
                .thenBy { it.projectName.lowercase() }
        )
}

fun groupConversationsByDate(
    list: List<ConversationRecord>,
    today: LocalDate = LocalDate.now(),
    todayLabel: String = "Hôm nay",
    yesterdayLabel: String = "Hôm qua",
    weekLabel: String = "7 ngày qua",
    olderLabel: String = "Cũ hơn",
): List<Pair<String, List<ConversationRecord>>> {
    if (list.isEmpty()) return emptyList()
    val zone = ZoneId.systemDefault()
    val yesterday = today.minusDays(1)
    val weekAgo = today.minusDays(7)

    val buckets = linkedMapOf<String, MutableList<ConversationRecord>>(
        todayLabel to mutableListOf(),
        yesterdayLabel to mutableListOf(),
        weekLabel to mutableListOf(),
        olderLabel to mutableListOf(),
    )

    for (item in list) {
        val date = runCatching {
            if (item.updatedAt.isBlank()) null
            else Instant.parse(item.updatedAt).atZone(zone).toLocalDate()
        }.getOrNull()
        val label = when {
            date == null -> todayLabel
            date >= today -> todayLabel
            date == yesterday -> yesterdayLabel
            date >= weekAgo -> weekLabel
            else -> olderLabel
        }
        buckets[label]?.add(item)
    }

    return buckets.entries
        .filter { it.value.isNotEmpty() }
        .map { it.key to it.value }
}

fun groupConversationsByDesktopAndProject(
    list: List<ConversationRecord>,
    fallbackGeneral: String = "Chung",
): List<Pair<String, List<ConversationRecord>>> {
    if (list.isEmpty()) return emptyList()
    val groups = linkedMapOf<String, MutableList<ConversationRecord>>()
    for (item in list) {
        val pc = item.pcName.ifBlank { "PC" }
        val proj = item.projectName.ifBlank { fallbackGeneral }
        val key = "$pc · $proj"
        groups.getOrPut(key) { mutableListOf() }.add(item)
    }
    return groups.entries.map { it.key to it.value }
}
