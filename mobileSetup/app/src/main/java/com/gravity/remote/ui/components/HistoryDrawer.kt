package com.gravity.remote.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.R
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.remote.PcRuntimeState
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private enum class DrawerScopeFilter {
    ALL,
    PROJECT,
    DESKTOP,
}

@Composable
fun HistoryDrawerContent(
    conversations: List<ConversationRecord>,
    activeConversationId: String?,
    activePc: PcRuntimeState?,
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
    onOpenProjectManager: (() -> Unit)? = null,
    onOpenQuickSwitcher: (() -> Unit)? = null,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var searchQuery by remember { mutableStateOf("") }
    var scopeFilter by remember { mutableStateOf(DrawerScopeFilter.ALL) }
    var groupByProject by remember { mutableStateOf(true) }

    val uniqueConversations = remember(conversations) {
        conversations.distinctBy { "${it.pcId}:${it.id}" }
    }

    val filtered = remember(uniqueConversations, searchQuery, scopeFilter, activePc?.profile?.id, activeProjectId) {
        val q = searchQuery.trim().lowercase()
        uniqueConversations.filter { conv ->
            val matchesScope = when (scopeFilter) {
                DrawerScopeFilter.ALL -> true
                DrawerScopeFilter.PROJECT -> {
                    val pcMatch = activePc == null || conv.pcId == activePc.profile.id
                    val projMatch = activeProjectId.isNullOrBlank() || conv.projectId == activeProjectId
                    pcMatch && projMatch
                }
                DrawerScopeFilter.DESKTOP -> activePc == null || conv.pcId == activePc.profile.id
            }
            val matchesSearch = q.isEmpty() ||
                conv.title.lowercase().contains(q) ||
                conv.projectName.lowercase().contains(q) ||
                conv.pcName.lowercase().contains(q)
            matchesScope && matchesSearch
        }
    }

    val grouped = remember(filtered, groupByProject, strings.isVietnamese) {
        if (groupByProject) {
            groupConversationsByDesktopAndProject(filtered, fallbackGeneral = strings.freeLabel)
        } else {
            groupConversationsByDate(
                list = filtered,
                todayLabel = strings.dateToday,
                yesterdayLabel = strings.dateYesterday,
                weekLabel = strings.dateLast7Days,
                olderLabel = strings.dateOlder,
            )
        }
    }

    val drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    Box(
        modifier = Modifier
            .width(300.dp)
            .fillMaxHeight()
            .background(palette.panelSurface, drawerShape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            // Minimal Header: Brand + Quick Switch + Sync + Theme
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_brand_logo),
                        contentDescription = strings.appName,
                        modifier = Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)),
                    )
                    Text(
                        text = strings.viewChat,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onOpenQuickSwitcher != null) {
                        IconButton(onClick = onOpenQuickSwitcher, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Outlined.Bolt,
                                contentDescription = strings.quickSwitcherTitle,
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(onClick = onRefreshSync, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Outlined.Sync,
                            contentDescription = strings.syncHistoryCd,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp),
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

            Spacer(Modifier.height(10.dp))

            // Gemini-style soft tonal New Chat pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drawer_new_chat")
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.accentContainer)
                    .clickable(onClick = onNewChat)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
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

            Spacer(Modifier.height(10.dp))

            // Clean Search Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.panelElevated)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 13.sp, color = palette.textPrimary),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Clean Conversation List
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(key = "drawer_filters") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val scopeItems = listOf(
                            DrawerScopeFilter.ALL to strings.filterAll,
                            DrawerScopeFilter.PROJECT to strings.filterThisProject,
                            DrawerScopeFilter.DESKTOP to strings.filterThisPc,
                        )
                        scopeItems.forEach { (mode, label) ->
                            val selected = scopeFilter == mode
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.onAccentContainer else palette.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (selected) palette.accentContainer else palette.panelElevated)
                                    .clickable { scopeFilter = mode }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        Text(
                            text = if (groupByProject) strings.groupByProject else strings.groupByDate,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.onInfoContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.infoContainer)
                                .clickable { groupByProject = !groupByProject }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                if (grouped.isEmpty()) {
                    item {
                        Text(
                            text = if (activePc == null) strings.emptyHistoryNoPc else strings.emptyHistory,
                            fontSize = 12.5.sp,
                            color = palette.textMuted,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        )
                    }
                }

                grouped.forEach { (sectionLabel, itemsInGroup) ->
                    item(key = "hdr_$sectionLabel") {
                        Text(
                            text = sectionLabel,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 4.dp),
                        )
                    }
                    items(itemsInGroup, key = { "${it.pcId}:${it.id}" }) { conv ->
                        val isSelected = conv.id == activeConversationId || conv.activeSessionId == activeConversationId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isSelected) palette.accentContainer else Color.Transparent)
                                .clickable { onSelectConversation(conv) }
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
                                if (!groupByProject) {
                                    val src = when {
                                        conv.appDataDir.equals("antigravity", true) || conv.source.equals("desktop", true) -> strings.originDesktop
                                        conv.source.equals("pc", true) || conv.source.equals("cli", true) -> strings.originCli
                                        else -> strings.originMobile
                                    }
                                    Text(
                                        text = "${conv.pcName} · ${conv.projectName.ifBlank { strings.freeLabel }} · $src",
                                        fontSize = 11.sp,
                                        color = if (isSelected) palette.onAccentContainer.copy(alpha = 0.78f) else palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (conv.status == "running") {
                                Box(
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(palette.ok),
                                )
                            }
                            IconButton(
                                onClick = { onDeleteConversation(conv) },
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
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 6.dp))

            val pcSubtitle = if (activePc != null) {
                if (activePc.isOnline) {
                    val lat = if (activePc.latencyMs > 0) " · ${activePc.latencyMs}ms" else ""
                    "${activePc.profile.displayName} · ${strings.statusOnline}$lat"
                } else {
                    "${activePc.profile.displayName} · ${strings.statusOffline}"
                }
            } else {
                strings.pcNotConnectedHint
            }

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
                subtitle = pcSubtitle,
                statusDotColor = when {
                    activePc == null -> palette.warn
                    activePc.isOnline -> palette.ok
                    else -> palette.textMuted
                },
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
            DrawerFooterItem(
                icon = Icons.Outlined.DataUsage,
                title = strings.navUsage,
                testTag = "drawer_nav_usage",
                onClick = onOpenUsage,
            )
            DrawerFooterItem(
                icon = Icons.Outlined.Settings,
                title = strings.navSettings,
                testTag = "drawer_nav_settings",
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun DrawerFooterItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    statusDotColor: Color? = null,
    badgeText: String? = null,
    testTag: String = "",
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it }
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(19.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (statusDotColor != null) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(statusDotColor))
                    }
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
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
