package com.gravity.remote.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Subject
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.R
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.AppSettings
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.FileTreeEntryDto
import com.gravity.remote.data.model.ProjectCapabilitiesResponse
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.PromptImageAttachment
import com.gravity.remote.data.model.WorktreeFactsResponse
import com.gravity.remote.data.model.WorktreeMergeResponse
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.data.remote.PairV2UiState
import com.gravity.remote.data.remote.PcRuntimeState
import com.gravity.remote.data.remote.QuotaFailoverResolver
import com.gravity.remote.data.remote.SessionKey
import com.gravity.remote.data.remote.SessionLiveState
import com.gravity.remote.data.remote.SmartStartupNotice
import com.gravity.remote.data.remote.WsConnectionState
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.ui.components.ApprovalBannerCard
import com.gravity.remote.ui.components.FilePreviewBottomSheet
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.GravityTonalButton
import com.gravity.remote.ui.components.InlineLoadingBanner
import com.gravity.remote.ui.components.InteractiveChoiceCard
import com.gravity.remote.ui.components.LivePlanChecklistCard
import com.gravity.remote.ui.components.MarkdownCodeView
import com.gravity.remote.ui.components.PairV2ProgressDialog
import com.gravity.remote.ui.components.ParsedFileLink
import com.gravity.remote.ui.components.PcAvatarIcon
import com.gravity.remote.ui.components.QrScannerDialog
import com.gravity.remote.ui.components.RemoteAuthImage
import com.gravity.remote.ui.components.ResourceCardView
import com.gravity.remote.ui.components.SessionControlSheet
import com.gravity.remote.ui.components.TransportModeBadge
import com.gravity.remote.ui.components.extractBracketedChoices
import com.gravity.remote.ui.components.extractQuickReplySuggestions
import com.gravity.remote.ui.components.formatTurnStats
import com.gravity.remote.ui.components.parseFileLinkUri
import com.gravity.remote.ui.components.stripMarkdownToPlainText
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.util.UUID


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    coordinator: MultiPcCoordinator,
    onOpenDrawer: () -> Unit,
    onOpenDiff: () -> Unit,
    onJumpToPcs: () -> Unit,
    onOpenProjectManager: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val activePcId by coordinator.activePcId.collectAsState()
    val activeProviderId by coordinator.activeProviderId.collectAsState()
    val smartStartupNotice by coordinator.smartStartupNotice.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val activeSessionKey by coordinator.activeSessionKey.collectAsState()
    val pcStateValue by coordinator.activePcFlow.collectAsState()
    val activeSessionValue by coordinator.activeSessionFlow.collectAsState()
    val pcState = pcStateValue
    val activeSession = activeSessionValue
    val useWorktreeForNew by coordinator.useWorktreeForNewSession.collectAsState()
    val carryChangesForNew by coordinator.carryChangesForNewSession.collectAsState()

    var showWorktreeMergeDialog by remember { mutableStateOf(false) }
    var mergeDryRunResp by remember { mutableStateOf<WorktreeMergeResponse?>(null) }
    var mergeBusy by remember { mutableStateOf(false) }
    var mergeError by remember { mutableStateOf<String?>(null) }

    var showWorktreeDeleteDialog by remember { mutableStateOf(false) }
    var deleteFactsResp by remember { mutableStateOf<WorktreeFactsResponse?>(null) }
    var deleteFactsLoading by remember { mutableStateOf(false) }
    var deleteWorktreeBusy by remember { mutableStateOf(false) }
    val settings by coordinator.settings.collectAsState()
    val busyActions by coordinator.busyActions.collectAsState()
    val pendingVoiceLaunchNonce by coordinator.pendingVoiceLaunchNonce.collectAsState()
    val pendingAlerts by coordinator.pendingApprovals.collectAsState()
    val projectFilesMap by coordinator.projectFiles.collectAsState()
    val projectCapsMap by coordinator.projectCapabilities.collectAsState()
    val pairV2State by coordinator.pairV2State.collectAsState()
    val projectTerminals by coordinator.projectTerminals.collectAsState()
    val conversations by coordinator.conversations.collectAsState()
    val activeConversationId by coordinator.activeConversationId.collectAsState()
    val lastConversationPointer = remember(activeConversationId, conversations) {
        activeConversationId?.takeIf { it.isNotBlank() }?.let { cid ->
            conversations.firstOrNull { it.id == cid }?.title?.takeIf { it.isNotBlank() } ?: cid
        }
    }

    val activeProject = pcState?.projects?.firstOrNull { it.id == activeProjectId }
        ?: pcState?.projects?.firstOrNull()

    var selectedModel by remember(activePcId, activeProject?.id, activeSessionKey) {
        mutableStateOf(
            coordinator.resolvePreferredModelForScope(activePcId.orEmpty(), activeProject?.id)
                .ifBlank { "gemini-4-hydrogen-high" }
        )
    }
    LaunchedEffect(activeSession?.model) {
        val srvModel = activeSession?.model?.takeIf { it.isNotBlank() }
        if (srvModel != null) {
            selectedModel = srvModel
        }
    }
    var selectedMode by remember(activePcId, activeProject?.id, activeSessionKey) {
        mutableStateOf(
            coordinator.resolvePreferredModeForScope(activePcId.orEmpty(), activeProject?.id)
        )
    }
    LaunchedEffect(activeSession?.mode) {
        val srvMode = activeSession?.mode?.takeIf { it.isNotBlank() }
        if (srvMode != null) {
            selectedMode = AgentMode.fromCli(srvMode)
        }
    }

    var pendingDraftText by remember { mutableStateOf<String?>(null) }
    var showSmartRunSheet by remember { mutableStateOf(false) }
    var showArenaSheet by remember { mutableStateOf(false) }
    var showFileExplorerSheet by remember { mutableStateOf(false) }
    var showMcpStudioSheet by remember { mutableStateOf(false) }
    var showControlSheet by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var isPairingQr by remember { mutableStateOf(false) }
    var inspectedActivity by remember { mutableStateOf<DisplayChatRow.ActivityGroup?>(null) }
    var showInChatSearch by remember { mutableStateOf(false) }
    var inChatQuery by remember(activeSessionKey) { mutableStateOf("") }
    var editingPromptText by remember { mutableStateOf<String?>(null) }
    var sideChatAnchor by remember { mutableStateOf<String?>(null) }
    var forkTurnIndex by remember { mutableStateOf<Int?>(null) }
    var planExpanded by remember(activeSessionKey) { mutableStateOf(false) }
    var steerInput by remember { mutableStateOf("") }
    var showSteerInput by remember { mutableStateOf(false) }

    LaunchedEffect(activeSession?.unsentPromptRestore) {
        val restored = activeSession?.unsentPromptRestore
        val key = activeSessionKey
        if (!restored.isNullOrBlank() && key != null) {
            pendingDraftText = restored
            coordinator.consumeUnsentPromptRestore(key)
        }
    }

    // File Preview Sheet state for clickable file:/// links (EC-22)
    var previewFileLink by remember { mutableStateOf<ParsedFileLink?>(null) }
    var previewFileContent by remember { mutableStateOf<String?>(null) }
    var previewFileLoading by remember { mutableStateOf(false) }
    var previewFileError by remember { mutableStateOf<String?>(null) }

    val openFileLink: (ParsedFileLink) -> Unit = { parsed ->
        previewFileLink = parsed
        previewFileContent = null
        previewFileError = null
        val pc = pcState
        val proj = activeProject
        if (pc == null || proj == null) {
            previewFileError = "Chưa chọn máy tính / dự án."
        } else {
            previewFileLoading = true
            scope.launch {
                val projPathNorm = proj.path.replace('\\', '/').trimEnd('/')
                val relPath = if (parsed.path.startsWith(projPathNorm, ignoreCase = true)) {
                    parsed.path.substring(projPathNorm.length).trimStart('/')
                } else {
                    parsed.path.substringAfterLast("${proj.name}/", parsed.path.trimStart('/'))
                }
                val res = coordinator.fetchProjectFile(pc.profile.id, proj.id, relPath)
                previewFileLoading = false
                res.onSuccess { resp ->
                    previewFileContent = if (resp.is_binary) "[Binary file (${resp.size_bytes} bytes)]" else resp.content
                }.onFailure { err ->
                    previewFileError = err.message ?: "Không đọc được tệp"
                }
            }
        }
    }

    val listState = rememberLazyListState()
    val cacheKey = if (pcState != null && activeProject != null) "${pcState.profile.id}:${activeProject.id}" else ""
    val draftScopeKey = "${activePcId.orEmpty()}:${activeProject?.id.orEmpty()}:${activeSessionKey?.sessionId.orEmpty()}"
    val projectFiles = projectFilesMap[cacheKey].orEmpty()
    val projectCaps = projectCapsMap[cacheKey]

    val rawItems = activeSession?.chatItems.orEmpty()
    val displayRows = remember(rawItems) { collapseChatDisplayItems(rawItems) }
    val searchMatchIndices = remember(displayRows, inChatQuery) {
        findMatchingDisplayRowIndices(displayRows, inChatQuery)
    }
    var activeMatchCursor by remember(inChatQuery, searchMatchIndices.size) { mutableIntStateOf(0) }
    val focusedMatchRowIdx = searchMatchIndices.getOrNull(activeMatchCursor)
    val matchIndexSet = remember(searchMatchIndices) { searchMatchIndices.toSet() }
    var actionSheetMessage by remember { mutableStateOf<Triple<Boolean, String, String>?>(null) } // (isUser, text, itemId)
    var selectTextPayload by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(focusedMatchRowIdx) {
        if (focusedMatchRowIdx != null && inChatQuery.isNotBlank()) {
            listState.animateScrollToItem(focusedMatchRowIdx)
        }
    }

    var showToolsOverflowSheet by remember { mutableStateOf(false) }

    val quickReplies = remember(rawItems, activeSession?.isRunning, settings.quickReplySuggestionsEnabled) {
        if (!settings.quickReplySuggestionsEnabled || activeSession?.isRunning == true) emptyList()
        else {
            val hasOpenChoice = rawItems.takeLast(2).any {
                it is ChatItem.ChoicePrompt && it.submittedSummary.isNullOrBlank()
            }
            if (hasOpenChoice) emptyList()
            else {
                val lastAssistant = rawItems.lastOrNull() as? ChatItem.AssistantMessage
                if (lastAssistant != null && !lastAssistant.isStreaming) {
                    if (extractBracketedChoices(lastAssistant.text).isNotEmpty()) emptyList()
                    else extractQuickReplySuggestions(lastAssistant.text)
                } else emptyList()
            }
        }
    }

    val showWaitingIndicator = activeSession?.isRunning == true &&
        ((displayRows.lastOrNull() as? DisplayChatRow.SingleItem)?.item is ChatItem.UserMessage)
    val hasOlderBanner = activeSession?.hasOlderMessages == true
    // Index of the dedicated 1.dp "bottom_anchor" item at the tail of LazyColumn (BUG-08 / EC-34)
    val bottomAnchorIndex = (if (hasOlderBanner) 1 else 0) + displayRows.size + (if (showWaitingIndicator) 1 else 0)

    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
                lastVisible.index >= total - 1 &&
                    (lastVisible.offset + lastVisible.size) <= info.viewportEndOffset + 48
            }
        }
    }
    var userPinnedBottom by remember(activeSessionKey) { mutableStateOf(true) }
    val autoScrollNestedConnection = remember(activeSessionKey) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Dragging finger downward scrolls content upward to read earlier messages -> unpin immediately
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    userPinnedBottom = false
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(listState.isScrollInProgress, isAtBottom) {
        if (!listState.isScrollInProgress && isAtBottom) {
            userPinnedBottom = true
        }
    }
    LaunchedEffect(displayRows.size, showWaitingIndicator, activeSessionKey) {
        val lastIsUser = (displayRows.lastOrNull() as? DisplayChatRow.SingleItem)?.item is ChatItem.UserMessage
        if (displayRows.isNotEmpty() && (userPinnedBottom || lastIsUser)) {
            listState.scrollToItem(bottomAnchorIndex)
        }
    }
    val streamingTailLen = (displayRows.lastOrNull() as? DisplayChatRow.SingleItem)
        ?.let { (it.item as? ChatItem.AssistantMessage)?.text?.length }
    LaunchedEffect(streamingTailLen) {
        if (displayRows.isNotEmpty() && userPinnedBottom) {
            listState.scrollToItem(bottomAnchorIndex)
        }
    }

    val modelDisplayName = pcState?.models?.firstOrNull { it.id == selectedModel }?.name
        ?.ifBlank { selectedModel }
        ?: selectedModel

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas)
            .imePadding(),
    ) {
        WorkspaceTopBar(
            pcState = pcState,
            activeProject = activeProject,
            activeSession = activeSession,
            modelDisplayName = modelDisplayName,
            pendingAlertsCount = pendingAlerts.size,
            hasWorkspaceSheetTools = rawItems.isNotEmpty() || pcState != null,
            showInChatSearch = showInChatSearch,
            isEmptyHero = displayRows.isEmpty(),
            onOpenDrawer = onOpenDrawer,
            onControlOrPcClick = {
                if (pcState != null) showControlSheet = true
                else onJumpToPcs()
            },
            onNewChat = { coordinator.startNewChat() },
            onOpenToolsSheet = { showToolsOverflowSheet = true },
        )

        WorkspaceStatusBanners(
            coordinator = coordinator,
            pcState = pcState,
            activeSession = activeSession,
            activeSessionKey = activeSessionKey,
            smartStartupNotice = smartStartupNotice,
            showInChatSearch = showInChatSearch,
            inChatQuery = inChatQuery,
            onInChatQueryChange = { inChatQuery = it },
            searchMatchCount = searchMatchIndices.size,
            activeMatchCursor = activeMatchCursor,
            onPrevMatch = {
                if (searchMatchIndices.isNotEmpty()) {
                    activeMatchCursor = (activeMatchCursor - 1 + searchMatchIndices.size) % searchMatchIndices.size
                }
            },
            onNextMatch = {
                if (searchMatchIndices.isNotEmpty()) {
                    activeMatchCursor = (activeMatchCursor + 1) % searchMatchIndices.size
                }
            },
            onCloseSearch = { showInChatSearch = false; inChatQuery = "" },
            onExportMarkdown = {
                activeSessionKey?.let { key ->
                    val md = coordinator.exportConversationMarkdown(key)
                    if (md.isNotBlank()) {
                        clipboard.setText(AnnotatedString(md))
                        coordinator.showToast(if (strings.isVietnamese) "Đã chép bản xuất Markdown (.md)" else "Exported Markdown copied")
                    }
                }
            },
            planExpanded = planExpanded,
            onTogglePlanExpanded = { planExpanded = !planExpanded },
            isPairingQr = isPairingQr,
        )

        // Chat Stream or Hero Empty State
        if (displayRows.isEmpty()) {
            EmptyNewChatHero(
                pcState = pcState,
                activeProjectName = activeProject?.name,
                activeBranch = activeProject?.git_branch,
                onScanQr = { showQrScanner = true },
                onOpenPcs = onJumpToPcs,
                onOpenProjectOrControl = {
                    if (onOpenProjectManager != null) onOpenProjectManager()
                    else showControlSheet = true
                },
                onWakePc = { pcState?.let { coordinator.wakePc(it.profile.id) } },
                onStarterPrompt = { text ->
                    if (pcState != null && activeProject != null) {
                        coordinator.sendPrompt(
                            pcId = pcState.profile.id,
                            projectId = activeProject.id,
                            rawText = text,
                            selectedModel = selectedModel,
                            selectedMode = selectedMode,
                        )
                    } else {
                        pendingDraftText = text
                    }
                },
                onOpenSmartRun = { showSmartRunSheet = true },
                onOpenDiff = onOpenDiff,
                onOpenFiles = { showFileExplorerSheet = true },
                onOpenArena = { showArenaSheet = true },
                lastConversationPointer = lastConversationPointer,
                onRetryPc = { pcState?.let { coordinator.refreshPcStatus(it.profile.id) } },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            WorkspaceChatFeed(
                coordinator = coordinator,
                listState = listState,
                displayRows = displayRows,
                rawItems = rawItems,
                pcState = pcState,
                activeProject = activeProject,
                activeSession = activeSession,
                activeSessionKey = activeSessionKey,
                settings = settings,
                selectedModel = selectedModel,
                selectedMode = selectedMode,
                inChatQuery = inChatQuery,
                matchIndexSet = matchIndexSet,
                focusedMatchRowIdx = focusedMatchRowIdx,
                autoScrollNestedConnection = autoScrollNestedConnection,
                isAtBottom = isAtBottom,
                showWaitingIndicator = showWaitingIndicator,
                bottomAnchorIndex = bottomAnchorIndex,
                onScrollToBottom = {
                    userPinnedBottom = true
                    scope.launch { listState.animateScrollToItem(bottomAnchorIndex) }
                },
                onInspectActivity = { inspectedActivity = it },
                onOpenFileLink = openFileLink,
                onEditUserMessage = { editingPromptText = it },
                onOpenMessageActions = { isUser, text, itemId ->
                    actionSheetMessage = Triple(isUser, text, itemId)
                },
                onAskAside = { snippet ->
                    sideChatAnchor = snippet
                    activeSessionKey?.let { coordinator.loadAsides(it) }
                },
                onBreakDown = { snippet ->
                    sideChatAnchor = snippet
                    activeSessionKey?.let { key ->
                        coordinator.sendAsideQuery(
                            key = key,
                            question = if (strings.isVietnamese) "Chia nhỏ thành từng bước dễ hiểu" else "Break down step by step",
                            anchorSnippet = snippet,
                            simpleMode = true,
                            breakDown = true,
                        )
                    }
                },
                onForkTurn = { forkTurnIndex = it },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }

        WorkspacePreComposerOverlays(
            coordinator = coordinator,
            pcState = pcState,
            activeProject = activeProject,
            activeSession = activeSession,
            activeSessionKey = activeSessionKey,
            selectedModel = selectedModel,
            selectedMode = selectedMode,
            quickReplies = quickReplies,
            steerInput = steerInput,
            onSteerInputChange = { steerInput = it },
            showSteerInput = showSteerInput,
            onToggleSteerInput = { showSteerInput = !showSteerInput },
            onHideSteerInput = { showSteerInput = false },
        )

        WorkspaceComposer(
            pcState = pcState,
            activeProject = activeProject,
            selectedMode = selectedMode,
            isRunning = activeSession?.isRunning == true,
            contextUsed = activeSession?.contextUsed,
            contextSize = activeSession?.contextSize,
            burnForecast = activeSession?.burnForecast,
            projectFiles = projectFiles,
            projectCaps = projectCaps,
            settings = settings,
            draftScopeKey = draftScopeKey,
            initialDraft = remember(draftScopeKey) { coordinator.getComposerDraft(draftScopeKey) },
            onDraftChanged = { coordinator.saveComposerDraft(draftScopeKey, it) },
            pendingDraftText = pendingDraftText,
            onConsumePendingDraft = { pendingDraftText = null },
            pendingVoiceLaunchNonce = pendingVoiceLaunchNonce,
            onConsumeVoiceLaunch = { coordinator.consumeVoiceLaunch() },
            onOpenControlSheet = { showControlSheet = true },
            onCancelTurn = { activeSession?.let { coordinator.cancelActiveTurn(it.key) } },
            onToast = { coordinator.showToast(it) },
            onSend = { msg, imgs ->
                val proj = activeProject ?: return@WorkspaceComposer
                val pc = pcState ?: return@WorkspaceComposer
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                coordinator.saveComposerDraft(draftScopeKey, "")
                coordinator.sendPrompt(
                    pcId = pc.profile.id,
                    projectId = proj.id,
                    rawText = msg,
                    selectedModel = selectedModel,
                    selectedMode = selectedMode,
                    images = imgs,
                )
            },
            projectTerminals = projectTerminals,
            siblingConversations = conversations.filter { it.projectId == activeProject?.id },
            onFetchTerminalSnippet = { tid, cb ->
                pcState?.profile?.id?.let { pcId -> coordinator.fetchTerminalSnippet(pcId, tid, cb) }
            },
        )
    }

    WorkspaceMessageModals(
        coordinator = coordinator,
        pcState = pcState,
        activeProject = activeProject,
        activeSession = activeSession,
        activeSessionKey = activeSessionKey,
        rawItems = rawItems,
        selectedModel = selectedModel,
        selectedMode = selectedMode,
        inspectedActivity = inspectedActivity,
        onDismissActivity = { inspectedActivity = null },
        actionSheetMessage = actionSheetMessage,
        onDismissActionSheet = { actionSheetMessage = null },
        selectTextPayload = selectTextPayload,
        onSelectTextPayload = { selectTextPayload = it },
        onDismissSelectText = { selectTextPayload = null },
        showToolsOverflowSheet = showToolsOverflowSheet,
        onDismissToolsOverflow = { showToolsOverflowSheet = false },
        showInChatSearch = showInChatSearch,
        onToggleInChatSearch = {
            showInChatSearch = !showInChatSearch
            if (!showInChatSearch) inChatQuery = ""
        },
        onOpenDiff = onOpenDiff,
        onOpenSmartRun = { showSmartRunSheet = true },
        onOpenArena = { showArenaSheet = true },
        onOpenFiles = { showFileExplorerSheet = true },
        onOpenMcpStudio = { showMcpStudioSheet = true },
        onEditPrompt = { editingPromptText = it },
        onPendingDraft = { pendingDraftText = it },
        onSideChatAnchor = { sideChatAnchor = it },
        onForkTurn = { forkTurnIndex = it },
        onOpenFileLink = openFileLink,
    )

    WorkspaceControlAndWorktreeModals(
        coordinator = coordinator,
        pcState = pcState,
        activeProject = activeProject,
        activeSession = activeSession,
        activeSessionKey = activeSessionKey,
        activeProviderId = activeProviderId,
        selectedModel = selectedModel,
        onSelectModelLocal = { selectedModel = it },
        selectedMode = selectedMode,
        onSelectModeLocal = { selectedMode = it },
        settings = settings,
        busyActions = busyActions,
        useWorktreeForNew = useWorktreeForNew,
        carryChangesForNew = carryChangesForNew,
        showControlSheet = showControlSheet,
        onDismissControlSheet = { showControlSheet = false },
        onOpenProjectManager = onOpenProjectManager,
        showWorktreeMergeDialog = showWorktreeMergeDialog,
        onShowWorktreeMergeChange = { showWorktreeMergeDialog = it },
        mergeDryRunResp = mergeDryRunResp,
        onMergeDryRunRespChange = { mergeDryRunResp = it },
        mergeBusy = mergeBusy,
        onMergeBusyChange = { mergeBusy = it },
        mergeError = mergeError,
        onMergeErrorChange = { mergeError = it },
        showWorktreeDeleteDialog = showWorktreeDeleteDialog,
        onShowWorktreeDeleteChange = { showWorktreeDeleteDialog = it },
        deleteFactsResp = deleteFactsResp,
        onDeleteFactsRespChange = { deleteFactsResp = it },
        deleteFactsLoading = deleteFactsLoading,
        onDeleteFactsLoadingChange = { deleteFactsLoading = it },
        deleteWorktreeBusy = deleteWorktreeBusy,
        onDeleteWorktreeBusyChange = { deleteWorktreeBusy = it },
    )

    WorkspaceSecondaryDialogs(
        coordinator = coordinator,
        pcState = pcState,
        activeProject = activeProject,
        activeSession = activeSession,
        selectedModel = selectedModel,
        selectedMode = selectedMode,
        showQrScanner = showQrScanner,
        onDismissQrScanner = { showQrScanner = false },
        onPairingQrChange = { isPairingQr = it },
        onJumpToPcs = onJumpToPcs,
        pairV2State = pairV2State,
        previewFileLink = previewFileLink,
        previewFileContent = previewFileContent,
        previewFileLoading = previewFileLoading,
        previewFileError = previewFileError,
        onDismissPreviewFile = { previewFileLink = null },
        editingPromptText = editingPromptText,
        onDismissEditingPrompt = { editingPromptText = null },
        onPendingDraft = { pendingDraftText = it },
        showSmartRunSheet = showSmartRunSheet,
        onDismissSmartRun = { showSmartRunSheet = false },
        sideChatAnchor = sideChatAnchor,
        onDismissSideChat = { sideChatAnchor = null },
        forkTurnIndex = forkTurnIndex,
        onDismissForkTurn = { forkTurnIndex = null },
    )

    if (showArenaSheet && pcState != null && activeProject != null) {
        ArenaSheet(
            coordinator = coordinator,
            pcId = pcState.profile.id,
            project = activeProject,
            providers = pcState.providers,
            onDismiss = { showArenaSheet = false },
        )
    }

    if (showFileExplorerSheet && pcState != null && activeProject != null) {
        FileExplorerSheet(
            coordinator = coordinator,
            pcId = pcState.profile.id,
            project = activeProject,
            onInsertReference = { relPath ->
                pendingDraftText = "__APPEND__:`$relPath` "
            },
            onDismiss = { showFileExplorerSheet = false },
        )
    }

    if (showMcpStudioSheet && pcState != null && activeProject != null) {
        McpStudioSheet(
            coordinator = coordinator,
            pcId = pcState.profile.id,
            project = activeProject,
            initialProviderId = activeProviderId,
            providers = pcState.providers,
            onDismiss = { showMcpStudioSheet = false },
        )
    }
}

@Composable
private fun WorkspaceTopBar(
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    activeSession: SessionLiveState?,
    modelDisplayName: String,
    pendingAlertsCount: Int,
    hasWorkspaceSheetTools: Boolean,
    showInChatSearch: Boolean,
    isEmptyHero: Boolean,
    onOpenDrawer: () -> Unit,
    onControlOrPcClick: () -> Unit,
    onNewChat: () -> Unit,
    onOpenToolsSheet: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            IconButton(onClick = onOpenDrawer) {
                Icon(Icons.Outlined.Menu, contentDescription = strings.openHistoryCd, tint = palette.textPrimary)
            }
            if (pendingAlertsCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 8.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(palette.warn),
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onControlOrPcClick)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = if (pcState != null) modelDisplayName else strings.viewChat,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val dotColor = when {
                    pcState == null -> palette.textMuted
                    activeSession?.wsState == WsConnectionState.ONLINE || pcState.isOnline -> palette.ok
                    activeSession?.wsState == WsConnectionState.RECONNECTING -> palette.warn
                    else -> palette.textMuted
                }
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                val sub = when {
                    pcState == null -> strings.tapToConnectPc
                    activeProject != null -> activeProject.name
                    else -> pcState.profile.displayName + if (pcState.isOnline) "" else " (${strings.statusOffline})"
                }
                Text(
                    text = sub,
                    fontSize = 11.5.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            activeSession?.worktreeBranch?.let { wtBranch ->
                Text(
                    text = "⎇ $wtBranch",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!isEmptyHero) {
                IconButton(onClick = onNewChat) {
                    Icon(Icons.Outlined.EditNote, contentDescription = strings.newChatCd, tint = palette.textPrimary)
                }
            }
            if (hasWorkspaceSheetTools) {
                Box {
                    IconButton(onClick = onOpenToolsSheet) {
                        Icon(
                            Icons.Outlined.MoreHoriz,
                            contentDescription = "Workspace tools",
                            tint = if (pcState?.focusMode == true || showInChatSearch) palette.accent else palette.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (activeProject?.dirty == true || pcState?.focusMode == true) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 9.dp, end = 9.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(palette.accent),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceStatusBanners(
    coordinator: MultiPcCoordinator,
    pcState: PcRuntimeState?,
    activeSession: SessionLiveState?,
    activeSessionKey: SessionKey?,
    smartStartupNotice: SmartStartupNotice?,
    showInChatSearch: Boolean,
    inChatQuery: String,
    onInChatQueryChange: (String) -> Unit,
    searchMatchCount: Int,
    activeMatchCursor: Int,
    onPrevMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onCloseSearch: () -> Unit,
    onExportMarkdown: () -> Unit,
    planExpanded: Boolean,
    onTogglePlanExpanded: () -> Unit,
    isPairingQr: Boolean,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val scope = rememberCoroutineScope()
    var dismissedFailoverKey by remember(activeSessionKey) { mutableStateOf<String?>(null) }
    val latestErrorNotice = remember(activeSession?.chatItems, pcState?.lastError) {
        activeSession?.chatItems
            ?.asReversed()
            ?.firstOrNull { it is ChatItem.SystemNotice && it.isError }
            ?.let { (it as ChatItem.SystemNotice).text }
            ?: pcState?.lastError
    }
    val currentProviderId = activeSession?.provider?.takeIf { it.isNotBlank() }
        ?: pcState?.defaultProvider
        ?: ""
    val failoverSuggestion = remember(currentProviderId, latestErrorNotice, pcState?.providers) {
        if (activeSessionKey == null || pcState == null || latestErrorNotice.isNullOrBlank()) null
        else QuotaFailoverResolver.buildSuggestion(
            currentProviderId = currentProviderId,
            errorText = latestErrorNotice,
            availableProviders = pcState.providers,
        )
    }
    val failoverDismissToken = failoverSuggestion?.let { "${it.fromProvider.id}:${it.targetProvider.id}:${it.reasonCode}" }
    if (failoverSuggestion != null && failoverDismissToken != dismissedFailoverKey) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 3.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.warn.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (strings.isVietnamese) {
                    "${failoverSuggestion.fromProvider.displayName} chạm giới hạn"
                } else {
                    "${failoverSuggestion.fromProvider.displayName} hit limit"
                },
                fontSize = 11.5.sp,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (strings.isVietnamese) {
                    "Chuyển → ${failoverSuggestion.targetProvider.shortBadge}"
                } else {
                    "Switch → ${failoverSuggestion.targetProvider.shortBadge}"
                },
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.warn,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        dismissedFailoverKey = failoverDismissToken
                        scope.launch {
                            coordinator.handoffActiveSession(failoverSuggestion.targetProvider)
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Icon(
                Icons.Outlined.Close,
                contentDescription = "Dismiss",
                tint = palette.textSecondary,
                modifier = Modifier
                    .size(15.dp)
                    .clickable { dismissedFailoverKey = failoverDismissToken },
            )
        }
    }

    smartStartupNotice?.let { notice ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 3.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.accentContainer)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (notice.kind == "preferred_online") {
                    if (strings.isVietnamese) "${notice.previousPcName} vừa trực tuyến"
                    else "${notice.previousPcName} is back online"
                } else {
                    if (strings.isVietnamese) "Tự chuyển sang ${notice.currentPcName} (${notice.previousPcName} tắt)"
                    else "Switched to ${notice.currentPcName} (${notice.previousPcName} offline)"
                },
                fontSize = 11.5.sp,
                color = palette.onAccentContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (strings.isVietnamese) "Quay lại" else "Return",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { coordinator.returnToPreviousStartupPc() }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (notice.kind == "auto_switched") {
                Text(
                    text = if (strings.isVietnamese) "Đánh thức" else "Wake",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { coordinator.wakePc(notice.previousPcId) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Icon(
                Icons.Outlined.Close,
                contentDescription = "Dismiss",
                tint = palette.onAccentContainer,
                modifier = Modifier
                    .size(15.dp)
                    .clickable { coordinator.dismissSmartStartupNotice() },
            )
        }
    }

    if (pcState?.focusMode == true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 3.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.accentContainer)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.Bedtime, contentDescription = null, tint = palette.onAccentContainer, modifier = Modifier.size(14.dp))
            Text(
                text = if (pcState.blackOverlayActive) {
                    if (strings.isVietnamese) "Focus Mode — Giữ thức · Màn hình đen bật" else "Focus Mode — Awake · Black Overlay on"
                } else {
                    if (strings.isVietnamese) "Focus Mode — Giữ PC luôn thức" else "Focus Mode — Keeping PC awake"
                },
                fontSize = 11.5.sp,
                color = palette.onAccentContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (pcState.blackOverlayActive) {
                    if (strings.isVietnamese) "Hiện màn" else "Show"
                } else {
                    if (strings.isVietnamese) "Màn đen" else "Overlay"
                },
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { coordinator.setFocusOverlay(pcState.profile.id, !pcState.blackOverlayActive) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Text(
                text = if (strings.isVietnamese) "Tắt" else "Off",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.onAccentContainer,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { coordinator.setFocusMode(pcState.profile.id, false, blackOverlay = false) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (pcState.powerWarnings.isNotEmpty()) {
            Text(
                text = pcState.powerWarnings.first(),
                fontSize = 11.sp,
                color = palette.warn,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
    }

    if (pcState != null && pcState.hostUpdateStatus in setOf("downloading", "installing", "restarting")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 3.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.warnContainer)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 2.dp,
                color = palette.onWarnContainer,
            )
            Text(
                text = pcState.hostUpdateMessage
                    ?: if (strings.isVietnamese) "PC Host đang tự cập nhật và khởi động lại..." else "PC Host is updating and restarting...",
                fontSize = 11.5.sp,
                color = palette.onWarnContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (pcState?.gamingMode == true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 3.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.infoContainer)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.SportsEsports, contentDescription = null, tint = palette.onInfoContainer, modifier = Modifier.size(14.dp))
            Text(
                text = if (strings.isVietnamese) "PC đang ở Chế độ Chơi game — dùng bộ nhớ đệm" else "PC is in Gaming Mode — using cached reads",
                fontSize = 11.5.sp,
                color = palette.onInfoContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (showInChatSearch) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.panelElevated)
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(16.dp))
            Box(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                if (inChatQuery.isEmpty()) {
                    Text(
                        text = if (strings.isVietnamese) "Tìm trong cuộc trò chuyện này..." else "Search in this chat...",
                        fontSize = 13.sp,
                        color = palette.textMuted,
                    )
                }
                BasicTextField(
                    value = inChatQuery,
                    onValueChange = onInChatQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 13.sp, color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (inChatQuery.isNotBlank()) {
                val countLabel = if (searchMatchCount == 0) "0/0" else "${activeMatchCursor + 1}/$searchMatchCount"
                Text(
                    text = countLabel,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (searchMatchCount == 0) palette.danger else palette.accent,
                )
                IconButton(
                    onClick = onPrevMatch,
                    enabled = searchMatchCount > 0,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Previous match", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = onNextMatch,
                    enabled = searchMatchCount > 0,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Next match", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                }
            }
            if (activeSessionKey != null) {
                IconButton(onClick = onExportMarkdown, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.Download, contentDescription = "Export MD", tint = palette.accent, modifier = Modifier.size(17.dp))
                }
            }
            IconButton(onClick = onCloseSearch, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "Close search", tint = palette.textMuted, modifier = Modifier.size(17.dp))
            }
        }
    }

    if (!activeSession?.planSteps.isNullOrEmpty()) {
        val steps = activeSession!!.planSteps
        val doneCount = steps.count { it.status.equals("done", ignoreCase = true) || it.status.equals("completed", ignoreCase = true) }
        if (doneCount < steps.size) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(99.dp))
                        .background(palette.panelSurface)
                        .border(0.75.dp, palette.border, RoundedCornerShape(99.dp))
                        .clickable(onClick = onTogglePlanExpanded)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (strings.isVietnamese) "Kế hoạch: $doneCount/${steps.size} bước" else "Plan: $doneCount/${steps.size} steps",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                    )
                    Icon(
                        if (planExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = palette.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (planExpanded) {
                    LivePlanChecklistCard(steps = steps, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }

    if (isPairingQr) {
        InlineLoadingBanner(
            text = if (strings.isVietnamese) "Đang ghép đôi qua mã QR..." else "Pairing via QR code...",
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
    } else if (activeSession?.isHistoryLoading == true) {
        InlineLoadingBanner(
            text = if (strings.isVietnamese) "Đang tải lịch sử hội thoại..." else "Loading conversation history...",
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
    }

    if (activeSession?.accessMode == "needs_trust") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.warnContainer)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (strings.isVietnamese) {
                    "Thư mục dự án chưa nằm trong danh sách tin cậy trên PC (đang xem Chỉ đọc)."
                } else {
                    "Project folder is not yet in trusted roots on PC (viewing read-only)."
                },
                fontSize = 12.sp,
                color = palette.onWarnContainer,
            )
            GravityOutlinedButton(
                onClick = { coordinator.trustProjectFromConversation(activeSession.key) },
                enabled = !coordinator.isBusy("trust_conv:${activeSession.canonicalId}"),
            ) {
                Text(
                    text = if (strings.isVietnamese) "Tin cậy thư mục & Tiếp tục chat" else "Trust folder & continue",
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
        }
    } else if (activeSession?.accessMode == "read_only") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.infoContainer)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (strings.isVietnamese) {
                    "Chế độ Chỉ đọc: thư mục gốc không còn tồn tại trên PC."
                } else {
                    "Read-only mode: workspace folder no longer exists on PC."
                },
                fontSize = 11.5.sp,
                color = palette.onInfoContainer,
            )
        }
    }

    if (activeSession?.resumeCapable == false && activeSession.accessMode == "ready") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.warnContainer)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = activeSession.resumeError?.takeIf { it.isNotBlank() } ?: if (strings.isVietnamese) {
                    "Phiên CLI cũ không thể resume trực tiếp."
                } else {
                    "Legacy CLI session cannot be resumed directly."
                },
                fontSize = 12.sp,
                color = palette.onWarnContainer,
            )
            GravityOutlinedButton(
                onClick = { coordinator.continueConversationWithContext(activeSession.key) },
                enabled = !coordinator.isBusy("continue_ctx:${activeSession.canonicalId}"),
            ) {
                Text(
                    text = if (strings.isVietnamese) "Tiếp tục bằng phiên nối ngữ cảnh" else "Continue with context link",
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun WorkspaceChatFeed(
    coordinator: MultiPcCoordinator,
    listState: androidx.compose.foundation.lazy.LazyListState,
    displayRows: List<DisplayChatRow>,
    rawItems: List<ChatItem>,
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    activeSession: SessionLiveState?,
    activeSessionKey: SessionKey?,
    settings: AppSettings,
    selectedModel: String,
    selectedMode: AgentMode,
    inChatQuery: String,
    matchIndexSet: Set<Int>,
    focusedMatchRowIdx: Int?,
    autoScrollNestedConnection: NestedScrollConnection,
    isAtBottom: Boolean,
    showWaitingIndicator: Boolean,
    bottomAnchorIndex: Int,
    onScrollToBottom: () -> Unit,
    onInspectActivity: (DisplayChatRow.ActivityGroup) -> Unit,
    onOpenFileLink: (ParsedFileLink) -> Unit,
    onEditUserMessage: (String) -> Unit,
    onOpenMessageActions: (Boolean, String, String) -> Unit,
    onAskAside: (String) -> Unit,
    onBreakDown: (String) -> Unit,
    onForkTurn: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(autoScrollNestedConnection),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (activeSession?.hasOlderMessages == true) {
                item(key = "load_older_messages") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        GravityOutlinedButton(
                            onClick = { coordinator.loadOlderMessages(activeSession.key) },
                            enabled = !activeSession.isLoadingOlder,
                        ) {
                            Text(
                                text = when {
                                    activeSession.isLoadingOlder && strings.isVietnamese -> "Đang tải tin nhắn cũ..."
                                    activeSession.isLoadingOlder -> "Loading older messages..."
                                    strings.isVietnamese -> "Tải thêm tin nhắn cũ hơn"
                                    else -> "Load older messages"
                                },
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            itemsIndexed(displayRows, key = { _, it -> it.id }) { rowIdx, row ->
                val isSearchMatch = inChatQuery.isNotBlank() && matchIndexSet.contains(rowIdx)
                val isFocusedMatch = inChatQuery.isNotBlank() && focusedMatchRowIdx == rowIdx
                val rowHighlightModifier = when {
                    isFocusedMatch -> Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.accentContainer.copy(alpha = 0.28f))
                        .border(1.5.dp, palette.accent, RoundedCornerShape(14.dp))
                        .padding(6.dp)
                    isSearchMatch -> Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.accentContainer.copy(alpha = 0.12f))
                        .padding(4.dp)
                    else -> Modifier.fillMaxWidth()
                }
                Box(modifier = rowHighlightModifier) {
                    when (row) {
                        is DisplayChatRow.ActivityGroup -> ActivityLineItem(
                            group = row,
                            sessionRunning = activeSession?.isRunning == true,
                            onClick = { onInspectActivity(row) },
                        )
                        is DisplayChatRow.SingleItem -> {
                            val hasFollowingChoicePrompt = (rowIdx + 1 until displayRows.size).any { nextIdx ->
                                val nextRow = displayRows[nextIdx]
                                nextRow is DisplayChatRow.SingleItem && nextRow.item is ChatItem.ChoicePrompt
                            }
                            val isLastRow = rowIdx == displayRows.lastIndex
                            val enableInlineChoices = isLastRow &&
                                row.item is ChatItem.AssistantMessage &&
                                activeSession?.isRunning != true &&
                                !hasFollowingChoicePrompt
                            ChatItemView(
                                item = row.item,
                                codeFontSizeSp = settings.codeFontSizeSp,
                                mediaBaseUrl = pcState?.activeUrl,
                                accessToken = pcState?.profile?.accessToken,
                                httpClient = coordinator.apiClient.httpClient(),
                                showInlineChoices = enableInlineChoices,
                                onPickInlineChoice = if (enableInlineChoices && pcState != null && activeProject != null) {
                                    { answerText ->
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        coordinator.sendPrompt(
                                            pcId = pcState.profile.id,
                                            projectId = activeProject.id,
                                            rawText = answerText,
                                            selectedModel = selectedModel,
                                            selectedMode = selectedMode,
                                        )
                                    }
                                } else null,
                                onOpenFileLink = onOpenFileLink,
                                onSubmitChoice = { itemId, summary ->
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    activeSessionKey?.let { key ->
                                        coordinator.submitChoicePrompt(key, itemId, summary)
                                    }
                                },
                                onRetryPrompt = {
                                    val precedingUser = findPrecedingUserMessage(rawItems, row.item.id)
                                    if (precedingUser != null && pcState != null && activeProject != null) {
                                        coordinator.sendPrompt(
                                            pcId = pcState.profile.id,
                                            projectId = activeProject.id,
                                            rawText = precedingUser.text,
                                            selectedModel = selectedModel,
                                            selectedMode = selectedMode,
                                        )
                                    }
                                },
                                onExportMarkdown = {
                                    activeSessionKey?.let { key ->
                                        val md = coordinator.exportConversationMarkdown(key)
                                        if (md.isNotBlank()) {
                                            clipboard.setText(AnnotatedString(md))
                                            coordinator.showToast(if (strings.isVietnamese) "Đã chép bản xuất Markdown" else "Markdown exported to clipboard")
                                        }
                                    }
                                },
                                onCopy = { txt ->
                                    clipboard.setText(AnnotatedString(txt))
                                    coordinator.showToast(strings.copiedToast)
                                },
                                onCopyPlain = { md ->
                                    val plain = stripMarkdownToPlainText(md)
                                    clipboard.setText(AnnotatedString(plain))
                                    coordinator.showToast(if (strings.isVietnamese) "Đã chép văn bản thuần" else "Plain text copied")
                                },
                                onEditUserMessage = onEditUserMessage,
                                onOpenMessageActions = { isUser, text ->
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onOpenMessageActions(isUser, text, row.item.id)
                                },
                                onAskAside = onAskAside,
                                onBreakDown = onBreakDown,
                                onForkTurn = {
                                    val userTurnIdx = (rawItems.takeWhile { it.id != row.item.id }
                                        .count { it is ChatItem.UserMessage } - 1).coerceAtLeast(0)
                                    onForkTurn(userTurnIdx)
                                },
                            )
                        }
                    }
                }
            }
            if (showWaitingIndicator) {
                item(key = "waiting_first_token") {
                    Row(
                        modifier = Modifier.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                        Text(
                            text = if (strings.isVietnamese) "Đang chờ phản hồi..." else "Waiting for response...",
                            fontSize = 12.5.sp,
                            color = palette.textMuted,
                        )
                    }
                }
            }
            item(key = "bottom_anchor") {
                Spacer(modifier = Modifier.height(1.dp))
            }
        }
        if (!isAtBottom) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.panelElevated)
                    .border(0.75.dp, palette.border, RoundedCornerShape(99.dp))
                    .clickable(onClick = onScrollToBottom)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    Icons.Outlined.KeyboardArrowDown,
                    contentDescription = strings.scrollToBottom,
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = strings.scrollToBottom,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun WorkspacePreComposerOverlays(
    coordinator: MultiPcCoordinator,
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    activeSession: SessionLiveState?,
    activeSessionKey: SessionKey?,
    selectedModel: String,
    selectedMode: AgentMode,
    quickReplies: List<String>,
    steerInput: String,
    onSteerInputChange: (String) -> Unit,
    showSteerInput: Boolean,
    onToggleSteerInput: () -> Unit,
    onHideSteerInput: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val haptics = LocalHapticFeedback.current

    activeSession?.wrapUpCard?.let { wrap ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.panelElevated)
                .border(1.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (strings.isVietnamese) "Bước tiếp theo" else "Next Step",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                )
                Text(
                    text = if (strings.isVietnamese) "Ẩn" else "Dismiss",
                    fontSize = 11.sp,
                    color = palette.textMuted,
                    modifier = Modifier.clickable {
                        activeSessionKey?.let { coordinator.dismissWrapUpCard(it) }
                    },
                )
            }
            Text(text = wrap.summary, fontSize = 12.5.sp, color = palette.textPrimary)
            if (!wrap.question.isNullOrBlank()) {
                Text(text = wrap.question, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary)
            }
            if (wrap.actions.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    wrap.actions.take(2).forEach { act ->
                        Text(
                            text = act.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onAccentContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.accentContainer)
                                .clickable {
                                    val pc = pcState ?: return@clickable
                                    val proj = activeProject ?: return@clickable
                                    coordinator.sendPrompt(
                                        pcId = pc.profile.id,
                                        projectId = proj.id,
                                        rawText = act.prompt,
                                        selectedModel = selectedModel,
                                        selectedMode = selectedMode,
                                    )
                                    activeSessionKey?.let { coordinator.dismissWrapUpCard(it) }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }

    if (activeSession?.isRunning == true || (activeSession?.steers?.isNotEmpty() == true) || (activeSession?.queuedPrompts?.isNotEmpty() == true)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (activeSession.isRunning) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (strings.isVietnamese) "Điều hướng (Steer)" else "Steer mid-turn",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(palette.panelElevated)
                            .clickable(onClick = onToggleSteerInput)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                    activeSession.steers.firstOrNull { it.status == "pending" }?.let { pending ->
                        Text(
                            text = pending.text,
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Send now",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.clickable { coordinator.sendSteerNow(activeSession.key, pending.steer_id) },
                        )
                        Text(
                            text = "Withdraw",
                            fontSize = 11.sp,
                            color = palette.danger,
                            modifier = Modifier.clickable { coordinator.withdrawSteer(activeSession.key, pending.steer_id) },
                        )
                    }
                }
                if (showSteerInput) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = steerInput,
                            onValueChange = onSteerInputChange,
                            singleLine = true,
                            placeholder = { Text(if (strings.isVietnamese) "Chỉ dẫn lượt kế..." else "Steer next stop...", fontSize = 12.sp) },
                            colors = GravityTheme.textFieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                        GravityPrimaryButton(
                            enabled = steerInput.isNotBlank(),
                            onClick = {
                                coordinator.steerSession(activeSession.key, steerInput, "next_stop")
                                onSteerInputChange("")
                                onHideSteerInput()
                            },
                        ) { Text("Steer", maxLines = 1, softWrap = false) }
                    }
                }
            }
            if (activeSession.queuedPrompts.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.panelElevated)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (activeSession.queuePaused) "Queue (${activeSession.queuedPrompts.size} · Paused)" else "Queue (${activeSession.queuedPrompts.size})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textSecondary,
                        )
                        Text(
                            text = if (activeSession.queuePaused) "Resume" else "Pause",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.clickable {
                                coordinator.queueAction(
                                    activeSession.key,
                                    if (activeSession.queuePaused) "resume" else "pause",
                                )
                            },
                        )
                    }
                    activeSession.queuedPrompts.forEachIndexed { qIdx, qItem ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${qIdx + 1}. ${qItem.text}",
                                fontSize = 11.5.sp,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text("↑", fontSize = 12.sp, color = palette.textMuted, modifier = Modifier.clickable {
                                coordinator.queueAction(activeSession.key, "reorder", queueId = qItem.queue_id, direction = "up")
                            })
                            Text("Steer", fontSize = 11.sp, color = palette.accent, modifier = Modifier.clickable {
                                coordinator.queueAction(activeSession.key, "steer_in", queueId = qItem.queue_id)
                            })
                            Text("✕", fontSize = 11.sp, color = palette.danger, modifier = Modifier.clickable {
                                coordinator.queueAction(activeSession.key, "remove", queueId = qItem.queue_id)
                            })
                        }
                    }
                }
            }
        }
    }

    activeSession?.pendingApproval?.let { appr ->
        ApprovalBannerCard(
            approval = appr,
            pcName = pcState?.profile?.displayName,
            projectName = activeProject?.name,
            isSubmitting = activeSession.isSendingApproval,
            onDecision = { dec ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                coordinator.resolveApproval(activeSession.key.pcId, activeSession.key.sessionId, appr.requestId, dec)
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }

    if (quickReplies.isNotEmpty() && activeSession?.pendingApproval == null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            quickReplies.forEach { chip ->
                Text(
                    text = chip,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.onAccentContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(palette.accentContainer)
                        .clickable {
                            val pc = pcState ?: return@clickable
                            val proj = activeProject ?: return@clickable
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            coordinator.sendPrompt(
                                pcId = pc.profile.id,
                                projectId = proj.id,
                                rawText = chip,
                                selectedModel = selectedModel,
                                selectedMode = selectedMode,
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkspaceMessageModals(
    coordinator: MultiPcCoordinator,
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    activeSession: SessionLiveState?,
    activeSessionKey: SessionKey?,
    rawItems: List<ChatItem>,
    selectedModel: String,
    selectedMode: AgentMode,
    inspectedActivity: DisplayChatRow.ActivityGroup?,
    onDismissActivity: () -> Unit,
    actionSheetMessage: Triple<Boolean, String, String>?,
    onDismissActionSheet: () -> Unit,
    selectTextPayload: String?,
    onSelectTextPayload: (String) -> Unit,
    onDismissSelectText: () -> Unit,
    showToolsOverflowSheet: Boolean,
    onDismissToolsOverflow: () -> Unit,
    showInChatSearch: Boolean,
    onToggleInChatSearch: () -> Unit,
    onOpenDiff: () -> Unit,
    onOpenSmartRun: () -> Unit,
    onOpenArena: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenMcpStudio: () -> Unit,
    onEditPrompt: (String) -> Unit,
    onPendingDraft: (String) -> Unit,
    onSideChatAnchor: (String) -> Unit,
    onForkTurn: (Int) -> Unit,
    onOpenFileLink: (ParsedFileLink) -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val clipboard = LocalClipboardManager.current

    inspectedActivity?.let { group ->
        ActivityDetailsSheet(
            group = group,
            onOpenFileLink = { parsed ->
                onDismissActivity()
                onOpenFileLink(parsed)
            },
            onCopy = { txt ->
                clipboard.setText(AnnotatedString(txt))
                coordinator.showToast(strings.copiedToast)
            },
            onDismiss = onDismissActivity,
        )
    }

    actionSheetMessage?.let { (isUserMsg, msgText, msgItemId) ->
        MessageActionBottomSheet(
            isUserMessage = isUserMsg,
            text = msgText,
            onCopyMarkdown = {
                clipboard.setText(AnnotatedString(msgText))
                coordinator.showToast(strings.copiedToast)
                onDismissActionSheet()
            },
            onCopyPlain = {
                clipboard.setText(AnnotatedString(stripMarkdownToPlainText(msgText)))
                coordinator.showToast(if (strings.isVietnamese) "Đã chép văn bản thuần" else "Plain text copied")
                onDismissActionSheet()
            },
            onSelectText = {
                onSelectTextPayload(msgText)
                onDismissActionSheet()
            },
            onEditResend = if (isUserMsg) {
                {
                    onEditPrompt(msgText)
                    onDismissActionSheet()
                }
            } else null,
            onQuoteReply = {
                val quoted = msgText.lines().take(3).joinToString("\n") { "> $it" } + "\n\n"
                onPendingDraft(quoted)
                onDismissActionSheet()
            },
            onAskAside = if (!isUserMsg && activeSessionKey != null) {
                {
                    val snippet = msgText.take(220)
                    onSideChatAnchor(snippet)
                    coordinator.loadAsides(activeSessionKey)
                    onDismissActionSheet()
                }
            } else null,
            onBreakDown = if (!isUserMsg && activeSessionKey != null) {
                {
                    val snippet = msgText.take(220)
                    onSideChatAnchor(snippet)
                    coordinator.sendAsideQuery(
                        key = activeSessionKey,
                        question = if (strings.isVietnamese) "Chia nhỏ thành từng bước dễ hiểu" else "Break down step by step",
                        anchorSnippet = snippet,
                        simpleMode = true,
                        breakDown = true,
                    )
                    onDismissActionSheet()
                }
            } else null,
            onForkTurn = if (!isUserMsg && activeSessionKey != null) {
                {
                    val userTurnIdx = (rawItems.takeWhile { it.id != msgItemId }
                        .count { it is ChatItem.UserMessage } - 1).coerceAtLeast(0)
                    onForkTurn(userTurnIdx)
                    onDismissActionSheet()
                }
            } else null,
            onExportSession = if (activeSessionKey != null) {
                {
                    val md = coordinator.exportConversationMarkdown(activeSessionKey)
                    if (md.isNotBlank()) {
                        clipboard.setText(AnnotatedString(md))
                        coordinator.showToast(if (strings.isVietnamese) "Đã chép bản xuất Markdown" else "Markdown exported to clipboard")
                    }
                    onDismissActionSheet()
                }
            } else null,
            onDismiss = onDismissActionSheet,
        )
    }

    selectTextPayload?.let { selectableText ->
        SelectTextModalDialog(
            text = selectableText,
            onDismiss = onDismissSelectText,
        )
    }

    if (showToolsOverflowSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissToolsOverflow,
            containerColor = palette.panelSurface,
            contentColor = palette.textPrimary,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (strings.isVietnamese) "Công cụ phiên làm việc" else "Workspace tools",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                )
                if (rawItems.isNotEmpty()) {
                    WorkspaceOverflowRow(
                        icon = Icons.Outlined.Search,
                        title = if (strings.isVietnamese) "Tìm kiếm trong hội thoại" else "Search in conversation",
                        subtitle = if (showInChatSearch) (if (strings.isVietnamese) "Đang bật" else "Active") else null,
                        onClick = {
                            onDismissToolsOverflow()
                            onToggleInChatSearch()
                        },
                    )
                }
                if (pcState != null && pcState.isOnline) {
                    WorkspaceOverflowRow(
                        icon = Icons.Outlined.Bedtime,
                        title = if (strings.isVietnamese) "Chế độ Focus PC" else "PC Focus Mode",
                        subtitle = if (pcState.focusMode) {
                            if (strings.isVietnamese) "Đang bật · giữ máy thức" else "Enabled · keeping PC awake"
                        } else {
                            if (strings.isVietnamese) "Chạm để bật" else "Tap to enable"
                        },
                        onClick = {
                            onDismissToolsOverflow()
                            coordinator.setFocusMode(
                                pcId = pcState.profile.id,
                                enabled = !pcState.focusMode,
                                blackOverlay = false,
                            )
                        },
                    )
                }
                if (pcState != null && activeProject != null) {
                    val readyProviderCount = remember(pcState.providers) {
                        pcState.providers.count { it.enabled && it.installed }
                    }
                    var showAdvancedTools by remember { mutableStateOf(false) }

                    WorkspaceOverflowRow(
                        icon = Icons.Outlined.FolderOpen,
                        title = if (strings.isVietnamese) "Duyệt tệp dự án" else "Project Files",
                        subtitle = if (strings.isVietnamese) "Xem mã nguồn & chèn vào prompt" else "Browse source & add to prompt",
                        onClick = {
                            onDismissToolsOverflow()
                            onOpenFiles()
                        },
                    )
                    WorkspaceOverflowRow(
                        icon = Icons.Outlined.PlayArrow,
                        title = "Smart Run & Terminal",
                        subtitle = activeProject.name,
                        onClick = {
                            onDismissToolsOverflow()
                            onOpenSmartRun()
                        },
                    )
                    if (readyProviderCount >= 2) {
                        WorkspaceOverflowRow(
                            icon = Icons.Outlined.SportsEsports,
                            title = if (strings.isVietnamese) "Đua đa AI (Arena)" else "Multi-CLI Arena",
                            subtitle = if (strings.isVietnamese) "Chạy song song 2–3 AI, so diff & chọn bản tốt nhất" else "Compare 2–3 AI CLIs side-by-side",
                            onClick = {
                                onDismissToolsOverflow()
                                onOpenArena()
                            },
                        )
                    }
                    WorkspaceOverflowRow(
                        icon = Icons.Outlined.MoreHoriz,
                        title = if (strings.isVietnamese) {
                            if (showAdvancedTools) "Ẩn nâng cao" else "Nâng cao"
                        } else {
                            if (showAdvancedTools) "Hide advanced" else "Advanced"
                        },
                        subtitle = if (strings.isVietnamese) "MCP & quy tắc dự án" else "MCP & project rules",
                        onClick = { showAdvancedTools = !showAdvancedTools },
                    )
                    if (showAdvancedTools) {
                        WorkspaceOverflowRow(
                            icon = Icons.Outlined.Bolt,
                            title = "MCP & Rules Studio",
                            subtitle = if (strings.isVietnamese) "Kiểm tra & duyệt .mcp.json / AGENTS.md" else "Inspect & approve .mcp.json / AGENTS.md",
                            onClick = {
                                onDismissToolsOverflow()
                                onOpenMcpStudio()
                            },
                        )
                    }
                }
                if (pcState != null) {
                    WorkspaceOverflowRow(
                        icon = Icons.Outlined.Code,
                        title = strings.viewDiff,
                        subtitle = if (activeProject?.dirty == true) {
                            if (strings.isVietnamese) "Có thay đổi chưa commit" else "Uncommitted changes"
                        } else null,
                        onClick = {
                            onDismissToolsOverflow()
                            onOpenDiff()
                        },
                    )
                }
                if (activeSessionKey != null) {
                    WorkspaceOverflowRow(
                        icon = Icons.Outlined.Download,
                        title = if (strings.isVietnamese) "Xuất hội thoại (.md)" else "Export chat (.md)",
                        subtitle = null,
                        onClick = {
                            onDismissToolsOverflow()
                            val md = coordinator.exportConversationMarkdown(activeSessionKey)
                            if (md.isNotBlank()) {
                                clipboard.setText(AnnotatedString(md))
                                coordinator.showToast(
                                    if (strings.isVietnamese) "Đã chép bản xuất Markdown" else "Markdown exported to clipboard",
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceControlAndWorktreeModals(
    coordinator: MultiPcCoordinator,
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    activeSession: SessionLiveState?,
    activeSessionKey: SessionKey?,
    activeProviderId: String,
    selectedModel: String,
    onSelectModelLocal: (String) -> Unit,
    selectedMode: AgentMode,
    onSelectModeLocal: (AgentMode) -> Unit,
    settings: AppSettings,
    busyActions: Set<String>,
    useWorktreeForNew: Boolean,
    carryChangesForNew: Boolean,
    showControlSheet: Boolean,
    onDismissControlSheet: () -> Unit,
    onOpenProjectManager: (() -> Unit)?,
    showWorktreeMergeDialog: Boolean,
    onShowWorktreeMergeChange: (Boolean) -> Unit,
    mergeDryRunResp: WorktreeMergeResponse?,
    onMergeDryRunRespChange: (WorktreeMergeResponse?) -> Unit,
    mergeBusy: Boolean,
    onMergeBusyChange: (Boolean) -> Unit,
    mergeError: String?,
    onMergeErrorChange: (String?) -> Unit,
    showWorktreeDeleteDialog: Boolean,
    onShowWorktreeDeleteChange: (Boolean) -> Unit,
    deleteFactsResp: WorktreeFactsResponse?,
    onDeleteFactsRespChange: (WorktreeFactsResponse?) -> Unit,
    deleteFactsLoading: Boolean,
    onDeleteFactsLoadingChange: (Boolean) -> Unit,
    deleteWorktreeBusy: Boolean,
    onDeleteWorktreeBusyChange: (Boolean) -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val scope = rememberCoroutineScope()

    if (showControlSheet) {
        val isUpdatingCfg = activeSessionKey != null && busyActions.contains("patch_cfg:${activeSessionKey.sessionId}")
        SessionControlSheet(
            activePc = pcState,
            activeProjectId = activeProject?.id,
            selectedModelId = selectedModel,
            selectedMode = selectedMode,
            rulePresets = settings.rulePresets,
            isUpdatingConfig = isUpdatingCfg,
            onSelectProject = { projId ->
                pcState?.let { coordinator.selectProject(it.profile.id, projId) }
            },
            onSelectModel = { modelId ->
                onSelectModelLocal(modelId)
                pcState?.let { pc ->
                    scope.launch { coordinator.updateSessionConfig(pc.profile.id, modelId, null) }
                }
            },
            onSelectMode = { mode ->
                onSelectModeLocal(mode)
                pcState?.let { pc ->
                    scope.launch { coordinator.updateSessionConfig(pc.profile.id, null, mode) }
                }
            },
            onToggleRule = { ruleId, enabled ->
                scope.launch {
                    coordinator.prefs.updateSettings { s ->
                        s.copy(
                            rulePresets = s.rulePresets.map {
                                if (it.id == ruleId) it.copy(enabled = enabled) else it
                            }
                        )
                    }
                }
            },
            onDismiss = onDismissControlSheet,
            onOpenProjectManager = onOpenProjectManager,
            activeProviderId = activeSession?.provider ?: activeProviderId,
            selectedEffort = activeSession?.reasoningEffort,
            onSelectEffort = { effort ->
                pcState?.let { pc ->
                    scope.launch { coordinator.updateSessionConfig(pc.profile.id, null, null, effort) }
                }
            },
            hasActiveSession = activeSessionKey != null,
            isHandingOff = activeSessionKey != null && busyActions.contains("handoff:${activeSessionKey.sessionId}"),
            onHandoffToProvider = { targetProv ->
                scope.launch {
                    coordinator.handoffActiveSession(targetProv)
                        .onSuccess {
                            coordinator.showToast(
                                if (strings.isVietnamese) "Đã bàn giao sang ${targetProv.displayName}"
                                else "Handed off to ${targetProv.displayName}"
                            )
                        }
                        .onFailure { err ->
                            coordinator.showToast(err.message ?: strings.genericError)
                        }
                }
            },
            useWorktreeForNew = useWorktreeForNew,
            carryChangesForNew = carryChangesForNew,
            onToggleUseWorktree = { enabled ->
                coordinator.setNewSessionWorktreeOptions(enabled, if (enabled) carryChangesForNew else false)
            },
            onToggleCarryChanges = { carry ->
                coordinator.setNewSessionWorktreeOptions(useWorktreeForNew || carry, carry)
            },
            activeWorktreeBranch = activeSession?.worktreeBranch,
            isCarryingWorktree = activeSessionKey != null && busyActions.contains("carry_wt:${activeSessionKey.sessionId}"),
            onCarryActiveSessionToWorktree = {
                scope.launch {
                    coordinator.carryActiveSessionToWorktree()
                        .onSuccess { res ->
                            coordinator.showToast(
                                if (strings.isVietnamese) "Đã chuyển sang worktree ${res.worktree_branch ?: ""}"
                                else "Moved to worktree ${res.worktree_branch ?: ""}"
                            )
                        }
                        .onFailure { err -> coordinator.showToast(err.message ?: strings.genericError) }
                }
            },
            onOpenWorktreeMerge = {
                val key = activeSessionKey ?: return@SessionControlSheet
                onShowWorktreeMergeChange(true)
                onMergeDryRunRespChange(null)
                onMergeErrorChange(null)
                onMergeBusyChange(true)
                scope.launch {
                    coordinator.mergeWorktree(key.pcId, key.sessionId, dryRun = true, confirm = false)
                        .onSuccess { onMergeDryRunRespChange(it) }
                        .onFailure { onMergeErrorChange(it.message) }
                    onMergeBusyChange(false)
                }
            },
            onOpenWorktreeDelete = {
                val key = activeSessionKey ?: return@SessionControlSheet
                onShowWorktreeDeleteChange(true)
                onDeleteFactsRespChange(null)
                onDeleteFactsLoadingChange(true)
                scope.launch {
                    coordinator.fetchWorktreeFacts(key.pcId, key.sessionId)
                        .onSuccess { onDeleteFactsRespChange(it) }
                        .onFailure { err -> coordinator.showToast(err.message ?: strings.genericError) }
                    onDeleteFactsLoadingChange(false)
                }
            },
        )
    }

    if (showWorktreeMergeDialog && activeSessionKey != null) {
        val key = activeSessionKey
        val dry = mergeDryRunResp
        AlertDialog(
            onDismissRequest = { if (!mergeBusy) onShowWorktreeMergeChange(false) },
            containerColor = palette.panelSurface,
            title = {
                Text(
                    text = if (strings.isVietnamese) "Hợp nhất Worktree về nhánh chính" else "Merge Worktree into Main",
                    fontSize = 16.sp,
                    color = palette.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (mergeBusy && dry == null) {
                        InlineLoadingBanner(if (strings.isVietnamese) "Đang chạy git merge-tree dry-run..." else "Running git merge-tree dry-run...")
                    } else if (mergeError != null) {
                        Text(mergeError, color = palette.danger, fontSize = 13.sp)
                    } else if (dry != null) {
                        Text(
                            text = if (dry.has_conflicts) {
                                if (strings.isVietnamese) "Phát hiện xung đột (conflict) ở ${dry.conflict_files.size} tệp:"
                                else "Conflicts detected in ${dry.conflict_files.size} file(s):"
                            } else {
                                if (strings.isVietnamese) "An toàn: ${dry.commits_to_merge} commit sẵn sàng merge (0 conflict)."
                                else "Clean dry-run: ${dry.commits_to_merge} commit(s) ready to merge."
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (dry.has_conflicts) palette.danger else palette.ok,
                        )
                        if (dry.conflict_files.isNotEmpty()) {
                            dry.conflict_files.take(8).forEach { cf ->
                                Text("• $cf", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.danger)
                            }
                        } else if (dry.commit_subjects.isNotEmpty()) {
                            dry.commit_subjects.take(5).forEach { subj ->
                                Text("• $subj", fontSize = 12.sp, color = palette.textSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                GravityPrimaryButton(
                    enabled = !mergeBusy && dry != null && !dry.has_conflicts,
                    loading = mergeBusy && dry != null,
                    onClick = {
                        onMergeBusyChange(true)
                        scope.launch {
                            coordinator.mergeWorktree(key.pcId, key.sessionId, dryRun = false, confirm = true)
                                .onSuccess { res ->
                                    if (res.merged) {
                                        onShowWorktreeMergeChange(false)
                                        coordinator.showToast(res.message)
                                    } else {
                                        onMergeDryRunRespChange(res)
                                    }
                                }
                                .onFailure { onMergeErrorChange(it.message) }
                            onMergeBusyChange(false)
                        }
                    },
                ) {
                    Text(if (strings.isVietnamese) "Xác nhận Merge" else "Confirm Merge", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { onShowWorktreeMergeChange(false) }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }

    if (showWorktreeDeleteDialog && activeSessionKey != null) {
        val key = activeSessionKey
        val facts = deleteFactsResp
        AlertDialog(
            onDismissRequest = { if (!deleteWorktreeBusy) onShowWorktreeDeleteChange(false) },
            containerColor = palette.panelSurface,
            title = {
                Text(
                    text = if (strings.isVietnamese) "Xác nhận xóa Git Worktree" else "Delete Git Worktree",
                    fontSize = 16.sp,
                    color = palette.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (deleteFactsLoading) {
                        InlineLoadingBanner(if (strings.isVietnamese) "Đang kiểm tra trạng thái worktree..." else "Inspecting worktree facts...")
                    } else if (facts != null) {
                        Text(
                            text = "⎇ ${facts.branch}",
                            fontSize = 12.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.accent,
                        )
                        Text(
                            text = if (strings.isVietnamese) {
                                "File sửa chưa commit: ${facts.uncommitted_files} · File mới untracked: ${facts.untracked_files}\nCommit riêng nhánh: ${facts.branch_only_commits} · Phiên đang dùng: ${facts.active_sessions}"
                            } else {
                                "Uncommitted: ${facts.uncommitted_files} · Untracked: ${facts.untracked_files}\nBranch-only commits: ${facts.branch_only_commits} · Active sessions: ${facts.active_sessions}"
                            },
                            fontSize = 12.5.sp,
                            color = palette.textSecondary,
                        )
                        if (facts.stale_warning_gt_7d) {
                            Text(
                                text = if (strings.isVietnamese) "⚠ Worktree này đã tồn tại ${facts.age_days} ngày (> 7 ngày)."
                                else "⚠ This worktree is ${facts.age_days} days old (> 7 days).",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.warn,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                GravityPrimaryButton(
                    enabled = !deleteFactsLoading && !deleteWorktreeBusy,
                    loading = deleteWorktreeBusy,
                    onClick = {
                        onDeleteWorktreeBusyChange(true)
                        scope.launch {
                            coordinator.deleteWorktree(key.pcId, key.sessionId)
                                .onSuccess { res ->
                                    onShowWorktreeDeleteChange(false)
                                    coordinator.showToast(res.message)
                                }
                                .onFailure { err -> coordinator.showToast(err.message ?: strings.genericError) }
                            onDeleteWorktreeBusyChange(false)
                        }
                    },
                ) {
                    Text(if (strings.isVietnamese) "Xóa Worktree" else "Delete", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { onShowWorktreeDeleteChange(false) }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }
}

@Composable
private fun WorkspaceSecondaryDialogs(
    coordinator: MultiPcCoordinator,
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    activeSession: SessionLiveState?,
    selectedModel: String,
    selectedMode: AgentMode,
    showQrScanner: Boolean,
    onDismissQrScanner: () -> Unit,
    onPairingQrChange: (Boolean) -> Unit,
    onJumpToPcs: () -> Unit,
    pairV2State: PairV2UiState,
    previewFileLink: ParsedFileLink?,
    previewFileContent: String?,
    previewFileLoading: Boolean,
    previewFileError: String?,
    onDismissPreviewFile: () -> Unit,
    editingPromptText: String?,
    onDismissEditingPrompt: () -> Unit,
    onPendingDraft: (String) -> Unit,
    showSmartRunSheet: Boolean,
    onDismissSmartRun: () -> Unit,
    sideChatAnchor: String?,
    onDismissSideChat: () -> Unit,
    forkTurnIndex: Int?,
    onDismissForkTurn: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    if (showQrScanner) {
        QrScannerDialog(
            onQrDetected = { raw ->
                onDismissQrScanner()
                val parsed = QrPayloadParser.parse(raw)
                if (parsed == null) {
                    val msg = if (QrPayloadParser.isLegacyPairingQr(raw)) {
                        if (strings.isVietnamese) {
                            "Mã QR phiên bản cũ không còn hỗ trợ — hãy cập nhật PC lên v2.5+ và tạo mã QR v2 mới."
                        } else {
                            "Legacy QR format is no longer supported — update PC to v2.5+ and scan a QR v2 code."
                        }
                    } else {
                        strings.invalidQrToast
                    }
                    coordinator.showToast(msg)
                } else {
                    coordinator.beginPairV2(parsed) {
                        coordinator.showToast(strings.pairedPcToast(it.displayName))
                    }
                }
            },
            onDismiss = onDismissQrScanner,
        )
    }

    if (pairV2State !is PairV2UiState.Idle) {
        PairV2ProgressDialog(
            state = pairV2State,
            isVietnamese = strings.isVietnamese,
            onDismiss = { coordinator.cancelPairV2() },
        )
    }

    val currentPreview = previewFileLink
    if (currentPreview != null) {
        FilePreviewBottomSheet(
            filePath = currentPreview.path,
            content = previewFileContent,
            highlightStartLine = currentPreview.startLine,
            highlightEndLine = currentPreview.endLine,
            isLoading = previewFileLoading,
            error = previewFileError,
            onAskAi = {
                val pc = pcState ?: return@FilePreviewBottomSheet
                val proj = activeProject ?: return@FilePreviewBottomSheet
                coordinator.sendPrompt(
                    pcId = pc.profile.id,
                    projectId = proj.id,
                    rawText = strings.askAiPromptForFile(currentPreview.path),
                    selectedModel = selectedModel,
                    selectedMode = selectedMode,
                )
            },
            onDismiss = onDismissPreviewFile,
        )
    }

    val editTarget = editingPromptText
    if (editTarget != null) {
        var editedText by remember(editTarget) { mutableStateOf(editTarget) }
        AlertDialog(
            onDismissRequest = onDismissEditingPrompt,
            containerColor = palette.panelSurface,
            title = {
                Text(
                    text = if (strings.isVietnamese) "Chỉnh sửa & gửi lại" else "Edit & resend prompt",
                    fontSize = 16.sp,
                    color = palette.textPrimary,
                )
            },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    minLines = 3,
                    maxLines = 8,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                GravityPrimaryButton(
                    enabled = editedText.isNotBlank() && pcState != null && activeProject != null,
                    onClick = {
                        val pc = pcState
                        val proj = activeProject
                        if (pc != null && proj != null && editedText.isNotBlank()) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            coordinator.sendPrompt(
                                pcId = pc.profile.id,
                                projectId = proj.id,
                                rawText = editedText.trim(),
                                selectedModel = selectedModel,
                                selectedMode = selectedMode,
                            )
                        }
                        onDismissEditingPrompt()
                    },
                ) {
                    Text(if (strings.isVietnamese) "Gửi lại" else "Resend", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GravityOutlinedButton(
                        onClick = {
                            onPendingDraft(editedText)
                            onDismissEditingPrompt()
                        },
                    ) {
                        Text(if (strings.isVietnamese) "Vào ô nhập" else "To composer", maxLines = 1, softWrap = false)
                    }
                    GravityOutlinedButton(onClick = onDismissEditingPrompt) {
                        Text(strings.cancelAction, maxLines = 1, softWrap = false)
                    }
                }
            },
        )
    }

    if (showSmartRunSheet && pcState != null && activeProject != null) {
        SmartRunSheet(
            coordinator = coordinator,
            pcId = pcState.profile.id,
            projectId = activeProject.id,
            onInsertDiagnosisIntoComposer = onPendingDraft,
            onDismiss = onDismissSmartRun,
        )
    }

    if (sideChatAnchor != null && activeSession != null) {
        SideChatSheet(
            anchorSnippet = sideChatAnchor,
            asides = activeSession.asides,
            isVietnamese = strings.isVietnamese,
            onAskAside = { question, simpleMode, breakDown ->
                coordinator.sendAsideQuery(
                    key = activeSession.key,
                    question = question,
                    anchorSnippet = sideChatAnchor,
                    simpleMode = simpleMode,
                    breakDown = breakDown,
                )
            },
            onDismiss = onDismissSideChat,
        )
    }

    val forkIdx = forkTurnIndex
    if (forkIdx != null && activeSession != null) {
        AlertDialog(
            onDismissRequest = onDismissForkTurn,
            containerColor = palette.panelSurface,
            title = {
                Text(
                    text = if (strings.isVietnamese) "Nhân bản từ lượt #${forkIdx + 1}" else "Fork from turn #${forkIdx + 1}",
                    fontSize = 16.sp,
                    color = palette.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (strings.isVietnamese) "Chọn AI để tiếp tục nhánh hội thoại này:" else "Choose an AI to continue this branch:",
                        fontSize = 12.5.sp,
                        color = palette.textSecondary,
                    )
                    val defaultTargets = listOf("antigravity" to "Antigravity", "claude_code" to "Claude Code", "codex" to "Codex")
                    val readyTargets = pcState?.providers.orEmpty()
                        .filter { it.enabled && it.installed }
                        .map { it.id to it.display_name }
                        .distinctBy { it.first }
                    (readyTargets.ifEmpty { defaultTargets }).forEach { (pid, label) ->
                        GravityOutlinedButton(
                            onClick = {
                                coordinator.forkSessionAtTurn(activeSession.key, forkIdx, pid)
                                onDismissForkTurn()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(label, maxLines = 1, softWrap = false)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                GravityOutlinedButton(onClick = onDismissForkTurn) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }
}

@Composable
private fun WorkspaceOverflowRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.panelElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, fontSize = 11.5.sp, color = palette.textSecondary)
            }
        }
    }
}
