package com.gravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.RewindPreviewDto
import com.gravity.remote.data.model.TimelineEntryDetailDto
import com.gravity.remote.data.model.TimelineIndexEntryDto
import com.gravity.remote.ui.components.GravityDangerButton
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.theme.GravityTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeMachineSheet(
    entries: List<TimelineIndexEntryDto>,
    selectedDetail: TimelineEntryDetailDto?,
    rewindPreview: RewindPreviewDto?,
    isVietnamese: Boolean,
    onSelectEntry: (String) -> Unit,
    onPreviewRewind: (entryId: String, tier: Int) -> Unit,
    onExecuteRewind: (entryId: String, tier: Int, forceOverwrite: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    var selectedTier by remember { mutableIntStateOf(1) }
    var selectedEntryId by remember { mutableStateOf<String?>(null) }
    var confirmForceOverwrite by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.History, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Text(
                    text = if (isVietnamese) "Cỗ máy thời gian (Time Machine)" else "Time Machine",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    1 to (if (isVietnamese) "Cấp 1 · Chỉ hội thoại" else "Tier 1 · Conversation"),
                    2 to (if (isVietnamese) "Cấp 2 · Hội thoại + Tệp" else "Tier 2 · Chat + Files"),
                ).forEach { (tier, label) ->
                    val active = selectedTier == tier
                    Text(
                        text = label,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) palette.onAccentContainer else palette.textSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (active) palette.accentContainer else palette.panelElevated)
                            .clickable {
                                selectedTier = tier
                                selectedEntryId?.let { onPreviewRewind(it, tier) }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (entries.isEmpty()) {
                    Text(
                        text = if (isVietnamese) "Chưa có mốc Time Machine nào." else "No timeline snapshots recorded yet.",
                        fontSize = 12.5.sp,
                        color = palette.textMuted,
                    )
                } else {
                    entries.forEach { item ->
                        val isSel = selectedEntryId == item.entry_id
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.panelElevated)
                                .border(
                                    1.dp,
                                    if (isSel) palette.accent else palette.panelElevated,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    selectedEntryId = item.entry_id
                                    onSelectEntry(item.entry_id)
                                    onPreviewRewind(item.entry_id, selectedTier)
                                }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "T#${item.turn_index + 1} · ${item.summary}",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = item.provider,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.accent,
                                )
                            }
                            if (item.gloss.isNotBlank()) {
                                Text(text = item.gloss, fontSize = 11.5.sp, color = palette.textSecondary)
                            }
                            if (item.files.isNotEmpty()) {
                                Text(
                                    text = item.files.joinToString(", "),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textMuted,
                                )
                            }
                        }
                    }
                }
            }

            if (selectedDetail != null && selectedDetail.diff_preview.isNotBlank()) {
                Text(
                    text = selectedDetail.diff_preview.take(400),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.panelElevated)
                        .padding(8.dp),
                )
            }

            if (rewindPreview != null && rewindPreview.has_provenance_conflict) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.danger.copy(alpha = 0.14f))
                        .border(1.dp, palette.danger.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = palette.danger, modifier = Modifier.size(16.dp))
                        Text(
                            text = if (isVietnamese) "Chặn ghi đè tệp đã thay đổi bên ngoài" else "Blocked overwriting externally modified files",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.danger,
                        )
                    }
                    rewindPreview.blocked_files.forEach { bf ->
                        Text(
                            text = "• ${bf.path} (${bf.status})",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textPrimary,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GravityOutlinedButton(onClick = onDismiss) {
                    Text(if (isVietnamese) "Đóng" else "Close", maxLines = 1, softWrap = false)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (selectedEntryId != null && rewindPreview?.has_provenance_conflict == true && selectedTier >= 2) {
                    GravityDangerButton(
                        onClick = { confirmForceOverwrite = true },
                    ) {
                        Text(if (isVietnamese) "Ghi đè bắt buộc" else "Force overwrite", maxLines = 1, softWrap = false)
                    }
                } else {
                    GravityPrimaryButton(
                        enabled = selectedEntryId != null,
                        onClick = { onExecuteRewind(selectedEntryId!!, selectedTier, false) },
                    ) {
                        Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(if (isVietnamese) "Tua lại" else "Rewind", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }

    if (confirmForceOverwrite && selectedEntryId != null) {
        val count = rewindPreview?.blocked_files?.size ?: 0
        AlertDialog(
            onDismissRequest = { confirmForceOverwrite = false },
            containerColor = palette.panelSurface,
            title = {
                Text(
                    if (isVietnamese) "Ghi đè $count tệp đang thay đổi?" else "Overwrite $count modified files?",
                    color = palette.textPrimary,
                )
            },
            text = {
                Text(
                    if (isVietnamese) {
                        "Thao tác này sẽ xóa các thay đổi bên ngoài trên những tệp đang bị chặn và không thể hoàn tác."
                    } else {
                        "This discards external changes in the blocked files and cannot be undone."
                    },
                    color = palette.textSecondary,
                )
            },
            confirmButton = {
                GravityDangerButton(
                    onClick = {
                        val id = selectedEntryId!!
                        confirmForceOverwrite = false
                        onExecuteRewind(id, selectedTier, true)
                    },
                ) {
                    Text(if (isVietnamese) "Vẫn ghi đè" else "Overwrite", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { confirmForceOverwrite = false }) {
                    Text(if (isVietnamese) "Hủy" else "Cancel", maxLines = 1, softWrap = false)
                }
            },
        )
    }
}
