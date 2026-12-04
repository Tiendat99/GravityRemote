package com.gravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.ProjectDiffResponse
import com.gravity.remote.data.model.ProjectFileResponse
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.components.DesktopIdentityBadge
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.launch

private enum class DiffLineKind {
    ADD,
    DEL,
    HUNK,
    CONTEXT,
}

private data class DiffLineItem(
    val index: Int,
    val text: String,
    val kind: DiffLineKind,
)

@Composable
fun DiffScreen(
    coordinator: MultiPcCoordinator,
    onAskAboutFile: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val activePcId by coordinator.activePcId.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val projectFilesMap by coordinator.projectFiles.collectAsState()

    val pcState = activePcId?.let { pcStates[it] }
    val project = pcState?.projects?.firstOrNull { it.id == activeProjectId } ?: pcState?.projects?.firstOrNull()

    var subTab by remember { mutableIntStateOf(0) }
    var diffResp by remember { mutableStateOf<ProjectDiffResponse?>(null) }
    var selectedDiffFile by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var wrapLines by remember { mutableStateOf(false) }

    var fileQuery by remember { mutableStateOf("") }
    var openedFile by remember { mutableStateOf<ProjectFileResponse?>(null) }
    var showCommitDialog by remember { mutableStateOf(false) }
    var showPushConfirm by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val diffListState = rememberLazyListState()
    val filesList = if (pcState != null && project != null) {
        projectFilesMap["${pcState.profile.id}:${project.id}"].orEmpty()
    } else emptyList()

    fun reloadDiff(file: String? = selectedDiffFile) {
        val pid = activePcId ?: return
        val projId = project?.id ?: return
        loading = true
        errorMsg = null
        scope.launch {
            val res = coordinator.fetchDiff(pid, projId, file)
            loading = false
            res.onSuccess { diffResp = it }
                .onFailure { errorMsg = it.message }
        }
    }

    LaunchedEffect(activePcId, project?.id) {
        if (activePcId != null && project != null) {
            selectedDiffFile = null
            reloadDiff(null)
            coordinator.refreshProjectContext(activePcId!!, project.id)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (pcState != null) {
                        DesktopIdentityBadge(
                            pcId = pcState.profile.id,
                            pcName = pcState.profile.displayName,
                            isOnline = pcState.isOnline,
                            iconKey = pcState.profile.iconKey,
                        )
                    }
                    Text(
                        text = project?.name ?: strings.noProjectSelected,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = strings.branchLabel(diffResp?.branch?.ifBlank { project?.git_branch ?: "-" } ?: "-"),
                    fontSize = 12.sp,
                    color = palette.accent,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { wrapLines = !wrapLines }) {
                    Icon(
                        Icons.AutoMirrored.Outlined.WrapText,
                        strings.wrapLinesCd,
                        tint = if (wrapLines) palette.accent else palette.textMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = { reloadDiff() }) {
                    Icon(Icons.Outlined.Refresh, strings.refreshCd, tint = palette.textPrimary)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SubTabPill(strings.tabChanges(diffResp?.files?.size ?: 0), selected = subTab == 0) {
                subTab = 0
                openedFile = null
            }
            SubTabPill(strings.tabFiles(filesList.size), selected = subTab == 1) {
                subTab = 1
            }
        }

        if (subTab == 0) {
            if (activePcId != null && project != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SmallGitBtn(strings.gitStageAll) {
                        scope.launch {
                            coordinator.gitStage(activePcId!!, project.id)
                                .onSuccess { coordinator.showToast(it); reloadDiff() }
                                .onFailure { coordinator.showToast(it.message ?: strings.genericError) }
                        }
                    }
                    SmallGitBtn(strings.gitCommitBtn) { showCommitDialog = true }
                    SmallGitBtn(strings.gitPullBtn) {
                        scope.launch {
                            coordinator.gitPull(activePcId!!, project.id)
                                .onSuccess { coordinator.showToast(it.ifBlank { strings.pullDoneToast }); reloadDiff() }
                                .onFailure { coordinator.showToast(it.message ?: strings.pullErrorToast) }
                        }
                    }
                    SmallGitBtn(strings.gitPushBtn) { showPushConfirm = true }
                }
            }

            val files = diffResp?.files.orEmpty()
            val diffLines = remember(diffResp?.diff_text) {
                diffResp?.diff_text?.lines()?.mapIndexed { index, line ->
                    val kind = when {
                        line.startsWith("+") && !line.startsWith("+++") -> DiffLineKind.ADD
                        line.startsWith("-") && !line.startsWith("---") -> DiffLineKind.DEL
                        line.startsWith("@@") || line.startsWith("diff --git") -> DiffLineKind.HUNK
                        else -> DiffLineKind.CONTEXT
                    }
                    DiffLineItem(index = index, text = line.ifEmpty { " " }, kind = kind)
                }.orEmpty()
            }

            if (files.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        val allSel = selectedDiffFile == null
                        Text(
                            text = strings.allFilesChip,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (allSel) palette.onAccentContainer else palette.textPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (allSel) palette.accentContainer else palette.panelSurface)
                                .clickable { selectedDiffFile = null; reloadDiff(null) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    items(files) { f ->
                        val statusColor = when {
                            f.status.contains("A") || f.status.contains("?") -> palette.ok
                            f.status.contains("D") -> palette.danger
                            else -> palette.warn
                        }
                        val isSel = selectedDiffFile == f.path
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (isSel) palette.accentContainer else palette.panelSurface)
                                .clickable {
                                    selectedDiffFile = f.path
                                    reloadDiff(f.path)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(f.status, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = statusColor)
                            Text(
                                text = f.path,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (isSel) palette.onAccentContainer else palette.textPrimary,
                            )
                        }
                    }
                }
            }

            when {
                loading -> {
                    Text(strings.loadingDiff, color = palette.textMuted, modifier = Modifier.padding(16.dp))
                }
                errorMsg != null -> {
                    Text(errorMsg ?: "", color = palette.danger, modifier = Modifier.padding(16.dp))
                }
                diffLines.isEmpty() || diffResp?.diff_text.isNullOrBlank() -> {
                    Text(
                        text = strings.noUncommittedChanges,
                        color = palette.textMuted,
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                else -> {
                    val hScroll = rememberScrollState()
                    LazyColumn(
                        state = diffListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.codeBg)
                            .then(if (!wrapLines) Modifier.horizontalScroll(hScroll) else Modifier),
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        items(diffLines, key = { it.index }) { line ->
                            val bg = when (line.kind) {
                                DiffLineKind.ADD -> palette.diffAddBg
                                DiffLineKind.DEL -> palette.diffDelBg
                                DiffLineKind.HUNK -> palette.diffHunkBg
                                DiffLineKind.CONTEXT -> Color.Transparent
                            }
                            val fg = when (line.kind) {
                                DiffLineKind.ADD -> palette.diffAddText
                                DiffLineKind.DEL -> palette.diffDelText
                                DiffLineKind.HUNK -> palette.accent
                                DiffLineKind.CONTEXT -> palette.textPrimary
                            }
                            Text(
                                text = line.text,
                                fontFamily = FontFamily.Monospace,
                                fontSize = settings.codeFontSizeSp.sp,
                                color = fg,
                                softWrap = wrapLines,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(bg)
                                    .padding(horizontal = 10.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        } else {
            val viewFile = openedFile
            if (viewFile != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = viewFile.path,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallGitBtn(strings.askAiAboutFile) { onAskAboutFile(viewFile.path) }
                        SmallGitBtn(strings.closeAction) { openedFile = null }
                    }
                }
                val codeLines = remember(viewFile.content) { viewFile.content.lines() }
                val hScroll = rememberScrollState()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.codeBg)
                        .then(if (!wrapLines) Modifier.horizontalScroll(hScroll) else Modifier),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    itemsIndexed(codeLines, key = { idx, _ -> idx }) { idx, line ->
                        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 1.dp)) {
                            Text(
                                text = "${idx + 1}".padStart(4, ' ') + "  ",
                                fontFamily = FontFamily.Monospace,
                                fontSize = (settings.codeFontSizeSp - 1).coerceAtLeast(9).sp,
                                color = palette.textMuted,
                            )
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = settings.codeFontSizeSp.sp,
                                color = palette.textPrimary,
                                softWrap = wrapLines,
                            )
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = fileQuery,
                    onValueChange = { fileQuery = it },
                    placeholder = { Text(strings.searchFilesPlaceholder, fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
                val filteredFiles = remember(filesList, fileQuery) {
                    val q = fileQuery.trim().lowercase()
                    if (q.isEmpty()) filesList else filesList.filter { it.path.lowercase().contains(q) }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filteredFiles, key = { it.path }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.panelSurface)
                                .clickable {
                                    val pid = activePcId ?: return@clickable
                                    val projId = project?.id ?: return@clickable
                                    scope.launch {
                                        coordinator.fetchProjectFile(pid, projId, entry.path)
                                            .onSuccess { openedFile = it }
                                            .onFailure { coordinator.showToast(it.message ?: strings.cannotReadFileToast) }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Description, null, tint = palette.textMuted, modifier = Modifier.size(16.dp))
                            Text(
                                text = entry.path,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.5.sp,
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCommitDialog && activePcId != null && project != null) {
        var commitMsg by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCommitDialog = false },
            containerColor = palette.panelSurface,
            title = { Text(strings.gitCommitTitle(project.name), fontSize = 16.sp, color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = commitMsg,
                    onValueChange = { commitMsg = it },
                    label = { Text(strings.commitMessageLabel) },
                    minLines = 2,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                GravityPrimaryButton(
                    enabled = commitMsg.isNotBlank(),
                    onClick = {
                        val msg = commitMsg
                        showCommitDialog = false
                        scope.launch {
                            coordinator.gitCommit(activePcId!!, project.id, msg)
                                .onSuccess { coordinator.showToast(strings.commitSuccessToast); reloadDiff() }
                                .onFailure { coordinator.showToast(it.message ?: strings.commitErrorToast) }
                        }
                    },
                ) { Text("Commit", maxLines = 1, softWrap = false) }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { showCommitDialog = false }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }

    if (showPushConfirm && activePcId != null && project != null) {
        AlertDialog(
            onDismissRequest = { showPushConfirm = false },
            containerColor = palette.panelSurface,
            title = { Text(strings.gitPushConfirmTitle, fontSize = 16.sp, color = palette.textPrimary) },
            text = { Text(strings.gitPushConfirmBody(project.name), fontSize = 13.5.sp, color = palette.textSecondary) },
            confirmButton = {
                GravityPrimaryButton(
                    onClick = {
                        showPushConfirm = false
                        scope.launch {
                            coordinator.gitPush(activePcId!!, project.id)
                                .onSuccess { coordinator.showToast(it.ifBlank { strings.pushSuccessToast }) }
                                .onFailure { coordinator.showToast(it.message ?: strings.pushErrorToast) }
                        }
                    },
                ) { Text("Push", maxLines = 1, softWrap = false) }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { showPushConfirm = false }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }
}

@Composable
private fun SubTabPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = GravityTheme.colors
    Text(
        text = label,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (selected) palette.onAccentContainer else palette.textSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (selected) palette.accentContainer else palette.panelSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun SmallGitBtn(label: String, onClick: () -> Unit) {
    val palette = GravityTheme.colors
    Text(
        text = label,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = palette.textPrimary,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(palette.panelSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}
