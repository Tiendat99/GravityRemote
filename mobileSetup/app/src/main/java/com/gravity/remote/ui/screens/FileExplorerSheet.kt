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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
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
import com.gravity.remote.data.model.FileTreeEntryDto
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.ProjectFileResponse
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.launch

/**
 * Pure filter helper for File Explorer tree search (Sprint 33 · EC-134).
 */
internal fun filterFileTreeEntries(
    entries: List<FileTreeEntryDto>,
    query: String,
): List<FileTreeEntryDto> {
    val q = query.trim().lowercase()
    val filtered = if (q.isEmpty()) entries else entries.filter {
        it.path.lowercase().contains(q) || it.name.lowercase().contains(q)
    }
    return filtered.sortedWith(compareBy<FileTreeEntryDto>({ !it.is_dir }, { it.path.lowercase() }))
}

/**
 * Mobile File Explorer & quick code viewer connected to existing GET /api/projects/{id}/tree
 * and /api/projects/{id}/file endpoints with 1-tap "Insert into Prompt" (Sprint 33 · EC-134).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileExplorerSheet(
    coordinator: MultiPcCoordinator,
    pcId: String,
    project: ProjectDto,
    onInsertReference: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf<List<FileTreeEntryDto>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var openedFile by remember { mutableStateOf<ProjectFileResponse?>(null) }

    LaunchedEffect(pcId, project.id) {
        loading = true
        errorMsg = null
        coordinator.fetchProjectTree(pcId, project.id)
            .onSuccess { entries = it.files }
            .onFailure { errorMsg = it.message }
        loading = false
    }

    val visibleEntries = remember(entries, search) { filterFileTreeEntries(entries, search) }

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (openedFile != null) {
                        IconButton(onClick = { openedFile = null }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = openedFile?.path ?: if (strings.isVietnamese) "Duyệt tệp dự án" else "Project Files",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = project.name,
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close", tint = palette.textSecondary)
                }
            }

            errorMsg?.let { Text(text = it, fontSize = 12.sp, color = palette.danger) }

            val file = openedFile
            if (file != null) {
                val humanSize = formatReadableFileSize(file.size_bytes)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (file.is_binary) {
                            if (strings.isVietnamese) "Tệp nhị phân ($humanSize)" else "Binary file ($humanSize)"
                        } else {
                            if (file.truncated) "$humanSize · ${if (strings.isVietnamese) "rút gọn" else "preview"}" else humanSize
                        },
                        fontSize = 11.5.sp,
                        color = palette.textSecondary,
                    )
                    if (!file.is_binary) {
                        GravityPrimaryButton(
                            onClick = {
                                onInsertReference(file.path)
                                onDismiss()
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Send, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (strings.isVietnamese) "Đưa vào prompt" else "Add to prompt",
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                if (!file.is_binary) {
                    Text(
                        text = file.content,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = palette.textPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.panelElevated)
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    )
                }
            } else {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = {
                        Text(if (strings.isVietnamese) "Tìm đường dẫn tệp..." else "Filter file paths...")
                    },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (loading) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(visibleEntries.take(200), key = { it.path }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !entry.is_dir) {
                                        scope.launch {
                                            loading = true
                                            errorMsg = null
                                            coordinator.fetchProjectFile(pcId, project.id, entry.path)
                                                .onSuccess { openedFile = it }
                                                .onFailure { errorMsg = it.message }
                                            loading = false
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (entry.is_dir) Icons.Outlined.Folder else Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = if (entry.is_dir) palette.accent else palette.textSecondary,
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = entry.path,
                                    fontSize = 12.5.sp,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!entry.is_dir) {
                                    Text(
                                        text = formatReadableFileSize(entry.size),
                                        fontSize = 11.sp,
                                        color = palette.textMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatReadableFileSize(bytes: Long): String = when {
    bytes >= 1_024 * 1_024 -> String.format("%.1f MB", bytes / (1_024.0 * 1_024.0))
    bytes >= 1_024 -> String.format("%.1f KB", bytes / 1_024.0)
    else -> "$bytes B"
}
