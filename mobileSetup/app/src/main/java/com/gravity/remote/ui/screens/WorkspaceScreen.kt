package com.gravity.remote.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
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
import com.gravity.remote.ui.components.DesktopIdentityBadge
import com.gravity.remote.ui.components.MarkdownCodeView
import com.gravity.remote.ui.components.OriginSourceBadge
import com.gravity.remote.ui.components.QrScannerDialog
import com.gravity.remote.ui.components.SessionControlSheet
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    coordinator: MultiPcCoordinator,
    onOpenDrawer: () -> Unit,
    onOpenDiff: () -> Unit,
    onJumpToPcs: () -> Unit,
    onOpenQuickSwitcher: (() -> Unit)? = null,
    onOpenProjectManager: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val activePcId by coordinator.activePcId.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val activeSessionKey by coordinator.activeSessionKey.collectAsState()
    val activeConversationId by coordinator.activeConversationId.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val sessionStates by coordinator.sessionStates.collectAsState()
    val conversations by coordinator.conversations.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val pendingAlerts by coordinator.pendingApprovals.collectAsState()
    val projectFilesMap by coordinator.projectFiles.collectAsState()
    val projectCapsMap by coordinator.projectCapabilities.collectAsState()

    val pcState = activePcId?.let { pcStates[it] }
    val activeSession = activeSessionKey?.let { sessionStates[it] }
    val activeProject = pcState?.projects?.firstOrNull { it.id == activeProjectId }
        ?: pcState?.projects?.firstOrNull()
    val activeConv = remember(conversations, activeConversationId, activeSessionKey) {
        val lookupId = activeConversationId ?: activeSessionKey?.sessionId
        if (lookupId.isNullOrBlank()) null
        else conversations.firstOrNull { it.id == lookupId || it.activeSessionId == lookupId }
    }

    var selectedModel by remember(activePcId, activeProject?.id, activeProject?.default_model, activeSession?.model, pcState?.profile?.preferredModelId, pcState?.defaultModel) {
        mutableStateOf(
            activeSession?.model?.ifBlank { null }
                ?: activeProject?.default_model?.ifBlank { null }
                ?: pcState?.profile?.preferredModelId?.ifBlank { null }
                ?: pcState?.defaultModel?.ifBlank { null }
                ?: "gemini-4-hydrogen-high"
        )
    }
    var selectedMode by remember(activePcId, activeProject?.id, activeProject?.default_mode, activeSession?.mode, pcState?.profile?.preferredMode, settings.defaultMode) {
        mutableStateOf(
            AgentMode.fromCli(
                activeSession?.mode ?: activeProject?.default_mode ?: pcState?.profile?.preferredMode ?: settings.defaultMode
            )
        )
    }

    var pendingDraftText by remember { mutableStateOf<String?>(null) }
    var showControlSheet by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val cacheKey = if (pcState != null && activeProject != null) "${pcState.profile.id}:${activeProject.id}" else ""
    val projectFiles = projectFilesMap[cacheKey].orEmpty()
    val projectCaps = projectCapsMap[cacheKey]

    val items = activeSession?.chatItems.orEmpty()
    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 2
            }
        }
    }
    var userPinnedBottom by remember(activeSessionKey) { mutableStateOf(true) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            userPinnedBottom = isAtBottom
        }
    }
    LaunchedEffect(items.size, activeSessionKey) {
        val lastIsUser = items.lastOrNull() is ChatItem.UserMessage
        if (items.isNotEmpty() && (userPinnedBottom || lastIsUser)) {
            listState.scrollToItem(items.lastIndex)
        }
    }
    LaunchedEffect(items.lastOrNull()?.let { (it as? ChatItem.AssistantMessage)?.text?.length }) {
        if (items.isNotEmpty() && userPinnedBottom) {
            listState.scrollToItem(items.lastIndex)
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
        // Minimal ChatGPT / Claude / Gemini style Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box {
                IconButton(onClick = onOpenDrawer) {
                    Icon(Icons.Outlined.Menu, contentDescription = "Mở lịch sử trò chuyện", tint = palette.textPrimary)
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

            // Center Context / Model Pill
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        if (pcState != null) showControlSheet = true
                        else onJumpToPcs()
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (pcState != null) modelDisplayName else "Antigravity Remote",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                        pcState == null -> "Chạm để kết nối PC"
                        activeProject != null -> "${activeProject.name} · ${pcState.profile.displayName}"
                        else -> pcState.profile.displayName + if (pcState.isOnline) "" else " (Offline)"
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

            // Right Actions: Quick Switch + Diff + New Chat
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (pcState != null && onOpenQuickSwitcher != null) {
                    IconButton(onClick = onOpenQuickSwitcher) {
                        Icon(Icons.Outlined.Bolt, contentDescription = "Chuyển nhanh", tint = palette.accent)
                    }
                }
                if (pcState != null) {
                    Box {
                        IconButton(onClick = onOpenDiff) {
                            Icon(Icons.Outlined.Code, contentDescription = "Git Diff & Tệp", tint = palette.textPrimary)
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
                    Icon(Icons.Outlined.EditNote, contentDescription = "Cuộc trò chuyện mới", tint = palette.textPrimary)
                }
            }
        }

        // Clear Attribution Ribbon: Desktop · Project · Conversation
        if (pcState != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier.clickable {
                        if (onOpenQuickSwitcher != null) onOpenQuickSwitcher()
                        else showControlSheet = true
                    },
                ) {
                    DesktopIdentityBadge(
                        pcName = pcState.profile.displayName,
                        pcId = pcState.profile.id,
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(palette.panelElevated)
                        .border(1.dp, palette.border, RoundedCornerShape(99.dp))
                        .clickable {
                            if (onOpenProjectManager != null) onOpenProjectManager()
                            else showControlSheet = true
                        }
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = palette.accent, modifier = Modifier.size(12.dp))
                    Text(
                        text = buildString {
                            append(activeProject?.name ?: "Chọn Project")
                            if (!activeProject?.git_branch.isNullOrBlank()) append(" (${activeProject?.git_branch})")
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        maxLines = 1,
                    )
                }
                if (activeConv != null) {
                    OriginSourceBadge(
                        source = activeConv.source,
                        appDataDir = activeConv.appDataDir,
                    )
                    if (activeConv.title.isNotBlank()) {
                        Text(
                            text = activeConv.title,
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 160.dp),
                        )
                    }
                }
            }
        }

        // Chat Stream or Hero Empty State
        if (items.isEmpty()) {
            EmptyNewChatHero(
                pcState = pcState,
                activeProjectName = activeProject?.name,
                activeBranch = activeProject?.git_branch,
                onScanQr = { showQrScanner = true },
                onOpenPcs = onJumpToPcs,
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
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items, key = { it.id }) { item ->
                        ChatItemView(
                            item = item,
                            autoExpandThinking = settings.autoExpandThinking,
                            codeFontSizeSp = settings.codeFontSizeSp,
                            onCopy = { txt ->
                                clipboard.setText(AnnotatedString(txt))
                                coordinator.showToast("Đã sao chép")
                            },
                        )
                    }
                }
                if (!isAtBottom) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 10.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(palette.panelSurface)
                            .border(1.dp, palette.accentBorder, RoundedCornerShape(99.dp))
                            .clickable {
                                userPinnedBottom = true
                                scope.launch { listState.animateScrollToItem(items.lastIndex) }
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Outlined.KeyboardArrowDown,
                            contentDescription = "Xuống cuối",
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Xuống cuối",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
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
                onDecision = { dec ->
                    coordinator.resolveApproval(activeSession.key.pcId, activeSession.key.sessionId, appr.requestId, dec)
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        WorkspaceComposer(
            pcState = pcState,
            activeProject = activeProject,
            selectedModel = selectedModel,
            selectedMode = selectedMode,
            isRunning = activeSession?.isRunning == true,
            contextUsed = activeSession?.contextUsed,
            contextSize = activeSession?.contextSize,
            projectFiles = projectFiles,
            projectCaps = projectCaps,
            settings = settings,
            pendingDraftText = pendingDraftText,
            onConsumePendingDraft = { pendingDraftText = null },
            onOpenControlSheet = { showControlSheet = true },
            onCancelTurn = { activeSession?.let { coordinator.cancelActiveTurn(it.key) } },
            onToast = { coordinator.showToast(it) },
            onSend = { msg, imgs ->
                val proj = activeProject ?: return@WorkspaceComposer
                val pc = pcState ?: return@WorkspaceComposer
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

    if (showControlSheet) {
        SessionControlSheet(
            pcStates = pcStates,
            activePc = pcState,
            activeProjectId = activeProject?.id,
            selectedModelId = selectedModel,
            selectedMode = selectedMode,
            rulePresets = settings.rulePresets,
            onSelectPc = { pcId -> coordinator.selectPc(pcId) },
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
                    coordinator.showToast("Mã QR không đúng định dạng Gravity Remote")
                } else if (!parsed.pin.isNullOrBlank()) {
                    scope.launch {
                        val res = coordinator.pairAndSavePc(
                            rawUrl = parsed.baseUrl,
                            pin = parsed.pin,
                            extraTailscaleUrl = parsed.tailscaleUrl,
                        )
                        res.onSuccess { coordinator.showToast("Đã kết nối ${it.displayName}") }
                            .onFailure { err -> coordinator.showToast("Ghép đôi lỗi: ${err.message}") }
                    }
                } else {
                    onJumpToPcs()
                }
            },
            onDismiss = { showQrScanner = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkspaceComposer(
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    selectedModel: String,
    selectedMode: AgentMode,
    isRunning: Boolean,
    contextUsed: Long?,
    contextSize: Long?,
    projectFiles: List<FileTreeEntryDto>,
    projectCaps: ProjectCapabilitiesResponse?,
    settings: AppSettings,
    pendingDraftText: String?,
    onConsumePendingDraft: () -> Unit,
    onOpenControlSheet: () -> Unit,
    onCancelTurn: () -> Unit,
    onToast: (String) -> Unit,
    onSend: (String, List<PromptImageAttachment>) -> Unit,
) {
    val palette = GravityTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var promptText by remember { mutableStateOf("") }
    val attachedImages = remember { mutableStateListOf<PromptImageAttachment>() }
    var showToolsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(pendingDraftText) {
        if (!pendingDraftText.isNullOrBlank()) {
            promptText = pendingDraftText
            onConsumePendingDraft()
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val img = encodeUriToAttachment(context, uri)
                if (img != null) attachedImages.add(img)
                else onToast("Không đọc được ảnh đã chọn")
            }
        }
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview(),
    ) { bmp ->
        if (bmp != null) {
            scope.launch {
                val img = encodeBitmapToAttachment(bmp, "camera_${System.currentTimeMillis()}.jpg")
                attachedImages.add(img)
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

    val slashMatches = remember(promptText, projectCaps, settings.slashTemplates) {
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
                Triple(it.command, it.description, it.templateText)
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
                        .padding(horizontal = 14.dp, vertical = 9.dp),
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
                        .padding(horizontal = 14.dp, vertical = 9.dp),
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
            .padding(horizontal = 12.dp, vertical = 10.dp),
        shape = RoundedCornerShape(26.dp),
        color = palette.panelSurface,
        tonalElevation = 0.dp,
        shadowElevation = if (palette.isDark) 0.dp else 2.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (attachedImages.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    attachedImages.forEach { img ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.panelElevated)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Outlined.Image, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                            Text(img.name, fontSize = 11.5.sp, color = palette.textPrimary, maxLines = 1)
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Gỡ ảnh",
                                tint = palette.textMuted,
                                modifier = Modifier.size(14.dp).clickable { attachedImages.remove(img) },
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                if (promptText.isEmpty()) {
                    Text(
                        text = if (pcState == null) "Kết nối PC để nhắn tin..." else "Nhắn với Antigravity...",
                        fontSize = 15.sp,
                        color = palette.textMuted,
                    )
                }
                BasicTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    textStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, color = palette.textPrimary),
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
                        Icon(Icons.Outlined.Add, contentDescription = "Đính kèm & Công cụ", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(palette.panelElevated)
                            .clickable(onClick = onOpenControlSheet)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val modeDot = when (selectedMode) {
                            AgentMode.AUTO -> palette.danger
                            AgentMode.ACCEPT_EDITS -> palette.warn
                            AgentMode.PLAN -> palette.accent
                            AgentMode.DEFAULT -> palette.ok
                        }
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(modeDot))
                        Text(
                            text = selectedMode.shortLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary,
                        )
                    }

                    if (contextUsed != null && contextSize != null && contextSize > 0L) {
                        val pct = ((contextUsed * 100L) / contextSize).coerceIn(0L, 100L)
                        Text(
                            text = "${pct}% ctx",
                            fontSize = 11.sp,
                            color = palette.textMuted,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (promptText.isBlank() && attachedImages.isEmpty() && !isRunning) {
                        IconButton(
                            onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói yêu cầu cho Antigravity")
                                }
                                runCatching { voiceLauncher.launch(intent) }
                                    .onFailure { onToast("Thiết bị không hỗ trợ nhập giọng nói") }
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Outlined.Mic, contentDescription = "Giọng nói", tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                        }
                    }

                    if (isRunning) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.danger)
                                .clickable(onClick = onCancelTurn),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = "Dừng", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        val canSend = (promptText.isNotBlank() || attachedImages.isNotEmpty()) && pcState != null && activeProject != null
                        Box(
                            modifier = Modifier
                                .size(36.dp)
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
                                contentDescription = "Gửi",
                                tint = if (canSend) palette.primaryButtonText else palette.textMuted,
                                modifier = Modifier.size(19.dp),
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
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Đính kèm & Công cụ nhanh", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ToolTile(
                        icon = Icons.Outlined.Image,
                        label = "Thư viện ảnh",
                        modifier = Modifier.weight(1f),
                    ) {
                        showToolsSheet = false
                        pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    ToolTile(
                        icon = Icons.Outlined.CameraAlt,
                        label = "Chụp ảnh",
                        modifier = Modifier.weight(1f),
                    ) {
                        showToolsSheet = false
                        takePhotoLauncher.launch(null)
                    }
                    ToolTile(
                        icon = Icons.Outlined.AttachFile,
                        label = "Chèn @file",
                        modifier = Modifier.weight(1f),
                    ) {
                        showToolsSheet = false
                        promptText = if (promptText.isEmpty() || promptText.endsWith(" ")) "${promptText}@" else "$promptText @"
                    }
                    ToolTile(
                        icon = Icons.Outlined.Bolt,
                        label = "Lệnh /",
                        modifier = Modifier.weight(1f),
                    ) {
                        showToolsSheet = false
                        promptText = "/"
                    }
                }

                val quickCmds = projectCaps?.quick_commands.orEmpty()
                if (quickCmds.isNotEmpty()) {
                    Text("Tác vụ dự án", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textMuted, modifier = Modifier.padding(top = 6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        quickCmds.forEach { qc ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.panelElevated)
                                    .border(1.dp, palette.border, RoundedCornerShape(12.dp))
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
                        text = "MCP đang bật: ${mcps.joinToString(", ") { it.name }}",
                        fontSize = 11.5.sp,
                        color = palette.textMuted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyNewChatHero(
    pcState: com.gravity.remote.data.remote.PcRuntimeState?,
    activeProjectName: String?,
    activeBranch: String?,
    onScanQr: () -> Unit,
    onOpenPcs: () -> Unit,
    onWakePc: () -> Unit,
    onStarterPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_brand_logo),
            contentDescription = "Gravity Remote",
            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)),
        )
        Spacer(Modifier.height(14.dp))

        if (pcState == null) {
            Text(
                text = "Trò chuyện với Antigravity",
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Quét mã QR trên PC hoặc tìm máy tính trong Wi-Fi để bắt đầu.",
                fontSize = 14.sp,
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onScanQr,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryButtonBg,
                        contentColor = palette.primaryButtonText,
                    ),
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Quét QR")
                }
                OutlinedButton(onClick = onOpenPcs, shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Outlined.Wifi, null, modifier = Modifier.size(18.dp), tint = palette.textPrimary)
                    Spacer(Modifier.width(6.dp))
                    Text("Tìm PC", color = palette.textPrimary)
                }
            }
        } else {
            Text(
                text = "Tôi có thể giúp gì cho bạn?",
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            val projBadge = buildString {
                append(activeProjectName ?: "Chưa chọn dự án")
                if (!activeBranch.isNullOrBlank()) append(" ($activeBranch)")
                append(" · ${pcState.profile.displayName}")
            }
            Text(
                text = projBadge,
                fontSize = 12.5.sp,
                color = palette.textMuted,
                textAlign = TextAlign.Center,
            )

            if (!pcState.isOnline && !pcState.profile.macAddress.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onWakePc, shape = RoundedCornerShape(99.dp)) {
                    Text("Đánh thức PC (Wake-on-LAN)", fontSize = 12.sp, color = palette.accent)
                }
            }

            Spacer(Modifier.height(22.dp))
            val starters = listOf(
                "Tóm tắt git status & thay đổi hiện tại" to "/status",
                "Kiểm tra & chạy bộ test của dự án" to "/test",
                "Review các file đang sửa để tìm bug" to "/review",
                "Giải thích nhanh cấu trúc codebase" to "Hãy giải thích ngắn gọn cấu trúc chính của dự án này.",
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
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.panelSurface)
                                    .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                    .clickable { onStarterPrompt(prompt) }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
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

@Composable
private fun ChatItemView(
    item: ChatItem,
    autoExpandThinking: Boolean,
    codeFontSizeSp: Int,
    onCopy: (String) -> Unit,
) {
    val palette = GravityTheme.colors
    when (item) {
        is ChatItem.UserMessage -> {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 305.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(palette.userBubbleBg)
                        .clickable { onCopy(item.text) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(item.text, fontSize = 14.5.sp, lineHeight = 21.sp, color = palette.userBubbleText)
                    if (item.isPending || item.hasImages) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (item.isPending) {
                                Icon(Icons.Outlined.Schedule, null, tint = palette.textMuted, modifier = Modifier.size(12.dp))
                                Text("Đang chờ kết nối...", fontSize = 10.5.sp, color = palette.textMuted)
                            } else if (item.hasImages) {
                                Icon(Icons.Outlined.Image, null, tint = palette.textMuted, modifier = Modifier.size(12.dp))
                                Text("Có ảnh đính kèm", fontSize = 10.5.sp, color = palette.textMuted)
                            }
                        }
                    }
                }
            }
        }
        is ChatItem.ThoughtBlock -> {
            var expanded by remember(item.id, autoExpandThinking) { mutableStateOf(autoExpandThinking) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.panelSurface)
                    .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (item.isStreaming) "Đang suy luận..." else "Suy luận (${item.text.length} ký tự)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                    )
                    Icon(
                        if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = palette.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
                if (expanded) {
                    Text(
                        text = item.text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = palette.textMuted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        is ChatItem.ToolCallItem -> {
            var expanded by remember(item.id) { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.panelElevated)
                    .clickable { if (item.argsPretty.isNotBlank()) expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Build, null, tint = palette.textSecondary, modifier = Modifier.size(14.dp))
                        Text(
                            text = item.name,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = if (item.status == "running") "đang chạy" else item.status,
                        fontSize = 11.sp,
                        color = if (item.status == "running") palette.warn else palette.ok,
                    )
                }
                if (expanded && item.argsPretty.isNotBlank()) {
                    Text(
                        text = item.argsPretty,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = palette.textMuted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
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
                )
                if (!item.isStreaming && item.text.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        IconButton(
                            onClick = { onCopy(item.text) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Sao chép", tint = palette.textMuted, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
        is ChatItem.SystemNotice -> {
            val bg = if (item.isError) palette.dangerContainer else palette.okContainer
            val fg = if (item.isError) palette.onDangerContainer else palette.onOkContainer
            val bd = if (item.isError) palette.dangerBorder else palette.okBorder
            Text(
                text = item.text,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = fg,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg)
                    .border(1.dp, bd, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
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
            .clip(RoundedCornerShape(16.dp))
            .background(palette.panelSurface)
            .border(1.dp, palette.border, RoundedCornerShape(16.dp)),
    ) {
        content()
    }
}

@Composable
private fun ToolTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = GravityTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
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

private suspend fun encodeUriToAttachment(context: Context, uri: Uri): PromptImageAttachment? =
    withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@runCatching null
            encodeBitmapToAttachment(bmp, "photo_${System.currentTimeMillis()}.jpg")
        }.getOrNull()
    }

private suspend fun encodeBitmapToAttachment(bitmap: Bitmap, name: String): PromptImageAttachment =
    withContext(Dispatchers.IO) {
        val maxDim = 1024
        val w = bitmap.width
        val h = bitmap.height
        val scaled = if (w > maxDim || h > maxDim) {
            val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
            Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
        } else bitmap
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        PromptImageAttachment(
            id = UUID.randomUUID().toString(),
            name = name,
            mimeType = "image/jpeg",
            base64Data = b64,
        )
    }
