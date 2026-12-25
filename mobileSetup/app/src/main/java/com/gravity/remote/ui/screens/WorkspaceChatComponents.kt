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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.graphics.Brush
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
import com.gravity.remote.data.remote.SessionStreamStore
import com.gravity.remote.data.remote.WsConnectionState
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.ui.components.ApprovalBannerCard
import com.gravity.remote.ui.components.FilePreviewBottomSheet
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.GravityTonalButton
import com.gravity.remote.ui.components.InlineLoadingBanner
import com.gravity.remote.ui.components.InlineMarkdownChoiceBar
import com.gravity.remote.ui.components.InteractiveChoiceCard
import com.gravity.remote.ui.components.LivePlanChecklistCard
import com.gravity.remote.ui.components.MarkdownCodeView
import com.gravity.remote.ui.components.ParsedFileLink
import com.gravity.remote.ui.components.PcAvatarIcon
import com.gravity.remote.ui.components.QrScannerDialog
import com.gravity.remote.ui.components.RemoteAuthImage
import com.gravity.remote.ui.components.ResourceCardView
import com.gravity.remote.ui.components.SessionControlSheet
import com.gravity.remote.ui.components.extractBracketedChoices
import com.gravity.remote.ui.components.extractQuickReplySuggestions
import com.gravity.remote.ui.components.formatTurnStats
import com.gravity.remote.ui.components.parseFileLinkUri
import com.gravity.remote.ui.components.splitBracketedChoices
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
        val editFiles: List<String> = emptyList(),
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
        val editFiles = buffer.filterIsInstance<ChatItem.ToolCallItem>()
            .filter {
                it.diffNew != null || it.diffOld != null ||
                    it.kind.equals("edit", ignoreCase = true) ||
                    it.name.contains("edit", ignoreCase = true) ||
                    it.name.contains("write", ignoreCase = true)
            }
            .flatMap { it.locations }
            .map { it.substringAfterLast('/').substringAfterLast('\\') }
            .filter { it.isNotBlank() }
            .distinct()
        out += DisplayChatRow.ActivityGroup(
            id = uniqueId("act_$firstId"),
            steps = buffer.toList(),
            isActive = isActive,
            isCurrentlyThinking = isCurrentlyThinking,
            toolCount = toolCount,
            thoughtCount = thoughtCount,
            editFiles = editFiles,
        )
        buffer.clear()
    }

    val seenChoiceFingerprints = HashSet<String>()
    for (item in items) {
        if (item is ChatItem.ChoicePrompt) {
            val cleanQs = SessionStreamStore.sanitizeChoiceQuestions(item.questions)
            if (cleanQs.isEmpty()) continue
            val fp = SessionStreamStore.choicePromptFingerprint(item.callId, cleanQs)
            if (!seenChoiceFingerprints.add(fp)) continue
            flushBuffer()
            out += DisplayChatRow.SingleItem(item.copy(questions = cleanQs), id = uniqueId(item.id))
        } else if (item is ChatItem.ThoughtBlock || item is ChatItem.ToolCallItem) {
            buffer += item
        } else {
            flushBuffer()
            out += DisplayChatRow.SingleItem(item, id = uniqueId(item.id))
        }
    }
    flushBuffer()
    return out
}


@Composable
internal fun ActivityLineItem(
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
        group.editFiles.isNotEmpty() -> {
            val preview = group.editFiles.take(2).joinToString(", ")
            val extra = if (group.editFiles.size > 2) " +${group.editFiles.size - 2}" else ""
            // TurnGloss pill summary for compact activity rollup
            if (strings.isVietnamese) "Đã sửa ${group.editFiles.size} tệp ($preview$extra) · ${group.toolCount} bước"
            else "Edited ${group.editFiles.size} files ($preview$extra) · ${group.toolCount} steps"
        }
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
internal fun ActivityDetailsSheet(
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

@Composable
internal fun EmptyNewChatHero(
    pcState: PcRuntimeState?,
    activeProjectName: String?,
    activeBranch: String?,
    onScanQr: () -> Unit,
    onOpenPcs: () -> Unit,
    onOpenProjectOrControl: () -> Unit,
    onWakePc: () -> Unit,
    onStarterPrompt: (String) -> Unit,
    onOpenSmartRun: () -> Unit = {},
    onOpenDiff: () -> Unit = {},
    onOpenFiles: () -> Unit = {},
    onOpenArena: () -> Unit = {},
    lastConversationPointer: String? = null,
    onRetryPc: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val glowModifier = if (palette.isDark) {
        Modifier.background(
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0x18152C5E),
                    Color(0x2E11224D),
                ),
            ),
        )
    } else {
        Modifier
    }
    Box(modifier = modifier.then(glowModifier)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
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
                    fontSize = 23.sp,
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
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center,
                )

                if (!pcState.isOnline) {
                    Spacer(Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.panelSurface)
                            .border(1.dp, palette.border, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (strings.isVietnamese) {
                                "PC Ngoại tuyến · ${pcState.profile.displayName}"
                            } else {
                                "PC Offline · ${pcState.profile.displayName}"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.warn,
                        )
                        if (!lastConversationPointer.isNullOrBlank()) {
                            Text(
                                text = if (strings.isVietnamese) {
                                    "Hội thoại gần nhất trên PC: $lastConversationPointer"
                                } else {
                                    "Last conversation on PC: $lastConversationPointer"
                                },
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GravityOutlinedButton(onClick = onRetryPc) {
                                Text(
                                    text = if (strings.isVietnamese) "Thử lại" else "Retry",
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (!pcState.profile.macAddress.isNullOrBlank()) {
                                GravityPrimaryButton(onClick = onWakePc) {
                                    Text(
                                        text = strings.wakePc,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))
                if (pcState.isOnline) {
                    val starters = listOf(
                        strings.starterStatusLabel to strings.starterStatusPrompt,
                        strings.starterTestLabel to strings.starterTestPrompt,
                        strings.starterReviewLabel to strings.starterReviewPrompt,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        starters.forEach { (label, prompt) ->
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                color = palette.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(palette.panelSurface)
                                    .clickable { onStarterPrompt(prompt) }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatItemView(
    item: ChatItem,
    codeFontSizeSp: Int,
    mediaBaseUrl: String? = null,
    accessToken: String? = null,
    httpClient: OkHttpClient? = null,
    showInlineChoices: Boolean = false,
    onPickInlineChoice: ((String) -> Unit)? = null,
    onOpenFileLink: ((ParsedFileLink) -> Unit)? = null,
    onSubmitChoice: ((String, String) -> Unit)? = null,
    onRetryPrompt: (() -> Unit)? = null,
    onExportMarkdown: (() -> Unit)? = null,
    onCopy: (String) -> Unit,
    onCopyPlain: ((String) -> Unit)? = null,
    onEditUserMessage: ((String) -> Unit)? = null,
    onOpenMessageActions: ((Boolean, String) -> Unit)? = null,
    onAskAside: ((String) -> Unit)? = null,
    onBreakDown: ((String) -> Unit)? = null,
    onForkTurn: (() -> Unit)? = null,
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
            val splitChoices = remember(item.text, showInlineChoices, item.isStreaming) {
                if (showInlineChoices && !item.isStreaming && onPickInlineChoice != null) {
                    splitBracketedChoices(item.text)
                } else null
            }
            val displayMarkdown = splitChoices?.bodyMarkdown ?: item.text
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (displayMarkdown.isNotBlank()) {
                    MarkdownCodeView(
                        markdown = displayMarkdown,
                        codeFontSizeSp = codeFontSizeSp,
                        isStreaming = item.isStreaming,
                        onOpenFileLink = onOpenFileLink,
                        mediaBaseUrl = mediaBaseUrl,
                        accessToken = accessToken,
                        httpClient = httpClient,
                    )
                }
                if (splitChoices != null && splitChoices.options.isNotEmpty() && onPickInlineChoice != null) {
                    InlineMarkdownChoiceBar(
                        options = splitChoices.options,
                        onPick = { picked -> onPickInlineChoice("[${picked.index}] ${picked.text}") },
                        onSubmitCustom = onPickInlineChoice,
                    )
                }
                if (!item.isStreaming && item.text.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { onCopy(item.text) },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = strings.copyCd, tint = palette.textMuted, modifier = Modifier.size(16.dp))
                        }
                        if (onRetryPrompt != null) {
                            IconButton(
                                onClick = onRetryPrompt,
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Retry", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        if (onOpenMessageActions != null) {
                            IconButton(
                                onClick = { onOpenMessageActions(false, item.text) },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.MoreHoriz,
                                    contentDescription = if (strings.isVietnamese) "Thêm thao tác" else "More actions",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(17.dp),
                                )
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
internal fun MessageActionBottomSheet(
    isUserMessage: Boolean,
    text: String,
    onCopyMarkdown: () -> Unit,
    onCopyPlain: () -> Unit,
    onSelectText: () -> Unit,
    onEditResend: (() -> Unit)?,
    onQuoteReply: () -> Unit,
    onAskAside: (() -> Unit)? = null,
    onBreakDown: (() -> Unit)? = null,
    onForkTurn: (() -> Unit)? = null,
    onExportSession: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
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
            if (onAskAside != null) {
                MessageActionRow(Icons.Outlined.Search, if (strings.isVietnamese) "Hỏi phụ về đoạn này" else "Ask aside", onAskAside)
            }
            if (onBreakDown != null) {
                MessageActionRow(Icons.Outlined.Bolt, "Break down", onBreakDown)
            }
            if (onForkTurn != null) {
                MessageActionRow(Icons.Outlined.Code, if (strings.isVietnamese) "Nhân bản (Fork) từ lượt này" else "Fork from this turn", onForkTurn)
            }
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
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
        Text(label, fontSize = 14.5.sp, color = palette.textPrimary)
    }
}

@Composable
internal fun SelectTextModalDialog(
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
