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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.ArenaRunDto
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.ProviderStatusDto
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.launch

/**
 * Multi-CLI Worktree Arena sheet (Sprint 32 · EC-131..EC-133).
 * Runs 1 prompt concurrently across 2–3 isolated Git worktrees, compares diff/status metrics,
 * dry-run merges the winner, and prunes losing worktrees.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArenaSheet(
    coordinator: MultiPcCoordinator,
    pcId: String,
    project: ProjectDto,
    providers: List<ProviderStatusDto>,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val scope = rememberCoroutineScope()

    val usableProviders = remember(providers) {
        providers.filter { it.enabled && it.installed }.map { AiProvider.fromId(it.id) }.distinct()
    }
    val selectedProviders = remember(usableProviders) {
        mutableStateListOf<String>().apply {
            addAll(usableProviders.take(2).map { it.id })
        }
    }
    var prompt by remember { mutableStateOf("") }
    var carryChanges by remember { mutableStateOf(false) }
    var arenas by remember { mutableStateOf<List<ArenaRunDto>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    fun reloadArenas() {
        scope.launch {
            loading = true
            coordinator.listArenas(pcId)
                .onSuccess { list -> arenas = list.filter { it.project_id == project.id || it.project_id.isBlank() } }
                .onFailure { statusMsg = it.message }
            loading = false
        }
    }

    LaunchedEffect(pcId, project.id) { reloadArenas() }

    var pendingConfirmWinner by remember { mutableStateOf<Triple<String, String, String>?>(null) } // (arenaId, sessionId, displayName)
    var pendingConfirmMessage by remember { mutableStateOf("") }

    pendingConfirmWinner?.let { (arenaId, sessionId, name) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingConfirmWinner = null },
            containerColor = palette.panelSurface,
            title = {
                Text(
                    text = if (strings.isVietnamese) "Gộp kết quả của $name?" else "Merge $name's result?",
                    fontSize = 16.sp,
                    color = palette.textPrimary,
                )
            },
            text = {
                Text(
                    text = pendingConfirmMessage.ifBlank {
                        if (strings.isVietnamese) "Các nhánh thua sẽ được dọn sạch sau khi gộp." else "Losing branches will be cleaned up after merging."
                    },
                    fontSize = 12.5.sp,
                    color = palette.textSecondary,
                )
            },
            confirmButton = {
                GravityPrimaryButton(
                    onClick = {
                        pendingConfirmWinner = null
                        scope.launch {
                            loading = true
                            coordinator.pickArenaWinner(pcId, arenaId, sessionId, dryRun = false)
                                .onSuccess { res ->
                                    statusMsg = res.message.ifBlank {
                                        if (strings.isVietnamese) "Đã gộp kết quả từ $name" else "Merged $name"
                                    }
                                    reloadArenas()
                                }
                                .onFailure { statusMsg = it.message }
                            loading = false
                        }
                    },
                ) {
                    Text(if (strings.isVietnamese) "Gộp & dọn" else "Merge & clean")
                }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { pendingConfirmWinner = null }) {
                    Text(if (strings.isVietnamese) "Hủy" else "Cancel")
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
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
                        text = if (strings.isVietnamese) "Đua song song nhiều AI" else "Multi-AI Compare",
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
                IconButton(onClick = { reloadArenas() }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = palette.textSecondary)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close", tint = palette.textSecondary)
                }
            }

            if (usableProviders.size < 2) {
                Text(
                    text = if (strings.isVietnamese) {
                        "Cần cài ít nhất 2 AI CLI (Claude Code, Codex, Antigravity) để chạy so sánh song song."
                    } else {
                        "Install at least 2 AI CLIs (Claude Code, Codex, Antigravity) to compare in parallel."
                    },
                    fontSize = 12.5.sp,
                    color = palette.warn,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.warn.copy(alpha = 0.12f))
                        .padding(12.dp),
                )
            } else {
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = {
                        Text(if (strings.isVietnamese) "Nhiệm vụ chạy song song" else "Task to compare across AIs")
                    },
                    minLines = 2,
                    maxLines = 4,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    usableProviders.forEach { p ->
                        val active = p.id in selectedProviders
                        Text(
                            text = "${p.shortBadge} · ${p.displayName}",
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) palette.bgCanvas else palette.textPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) palette.accent else palette.panelElevated)
                                .clickable {
                                    if (active) {
                                        if (selectedProviders.size > 1) selectedProviders.remove(p.id)
                                    } else {
                                        selectedProviders.add(p.id)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    GravityPrimaryButton(
                        enabled = !loading && prompt.isNotBlank() && selectedProviders.size >= 2,
                        onClick = {
                            scope.launch {
                                loading = true
                                statusMsg = null
                                coordinator.startArena(
                                    pcId = pcId,
                                    projectId = project.id,
                                    prompt = prompt.trim(),
                                    providers = selectedProviders.toList(),
                                    carryChanges = false,
                                ).onSuccess { run ->
                                    prompt = ""
                                    arenas = listOf(run) + arenas.filterNot { it.id == run.id }
                                }.onFailure { statusMsg = it.message }
                                loading = false
                            }
                        },
                    ) {
                        if (loading) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (strings.isVietnamese) "Bắt đầu đua" else "Start Compare", maxLines = 1, softWrap = false)
                    }
                }
            }

            statusMsg?.let { msg ->
                Text(text = msg, fontSize = 12.sp, color = palette.warn)
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(arenas, key = { it.id }) { run ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.panelElevated)
                            .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = run.prompt,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = friendlyArenaStatus(run.status, strings.isVietnamese),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        run.contenders.forEach { c ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.panelSurface)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${AiProvider.fromId(c.provider).shortBadge} · ${c.display_name} · ${friendlyArenaStatus(c.status, strings.isVietnamese)}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                    )
                                    val statsLine = buildString {
                                        append(if (strings.isVietnamese) "${c.files_changed} tệp · +${c.insertions}/-${c.deletions}" else "${c.files_changed} files · +${c.insertions}/-${c.deletions}")
                                        if (c.elapsed_ms > 0) append(" · ${c.elapsed_ms / 1000}s")
                                        c.merge_clean?.let { clean ->
                                            append(
                                                if (clean) {
                                                    if (strings.isVietnamese) " · gộp sạch" else " · clean"
                                                } else {
                                                    if (strings.isVietnamese) " · xung đột" else " · conflict"
                                                },
                                            )
                                        }
                                    }
                                    Text(
                                        text = c.error?.takeIf { it.isNotBlank() } ?: statsLine,
                                        fontSize = 11.sp,
                                        color = if (c.error != null) palette.danger else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (run.status != "picked" && run.status != "cancelled" && c.session_id.isNotBlank() && c.status != "pruned") {
                                    GravityOutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                loading = true
                                                coordinator.pickArenaWinner(pcId, run.id, c.session_id, dryRun = true)
                                                    .onSuccess { preview ->
                                                        if (preview.has_conflicts) {
                                                            statusMsg = if (strings.isVietnamese) {
                                                                "Có xung đột khi gộp ${c.display_name}: ${preview.conflict_files.joinToString(", ")}"
                                                            } else {
                                                                "Merge conflicts for ${c.display_name}: ${preview.conflict_files.joinToString(", ")}"
                                                            }
                                                        } else {
                                                            pendingConfirmMessage = preview.message
                                                            pendingConfirmWinner = Triple(run.id, c.session_id, c.display_name)
                                                        }
                                                    }
                                                    .onFailure { statusMsg = it.message }
                                                loading = false
                                            }
                                        },
                                    ) {
                                        Icon(Icons.Outlined.EmojiEvents, null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (strings.isVietnamese) "Chọn" else "Pick", fontSize = 11.5.sp)
                                    }
                                }
                            }
                        }
                        if (run.status == "running" || run.status == "ready") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                GravityOutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            coordinator.refreshArena(pcId, run.id)
                                                .onSuccess { updated ->
                                                    arenas = arenas.map { if (it.id == updated.id) updated else it }
                                                }
                                        }
                                    },
                                ) {
                                    Text(if (strings.isVietnamese) "Cập nhật" else "Refresh", fontSize = 11.5.sp)
                                }
                                Spacer(Modifier.width(8.dp))
                                GravityOutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            coordinator.deleteArena(pcId, run.id)
                                                .onSuccess { reloadArenas() }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (strings.isVietnamese) "Dọn" else "Clean", fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }
                if (arenas.isEmpty()) {
                    item {
                        Text(
                            text = if (strings.isVietnamese) "Chưa có lượt đua nào cho dự án này." else "No compare runs yet for this project.",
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

private fun friendlyArenaStatus(raw: String, isVi: Boolean): String = when (raw.lowercase()) {
    "running" -> if (isVi) "Đang chạy" else "Running"
    "idle", "ready" -> if (isVi) "Sẵn sàng" else "Ready"
    "picked", "merged" -> if (isVi) "Đã gộp" else "Merged"
    "pruned", "cancelled" -> if (isVi) "Đã dọn" else "Cleaned"
    "error" -> if (isVi) "Lỗi" else "Error"
    else -> raw
}
