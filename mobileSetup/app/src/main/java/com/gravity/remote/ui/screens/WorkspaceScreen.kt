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
import com.gravity.remote.data.model.AppSettings
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.FileTreeEntryDto
import com.gravity.remote.data.model.ProjectCapabilitiesResponse
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.PromptImageAttachment
import com.gravity.remote.data.remote.MultiPcCoordinator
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
import com.gravity.remote.ui.components.ParsedFileLink
import com.gravity.remote.ui.components.PcAvatarIcon
import com.gravity.remote.ui.components.QrScannerDialog
import com.gravity.remote.ui.components.RemoteAuthImage
import com.gravity.remote.ui.components.ResourceCardView
import com.gravity.remote.ui.components.SessionControlSheet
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

sealed class DisplayChatRow {
    abstract val id: String

    data class SingleItem(
        val item: ChatItem,
        override val id: String = item.id,
    ) : DisplayChatRow()

    data class ActivityGroup(
        override val id: String,
        val steps: List<ChatItem>,
        val isActive: Boolean,
        val isCurrentlyThinking: Boolean,
        val toolCount: Int,
        val thoughtCount: Int,
    ) : DisplayChatRow()
}

fun collapseChatDisplayItems(items: List<ChatItem>): List<DisplayChatRow> {
    if (items.isEmpty()) return emptyList()
    val out = ArrayList<DisplayChatRow>(items.size)
    val buffer = ArrayList<ChatItem>()
    val seenIds = HashSet<String>(items.size)

    fun uniqueId(base: String): String {
        val clean = base.ifBlank { "row" }
        if (seenIds.add(clean)) return clean
        var n = 2
        while (!seenIds.add("${clean}#$n")) n++
        return "${clean}#$n"
    }

    fun flushBuffer() {
        if (buffer.isEmpty()) return
        val firstId = buffer.first().id
        val last = buffer.last()
        val anyStreamingThought = buffer.any { it is ChatItem.ThoughtBlock && it.isStreaming }
        val anyRunningTool = buffer.any { it is ChatItem.ToolCallItem && it.status == "running" }
        val isActive = anyStreamingThought || anyRunningTool
        val isCurrentlyThinking = when {
            anyRunningTool -> false
            last is ChatItem.ThoughtBlock && last.isStreaming -> true
            else -> anyStreamingThought
        }
        val toolCount = buffer.count { it is ChatItem.ToolCallItem }
        val thoughtCount = buffer.count { it is ChatItem.ThoughtBlock }
        out += DisplayChatRow.ActivityGroup(
            id = uniqueId("act_$firstId"),
            steps = buffer.toList(),
            isActive = isActive,
            isCurrentlyThinking = isCurrentlyThinking,
            toolCount = toolCount,
            thoughtCount = thoughtCount,
        )
        buffer.clear()
    }

    for (item in items) {
        if (item is ChatItem.ThoughtBlock || item is ChatItem.ToolCallItem) {
            buffer += item
        } else {
            flushBuffer()
            out += DisplayChatRow.SingleItem(item, id = uniqueId(item.id))
        }
    }
    flushBuffer()
    return out
}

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
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val activeSessionKey by coordinator.activeSessionKey.collectAsState()
    val pcStateValue by coordinator.activePcFlow.collectAsState()
    val activeSessionValue by coordinator.activeSessionFlow.collectAsState()
    val pcState = pcStateValue
    val activeSession = activeSessionValue
    val settings by coordinator.settings.collectAsState()
    val busyActions by coordinator.busyActions.collectAsState()
    val pendingVoiceLaunchNonce by coordinator.pendingVoiceLaunchNonce.collectAsState()
    val pendingAlerts by coordinator.pendingApprovals.collectAsState()
    val projectFilesMap by coordinator.projectFiles.collectAsState()
    val projectCapsMap by coordinator.projectCapabilities.collectAsState()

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
    var showControlSheet by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var isPairingQr by remember { mutableStateOf(false) }
    var inspectedActivity by remember { mutableStateOf<DisplayChatRow.ActivityGroup?>(null) }
    var showInChatSearch by remember { mutableStateOf(false) }
    var inChatQuery by remember(activeSessionKey) { mutableStateOf("") }
    var editingPromptText by remember { mutableStateOf<String?>(null) }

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

        // Live Plan Checklist pinned card (Sprint 7)
        if (!activeSession?.planSteps.isNullOrEmpty()) {
            LivePlanChecklistCard(
                steps = activeSession!!.planSteps,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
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
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            onQrDetected = { raw ->
                showQrScanner = false
                val parsed = QrPayloadParser.parse(raw)
                if (parsed == null) {
                    coordinator.showToast(strings.invalidQrToast)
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
}

@Composable
private fun ActivityLineItem(
    group: DisplayChatRow.ActivityGroup,
    sessionRunning: Boolean,
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val active = group.isActive || (sessionRunning && group.steps.any {
        (it is ChatItem.ThoughtBlock && it.isStreaming) ||
            (it is ChatItem.ToolCallItem && it.status == "running")
    })

    val activeTool = group.steps.lastOrNull { it is ChatItem.ToolCallItem && it.status == "running" } as? ChatItem.ToolCallItem
        ?: group.steps.lastOrNull { it is ChatItem.ToolCallItem } as? ChatItem.ToolCallItem
    val liveToolTarget = activeTool?.locations?.firstOrNull()?.substringAfterLast('/')?.substringAfterLast('\\')
    val label = when {
        active && activeTool != null && !liveToolTarget.isNullOrBlank() ->
            "${activeTool.name} · $liveToolTarget"
        active && activeTool != null ->
            "${activeTool.name}..."
        active && group.isCurrentlyThinking -> strings.activityThinkingNow
        active -> strings.activityExecutingNow
        group.toolCount > 0 -> strings.activityDoneSteps(group.toolCount)
        else -> strings.activityThoughtDone
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (active) {
            val pulse = rememberInfiniteTransition(label = "activity_pulse")
            val dotAlpha by pulse.animateFloat(
                initialValue = 0.35f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
                label = "dot_alpha",
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(palette.accent),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(palette.textMuted.copy(alpha = 0.65f)),
            )
        }
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (active) palette.textSecondary else palette.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        // Always show chevron so users can inspect live tool details while running (BUG-21)
        Icon(
            Icons.Outlined.KeyboardArrowDown,
            contentDescription = null,
            tint = if (active) palette.accent else palette.textMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityDetailsSheet(
    group: DisplayChatRow.ActivityGroup,
    onOpenFileLink: (ParsedFileLink) -> Unit,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = strings.activitySheetTitle,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
            group.steps.forEach { step ->
                when (step) {
                    is ChatItem.ThoughtBlock -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.panelElevated)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = strings.activityThoughtSection,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                            )
                            Text(
                                text = step.text,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = palette.textSecondary,
                            )
                        }
                    }
                    is ChatItem.ToolCallItem -> {
                        var expandArgs by remember(step.id) { mutableStateOf(false) }
                        val statusColor = when (step.status.lowercase()) {
                            "running" -> palette.warn
                            "error", "failed" -> palette.danger
                            else -> palette.ok
                        }
                        val statusText = when (step.status.lowercase()) {
                            "running" -> strings.activityStepRunning
                            "error", "failed" -> strings.activityStepError
                            else -> strings.activityStepDone
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.panelElevated)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = step.name,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                Text(
                                    text = statusText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = statusColor,
                                )
                            }
                            if (step.locations.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    step.locations.forEach { loc ->
                                        val shortName = loc.substringAfterLast('/').substringAfterLast('\\')
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(palette.accentContainer)
                                                .clickable {
                                                    val parsed = parseFileLinkUri(loc) ?: ParsedFileLink(path = loc, startLine = null, endLine = null, isImage = false)
                                                    onOpenFileLink(parsed)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(Icons.Outlined.Code, null, tint = palette.onAccentContainer, modifier = Modifier.size(13.dp))
                                            Text(shortName, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.onAccentContainer)
                                        }
                                    }
                                }
                            }
                            if (!step.diffOld.isNullOrBlank() || !step.diffNew.isNullOrBlank()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.codeBg)
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    step.diffOld?.lines()?.take(8)?.forEach { line ->
                                        Text(
                                            text = "- $line",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = palette.diffDelText,
                                            modifier = Modifier.fillMaxWidth().background(palette.diffDelBg).padding(horizontal = 4.dp),
                                        )
                                    }
                                    step.diffNew?.lines()?.take(8)?.forEach { line ->
                                        Text(
                                            text = "+ $line",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = palette.diffAddText,
                                            modifier = Modifier.fillMaxWidth().background(palette.diffAddBg).padding(horizontal = 4.dp),
                                        )
                                    }
                                }
                            }
                            if (step.argsPretty.isNotBlank()) {
                                Text(
                                    text = step.argsPretty,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = palette.textMuted,
                                    maxLines = if (expandArgs) Int.MAX_VALUE else 6,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (step.argsPretty.lines().size > 6 || step.argsPretty.length > 260) {
                                        Text(
                                            text = if (expandArgs) {
                                                if (strings.isVietnamese) "Thu gọn" else "Collapse"
                                            } else {
                                                if (strings.isVietnamese) "Xem đầy đủ" else "Show full args"
                                            },
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.accent,
                                            modifier = Modifier.clickable { expandArgs = !expandArgs }.padding(vertical = 4.dp),
                                        )
                                    } else {
                                        Spacer(Modifier.width(1.dp))
                                    }
                                    Text(
                                        text = if (strings.isVietnamese) "Chép tham số" else "Copy args",
                                        fontSize = 11.5.sp,
                                        color = palette.textSecondary,
                                        modifier = Modifier.clickable { onCopy(step.argsPretty) }.padding(vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkspaceComposer(
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    selectedMode: AgentMode,
    isRunning: Boolean,
    contextUsed: Long?,
    contextSize: Long?,
    projectFiles: List<FileTreeEntryDto>,
    projectCaps: ProjectCapabilitiesResponse?,
    settings: AppSettings,
    draftScopeKey: String = "",
    initialDraft: String = "",
    onDraftChanged: (String) -> Unit = {},
    pendingDraftText: String?,
    onConsumePendingDraft: () -> Unit,
    pendingVoiceLaunchNonce: String? = null,
    onConsumeVoiceLaunch: () -> Unit = {},
    onOpenControlSheet: () -> Unit,
    onCancelTurn: () -> Unit,
    onToast: (String) -> Unit,
    onSend: (String, List<PromptImageAttachment>) -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var promptText by remember(draftScopeKey) { mutableStateOf(initialDraft) }
    // Key attachments by draftScopeKey so switching conversations never leaks images (BUG-19 / EC-39)
    val attachedImages = remember(draftScopeKey) { mutableStateListOf<PromptImageAttachment>() }
    var pendingCameraUri by remember(draftScopeKey) { mutableStateOf<Uri?>(null) }
    var isEncodingImage by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(promptText, draftScopeKey) {
        if (draftScopeKey.isNotBlank()) {
            onDraftChanged(promptText)
        }
    }

    LaunchedEffect(pendingDraftText) {
        if (!pendingDraftText.isNullOrBlank()) {
            promptText = pendingDraftText
            onConsumePendingDraft()
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isEncodingImage = true
                try {
                    var failedCount = 0
                    for (uri in uris) {
                        val img = encodeUriToAttachment(context, uri)
                        if (img != null) attachedImages.add(img) else failedCount++
                    }
                    if (failedCount > 0) onToast(strings.photoReadError)
                } finally {
                    isEncodingImage = false
                }
            }
        }
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            scope.launch {
                isEncodingImage = true
                try {
                    val img = encodeUriToAttachment(context, uri, namePrefix = "camera")
                    if (img != null) attachedImages.add(img)
                    else onToast(strings.photoReadError)
                } finally {
                    isEncodingImage = false
                }
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                promptText = if (promptText.isBlank()) spoken else "$promptText $spoken"
            }
        }
    }

    LaunchedEffect(pendingVoiceLaunchNonce) {
        if (pendingVoiceLaunchNonce != null) {
            onConsumeVoiceLaunch()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, strings.voicePromptTitle)
            }
            runCatching { voiceLauncher.launch(intent) }
                .onFailure { onToast(strings.voiceNotSupported) }
        }
    }

    val slashMatches = remember(promptText, projectCaps, settings.slashTemplates, strings.isVietnamese) {
        if (!promptText.startsWith("/") || promptText.contains(" ") || promptText.contains("\n")) {
            emptyList()
        } else {
            val q = promptText.removePrefix("/").lowercase()
            val dynamic = projectCaps?.acp_commands.orEmpty().map {
                Triple("/${it.name}", it.description, "/${it.name} ")
            }
            val skills = projectCaps?.skills.orEmpty().map {
                Triple("/${it.name}", it.description.ifBlank { "Skill (${it.source})" }, "/${it.name} ")
            }
            val templates = settings.slashTemplates.map {
                Triple(it.command, strings.slashDescription(it.id, it.description), it.templateText)
            }
            (dynamic + templates + skills)
                .distinctBy { it.first.lowercase() }
                .filter { q.isEmpty() || it.first.lowercase().contains(q) || it.second.lowercase().contains(q) }
                .take(6)
        }
    }

    val atToken = remember(promptText) {
        val lastSpace = promptText.lastIndexOfAny(charArrayOf(' ', '\n'))
        val token = promptText.substring(lastSpace + 1)
        if (token.startsWith("@")) token.drop(1) else null
    }

    val fileMatches = remember(atToken, projectFiles) {
        if (atToken == null || projectFiles.isEmpty()) emptyList()
        else {
            val q = atToken.lowercase()
            projectFiles.filter { q.isEmpty() || it.path.lowercase().contains(q) }.take(7)
        }
    }

    if (slashMatches.isNotEmpty()) {
        AutocompleteCard {
            slashMatches.forEach { (cmd, desc, tpl) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { promptText = tpl }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(cmd, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    Text(desc, fontSize = 12.sp, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    } else if (fileMatches.isNotEmpty()) {
        AutocompleteCard {
            fileMatches.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val lastSpace = promptText.lastIndexOfAny(charArrayOf(' ', '\n'))
                            val prefix = if (lastSpace >= 0) promptText.substring(0, lastSpace + 1) else ""
                            promptText = "$prefix@${entry.path} "
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.AttachFile, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                    Text(entry.path, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(28.dp),
        color = palette.panelSurface,
        tonalElevation = 0.dp,
        shadowElevation = if (palette.isDark) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (attachedImages.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    attachedImages.forEach { img ->
                        val thumbBmp = remember(img.id) {
                            runCatching {
                                val bytes = Base64.decode(img.base64Data, Base64.DEFAULT)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }.getOrNull()
                        }
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.panelElevated)
                                .border(1.dp, palette.border, RoundedCornerShape(12.dp)),
                        ) {
                            if (thumbBmp != null) {
                                Image(
                                    bitmap = thumbBmp.asImageBitmap(),
                                    contentDescription = img.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    Icons.Outlined.Image,
                                    contentDescription = img.name,
                                    tint = palette.accent,
                                    modifier = Modifier.align(Alignment.Center).size(22.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(3.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.68f))
                                    .clickable { attachedImages.remove(img) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = strings.removeImageCd,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                if (promptText.isEmpty()) {
                    Text(
                        text = if (pcState == null) strings.composerPlaceholderNoPc else strings.composerPlaceholder,
                        fontSize = 15.5.sp,
                        color = palette.textMuted,
                    )
                }
                BasicTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    textStyle = TextStyle(fontSize = 15.5.sp, lineHeight = 22.sp, color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.accent),
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(palette.panelElevated)
                            .clickable { showToolsSheet = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = strings.attachToolsCd, tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(palette.panelElevated)
                            .clickable(onClick = onOpenControlSheet)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        val modeDot = when (selectedMode) {
                            AgentMode.AUTO -> palette.danger
                            AgentMode.ACCEPT_EDITS -> palette.warn
                            AgentMode.PLAN -> palette.accent
                            AgentMode.DEFAULT -> palette.ok
                        }
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(modeDot))
                        Text(
                            text = strings.modeShortLabel(selectedMode),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    if (contextUsed != null && contextSize != null && contextSize > 0L) {
                        val pct = ((contextUsed * 100L) / contextSize).coerceIn(0L, 100L)
                        Text(
                            text = "${pct}${strings.contextPctSuffix}",
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (promptText.isBlank() && attachedImages.isEmpty() && !isRunning) {
                        IconButton(
                            onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, strings.voicePromptTitle)
                                }
                                runCatching { voiceLauncher.launch(intent) }
                                    .onFailure { onToast(strings.voiceNotSupported) }
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Outlined.Mic, contentDescription = strings.voiceInputCd, tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                        }
                    }

                    val canSend = (promptText.isNotBlank() || attachedImages.isNotEmpty()) && pcState != null && activeProject != null
                    // Keep Stop button AND allow queuing/steering prompts while AI is running (BUG-20 / EC-42a)
                    if (isRunning) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(palette.dangerContainer)
                                .clickable(onClick = onCancelTurn),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = strings.stopCd, tint = palette.onDangerContainer, modifier = Modifier.size(19.dp))
                        }
                    }
                    if (!isRunning || canSend) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (canSend) palette.primaryButtonBg else palette.panelElevated)
                                .clickable(enabled = canSend) {
                                    val msg = promptText
                                    val imgs = attachedImages.toList()
                                    promptText = ""
                                    attachedImages.clear()
                                    onSend(msg, imgs)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.ArrowUpward,
                                contentDescription = if (isRunning) {
                                    if (strings.isVietnamese) "Xếp hàng gửi tiếp" else "Queue next prompt"
                                } else {
                                    strings.sendCd
                                },
                                tint = if (canSend) palette.primaryButtonText else palette.textMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showToolsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showToolsSheet = false },
            containerColor = palette.panelSurface,
            contentColor = palette.textPrimary,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(strings.toolsSheetTitle, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ToolTile(
                        icon = Icons.Outlined.Image,
                        label = strings.photoLibrary,
                        modifier = Modifier.weight(1f),
                    ) {
                        showToolsSheet = false
                        pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    ToolTile(
                        icon = Icons.Outlined.CameraAlt,
                        label = strings.takePhoto,
                        modifier = Modifier.weight(1f),
                    ) {
                        showToolsSheet = false
                        val uri = createTempCameraUri(context)
                        if (uri != null) {
                            pendingCameraUri = uri
                            runCatching { takePhotoLauncher.launch(uri) }
                                .onFailure { onToast(strings.photoReadError) }
                        } else {
                            onToast(strings.photoReadError)
                        }
                    }
                    ToolTile(
                        icon = Icons.Outlined.AttachFile,
                        label = strings.insertFileRef,
                        modifier = Modifier.weight(1f),
                    ) {
                        showToolsSheet = false
                        promptText = if (promptText.isEmpty() || promptText.endsWith(" ")) "${promptText}@" else "$promptText @"
                    }
                    ToolTile(
                        icon = Icons.Outlined.Bolt,
                        label = strings.slashCommands,
                        modifier = Modifier.weight(1f),
                    ) {
                        showToolsSheet = false
                        promptText = "/"
                    }
                }

                val quickCmds = projectCaps?.quick_commands.orEmpty()
                if (quickCmds.isNotEmpty()) {
                    Text(strings.projectTasks, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textMuted, modifier = Modifier.padding(top = 4.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        quickCmds.forEach { qc ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.panelElevated)
                                    .clickable {
                                        showToolsSheet = false
                                        onSend(qc.prompt, emptyList())
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                Text(qc.label, fontSize = 13.sp, color = palette.textPrimary)
                            }
                        }
                    }
                }

                val mcps = projectCaps?.mcp_servers.orEmpty().filter { it.enabled }
                if (mcps.isNotEmpty()) {
                    Text(
                        text = strings.enabledMcpsPrefix + mcps.joinToString(", ") { it.name },
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyNewChatHero(
    pcState: PcRuntimeState?,
    activeProjectName: String?,
    activeBranch: String?,
    onScanQr: () -> Unit,
    onOpenPcs: () -> Unit,
    onOpenProjectOrControl: () -> Unit,
    onWakePc: () -> Unit,
    onStarterPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_brand_logo),
            contentDescription = strings.appName,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)),
        )
        Spacer(Modifier.height(16.dp))

        if (pcState == null) {
            Text(
                text = strings.heroWelcomeNoPc,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = strings.heroSubtitleNoPc,
                fontSize = 14.sp,
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GravityPrimaryButton(onClick = onScanQr) {
                    Icon(Icons.Outlined.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.scanQr, maxLines = 1, softWrap = false)
                }
                GravityOutlinedButton(onClick = onOpenPcs) {
                    Icon(Icons.Outlined.Wifi, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.findPc, maxLines = 1, softWrap = false)
                }
            }
        } else {
            Text(
                text = strings.heroGreeting,
                fontSize = 23.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))

            val projLabel = buildString {
                append(activeProjectName ?: strings.noProjectSelected)
                if (!activeBranch.isNullOrBlank()) append(" ($activeBranch)")
                append(" · ${pcState.profile.displayName}")
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.panelSurface)
                    .clickable(onClick = onOpenProjectOrControl)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = palette.accent, modifier = Modifier.size(14.dp))
                Text(
                    text = projLabel,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!pcState.isOnline && !pcState.profile.macAddress.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                GravityOutlinedButton(onClick = onWakePc) {
                    Text(strings.wakePc, fontSize = 12.5.sp, color = palette.accent, maxLines = 1, softWrap = false)
                }
            }

            Spacer(Modifier.height(26.dp))
            val starters = listOf(
                strings.starterStatusLabel to strings.starterStatusPrompt,
                strings.starterTestLabel to strings.starterTestPrompt,
                strings.starterReviewLabel to strings.starterReviewPrompt,
                strings.starterExplainLabel to strings.starterExplainPrompt,
            )
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                starters.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { (label, prompt) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(palette.panelSurface)
                                    .clickable { onStarterPrompt(prompt) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    color = palette.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatItemView(
    item: ChatItem,
    codeFontSizeSp: Int,
    mediaBaseUrl: String? = null,
    accessToken: String? = null,
    httpClient: OkHttpClient? = null,
    onOpenFileLink: ((ParsedFileLink) -> Unit)? = null,
    onSubmitChoice: ((String, String) -> Unit)? = null,
    onRetryPrompt: (() -> Unit)? = null,
    onExportMarkdown: (() -> Unit)? = null,
    onCopy: (String) -> Unit,
    onCopyPlain: ((String) -> Unit)? = null,
    onEditUserMessage: ((String) -> Unit)? = null,
    onOpenMessageActions: ((Boolean, String) -> Unit)? = null,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    when (item) {
        is ChatItem.UserMessage -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.Bottom,
            ) {
                if (onEditUserMessage != null && item.text.isNotBlank()) {
                    IconButton(
                        onClick = { onEditUserMessage(item.text) },
                        modifier = Modifier.size(40.dp).padding(end = 2.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = if (strings.isVietnamese) "Chỉnh sửa & gửi lại" else "Edit & resend",
                            tint = palette.textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                // Removed accidental single-tap copy; long-press opens Message Action Sheet (BUG-16 / EC-38)
                Column(
                    modifier = Modifier
                        .widthIn(max = 305.dp)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp))
                        .background(palette.userBubbleBg)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                if (item.text.isNotBlank()) onOpenMessageActions?.invoke(true, item.text)
                            },
                        )
                        .padding(horizontal = 15.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (item.attachments.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item.attachments.forEach { att ->
                                RemoteAuthImage(
                                    rawUrl = att.url,
                                    alt = att.filename,
                                    baseUrl = mediaBaseUrl,
                                    accessToken = accessToken,
                                    httpClient = httpClient,
                                    maxHeight = 120.dp,
                                    modifier = Modifier.width(120.dp),
                                )
                            }
                        }
                    }
                    if (item.text.isNotBlank()) {
                        Text(item.text, fontSize = 15.sp, lineHeight = 22.sp, color = palette.userBubbleText)
                    }
                    if (item.isPending || (item.hasImages && item.attachments.isEmpty())) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (item.isPending) {
                                Icon(Icons.Outlined.Schedule, null, tint = palette.textMuted, modifier = Modifier.size(12.dp))
                                Text(strings.waitingConnection, fontSize = 10.5.sp, color = palette.textMuted)
                            } else if (item.hasImages) {
                                Icon(Icons.Outlined.Image, null, tint = palette.textMuted, modifier = Modifier.size(12.dp))
                                Text(strings.imageAttached, fontSize = 10.5.sp, color = palette.textMuted)
                            }
                        }
                    }
                }
            }
        }
        is ChatItem.AssistantMessage -> {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MarkdownCodeView(
                    markdown = item.text,
                    codeFontSizeSp = codeFontSizeSp,
                    isStreaming = item.isStreaming,
                    onOpenFileLink = onOpenFileLink,
                    mediaBaseUrl = mediaBaseUrl,
                    accessToken = accessToken,
                    httpClient = httpClient,
                )
                if (!item.isStreaming && item.text.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { onCopy(item.text) },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = strings.copyCd, tint = palette.textMuted, modifier = Modifier.size(16.dp))
                        }
                        if (onCopyPlain != null) {
                            IconButton(
                                onClick = { onCopyPlain(item.text) },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Subject,
                                    contentDescription = if (strings.isVietnamese) "Chép văn bản thuần" else "Copy plain text",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        if (onRetryPrompt != null) {
                            IconButton(
                                onClick = onRetryPrompt,
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Retry", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        if (onOpenMessageActions != null) {
                            IconButton(
                                onClick = { onOpenMessageActions(false, item.text) },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.MoreHoriz,
                                    contentDescription = if (strings.isVietnamese) "Thêm thao tác" else "More actions",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                        if (onExportMarkdown != null) {
                            IconButton(
                                onClick = onExportMarkdown,
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = "Export Markdown", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        val turnStats = formatTurnStats(item.durationMs, item.text.length)
                        if (turnStats != null) {
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = turnStats,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        is ChatItem.MediaBlock -> {
            RemoteAuthImage(
                rawUrl = item.url,
                alt = item.alt,
                baseUrl = mediaBaseUrl,
                accessToken = accessToken,
                httpClient = httpClient,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        is ChatItem.ResourceCard -> {
            ResourceCardView(
                item = item,
                onOpenFile = { parsed -> onOpenFileLink?.invoke(parsed) },
            )
        }
        is ChatItem.ChoicePrompt -> {
            InteractiveChoiceCard(
                item = item,
                onSubmit = { summary -> onSubmitChoice?.invoke(item.id, summary) },
            )
        }
        is ChatItem.SystemNotice -> {
            val bg = if (item.isError) palette.dangerContainer else palette.okContainer
            val fg = if (item.isError) palette.onDangerContainer else palette.onOkContainer
            val icon = if (item.isError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircleOutline
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Text(
                    text = item.text,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = fg,
                )
            }
        }
        is ChatItem.ThoughtBlock, is ChatItem.ToolCallItem -> Unit
    }
}

@Composable
private fun AutocompleteCard(content: @Composable () -> Unit) {
    val palette = GravityTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .heightIn(max = 220.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(palette.panelSurface),
    ) {
        content()
    }
}

@Composable
private fun ToolTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(palette.panelElevated)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(20.dp))
        Text(label, fontSize = 11.5.sp, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun findPrecedingUserMessage(
    items: List<ChatItem>,
    targetItemId: String,
): ChatItem.UserMessage? {
    val idx = items.indexOfFirst { it.id == targetItemId }
    if (idx <= 0) return items.lastOrNull { it is ChatItem.UserMessage } as? ChatItem.UserMessage
    for (i in (idx - 1) downTo 0) {
        val candidate = items[i]
        if (candidate is ChatItem.UserMessage) return candidate
    }
    return null
}

internal fun findMatchingDisplayRowIndices(
    rows: List<DisplayChatRow>,
    query: String,
): List<Int> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    return rows.mapIndexedNotNull { idx, row ->
        val matched = when (row) {
            is DisplayChatRow.SingleItem -> when (val it = row.item) {
                is ChatItem.UserMessage -> it.text.lowercase().contains(q)
                is ChatItem.AssistantMessage -> it.text.lowercase().contains(q)
                is ChatItem.SystemNotice -> it.text.lowercase().contains(q)
                is ChatItem.ResourceCard -> it.name.lowercase().contains(q) || it.uri.lowercase().contains(q)
                else -> false
            }
            is DisplayChatRow.ActivityGroup -> row.steps.any {
                (it is ChatItem.ToolCallItem && it.name.lowercase().contains(q)) ||
                    (it is ChatItem.ThoughtBlock && it.text.lowercase().contains(q))
            }
        }
        if (matched) idx else null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageActionBottomSheet(
    isUserMessage: Boolean,
    text: String,
    onCopyMarkdown: () -> Unit,
    onCopyPlain: () -> Unit,
    onSelectText: () -> Unit,
    onEditResend: (() -> Unit)?,
    onQuoteReply: () -> Unit,
    onExportSession: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (isUserMessage) {
                    if (strings.isVietnamese) "Thao tác tin nhắn" else "Message actions"
                } else {
                    if (strings.isVietnamese) "Thao tác câu trả lời" else "Response actions"
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            )
            MessageActionRow(Icons.Outlined.ContentCopy, if (strings.isVietnamese) "Chép Markdown" else "Copy Markdown", onCopyMarkdown)
            MessageActionRow(Icons.AutoMirrored.Outlined.Subject, if (strings.isVietnamese) "Chép văn bản thuần" else "Copy plain text", onCopyPlain)
            MessageActionRow(Icons.Outlined.SelectAll, if (strings.isVietnamese) "Chọn một phần văn bản" else "Select text", onSelectText)
            if (onEditResend != null) {
                MessageActionRow(Icons.Outlined.Edit, if (strings.isVietnamese) "Chỉnh sửa & gửi lại" else "Edit & resend", onEditResend)
            }
            MessageActionRow(Icons.Outlined.FormatQuote, if (strings.isVietnamese) "Trích dẫn trả lời" else "Quote reply", onQuoteReply)
            if (onExportSession != null) {
                MessageActionRow(Icons.Outlined.Download, if (strings.isVietnamese) "Xuất cuộc trò chuyện (.md)" else "Export chat (.md)", onExportSession)
            }
        }
    }
}

@Composable
private fun MessageActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
        Text(label, fontSize = 14.5.sp, color = palette.textPrimary)
    }
}

@Composable
private fun SelectTextModalDialog(
    text: String,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        title = {
            Text(
                text = if (strings.isVietnamese) "Chọn văn bản" else "Select text",
                color = palette.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                SelectionContainer {
                    Text(
                        text = text,
                        fontSize = 14.5.sp,
                        lineHeight = 22.sp,
                        color = palette.textPrimary,
                    )
                }
            }
        },
        confirmButton = {
            GravityTonalButton(onClick = onDismiss) {
                Text(if (strings.isVietnamese) "Xong" else "Done")
            }
        },
    )
}

private fun createTempCameraUri(context: Context): Uri? = runCatching {
    val dir = File(context.cacheDir, "camera_temp").apply { mkdirs() }
    val file = File(dir, "cam_${System.currentTimeMillis()}.jpg")
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}.getOrNull()

private suspend fun encodeUriToAttachment(
    context: Context,
    uri: Uri,
    namePrefix: String = "photo",
): PromptImageAttachment? =
    withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            val orientation = runCatching {
                ExifInterface(ByteArrayInputStream(raw)).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            // Sample decode first to prevent OOM on 12MP+ camera photos (BUG-19 / EC-39)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            var sample = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sample > 2400) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts) ?: return@runCatching null
            val rotated = applyExifOrientation(decoded, orientation)
            encodeBitmapToAttachment(rotated, "${namePrefix}_${System.currentTimeMillis()}.jpg")
        }.getOrNull()
    }

private fun applyExifOrientation(bmp: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        else -> return bmp
    }
    return runCatching {
        Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
    }.getOrDefault(bmp)
}

private suspend fun encodeBitmapToAttachment(bitmap: Bitmap, name: String): PromptImageAttachment =
    withContext(Dispatchers.IO) {
        val maxDim = 1600
        val w = bitmap.width
        val h = bitmap.height
        val scaled = if (w > maxDim || h > maxDim) {
            val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
            Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
        } else bitmap
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 86, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        PromptImageAttachment(
            id = UUID.randomUUID().toString(),
            name = name,
            mimeType = "image/jpeg",
            base64Data = b64,
        )
    }
