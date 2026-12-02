package com.gravity.remote.ui.components

import androidx.compose.foundation.Image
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
import com.gravity.remote.ui.theme.GravityTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private enum class DrawerScopeFilter(val label: String) {
    ALL("Tất cả"),
    PROJECT("Project này"),
    DESKTOP("PC này"),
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

    val grouped = remember(filtered, groupByProject) {
        if (groupByProject) groupConversationsByDesktopAndProject(filtered)
        else groupConversationsByDate(filtered)
    }

    val drawerShape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
    Box(
        modifier = Modifier
            .width(304.dp)
            .fillMaxHeight()
            .background(palette.panelSurface, drawerShape)
            .border(0.5.dp, palette.border, drawerShape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            // Brand + Theme toggle + Sync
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
                        contentDescription = "Antigravity Logo",
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)),
                    )
                    Text(
                        text = "Antigravity",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                }
                Row {
                    IconButton(onClick = onRefreshSync, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Outlined.Sync,
                            contentDescription = "Đồng bộ lịch sử PC",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = onCycleTheme, modifier = Modifier.size(32.dp)) {
                        val icon = when (themePreference) {
                            ThemePreference.LIGHT -> Icons.Outlined.LightMode
                            ThemePreference.DARK -> Icons.Outlined.DarkMode
                            ThemePreference.SYSTEM -> Icons.Outlined.BrightnessAuto
                        }
                        Icon(
                            icon,
                            contentDescription = "Đổi chế độ Sáng/Tối",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // New Chat + Quick Tools Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drawer_new_chat")
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.primaryButtonBg)
                    .clickable(onClick = onNewChat)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = null,
                    tint = palette.primaryButtonText,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Cuộc trò chuyện mới",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primaryButtonText,
                )
            }

            if (onOpenQuickSwitcher != null || onOpenProjectManager != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (onOpenQuickSwitcher != null) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.accentContainer)
                                .border(1.dp, palette.accentBorder, RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenQuickSwitcher)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Outlined.Bolt,
                                contentDescription = null,
                                tint = palette.onAccentContainer,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Chuyển nhanh",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.onAccentContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (onOpenProjectManager != null) {
                        val projCount = activePc?.projects?.size ?: 0
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.panelElevated)
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenProjectManager)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (projCount > 0) "Project ($projCount)" else "Project",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Search bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.panelElevated)
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(15.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text("Tìm kiếm theo tên, project, PC...", fontSize = 12.sp, color = palette.textMuted)
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 12.5.sp, color = palette.textPrimary),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // Synced Conversations List (with inline filter chips header so compact screens keep footer visible)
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
                        DrawerScopeFilter.entries.forEach { mode ->
                            val selected = scopeFilter == mode
                            Text(
                                text = mode.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) palette.onAccentContainer else palette.textSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (selected) palette.accentContainer else palette.panelElevated)
                                    .border(1.dp, if (selected) palette.accentBorder else palette.border, RoundedCornerShape(99.dp))
                                    .clickable { scopeFilter = mode }
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                        Text(
                            text = if (groupByProject) "Nhóm: PC/Project" else "Nhóm: Ngày",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.onInfoContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.infoContainer)
                                .border(1.dp, palette.infoBorder, RoundedCornerShape(99.dp))
                                .clickable { groupByProject = !groupByProject }
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }

                if (grouped.isEmpty()) {
                    item {
                        Text(
                            text = if (activePc == null) {
                                "Kết nối PC để đồng bộ các cuộc trò chuyện Antigravity."
                            } else {
                                "Chưa có lịch sử trò chuyện."
                            },
                            fontSize = 12.sp,
                            color = palette.textMuted,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        )
                    }
                }

                    grouped.forEach { (sectionLabel, itemsInGroup) ->
                    item(key = "hdr_$sectionLabel") {
                        Text(
                            text = sectionLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp),
                        )
                    }
                    items(itemsInGroup, key = { "${it.pcId}:${it.id}" }) { conv ->
                        val isSelected = conv.id == activeConversationId || conv.activeSessionId == activeConversationId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) palette.accentContainer else palette.panelSurface)
                                .let { m ->
                                    if (isSelected) m.border(1.dp, palette.accentBorder, RoundedCornerShape(12.dp))
                                    else m
                                }
                                .clickable { onSelectConversation(conv) }
                                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = conv.title.ifBlank { conv.projectName.ifBlank { "Hội thoại" } },
                                    fontSize = 13.5.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) palette.onAccentContainer else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    DesktopIdentityBadge(
                                        pcName = conv.pcName,
                                        pcId = conv.pcId,
                                    )
                                    Text(
                                        text = conv.projectName.ifBlank { "Tự do" },
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(palette.panelElevated)
                                            .border(0.5.dp, palette.border, RoundedCornerShape(99.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                    OriginSourceBadge(
                                        source = conv.source,
                                        appDataDir = conv.appDataDir,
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
                                    contentDescription = "Xóa cuộc trò chuyện",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.border, modifier = Modifier.padding(vertical = 5.dp))

            // Footer Navigation
            val pcSubtitle = if (activePc != null) {
                if (activePc.isOnline) {
                    val lat = if (activePc.latencyMs > 0) " · ${activePc.latencyMs}ms" else ""
                    "${activePc.profile.displayName} (Online$lat)"
                } else {
                    "${activePc.profile.displayName} (Offline)"
                }
            } else {
                "Chưa kết nối PC · Quét QR"
            }

            DrawerFooterItem(
                icon = Icons.Outlined.Computer,
                title = "Máy tính & Kết nối",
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
                title = "Git Diff & Tệp dự án",
                badgeText = if (dirtyFilesCount > 0) "$dirtyFilesCount" else null,
                testTag = "drawer_nav_diff",
                onClick = onOpenDiff,
            )
            DrawerFooterItem(
                icon = Icons.Outlined.DataUsage,
                title = "Hạn mức & Models",
                testTag = "drawer_nav_usage",
                onClick = onOpenUsage,
            )
            DrawerFooterItem(
                icon = Icons.Outlined.Settings,
                title = "Cài đặt",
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
    statusDotColor: androidx.compose.ui.graphics.Color? = null,
    badgeText: String? = null,
    testTag: String = "",
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it }
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(19.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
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
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.accentSoft)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

fun groupConversationsByDate(
    list: List<ConversationRecord>,
    today: LocalDate = LocalDate.now(),
): List<Pair<String, List<ConversationRecord>>> {
    if (list.isEmpty()) return emptyList()
    val zone = ZoneId.systemDefault()
    val yesterday = today.minusDays(1)
    val weekAgo = today.minusDays(7)

    val buckets = linkedMapOf<String, MutableList<ConversationRecord>>(
        "Hôm nay" to mutableListOf(),
        "Hôm qua" to mutableListOf(),
        "7 ngày qua" to mutableListOf(),
        "Cũ hơn" to mutableListOf(),
    )

    for (item in list) {
        val date = runCatching {
            if (item.updatedAt.isBlank()) null
            else Instant.parse(item.updatedAt).atZone(zone).toLocalDate()
        }.getOrNull()
        val label = when {
            date == null -> "Hôm nay"
            date >= today -> "Hôm nay"
            date == yesterday -> "Hôm qua"
            date >= weekAgo -> "7 ngày qua"
            else -> "Cũ hơn"
        }
        buckets[label]?.add(item)
    }

    return buckets.entries
        .filter { it.value.isNotEmpty() }
        .map { it.key to it.value }
}

fun groupConversationsByDesktopAndProject(
    list: List<ConversationRecord>,
): List<Pair<String, List<ConversationRecord>>> {
    if (list.isEmpty()) return emptyList()
    val groups = linkedMapOf<String, MutableList<ConversationRecord>>()
    for (item in list) {
        val pc = item.pcName.ifBlank { "PC" }
        val proj = item.projectName.ifBlank { "Chung" }
        val key = "$pc · $proj"
        groups.getOrPut(key) { mutableListOf() }.add(item)
    }
    return groups.entries.map { it.key to it.value }
}
