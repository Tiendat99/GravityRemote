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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.CodeReviewSnapshotDto
import com.gravity.remote.data.model.DiffHunkDto
import com.gravity.remote.data.model.ProjectDiffResponse
import com.gravity.remote.data.model.ProjectFileResponse
import com.gravity.remote.data.model.ProjectTaskDto
import com.gravity.remote.data.model.RewindPreviewDto
import com.gravity.remote.data.model.RunTaskResponse
import com.gravity.remote.data.model.TimelineEntryDetailDto
import com.gravity.remote.data.model.TimelineIndexEntryDto
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.security.BiometricLockHelper
import com.gravity.remote.security.StepUpReason
import com.gravity.remote.ui.components.DesktopIdentityBadge
import com.gravity.remote.ui.components.GravityDangerButton
import com.gravity.remote.ui.components.GravityIconLoadingButton
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.GravityTonalButton
import com.gravity.remote.ui.components.InlineLoadingBanner
import com.gravity.remote.ui.components.parseAnsiAnnotatedString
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
    val context = LocalContext.current
    val activePcId by coordinator.activePcId.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val activeSessionKey by coordinator.activeSessionKey.collectAsState()
    val sessionStates by coordinator.sessionStates.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val projectFilesMap by coordinator.projectFiles.collectAsState()

    val pcState = activePcId?.let { pcStates[it] }
    val project = pcState?.projects?.firstOrNull { it.id == activeProjectId } ?: pcState?.projects?.firstOrNull()
    val activeWorktreeSession = activeSessionKey?.let { sessionStates[it] }
        ?.takeIf { it.projectId == project?.id && !it.worktreeBranch.isNullOrBlank() }
    var useWorktreeDiff by remember(activeWorktreeSession?.key) { mutableStateOf(activeWorktreeSession != null) }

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
    var gitBusyAction by remember { mutableStateOf<String?>(null) }
    var showBranchesDialog by remember { mutableStateOf(false) }
    var branchesList by remember { mutableStateOf<List<String>>(emptyList()) }
    var branchesLoading by remember { mutableStateOf(false) }
    var projectTasks by remember { mutableStateOf<List<ProjectTaskDto>>(emptyList()) }
    var showTimeMachine by remember { mutableStateOf(false) }
    var timelineEntries by remember { mutableStateOf<List<TimelineIndexEntryDto>>(emptyList()) }
    var timelineDetail by remember { mutableStateOf<TimelineEntryDetailDto?>(null) }
    var rewindPreview by remember { mutableStateOf<RewindPreviewDto?>(null) }
    var reviewSnapshot by remember { mutableStateOf<CodeReviewSnapshotDto?>(null) }
    var showReviewSheet by remember { mutableStateOf(false) }
    var showHunksSelector by remember { mutableStateOf(false) }
    var hunksList by remember { mutableStateOf<List<DiffHunkDto>>(emptyList()) }
    var selectedHunkIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pushErrorBanner by remember { mutableStateOf<String?>(null) }
    val terminalState by coordinator.taskTerminalState.collectAsState()

    val scope = rememberCoroutineScope()
    val diffListState = rememberLazyListState()
    val filesList = if (pcState != null && project != null) {
        projectFilesMap["${pcState.profile.id}:${project.id}"].orEmpty()
    } else emptyList()

    fun reloadDiff(file: String? = selectedDiffFile) {
        val pid = activePcId ?: return
        val projId = project?.id ?: return
        val wtSid = if (useWorktreeDiff) activeWorktreeSession?.key?.sessionId else null
        loading = true
        errorMsg = null
        scope.launch {
            val res = if (wtSid != null) {
                coordinator.fetchSessionDiff(pid, wtSid, file)
            } else {
                coordinator.fetchDiff(pid, projId, file)
            }
            loading = false
            res.onSuccess { diffResp = it }
                .onFailure { errorMsg = it.message }
        }
    }

    LaunchedEffect(activePcId, project?.id, useWorktreeDiff, activeWorktreeSession?.key?.sessionId) {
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
                    text = strings.branchLabel(diffResp?.branch?.ifBlank { project?.git_branch ?: "-" } ?: "-") + " ▾",
                    fontSize = 12.sp,
                    color = palette.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = activePcId != null && project != null) {
                            showBranchesDialog = true
                            branchesLoading = true
                            scope.launch {
                                coordinator.fetchGitBranches(activePcId!!, project!!.id)
                                    .onSuccess { branchesList = it.branches }
                                    .onFailure { coordinator.showToast(it.message ?: strings.genericError) }
                                branchesLoading = false
                            }
                        }
                        .padding(vertical = 2.dp),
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
                GravityIconLoadingButton(
                    loading = loading,
                    icon = Icons.Outlined.Refresh,
                    contentDescription = strings.refreshCd,
                    tint = palette.textPrimary,
                    onClick = { reloadDiff() },
                )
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
            if (activeWorktreeSession != null) {
                SubTabPill(
                    label = if (useWorktreeDiff) "⎇ Worktree" else (if (strings.isVietnamese) "Repo chính" else "Main"),
                    selected = useWorktreeDiff,
                ) {
                    useWorktreeDiff = !useWorktreeDiff
                    subTab = 0
                }
            }
            SubTabPill(if (strings.isVietnamese) "Tác vụ" else "Tasks", selected = subTab == 2) {
                subTab = 2
                if (activePcId != null && project != null) {
                    scope.launch {
                        coordinator.fetchProjectTasks(activePcId!!, project.id)
                            .onSuccess { projectTasks = it }
                    }
                }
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
                    SmallGitBtn(
                        label = strings.gitStageAll,
                        loading = gitBusyAction == "stage",
                        enabled = gitBusyAction == null,
                    ) {
                        gitBusyAction = "stage"
                        scope.launch {
                            try {
                                coordinator.gitStage(activePcId!!, project.id)
                                    .onSuccess { coordinator.showToast(it); reloadDiff() }
                                    .onFailure { coordinator.showToast(it.message ?: strings.genericError) }
                            } finally { gitBusyAction = null }
                        }
                    }
                    SmallGitBtn(
                        label = strings.gitCommitBtn,
                        loading = gitBusyAction == "commit",
                        enabled = gitBusyAction == null,
                    ) { showCommitDialog = true }
                    SmallGitBtn(
                        label = strings.gitPullBtn,
                        loading = gitBusyAction == "pull",
                        enabled = gitBusyAction == null,
                    ) {
                        gitBusyAction = "pull"
                        scope.launch {
                            try {
                                coordinator.gitPull(activePcId!!, project.id)
                                    .onSuccess { coordinator.showToast(it.ifBlank { strings.pullDoneToast }); reloadDiff() }
                                    .onFailure { coordinator.showToast(it.message ?: strings.pullErrorToast) }
                            } finally { gitBusyAction = null }
                        }
                    }
                    SmallGitBtn(
                        label = strings.gitPushBtn,
                        loading = gitBusyAction == "push",
                        enabled = gitBusyAction == null,
                    ) { showPushConfirm = true }
                    SmallGitBtn(
                        label = if (strings.isVietnamese) "Chọn Hunk" else "Hunks",
                        loading = gitBusyAction == "hunks",
                        enabled = gitBusyAction == null,
                    ) {
                        showHunksSelector = !showHunksSelector
                        if (showHunksSelector) {
                            scope.launch {
                                coordinator.fetchGitHunks(activePcId!!, project.id)
                                    .onSuccess { list ->
                                        hunksList = list
                                        selectedHunkIds = list.map { it.hunk_id }.toSet()
                                    }
                                    .onFailure { coordinator.showToast(it.message ?: strings.genericError) }
                            }
                        }
                    }
                    SmallGitBtn(
                        label = "Time Machine",
                        enabled = gitBusyAction == null,
                    ) {
                        showTimeMachine = true
                        scope.launch {
                            coordinator.fetchTimeline(activePcId!!, project.id, activeSessionKey?.sessionId)
                                .onSuccess { timelineEntries = it }
                        }
                    }
                }

                // Guided Code Review FindingsBar + Branch-Safety Guard
                val activeReview = reviewSnapshot ?: activeWorktreeSession?.codeReview
                val currentBranch = diffResp?.branch?.ifBlank { project.git_branch } ?: project.git_branch
                FindingsBar(
                    findings = activeReview?.findings.orEmpty(),
                    branchSafetyWarning = BranchSafetyGuard.evaluate(currentBranch, activeReview?.branch),
                    onStartReview = {
                        scope.launch {
                            coordinator.startProjectReview(activePcId!!, project.id, activeSessionKey?.sessionId)
                                .onSuccess {
                                    reviewSnapshot = it
                                    showReviewSheet = true
                                }
                                .onFailure { coordinator.showToast(it.message ?: strings.genericError) }
                        }
                    },
                    onOpenSheet = { showReviewSheet = true },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )

                // Push Failure 1-Tap Recovery Bar (EC-91)
                if (!pushErrorBanner.isNullOrBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.danger.copy(alpha = 0.14f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(text = pushErrorBanner!!, fontSize = 11.5.sp, color = palette.danger)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "pull_and_push" to "Pull & Push",
                                "switch_https" to "Switch HTTPS",
                                "open_draft_pr" to "Draft PR",
                            ).forEach { (act, lbl) ->
                                SmallGitBtn(label = lbl) {
                                    scope.launch {
                                        coordinator.recoverGitPush(activePcId!!, project.id, act)
                                            .onSuccess { res ->
                                                coordinator.showToast(res.output.ifBlank { act })
                                                if (res.ok) {
                                                    pushErrorBanner = null
                                                    reloadDiff()
                                                }
                                            }
                                            .onFailure { coordinator.showToast(it.message ?: strings.genericError) }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showHunksSelector && hunksList.isNotEmpty()) {
                    var partialMsg by remember { mutableStateOf("") }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.panelSurface)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (strings.isVietnamese) "Commit từng phần bằng Scratch Index (${selectedHunkIds.size}/${hunksList.size})"
                            else "Partial Hunk Commit via Scratch Index (${selectedHunkIds.size}/${hunksList.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                        )
                        hunksList.take(8).forEach { h ->
                            val checked = selectedHunkIds.contains(h.hunk_id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.panelElevated)
                                    .clickable {
                                        selectedHunkIds = if (checked) selectedHunkIds - h.hunk_id else selectedHunkIds + h.hunk_id
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (checked) "[✓]" else "[ ]", fontFamily = FontFamily.Monospace, color = palette.accent)
                                Text("${h.file} ${h.header}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = partialMsg,
                                onValueChange = { partialMsg = it },
                                singleLine = true,
                                placeholder = { Text("Commit message...", fontSize = 12.sp) },
                                colors = GravityTheme.textFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                            GravityPrimaryButton(
                                enabled = selectedHunkIds.isNotEmpty() && partialMsg.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        coordinator.partialHunkCommit(
                                            activePcId!!,
                                            project.id,
                                            selectedHunkIds.toList(),
                                            partialMsg,
                                        ).onSuccess {
                                            coordinator.showToast(it.message)
                                            partialMsg = ""
                                            showHunksSelector = false
                                            reloadDiff()
                                        }.onFailure { err ->
                                            coordinator.showToast(err.message ?: strings.genericError)
                                        }
                                    }
                                },
                            ) { Text("Commit", maxLines = 1, softWrap = false) }
                        }
                    }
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
                    InlineLoadingBanner(
                        text = strings.loadingDiff,
                        modifier = Modifier.padding(16.dp),
                    )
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
        } else if (subTab == 1) {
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
        } else if (subTab == 2 && activePcId != null && project != null) {
        val term = terminalState
        val isTaskRunning = term?.isRunning == true
        val termVScroll = rememberScrollState()
        val termHScroll = rememberScrollState()
        LaunchedEffect(term?.output?.length) {
            if (term != null && term.isRunning) {
                termVScroll.animateScrollTo(termVScroll.maxValue)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                projectTasks.forEach { task ->
                    GravityTonalButton(
                        loading = isTaskRunning && term?.taskId == task.id,
                        enabled = !isTaskRunning,
                        onClick = {
                            coordinator.startProjectTaskStream(activePcId!!, project.id, task)
                        },
                    ) {
                        Text(task.label, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                    }
                }
                if (isTaskRunning) {
                    GravityDangerButton(
                        onClick = { coordinator.stopProjectTaskStream() },
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = "Ctrl+C", modifier = Modifier.size(15.dp))
                        Text(
                            text = if (strings.isVietnamese) "Dừng (Ctrl+C)" else "Stop (Ctrl+C)",
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            if (isTaskRunning) {
                InlineLoadingBanner(
                    if (strings.isVietnamese) "Đang stream log: ${term?.command?.ifBlank { term.taskLabel }}"
                    else "Streaming: ${term?.command?.ifBlank { term.taskLabel }}",
                )
            }
            if (term != null) {
                val ansiRendered = remember(term.output, palette.isDark, palette.textPrimary) {
                    parseAnsiAnnotatedString(
                        raw = term.output.ifBlank { if (term.isRunning) "" else "(no output)" },
                        isDark = palette.isDark,
                        defaultColor = palette.textPrimary,
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.codeBg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val statusLine = when {
                        term.isRunning -> "$ ${term.command.ifBlank { term.taskId }} · LIVE"
                        term.cancelled -> "${term.taskId} · ${if (strings.isVietnamese) "Đã dừng (Ctrl+C)" else "Stopped (Ctrl+C)"} · ${term.durationMs}ms"
                        term.error != null -> "${term.taskId} · ${term.error}"
                        else -> "${term.taskId} · exit ${term.exitCode ?: 0} · ${term.durationMs}ms"
                    }
                    Text(
                        text = statusLine,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            term.isRunning -> palette.accent
                            term.cancelled -> palette.warn
                            term.success -> palette.ok
                            else -> palette.danger
                        },
                    )
                    Text(
                        text = ansiRendered,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(termVScroll)
                            .horizontalScroll(termHScroll),
                    )
                }
            }
        }
    }
    }

    if (showBranchesDialog && activePcId != null && project != null) {
        AlertDialog(
            onDismissRequest = { showBranchesDialog = false },
            containerColor = palette.panelSurface,
            title = { Text(if (strings.isVietnamese) "Chuyển nhánh Git" else "Switch Git Branch", fontSize = 16.sp, color = palette.textPrimary) },
            text = {
                if (branchesLoading) {
                    InlineLoadingBanner(if (strings.isVietnamese) "Đang tải danh sách nhánh..." else "Loading branches...")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        branchesList.forEach { br ->
                            Text(
                                text = br,
                                fontSize = 13.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.panelElevated)
                                    .clickable {
                                        showBranchesDialog = false
                                        scope.launch {
                                            coordinator.gitCheckout(activePcId!!, project.id, br)
                                                .onSuccess { coordinator.showToast(it); reloadDiff() }
                                                .onFailure { coordinator.showToast(it.message ?: strings.genericError) }
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                GravityOutlinedButton(onClick = { showBranchesDialog = false }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }

    if (showCommitDialog && activePcId != null && project != null) {
        var commitMsg by remember { mutableStateOf("") }
        var suggesting by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showCommitDialog = false },
            containerColor = palette.panelSurface,
            title = { Text(strings.gitCommitTitle(project.name), fontSize = 16.sp, color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = commitMsg,
                        onValueChange = { commitMsg = it },
                        label = { Text(strings.commitMessageLabel) },
                        minLines = 2,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    GravityTonalButton(
                        loading = suggesting,
                        onClick = {
                            suggesting = true
                            scope.launch {
                                try {
                                    coordinator.suggestCommitMessage(activePcId!!, project.id)
                                        .onSuccess { commitMsg = it }
                                } finally { suggesting = false }
                            }
                        },
                    ) {
                        Text(if (strings.isVietnamese) "✨ Gợi ý nội dung Commit" else "✨ Suggest Commit Message", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                GravityPrimaryButton(
                    enabled = commitMsg.isNotBlank() && gitBusyAction == null,
                    loading = gitBusyAction == "commit",
                    onClick = {
                        val msg = commitMsg
                        showCommitDialog = false
                        gitBusyAction = "commit"
                        scope.launch {
                            try {
                                coordinator.gitCommit(activePcId!!, project.id, msg)
                                    .onSuccess { coordinator.showToast(strings.commitSuccessToast); reloadDiff() }
                                    .onFailure { coordinator.showToast(it.message ?: strings.commitErrorToast) }
                            } finally { gitBusyAction = null }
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

    if (showTimeMachine && activePcId != null && project != null) {
        val sessId = activeSessionKey?.sessionId ?: "manual_rewind"
        TimeMachineSheet(
            entries = timelineEntries,
            selectedDetail = timelineDetail,
            rewindPreview = rewindPreview,
            isVietnamese = strings.isVietnamese,
            onSelectEntry = { eid ->
                scope.launch {
                    coordinator.fetchTimelineEntry(activePcId!!, project.id, eid)
                        .onSuccess { timelineDetail = it }
                }
            },
            onPreviewRewind = { eid, tier ->
                scope.launch {
                    coordinator.previewSessionRewind(activePcId!!, sessId, project.id, eid, tier)
                        .onSuccess { rewindPreview = it }
                }
            },
            onExecuteRewind = { eid, tier, force ->
                scope.launch {
                    coordinator.executeSessionRewind(activePcId!!, sessId, project.id, eid, tier, force)
                        .onSuccess { res ->
                            coordinator.showToast(res.message)
                            showTimeMachine = false
                            reloadDiff()
                        }
                        .onFailure { err ->
                            coordinator.showToast(err.message ?: strings.genericError)
                        }
                }
            },
            onDismiss = { showTimeMachine = false },
        )
    }

    if (showReviewSheet && project != null) {
        val curBranch = diffResp?.branch?.ifBlank { project.git_branch } ?: project.git_branch
        val activeReview = reviewSnapshot ?: activeWorktreeSession?.codeReview
        CodeReviewSheet(
            review = activeReview,
            currentBranch = curBranch,
            isVietnamese = strings.isVietnamese,
            onApplyFix = { finding ->
                val pcId = activePcId ?: return@CodeReviewSheet
                coordinator.sendPrompt(
                    pcId = pcId,
                    projectId = project.id,
                    rawText = "Fix code review finding '${finding.title}' in ${finding.file}:${finding.line_start}. ${finding.suggested_fix}",
                    selectedModel = null,
                    selectedMode = com.gravity.remote.data.model.AgentMode.DEFAULT,
                )
                coordinator.showToast("Fixing: ${finding.title}")
            },
            onDismiss = { showReviewSheet = false },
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
                    loading = gitBusyAction == "push",
                    onClick = {
                        BiometricLockHelper.authenticateStepUp(
                            context = context,
                            reason = StepUpReason.GIT_PUSH,
                            isVietnamese = strings.isVietnamese,
                            detailHint = project.name,
                            onApproved = {
                                showPushConfirm = false
                                gitBusyAction = "push"
                                scope.launch {
                                    try {
                                        coordinator.gitPush(activePcId!!, project.id)
                                            .onSuccess {
                                                pushErrorBanner = null
                                                coordinator.showToast(it.ifBlank { strings.pushSuccessToast })
                                            }
                                            .onFailure { err ->
                                                pushErrorBanner = err.message ?: strings.pushErrorToast
                                                coordinator.showToast(pushErrorBanner!!)
                                            }
                                    } finally { gitBusyAction = null }
                                }
                            },
                            onCancelled = {
                                showPushConfirm = false
                            },
                        )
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
private fun SmallGitBtn(
    label: String,
    loading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(palette.panelSurface)
            .clickable(enabled = enabled && !loading, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 2.dp,
                color = palette.accent,
            )
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled && !loading) palette.textPrimary else palette.textMuted,
            maxLines = 1,
            softWrap = false,
        )
    }
}
