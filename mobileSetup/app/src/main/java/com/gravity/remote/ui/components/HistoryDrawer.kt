package com.gravity.remote.ui.components

import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.DeleteOutline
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
) {
    val palette = GravityTheme.colors
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(conversations, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) conversations
        else conversations.filter {
            it.title.lowercase().contains(q) ||
                it.projectName.lowercase().contains(q) ||
                it.pcName.lowercase().contains(q)
        }
    }

    val grouped = remember(filtered) { groupConversationsByDate(filtered) }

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
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            // Brand + Theme toggle + Sync
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_brand_logo),
                        contentDescription = "Antigravity Logo",
                        modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
                    )
                    Text(
                        text = "Antigravity",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                }
                Row {
                    IconButton(onClick = onRefreshSync, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Outlined.Sync,
                            contentDescription = "Đồng bộ lịch sử PC",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = onCycleTheme, modifier = Modifier.size(36.dp)) {
                        val icon = when (themePreference) {
                            ThemePreference.LIGHT -> Icons.Outlined.LightMode
                            ThemePreference.DARK -> Icons.Outlined.DarkMode
                            ThemePreference.SYSTEM -> Icons.Outlined.BrightnessAuto
                        }
                        Icon(
                            icon,
                            contentDescription = "Đổi chế độ Sáng/Tối",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // New Chat Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drawer_new_chat")
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.primaryButtonBg)
                    .clickable(onClick = onNewChat)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = null,
                    tint = palette.primaryButtonText,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Cuộc trò chuyện mới",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primaryButtonText,
                )
            }

            Spacer(Modifier.height(10.dp))

            // Search bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.panelElevated)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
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
                        Text("Tìm kiếm lịch sử...", fontSize = 13.sp, color = palette.textMuted)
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

            Spacer(Modifier.height(8.dp))

            // Synced Conversations List
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (grouped.isEmpty()) {
                    item {
                        Text(
                            text = if (activePc == null) {
                                "Kết nối PC để đồng bộ các cuộc trò chuyện Antigravity."
                            } else {
                                "Chưa có lịch sử trò chuyện."
                            },
                            fontSize = 12.5.sp,
                            color = palette.textMuted,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                        )
                    }
                }

                grouped.forEach { (sectionLabel, itemsInGroup) ->
                    item(key = "hdr_$sectionLabel") {
                        Text(
                            text = sectionLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textMuted,
                            modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 4.dp),
                        )
                    }
                    items(itemsInGroup, key = { "${it.pcId}:${it.id}" }) { conv ->
                        val isSelected = conv.id == activeConversationId || conv.activeSessionId == activeConversationId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) palette.panelElevated else palette.panelSurface)
                                .clickable { onSelectConversation(conv) }
                                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = conv.title.ifBlank { conv.projectName },
                                    fontSize = 13.5.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = conv.projectName,
                                        fontSize = 11.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (conv.source == "pc") "· PC" else "· Mobile",
                                        fontSize = 10.5.sp,
                                        color = if (conv.source == "pc") palette.accent else palette.textMuted,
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

            HorizontalDivider(color = palette.border, modifier = Modifier.padding(vertical = 8.dp))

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
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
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
