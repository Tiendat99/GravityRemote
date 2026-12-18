package com.gravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.RulePreset
import com.gravity.remote.data.remote.PcRuntimeState
import com.gravity.remote.security.BiometricLockHelper
import com.gravity.remote.security.StepUpReason
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SessionControlSheet(
    activePc: PcRuntimeState?,
    activeProjectId: String?,
    selectedModelId: String,
    selectedMode: AgentMode,
    rulePresets: List<RulePreset>,
    onSelectProject: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectMode: (AgentMode) -> Unit,
    onToggleRule: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenProjectManager: (() -> Unit)? = null,
    isUpdatingConfig: Boolean = false,
    activeProviderId: String = AiProvider.ANTIGRAVITY.id,
    selectedEffort: String? = null,
    onSelectEffort: ((String) -> Unit)? = null,
    hasActiveSession: Boolean = false,
    isHandingOff: Boolean = false,
    onHandoffToProvider: ((AiProvider) -> Unit)? = null,
    useWorktreeForNew: Boolean = false,
    carryChangesForNew: Boolean = false,
    onToggleUseWorktree: ((Boolean) -> Unit)? = null,
    onToggleCarryChanges: ((Boolean) -> Unit)? = null,
    activeWorktreeBranch: String? = null,
    isCarryingWorktree: Boolean = false,
    onCarryActiveSessionToWorktree: (() -> Unit)? = null,
    onOpenWorktreeMerge: (() -> Unit)? = null,
    onOpenWorktreeDelete: (() -> Unit)? = null,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.sessionControlTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (activePc != null) {
                    DesktopIdentityBadge(
                        pcId = activePc.profile.id,
                        pcName = activePc.profile.displayName,
                        isOnline = activePc.isOnline,
                        iconKey = activePc.profile.iconKey,
                    )
                }
            }

            if (activePc != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel(strings.projectSection)
                    if (onOpenProjectManager != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.accentContainer)
                                .clickable {
                                    onDismiss()
                                    onOpenProjectManager()
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = palette.onAccentContainer,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = strings.addEditProjectAction,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.onAccentContainer,
                            )
                        }
                    }
                }
                if (activePc.projects.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        activePc.projects.distinctBy { it.id }.forEach { proj ->
                            val selected = proj.id == activeProjectId
                            val pinPrefix = if (proj.pinned) "★ " else ""
                            val branch = proj.git_branch?.let { " ($it)" }.orEmpty()
                            ChoicePill(
                                label = "$pinPrefix${proj.name}$branch",
                                selected = selected,
                                onClick = { onSelectProject(proj.id) },
                            )
                        }
                    }
                } else {
                    Text(
                        text = strings.noProjectsOnDesktopHint,
                        fontSize = 12.5.sp,
                        color = palette.textSecondary,
                    )
                }
            }

            val scopedModels = activePc?.let { pc ->
                (pc.modelsByProvider[activeProviderId]?.takeIf { it.isNotEmpty() } ?: pc.models)
                    .distinctBy { it.id }
            }.orEmpty()
            if (activePc != null && scopedModels.isNotEmpty()) {
                SectionLabel(strings.modelSection)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    scopedModels.forEach { m ->
                        val selected = m.id == selectedModelId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) palette.accentContainer else palette.panelElevated)
                                .let { mod ->
                                    if (selected) mod.border(1.dp, palette.accentBorder, RoundedCornerShape(14.dp))
                                    else mod
                                }
                                .clickable(enabled = !isUpdatingConfig) { onSelectModel(m.id) }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = m.name.ifBlank { m.id },
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.onAccentContainer else palette.textPrimary,
                            )
                            if (selected && isUpdatingConfig) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.onAccentContainer,
                                )
                            } else if (selected) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = palette.onAccentContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            SectionLabel(strings.modeSection)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AgentMode.entries.forEach { mode ->
                    val selected = mode == selectedMode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) palette.accentContainer else palette.panelElevated)
                            .let { mod ->
                                if (selected) mod.border(1.dp, palette.accentBorder, RoundedCornerShape(14.dp))
                                else mod
                            }
                            .clickable(enabled = !isUpdatingConfig) {
                                if (mode == AgentMode.AUTO && selectedMode != AgentMode.AUTO) {
                                    BiometricLockHelper.authenticateStepUp(
                                        context = context,
                                        reason = StepUpReason.AUTO_MODE,
                                        isVietnamese = strings.isVietnamese,
                                        onApproved = { onSelectMode(mode) },
                                    )
                                } else {
                                    onSelectMode(mode)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = strings.modeLabel(mode),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) palette.onAccentContainer else palette.textPrimary,
                            )
                            Text(
                                text = strings.modeDescription(mode),
                                fontSize = 11.5.sp,
                                color = if (selected) palette.onAccentContainer.copy(alpha = 0.85f) else palette.textSecondary,
                            )
                        }
                        if (selected && isUpdatingConfig) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = palette.onAccentContainer,
                            )
                        } else if (selected) {
                            Icon(
                                Icons.Outlined.Check,
                                contentDescription = null,
                                tint = palette.onAccentContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            val activeProv = AiProvider.fromId(activeProviderId)
            if (activeProv != AiProvider.ANTIGRAVITY && onSelectEffort != null) {
                SectionLabel(if (strings.isVietnamese) "Mức suy luận (Reasoning Effort)" else "Reasoning Effort")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("low", "medium", "high").forEach { eff ->
                        ChoicePill(
                            label = eff.replaceFirstChar { it.uppercase() },
                            selected = selectedEffort.equals(eff, ignoreCase = true),
                            onClick = { onSelectEffort(eff) },
                        )
                    }
                }
            }

            if (hasActiveSession && onHandoffToProvider != null && activePc != null) {
                val otherProviders = activePc.providers
                    .filter { it.enabled && it.installed && !it.id.equals(activeProviderId, ignoreCase = true) }
                    .map { AiProvider.fromId(it.id) }
                if (otherProviders.isNotEmpty()) {
                    SectionLabel(
                        if (strings.isVietnamese) "Bàn giao phiên sang CLI khác (Handoff)"
                        else "Handoff Session to Another CLI"
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        otherProviders.forEach { targetProv ->
                            ChoicePill(
                                label = if (isHandingOff) "..." else "${targetProv.shortBadge} · ${targetProv.displayName}",
                                selected = false,
                                onClick = {
                                    if (!isHandingOff) {
                                        onHandoffToProvider(targetProv)
                                        onDismiss()
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (onToggleUseWorktree != null || activeWorktreeBranch != null || (hasActiveSession && onCarryActiveSessionToWorktree != null)) {
                SectionLabel("Git Worktree Isolation")
                if (activeWorktreeBranch != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.panelElevated)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "⎇ $activeWorktreeBranch",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (onOpenWorktreeMerge != null) {
                                ChoicePill(
                                    label = if (strings.isVietnamese) "Merge (Dry-Run)" else "Merge (Dry-Run)",
                                    selected = true,
                                    onClick = {
                                        onDismiss()
                                        onOpenWorktreeMerge()
                                    },
                                )
                            }
                            if (onOpenWorktreeDelete != null) {
                                ChoicePill(
                                    label = if (strings.isVietnamese) "Xóa Worktree" else "Delete Worktree",
                                    selected = false,
                                    onClick = {
                                        onDismiss()
                                        onOpenWorktreeDelete()
                                    },
                                )
                            }
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (hasActiveSession && onCarryActiveSessionToWorktree != null) {
                            ChoicePill(
                                label = if (isCarryingWorktree) "..." else {
                                    if (strings.isVietnamese) "⎇ Chuyển sang Worktree mới" else "⎇ Move to New Worktree"
                                },
                                selected = false,
                                onClick = {
                                    if (!isCarryingWorktree) {
                                        onCarryActiveSessionToWorktree()
                                        onDismiss()
                                    }
                                },
                            )
                        }
                        if (onToggleUseWorktree != null) {
                            ChoicePill(
                                label = if (strings.isVietnamese) "Phiên mới dùng Worktree" else "Isolate New in Worktree",
                                selected = useWorktreeForNew,
                                onClick = { onToggleUseWorktree(!useWorktreeForNew) },
                            )
                        }
                        if (onToggleCarryChanges != null) {
                            ChoicePill(
                                label = if (strings.isVietnamese) "Mang theo sửa dở (carry)" else "Carry Dirty Changes",
                                selected = carryChangesForNew,
                                onClick = { onToggleCarryChanges(!carryChangesForNew) },
                            )
                        }
                    }
                }
            }

            if (rulePresets.isNotEmpty()) {
                SectionLabel(strings.rulesSection)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rulePresets.forEach { rule ->
                        ChoicePill(
                            label = strings.ruleTitle(rule.id, rule.title),
                            selected = rule.enabled,
                            onClick = { onToggleRule(rule.id, !rule.enabled) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val palette = GravityTheme.colors
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.textMuted,
    )
}

@Composable
private fun ChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    Text(
        text = label,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) palette.onAccentContainer else palette.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (selected) palette.accentContainer else palette.panelElevated)
            .let { mod ->
                if (selected) mod.border(1.dp, palette.accentBorder, RoundedCornerShape(99.dp))
                else mod
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    )
}
