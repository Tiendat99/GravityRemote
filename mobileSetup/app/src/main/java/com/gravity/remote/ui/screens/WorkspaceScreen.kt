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
    var actionSheetMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // (isUser, text)
    var selectTextPayload by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(focusedMatchRowIdx) {
        if (focusedMatchRowIdx != null && inChatQuery.isNotBlank()) {
            listState.animateScrollToItem(focusedMatchRowIdx)
        }
    }

    val quickReplies = remember(rawItems, activeSession?.isRunning, settings.quickReplySuggestionsEnabled) {
        if (!settings.quickReplySuggestionsEnabled || activeSession?.isRunning == true) emptyList()
        else {
            val lastAssistant = rawItems.lastOrNull() as? ChatItem.AssistantMessage
            if (lastAssistant != null && !lastAssistant.isStreaming) {
                extractQuickReplySuggestions(lastAssistant.text)
            } else emptyList()
        }
    }

    val showWaitingIndicator = activeSession?.isRunning == true &&
        ((displayRows.lastOrNull() as? DisplayChatRow.SingleItem)?.item is ChatItem.UserMessage)
    // Index of the dedicated 1.dp "bottom_anchor" item at the tail of LazyColumn (BUG-08 / EC-34)
    val bottomAnchorIndex = displayRows.size + (if (showWaitingIndicator) 1 else 0)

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
        // Minimal Gemini-style Top Bar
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
                if (pendingAlerts.isNotEmpty()) {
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

            // Center Context / Model Selector Pill
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        if (pcState != null) showControlSheet = true
                        else onJumpToPcs()
                    }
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
                    if (pcState != null) {
                        PcAvatarIcon(
                            pcId = pcState.profile.id,
                            iconKey = pcState.profile.iconKey,
                            isOnline = activeSession?.wsState == WsConnectionState.ONLINE || pcState.isOnline,
                            size = 15.dp,
                            cornerRadius = 5.dp,
                            showStatusDot = false,
                        )
                    }
                    val dotColor = when {
                        pcState == null -> palette.textMuted
                        activeSession?.wsState == WsConnectionState.ONLINE || pcState.isOnline -> palette.ok
                        activeSession?.wsState == WsConnectionState.RECONNECTING -> palette.warn
                        else -> palette.textMuted
                    }
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                    val activeProv = AiProvider.fromId(activeSession?.provider ?: activeProviderId)
                    val showProvBadge = activeProv != AiProvider.ANTIGRAVITY ||
                        (pcState?.providers?.count { it.enabled && it.installed } ?: 0) > 1
                    if (showProvBadge) {
                        val (pBg, pFg, _) = GravityTheme.providerBadgeColors(activeProv, palette.isDark)
                        Text(
                            text = activeProv.shortBadge,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = pFg,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(pBg)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    val sub = when {
                        pcState == null -> strings.tapToConnectPc
                        activeProject != null -> "${activeProject.name} · ${pcState.profile.displayName}"
                        else -> pcState.profile.displayName + if (pcState.isOnline) "" else " (${strings.statusOffline})"
                    }
                    Text(
                        text = sub,
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (pcState != null) {
                        TransportModeBadge(
                            mode = pcState.transportMode,
                            isOnline = pcState.isOnline,
                            isVietnamese = strings.isVietnamese,
                            rttMs = pcState.rttMs,
                        )
                    }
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

            // Right Actions: In-Chat Search + Diff + New Chat
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (rawItems.isNotEmpty()) {
                    IconButton(onClick = {
                        showInChatSearch = !showInChatSearch
                        if (!showInChatSearch) inChatQuery = ""
                    }) {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = "Search in chat",
                            tint = if (showInChatSearch) palette.accent else palette.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (pcState != null && pcState.isOnline) {
                    IconButton(onClick = {
                        coordinator.setFocusMode(
                            pcId = pcState.profile.id,
                            enabled = !pcState.focusMode,
                            turnOffDisplay = !pcState.focusMode,
                        )
                    }) {
                        Icon(
                            Icons.Outlined.Bedtime,
                            contentDescription = "Focus Mode",
                            tint = if (pcState.focusMode) palette.accent else palette.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (pcState != null && activeProject != null) {
                    IconButton(onClick = { showSmartRunSheet = true }) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = "Smart Run & Terminal", tint = palette.textPrimary)
                    }
                }
                if (pcState != null) {
                    Box {
                        IconButton(onClick = onOpenDiff) {
                            Icon(Icons.Outlined.Code, contentDescription = strings.openDiffCd, tint = palette.textPrimary)
                        }
                        if (activeProject?.dirty == true) {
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
                IconButton(onClick = { coordinator.startNewChat() }) {
                    Icon(Icons.Outlined.EditNote, contentDescription = strings.newChatCd, tint = palette.textPrimary)
                }
            }
        }

        // Smart Startup Soft Auto-Switch & Late-Online Notice Banner (EC-58, EC-61)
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
                        text = "WoL",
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

        // Focus Mode active ribbon: display off, keep PC awake & dedicated to client prompts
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
                    text = if (strings.isVietnamese) "Focus Mode — Màn hình PC tắt, giữ chạy ngầm" else "Focus Mode — Host display off, awake for prompts",
                    fontSize = 11.5.sp,
                    color = palette.onAccentContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (strings.isVietnamese) "Tắt màn hình" else "Blank",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { coordinator.turnOffHostDisplay(pcState.profile.id) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Text(
                    text = if (strings.isVietnamese) "Tắt" else "Off",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onAccentContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { coordinator.setFocusMode(pcState.profile.id, false, turnOffDisplay = false) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // Remote Host Update live progress ribbon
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

        // Gaming Mode lightweight indicator ribbon (Sprint 5)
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

        // In-chat search bar with context-preserving match counter & ▲/▼ jump (BUG-17 / EC-40)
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
                        onValueChange = { inChatQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 13.sp, color = palette.textPrimary),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (inChatQuery.isNotBlank()) {
                    val countLabel = if (searchMatchIndices.isEmpty()) "0/0" else "${activeMatchCursor + 1}/${searchMatchIndices.size}"
                    Text(
                        text = countLabel,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (searchMatchIndices.isEmpty()) palette.danger else palette.accent,
                    )
                    IconButton(
                        onClick = {
                            if (searchMatchIndices.isNotEmpty()) {
                                activeMatchCursor = (activeMatchCursor - 1 + searchMatchIndices.size) % searchMatchIndices.size
                            }
                        },
                        enabled = searchMatchIndices.isNotEmpty(),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Previous match", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            if (searchMatchIndices.isNotEmpty()) {
                                activeMatchCursor = (activeMatchCursor + 1) % searchMatchIndices.size
                            }
                        },
                        enabled = searchMatchIndices.isNotEmpty(),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Next match", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                    }
                }
                if (activeSessionKey != null) {
                    IconButton(
                        onClick = {
                            val md = coordinator.exportConversationMarkdown(activeSessionKey!!)
                            if (md.isNotBlank()) {
                                clipboard.setText(AnnotatedString(md))
                                coordinator.showToast(if (strings.isVietnamese) "Đã chép bản xuất Markdown (.md)" else "Exported Markdown copied")
                            }
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = "Export MD", tint = palette.accent, modifier = Modifier.size(17.dp))
                    }
                }
                IconButton(
                    onClick = { showInChatSearch = false; inChatQuery = "" },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close search", tint = palette.textMuted, modifier = Modifier.size(17.dp))
                }
            }
        }

        // Collapsible Live Plan Checklist pinned card (Sprint 7 + Sprint 22 collapsible toggle)
        if (!activeSession?.planSteps.isNullOrEmpty()) {
            val steps = activeSession!!.planSteps
            val doneCount = steps.count { it.status.equals("done", ignoreCase = true) || it.status.equals("completed", ignoreCase = true) }
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.panelElevated)
                        .clickable { planExpanded = !planExpanded }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (strings.isVietnamese) "Kế hoạch: $doneCount/${steps.size} bước" else "Plan: $doneCount/${steps.size} steps",
                        fontSize = 12.sp,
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
                    LivePlanChecklistCard(
                        steps = steps,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        // TurnSticky header when scrolled away from latest user question (EC-89)
        val stickyUserQuestion = remember(displayRows, listState.firstVisibleItemIndex, isAtBottom) {
            if (isAtBottom || listState.firstVisibleItemIndex == 0) null
            else displayRows
                .take(listState.firstVisibleItemIndex + 1)
                .lastOrNull { it is DisplayChatRow.SingleItem && it.item is ChatItem.UserMessage }
                ?.let { ((it as DisplayChatRow.SingleItem).item as ChatItem.UserMessage).text }
        }
        if (!stickyUserQuestion.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.panelElevated.copy(alpha = 0.94f))
                    .border(1.dp, palette.accent.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                    .clickable {
                        userPinnedBottom = true
                        scope.launch { listState.animateScrollToItem(bottomAnchorIndex) }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stickyUserQuestion,
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
            }
        }

        // History / QR Pairing Loading Banner (Sprint 8)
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
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(autoScrollNestedConnection),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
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
                                    onClick = { inspectedActivity = row },
                                )
                                is DisplayChatRow.SingleItem -> ChatItemView(
                                    item = row.item,
                                    codeFontSizeSp = settings.codeFontSizeSp,
                                    mediaBaseUrl = pcState?.activeUrl,
                                    accessToken = pcState?.profile?.accessToken,
                                    httpClient = coordinator.apiClient.httpClient(),
                                    onOpenFileLink = openFileLink,
                                    onSubmitChoice = { itemId, summary ->
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        activeSessionKey?.let { key ->
                                            coordinator.submitChoicePrompt(key, itemId, summary)
                                        }
                                    },
                                    onRetryPrompt = {
                                        // Find exact preceding UserMessage for THIS assistant turn (BUG-15 / EC-38)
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
                                        coordinator.showToast(
                                            if (strings.isVietnamese) "Đã chép văn bản thuần" else "Plain text copied",
                                        )
                                    },
                                    onEditUserMessage = { originalText ->
                                        editingPromptText = originalText
                                    },
                                    onOpenMessageActions = { isUser, text ->
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        actionSheetMessage = isUser to text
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
                                    onForkTurn = {
                                        val userTurnIdx = (rawItems.takeWhile { it.id != row.item.id }
                                            .count { it is ChatItem.UserMessage } - 1).coerceAtLeast(0)
                                        forkTurnIndex = userTurnIdx
                                    },
                                )
                            }
                        }
                    }
                    // Waiting for first token indicator (Sprint 8)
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
                    // Dedicated bottom anchor so scrolling to tail keeps the BOTTOM of long messages in view (BUG-08)
                    item(key = "bottom_anchor") {
                        Spacer(modifier = Modifier.height(1.dp))
                    }
                }
                if (!isAtBottom) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(palette.panelElevated)
                            .clickable {
                                userPinnedBottom = true
                                scope.launch { listState.animateScrollToItem(bottomAnchorIndex) }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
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

        // Next-Step wrap_up card (EC-86)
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

        // SteerFloat + Interactive QueueTail (EC-89)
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
                                .clickable { showSteerInput = !showSteerInput }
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
                                onValueChange = { steerInput = it },
                                singleLine = true,
                                placeholder = { Text(if (strings.isVietnamese) "Chỉ dẫn lượt kế..." else "Steer next stop...", fontSize = 12.sp) },
                                colors = GravityTheme.textFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                            GravityPrimaryButton(
                                enabled = steerInput.isNotBlank(),
                                onClick = {
                                    coordinator.steerSession(activeSession.key, steerInput, "next_stop")
                                    steerInput = ""
                                    showSteerInput = false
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

        // Sticky Approval Banner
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

        // Quick Reply Suggestion Chips (Sprint 7)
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

    inspectedActivity?.let { group ->
        ActivityDetailsSheet(
            group = group,
            onOpenFileLink = { parsed ->
                inspectedActivity = null
                openFileLink(parsed)
            },
            onCopy = { txt ->
                clipboard.setText(AnnotatedString(txt))
                coordinator.showToast(strings.copiedToast)
            },
            onDismiss = { inspectedActivity = null },
        )
    }

    actionSheetMessage?.let { (isUserMsg, msgText) ->
        MessageActionBottomSheet(
            isUserMessage = isUserMsg,
            text = msgText,
            onCopyMarkdown = {
                clipboard.setText(AnnotatedString(msgText))
                coordinator.showToast(strings.copiedToast)
                actionSheetMessage = null
            },
            onCopyPlain = {
                clipboard.setText(AnnotatedString(stripMarkdownToPlainText(msgText)))
                coordinator.showToast(if (strings.isVietnamese) "Đã chép văn bản thuần" else "Plain text copied")
                actionSheetMessage = null
            },
            onSelectText = {
                selectTextPayload = msgText
                actionSheetMessage = null
            },
            onEditResend = if (isUserMsg) {
                {
                    editingPromptText = msgText
                    actionSheetMessage = null
                }
            } else null,
            onQuoteReply = {
                val quoted = msgText.lines().take(3).joinToString("\n") { "> $it" } + "\n\n"
                pendingDraftText = quoted
                actionSheetMessage = null
            },
            onExportSession = if (activeSessionKey != null) {
                {
                    val md = coordinator.exportConversationMarkdown(activeSessionKey!!)
                    if (md.isNotBlank()) {
                        clipboard.setText(AnnotatedString(md))
                        coordinator.showToast(if (strings.isVietnamese) "Đã chép bản xuất Markdown" else "Markdown exported to clipboard")
                    }
                    actionSheetMessage = null
                }
            } else null,
            onDismiss = { actionSheetMessage = null },
        )
    }

    selectTextPayload?.let { selectableText ->
        SelectTextModalDialog(
            text = selectableText,
            onDismiss = { selectTextPayload = null },
        )
    }

    if (showControlSheet) {
        val isUpdatingCfg = activeSessionKey != null && busyActions.contains("patch_cfg:${activeSessionKey!!.sessionId}")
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
                selectedModel = modelId
                pcState?.let { pc ->
                    scope.launch { coordinator.updateSessionConfig(pc.profile.id, modelId, null) }
                }
            },
            onSelectMode = { mode ->
                selectedMode = mode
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
            onDismiss = { showControlSheet = false },
            onOpenProjectManager = onOpenProjectManager,
            activeProviderId = activeSession?.provider ?: activeProviderId,
            selectedEffort = activeSession?.reasoningEffort,
            onSelectEffort = { effort ->
                pcState?.let { pc ->
                    scope.launch { coordinator.updateSessionConfig(pc.profile.id, null, null, effort) }
                }
            },
            hasActiveSession = activeSessionKey != null,
            isHandingOff = activeSessionKey != null && busyActions.contains("handoff:${activeSessionKey!!.sessionId}"),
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
            isCarryingWorktree = activeSessionKey != null && busyActions.contains("carry_wt:${activeSessionKey!!.sessionId}"),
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
                showWorktreeMergeDialog = true
                mergeDryRunResp = null
                mergeError = null
                mergeBusy = true
                scope.launch {
                    coordinator.mergeWorktree(key.pcId, key.sessionId, dryRun = true, confirm = false)
                        .onSuccess { mergeDryRunResp = it }
                        .onFailure { mergeError = it.message }
                    mergeBusy = false
                }
            },
            onOpenWorktreeDelete = {
                val key = activeSessionKey ?: return@SessionControlSheet
                showWorktreeDeleteDialog = true
                deleteFactsResp = null
                deleteFactsLoading = true
                scope.launch {
                    coordinator.fetchWorktreeFacts(key.pcId, key.sessionId)
                        .onSuccess { deleteFactsResp = it }
                        .onFailure { err -> coordinator.showToast(err.message ?: strings.genericError) }
                    deleteFactsLoading = false
                }
            },
        )
    }

    if (showWorktreeMergeDialog && activeSessionKey != null) {
        val key = activeSessionKey!!
        val dry = mergeDryRunResp
        AlertDialog(
            onDismissRequest = { if (!mergeBusy) showWorktreeMergeDialog = false },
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
                        Text(mergeError!!, color = palette.danger, fontSize = 13.sp)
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
                        mergeBusy = true
                        scope.launch {
                            coordinator.mergeWorktree(key.pcId, key.sessionId, dryRun = false, confirm = true)
                                .onSuccess { res ->
                                    if (res.merged) {
                                        showWorktreeMergeDialog = false
                                        coordinator.showToast(res.message)
                                    } else {
                                        mergeDryRunResp = res
                                    }
                                }
                                .onFailure { mergeError = it.message }
                            mergeBusy = false
                        }
                    },
                ) {
                    Text(if (strings.isVietnamese) "Xác nhận Merge" else "Confirm Merge", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { showWorktreeMergeDialog = false }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }

    if (showWorktreeDeleteDialog && activeSessionKey != null) {
        val key = activeSessionKey!!
        val facts = deleteFactsResp
        AlertDialog(
            onDismissRequest = { if (!deleteWorktreeBusy) showWorktreeDeleteDialog = false },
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
                        deleteWorktreeBusy = true
                        scope.launch {
                            coordinator.deleteWorktree(key.pcId, key.sessionId)
                                .onSuccess { res ->
                                    showWorktreeDeleteDialog = false
                                    coordinator.showToast(res.message)
                                }
                                .onFailure { err -> coordinator.showToast(err.message ?: strings.genericError) }
                            deleteWorktreeBusy = false
                        }
                    },
                ) {
                    Text(if (strings.isVietnamese) "Xóa Worktree" else "Delete", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { showWorktreeDeleteDialog = false }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            onQrDetected = { raw ->
                showQrScanner = false
                val parsed = QrPayloadParser.parse(raw)
                if (parsed == null) {
                    coordinator.showToast(strings.invalidQrToast)
                } else if (parsed.isPairV2) {
                    coordinator.beginPairV2(parsed) {
                        coordinator.showToast(strings.pairedPcToast(it.displayName))
                    }
                } else if (!parsed.pin.isNullOrBlank()) {
                    scope.launch {
                        isPairingQr = true
                        try {
                            val res = coordinator.pairAndSavePc(
                                rawUrl = parsed.baseUrl,
                                pin = parsed.pin,
                                extraTailscaleUrl = parsed.tailscaleUrl,
                            )
                            res.onSuccess { coordinator.showToast(strings.pairedPcToast(it.displayName)) }
                                .onFailure { err -> coordinator.showToast(strings.qrPairFailedToast(err.message ?: strings.genericError)) }
                        } finally {
                            isPairingQr = false
                        }
                    }
                } else {
                    onJumpToPcs()
                }
            },
            onDismiss = { showQrScanner = false },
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
            onDismiss = { previewFileLink = null },
        )
    }

    val editTarget = editingPromptText
    if (editTarget != null) {
        var editedText by remember(editTarget) { mutableStateOf(editTarget) }
        AlertDialog(
            onDismissRequest = { editingPromptText = null },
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
                        editingPromptText = null
                    },
                ) {
                    Text(if (strings.isVietnamese) "Gửi lại" else "Resend", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GravityOutlinedButton(
                        onClick = {
                            pendingDraftText = editedText
                            editingPromptText = null
                        },
                    ) {
                        Text(if (strings.isVietnamese) "Vào ô nhập" else "To composer", maxLines = 1, softWrap = false)
                    }
                    GravityOutlinedButton(onClick = { editingPromptText = null }) {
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
            onInsertDiagnosisIntoComposer = { draft ->
                pendingDraftText = draft
            },
            onDismiss = { showSmartRunSheet = false },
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
            onDismiss = { sideChatAnchor = null },
        )
    }

    val forkIdx = forkTurnIndex
    if (forkIdx != null && activeSession != null) {
        AlertDialog(
            onDismissRequest = { forkTurnIndex = null },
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
                        text = if (strings.isVietnamese) "Chọn AI engine đích (mang tối đa 8 KB ngữ cảnh):" else "Select target engine (carries <= 8 KB transcript):",
                        fontSize = 12.5.sp,
                        color = palette.textSecondary,
                    )
                    listOf("antigravity" to "Antigravity", "claude_code" to "Claude Code", "codex" to "Codex").forEach { (pid, label) ->
                        GravityOutlinedButton(
                            onClick = {
                                coordinator.forkSessionAtTurn(activeSession.key, forkIdx, pid)
                                forkTurnIndex = null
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
                GravityOutlinedButton(onClick = { forkTurnIndex = null }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
                }
            },
        )
    }
}
