package com.gravity.remote.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.core.content.ContextCompat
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import com.gravity.remote.data.model.BurnForecastDto
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.FileTreeEntryDto
import com.gravity.remote.data.model.ProjectCapabilitiesResponse
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.PromptImageAttachment
import com.gravity.remote.data.model.TerminalSummaryDto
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
import com.gravity.remote.ui.components.VoiceDraftMerger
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
internal fun WorkspaceComposer(
    pcState: PcRuntimeState?,
    activeProject: ProjectDto?,
    selectedMode: AgentMode,
    isRunning: Boolean,
    contextUsed: Long?,
    contextSize: Long?,
    burnForecast: BurnForecastDto? = null,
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
    projectTerminals: List<TerminalSummaryDto> = emptyList(),
    siblingConversations: List<ConversationRecord> = emptyList(),
    onFetchTerminalSnippet: ((String, (String) -> Unit) -> Unit)? = null,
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

    var isVoiceListening by remember { mutableStateOf(false) }
    var voiceLocaleTag by remember(strings.isVietnamese) {
        mutableStateOf(VoiceDraftMerger.defaultLocaleTag(strings.isVietnamese))
    }
    var voiceRmsDb by remember { mutableFloatStateOf(0f) }
    var voiceWavePhase by remember { mutableIntStateOf(0) }
    var voiceBaseDraft by remember { mutableStateOf("") }
    val latestPromptText by rememberUpdatedState(promptText)
    val latestBaseDraft by rememberUpdatedState(voiceBaseDraft)
    val speechRecognizer = remember {
        if (runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        } else null
    }
    DisposableEffect(speechRecognizer) {
        onDispose {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
        }
    }

    LaunchedEffect(promptText, draftScopeKey) {
        if (draftScopeKey.isNotBlank()) {
            onDraftChanged(promptText)
        }
    }

    LaunchedEffect(pendingDraftText) {
        val raw = pendingDraftText
        if (!raw.isNullOrBlank()) {
            if (raw.startsWith("__APPEND__:")) {
                val extra = raw.removePrefix("__APPEND__:")
                promptText = if (promptText.isBlank()) extra else "${promptText.trimEnd()} $extra"
            } else {
                promptText = raw
            }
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
                promptText = VoiceDraftMerger.commitFinal(promptText, spoken)
            }
        }
    }

    val launchInlineRecognizer: () -> Unit = {
        val sr = speechRecognizer
        if (sr != null) {
            voiceBaseDraft = latestPromptText
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isVoiceListening = true
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    voiceRmsDb = rmsdB
                    voiceWavePhase += 1
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    isVoiceListening = false
                    voiceRmsDb = 0f
                    if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                        error != SpeechRecognizer.ERROR_CLIENT &&
                        error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ) {
                        onToast(if (strings.isVietnamese) "Nhận diện giọng nói tạm dừng (mã $error)" else "Speech recognition stopped ($error)")
                    }
                }
                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) {
                        val merged = VoiceDraftMerger.commitFinal(latestBaseDraft, spoken)
                        promptText = merged
                        voiceBaseDraft = merged
                    }
                    isVoiceListening = false
                    voiceRmsDb = 0f
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) {
                        promptText = VoiceDraftMerger.mergePartial(latestBaseDraft, partial)
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLocaleTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
            runCatching {
                isVoiceListening = true
                sr.startListening(intent)
            }.onFailure {
                isVoiceListening = false
                onToast(strings.voiceNotSupported)
            }
        } else {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLocaleTag)
                putExtra(RecognizerIntent.EXTRA_PROMPT, strings.voicePromptTitle)
            }
            runCatching { voiceLauncher.launch(intent) }
                .onFailure { onToast(strings.voiceNotSupported) }
        }
    }

    val recordAudioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchInlineRecognizer()
        } else {
            onToast(if (strings.isVietnamese) "Cần quyền Micro để nhập giọng nói trực tiếp" else "Microphone permission is required for inline voice")
        }
    }

    val startOrStopVoiceInput: () -> Unit = {
        if (isVoiceListening) {
            runCatching { speechRecognizer?.stopListening() }
            isVoiceListening = false
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            launchInlineRecognizer()
        } else {
            recordAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(pendingVoiceLaunchNonce) {
        if (pendingVoiceLaunchNonce != null) {
            onConsumeVoiceLaunch()
            startOrStopVoiceInput()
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

    val dollarToken = remember(promptText) {
        val lastSpace = promptText.lastIndexOfAny(charArrayOf(' ', '\n'))
        val token = promptText.substring(lastSpace + 1)
        if (token.startsWith("$")) token.drop(1) else null
    }

    val terminalMatches = remember(dollarToken, projectTerminals) {
        if (dollarToken == null || projectTerminals.isEmpty()) emptyList()
        else {
            val q = dollarToken.lowercase()
            projectTerminals.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.id.lowercase().contains(q) }.take(6)
        }
    }

    val hashToken = remember(promptText) {
        val lastSpace = promptText.lastIndexOfAny(charArrayOf(' ', '\n'))
        val token = promptText.substring(lastSpace + 1)
        if (token.startsWith("#")) token.drop(1) else null
    }

    val sessionMatches = remember(hashToken, siblingConversations) {
        if (hashToken == null || siblingConversations.isEmpty()) emptyList()
        else {
            val q = hashToken.lowercase()
            siblingConversations.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.id.lowercase().contains(q) }.take(6)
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
    } else if (terminalMatches.isNotEmpty()) {
        AutocompleteCard {
            terminalMatches.forEach { term ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val lastSpace = promptText.lastIndexOfAny(charArrayOf(' ', '\n'))
                            val prefix = if (lastSpace >= 0) promptText.substring(0, lastSpace + 1) else ""
                            if (onFetchTerminalSnippet != null) {
                                onFetchTerminalSnippet(term.id) { snippet ->
                                    promptText = "$prefix\$terminal(${term.id})\n```\n$snippet\n```\n"
                                }
                            } else {
                                promptText = "$prefix\$terminal(${term.id}) "
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("\$terminal", fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    Text("${term.title} (${term.prompt_state})", fontSize = 12.5.sp, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    } else if (sessionMatches.isNotEmpty()) {
        AutocompleteCard {
            sessionMatches.forEach { conv ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val lastSpace = promptText.lastIndexOfAny(charArrayOf(' ', '\n'))
                            val prefix = if (lastSpace >= 0) promptText.substring(0, lastSpace + 1) else ""
                            promptText = "$prefix#session:${conv.activeSessionId ?: conv.id} "
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("#session", fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    Text(conv.title.ifBlank { conv.id }, fontSize = 12.5.sp, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .border(0.5.dp, palette.border.copy(alpha = 0.4f), RoundedCornerShape(28.dp)),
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

            if (burnForecast?.is_cold == true) {
                val msg = if (strings.isVietnamese) {
                    burnForecast.message_vi.ifBlank { burnForecast.message_en }
                } else {
                    burnForecast.message_en.ifBlank { burnForecast.message_vi }
                }
                if (msg.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.warn.copy(alpha = 0.14f))
                            .border(1.dp, palette.warn.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = msg,
                            fontSize = 11.5.sp,
                            color = palette.warn,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (isVoiceListening) {
                val waveBars = remember(voiceRmsDb, voiceWavePhase) {
                    VoiceDraftMerger.normalizeRmsToBars(voiceRmsDb, barCount = 12, phase = voiceWavePhase)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.panelElevated)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.danger),
                    )
                    Text(
                        text = if (strings.isVietnamese) "Đang nghe..." else "Listening...",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.danger,
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                    ) {
                        waveBars.forEach { barFrac ->
                            val animFrac by animateFloatAsState(
                                targetValue = barFrac,
                                animationSpec = tween(durationMillis = 90),
                                label = "voiceBar",
                            )
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height((4f + 16f * animFrac).dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(palette.accent),
                            )
                        }
                    }
                    Text(
                        text = if (voiceLocaleTag.startsWith("vi", true)) "VI" else "EN",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.onAccentContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.accentContainer)
                            .clickable { voiceLocaleTag = VoiceDraftMerger.toggleLocaleTag(voiceLocaleTag) }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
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
                            .size(36.dp)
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
                    if (!isRunning) {
                        IconButton(
                            onClick = startOrStopVoiceInput,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (isVoiceListening) palette.dangerContainer else Color.Transparent),
                        ) {
                            Icon(
                                if (isVoiceListening) Icons.Outlined.Stop else Icons.Outlined.Mic,
                                contentDescription = strings.voiceInputCd,
                                tint = if (isVoiceListening) palette.onDangerContainer else palette.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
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
                        promptText = if (promptText.isEmpty() || promptText.endsWith(" ")) "${promptText}/" else "$promptText /"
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
internal fun AutocompleteCard(content: @Composable () -> Unit) {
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
internal fun ToolTile(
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
