package com.gravity.remote.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.CreateScheduleRequest
import com.gravity.remote.data.model.ScheduledTaskDto
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.GravityTonalButton
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme

@Composable
internal fun SchedulesScreen(
    coordinator: MultiPcCoordinator,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val activePcId by coordinator.activePcId.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val activeProject = pcStates[activePcId]?.projects?.firstOrNull { it.id == activeProjectId }
        ?: pcStates[activePcId]?.projects?.firstOrNull()
    val schedules by coordinator.schedules.collectAsState()
    val holds by coordinator.engineHolds.collectAsState()

    var showCreate by remember { mutableStateOf(false) }
    var confirmDeleteItem by remember { mutableStateOf<ScheduledTaskDto?>(null) }

    LaunchedEffect(activePcId) {
        activePcId?.let { coordinator.refreshSchedules(it) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (strings.isVietnamese) "Lịch tự động" else "Scheduled Tasks",
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = palette.textPrimary,
            )
            GravityPrimaryButton(
                enabled = activePcId != null && activeProject != null,
                onClick = { showCreate = true },
            ) {
                Text(if (strings.isVietnamese) "+ Tạo lịch" else "+ New", maxLines = 1, softWrap = false)
            }
        }

        if (holds.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.warn.copy(alpha = 0.14f),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (strings.isVietnamese) "Đang tạm dừng do giới hạn AI:" else "Paused due to AI limits:",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.warn,
                    )
                    holds.forEach { h ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${h.provider} · ${h.reason} (${h.resets_at ?: "-"})", fontSize = 12.sp, color = palette.textPrimary)
                            activePcId?.let { pid ->
                                GravityOutlinedButton(onClick = { coordinator.clearEngineHold(pid, h.provider) }) {
                                    Text(if (strings.isVietnamese) "Bỏ qua" else "Clear", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(schedules, key = { it.id }) { item: ScheduledTaskDto ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.panelSurface,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.textPrimary)
                                val trigLabel = when (item.trigger.kind) {
                                    "cron" -> "cron: ${item.trigger.expression ?: ""}"
                                    "every" -> if (strings.isVietnamese) "Mỗi ${item.trigger.minutes ?: 15} phút" else "Every ${item.trigger.minutes ?: 15}m"
                                    "session_loop" -> if (strings.isVietnamese) "Lặp mỗi ${item.trigger.interval_minutes ?: 10} phút" else "Loop ${item.trigger.interval_minutes ?: 10}m"
                                    else -> "once ${item.trigger.run_at ?: ""}"
                                }
                                Text(trigLabel, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, color = palette.accent)
                            }
                            Switch(
                                checked = item.enabled,
                                onCheckedChange = { en ->
                                    activePcId?.let { coordinator.toggleSchedule(it, item.id, en) }
                                },
                            )
                        }
                        Text(item.prompt, fontSize = 12.5.sp, color = palette.textSecondary)
                        item.last_error?.let { err ->
                            Text(err, fontSize = 11.5.sp, color = palette.danger)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GravityTonalButton(
                                onClick = { activePcId?.let { coordinator.runScheduleNow(it, item.id) } },
                            ) { Text(if (strings.isVietnamese) "Chạy ngay" else "Run Now", maxLines = 1) }
                            GravityOutlinedButton(
                                onClick = { confirmDeleteItem = item },
                            ) { Text(if (strings.isVietnamese) "Xóa" else "Delete", maxLines = 1) }
                        }
                    }
                }
            }
        }
    }

    confirmDeleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDeleteItem = null },
            containerColor = palette.panelSurface,
            title = {
                Text(
                    if (strings.isVietnamese) "Xóa lịch chạy?" else "Delete schedule?",
                    color = palette.textPrimary,
                )
            },
            text = {
                Text(
                    if (strings.isVietnamese) "Xóa vĩnh viễn lịch \"${item.name}\"?" else "Remove schedule \"${item.name}\"?",
                    color = palette.textSecondary,
                )
            },
            confirmButton = {
                GravityPrimaryButton(
                    onClick = {
                        activePcId?.let { coordinator.deleteSchedule(it, item.id) }
                        confirmDeleteItem = null
                    },
                ) { Text(if (strings.isVietnamese) "Xóa" else "Delete", maxLines = 1) }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { confirmDeleteItem = null }) {
                    Text(strings.cancelAction, maxLines = 1)
                }
            },
        )
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var prompt by remember { mutableStateOf("") }
        var minutesText by remember { mutableStateOf("15") }
        var useWorktree by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            containerColor = palette.panelSurface,
            title = { Text(if (strings.isVietnamese) "Tạo lịch mới" else "Create Schedule", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(if (strings.isVietnamese) "Tên" else "Name") },
                        singleLine = true,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { minutesText = it },
                        label = { Text(if (strings.isVietnamese) "Chu kỳ (phút, >=5)" else "Interval (minutes, >=5)") },
                        singleLine = true,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("Prompt") },
                        minLines = 3,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = useWorktree, onCheckedChange = { useWorktree = it })
                        Text(if (strings.isVietnamese) "Chạy trong Git Worktree cô lập" else "Run in isolated Git Worktree", fontSize = 12.5.sp, color = palette.textPrimary)
                    }
                }
            },
            confirmButton = {
                GravityPrimaryButton(
                    enabled = prompt.isNotBlank() && activePcId != null && activeProject != null,
                    onClick = {
                        val pcId = activePcId ?: return@GravityPrimaryButton
                        val projId = activeProject?.id ?: return@GravityPrimaryButton
                        val mins = (minutesText.toLongOrNull() ?: 15L).coerceAtLeast(5L)
                        coordinator.createSchedule(
                            pcId,
                            CreateScheduleRequest(
                                name = name.ifBlank { "Scheduled Task" },
                                project_id = projId,
                                prompt = prompt.trim(),
                                trigger_kind = "every",
                                minutes = mins,
                                use_worktree = useWorktree,
                                provider = pcStates[pcId]?.defaultProvider,
                            ),
                        )
                        showCreate = false
                    },
                ) { Text(if (strings.isVietnamese) "Lưu" else "Save", maxLines = 1) }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { showCreate = false }) {
                    Text(strings.cancelAction, maxLines = 1)
                }
            },
        )
    }
}
