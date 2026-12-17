package com.gravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.SmartRunStepDto
import com.gravity.remote.data.model.TerminalSummaryDto
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.GravityTonalButton
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SmartRunSheet(
    coordinator: MultiPcCoordinator,
    pcId: String,
    projectId: String,
    onInsertDiagnosisIntoComposer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val uriHandler = LocalUriHandler.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val contract by coordinator.smartRunContract.collectAsState()
    val terminals by coordinator.projectTerminals.collectAsState()
    val liveState by coordinator.taskTerminalState.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var customStdinInput by remember { mutableStateOf("") }
    var terminalCmdInput by remember { mutableStateOf("") }

    LaunchedEffect(pcId, projectId) {
        coordinator.refreshSmartRun(pcId, projectId)
        coordinator.refreshTerminals(pcId, projectId)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.panelSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Smart Run & PowerShell OSC 133",
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = palette.textPrimary,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.panelElevated)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    "Smart Run",
                    "PowerShell PTY (${terminals.size})",
                ).forEachIndexed { idx, label ->
                    val active = selectedTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) palette.accentContainer else palette.panelElevated)
                            .clickable { selectedTab = idx }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) palette.accent else palette.textSecondary,
                        )
                    }
                }
            }

            if (selectedTab == 0) {
                val steps = contract?.steps.orEmpty()
                if (steps.isEmpty()) {
                    Text(
                        text = if (strings.isVietnamese) "Chưa phát hiện manifest Task/Service." else "No fingerprinted Task/Service steps.",
                        fontSize = 12.5.sp,
                        color = palette.textMuted,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 190.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(steps, key = { it.id }) { step: SmartRunStepDto ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = palette.panelElevated,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "[${step.kind.uppercase()}] ${step.label}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                        )
                                        Text(
                                            text = step.command,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp,
                                            color = palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (step.risk_tags.isNotEmpty()) {
                                            Text(
                                                text = "Risk: ${step.risk_tags.joinToString(", ")}",
                                                fontSize = 11.sp,
                                                color = palette.warn,
                                            )
                                        }
                                    }
                                    GravityPrimaryButton(
                                        onClick = { coordinator.startSmartRun(pcId, projectId, step.id) },
                                    ) {
                                        Text(if (strings.isVietnamese) "Chạy" else "Run", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (strings.isVietnamese) "Phiên PowerShell (tối đa 6)" else "PowerShell PTY (max 6)",
                        fontSize = 12.5.sp,
                        color = palette.textSecondary,
                    )
                    GravityTonalButton(
                        onClick = { coordinator.openTerminal(pcId, projectId) },
                    ) {
                        Text(if (strings.isVietnamese) "+ Mở PowerShell" else "+ Open PS", maxLines = 1, softWrap = false)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    terminals.forEach { tm: TerminalSummaryDto ->
                        GravityOutlinedButton(
                            onClick = { coordinator.connectTerminal(pcId, tm) },
                        ) {
                            Text("${tm.title} (${tm.prompt_state})", maxLines = 1, softWrap = false)
                        }
                    }
                }
                val activeTid = liveState?.terminalId
                if (!activeTid.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = terminalCmdInput,
                            onValueChange = { terminalCmdInput = it },
                            placeholder = { Text("Command...") },
                            singleLine = true,
                            colors = GravityTheme.textFieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                        GravityPrimaryButton(
                            enabled = terminalCmdInput.isNotBlank(),
                            onClick = {
                                coordinator.sendTerminalCommand(pcId, activeTid, terminalCmdInput.trim())
                                terminalCmdInput = ""
                            },
                        ) {
                            Text(if (strings.isVietnamese) "Gửi" else "Send", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            liveState?.let { st ->
                st.serviceUrl?.let { svcUrl ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.ok.copy(alpha = 0.14f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Ready: $svcUrl", fontSize = 12.5.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                GravityOutlinedButton(onClick = { runCatching { uriHandler.openUri(svcUrl) } }) {
                                    Text(if (strings.isVietnamese) "Mở" else "Open", maxLines = 1)
                                }
                                st.runId?.let { rid ->
                                    GravityOutlinedButton(onClick = { coordinator.restartSmartRun(pcId, rid) }) {
                                        Text("Restart", maxLines = 1)
                                    }
                                    GravityOutlinedButton(onClick = { coordinator.stopSmartRun(pcId, rid) }) {
                                        Text("Stop", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }

                if (!st.stdinPromptLine.isNullOrBlank() && st.runId != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.warn.copy(alpha = 0.14f),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(st.stdinPromptLine, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                st.stdinQuickReplies.forEach { qr ->
                                    GravityPrimaryButton(
                                        onClick = { coordinator.sendSmartRunStdin(pcId, st.runId, qr.input) },
                                    ) {
                                        Text(qr.label, maxLines = 1)
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = customStdinInput,
                                    onValueChange = { customStdinInput = it },
                                    singleLine = true,
                                    colors = GravityTheme.textFieldColors(),
                                    modifier = Modifier.weight(1f),
                                )
                                GravityTonalButton(
                                    onClick = {
                                        coordinator.sendSmartRunStdin(pcId, st.runId, customStdinInput)
                                        customStdinInput = ""
                                    },
                                ) { Text("OK", maxLines = 1) }
                            }
                        }
                    }
                }

                st.diagnosis?.let { diag ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.danger.copy(alpha = 0.12f),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = diag.summary + if (diag.cached) " (cached)" else "",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            Text("${diag.likely_cause} ${diag.suggested_fix}", fontSize = 11.5.sp, color = palette.textSecondary)
                            GravityTonalButton(
                                onClick = {
                                    onInsertDiagnosisIntoComposer(diag.chat_prompt_draft)
                                    onDismiss()
                                },
                            ) {
                                Text(if (strings.isVietnamese) "Đưa lỗi vào Chat" else "Insert Error into Chat", maxLines = 1)
                            }
                        }
                    }
                }

                if (st.output.isNotEmpty() || !st.osc133PromptState.isNullOrBlank()) {
                    val statusMeta = buildString {
                        st.osc133PromptState?.let { append("OSC133=$it ") }
                        st.exitCode?.let { append("exit=$it ") }
                        if (st.backpressurePaused) append("[BACKPRESSURE PAUSED] ")
                    }
                    if (statusMeta.isNotBlank()) {
                        Text(statusMeta, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.accent)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = palette.panelElevated,
                    ) {
                        Text(
                            text = st.output.takeLast(6000),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = palette.textPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 80.dp, max = 180.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(8.dp),
                        )
                    }
                }
            }
        }
    }
}
