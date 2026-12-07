package com.gravity.remote.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityPalette
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

enum class TableColumnAlign { LEFT, CENTER, RIGHT }

sealed class ListItemKind {
    data object Bullet : ListItemKind()
    data class Ordered(val number: Int) : ListItemKind()
    data class Task(val checked: Boolean) : ListItemKind()
}

data class MarkdownListItem(
    val indentLevel: Int,
    val kind: ListItemKind,
    val text: String,
)

private sealed class FullscreenPayload {
    data class Code(val title: String, val code: String) : FullscreenPayload()
    data class Table(val table: MarkdownBlock.TableBlock) : FullscreenPayload()
}

sealed class MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Paragraph(val text: String) : MarkdownBlock()
    data class CodeBlock(val lang: String, val code: String) : MarkdownBlock()
    data class TableBlock(
        val headers: List<String>,
        val alignments: List<TableColumnAlign>,
        val rows: List<List<String>>,
        val rawMarkdown: String,
    ) : MarkdownBlock()
    data class ImageBlock(val alt: String, val src: String) : MarkdownBlock()
    data class CalloutBlock(val kind: String, val body: String) : MarkdownBlock()
    data class TaskListBlock(
        val items: List<Pair<Boolean, String>>,
        val indentLevels: List<Int> = List(items.size) { 0 },
    ) : MarkdownBlock()
    data class BulletListBlock(
        val items: List<String>,
        val indentLevels: List<Int> = List(items.size) { 0 },
    ) : MarkdownBlock()
    data class OrderedListBlock(
        val items: List<Pair<Int, String>>,
        val indentLevels: List<Int> = List(items.size) { 0 },
    ) : MarkdownBlock()
    data class MixedListBlock(val items: List<MarkdownListItem>) : MarkdownBlock()
    data class QuoteBlock(val text: String) : MarkdownBlock()
    data class MathBlock(val formula: String) : MarkdownBlock()
    data class MermaidBlock(val code: String) : MarkdownBlock()
    data class CollapsibleBlock(
        val summary: String,
        val innerBlocks: List<MarkdownBlock>,
        val initiallyOpen: Boolean = false,
    ) : MarkdownBlock()
    data object DividerBlock : MarkdownBlock()
}

@Composable
fun MarkdownCodeView(
    markdown: String,
    codeFontSizeSp: Int = 12,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
    onOpenFileLink: ((ParsedFileLink) -> Unit)? = null,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    mediaBaseUrl: String? = null,
    accessToken: String? = null,
    httpClient: OkHttpClient? = null,
) {
    val palette = GravityTheme.colors
    val context = LocalContext.current
    val incrementalCache = remember { IncrementalMarkdownCache() }
    val syncResult = remember(markdown, isStreaming) {
        if (markdown.length <= 1_800) incrementalCache.parseSafe(markdown, isStreaming) else null
    }
    val asyncResult by produceState(
        initialValue = syncResult ?: MarkdownParseResult(emptyList(), isPlainTextFallback = true),
        key1 = markdown,
        key2 = isStreaming,
    ) {
        value = syncResult ?: withContext(Dispatchers.Default) {
            incrementalCache.parseSafe(markdown, isStreaming)
        }
    }
    val parseResult = syncResult ?: asyncResult
    val blocks = parseResult.blocks
    var fullscreenPayload by remember { mutableStateOf<FullscreenPayload?>(null) }

    val openUrl: (String) -> Unit = remember(onOpenExternalUrl, context) {
        { url ->
            val safe = url.trim()
            if (safe.startsWith("http://", true) || safe.startsWith("https://", true)) {
                if (onOpenExternalUrl != null) {
                    onOpenExternalUrl(safe)
                } else {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }
    }

    val openHref: (String) -> Unit = remember(openUrl, onOpenFileLink) {
        { href ->
            val trimmed = href.trim()
            when {
                trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> openUrl(trimmed)
                trimmed.startsWith("javascript:", true) -> Unit
                else -> {
                    val parsed = parseFileLinkUri(trimmed)
                    if (parsed != null && onOpenFileLink != null) {
                        onOpenFileLink(parsed)
                    }
                }
            }
        }
    }

    val content: @Composable () -> Unit = {
        if (parseResult.isPlainTextFallback) {
            Text(
                text = markdown,
                fontSize = 15.sp,
                lineHeight = 23.sp,
                color = palette.textPrimary,
                modifier = modifier,
            )
        } else {
            MarkdownBlocksColumn(
                blocks = blocks,
                codeFontSizeSp = codeFontSizeSp,
                palette = palette,
                openHref = openHref,
                mediaBaseUrl = mediaBaseUrl,
                accessToken = accessToken,
                httpClient = httpClient,
                onExpandCode = { title, code -> fullscreenPayload = FullscreenPayload.Code(title, code) },
                onExpandTable = { table -> fullscreenPayload = FullscreenPayload.Table(table) },
                modifier = modifier,
            )
        }
    }

    if (isStreaming) {
        content()
    } else {
        SelectionContainer { content() }
    }

    when (val fs = fullscreenPayload) {
        is FullscreenPayload.Code -> {
            FullscreenContentDialog(
                title = fs.title,
                content = fs.code,
                isCode = true,
                onDismiss = { fullscreenPayload = null },
            )
        }
        is FullscreenPayload.Table -> {
            FullscreenTableDialog(
                table = fs.table,
                onLinkClick = openHref,
                onDismiss = { fullscreenPayload = null },
            )
        }
        null -> Unit
    }
}

@Composable
private fun MarkdownBlocksColumn(
    blocks: List<MarkdownBlock>,
    codeFontSizeSp: Int,
    palette: GravityPalette,
    openHref: (String) -> Unit,
    mediaBaseUrl: String?,
    accessToken: String?,
    httpClient: OkHttpClient?,
    onExpandCode: (String, String) -> Unit,
    onExpandTable: (MarkdownBlock.TableBlock) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEachIndexed { idx, block ->
            key(idx, block::class) {
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val fontSize = when (block.level) {
                            1 -> 19.sp
                            2 -> 17.sp
                            3 -> 15.5.sp
                            4 -> 14.5.sp
                            5 -> 14.sp
                            else -> 13.5.sp
                        }
                        val headingColor = if (block.level >= 5) palette.textSecondary else palette.textPrimary
                        val styled = remember(block.text, palette, openHref) {
                            buildInlineMarkdown(block.text, palette, openHref)
                        }
                        Text(
                            text = styled,
                            fontSize = fontSize,
                            fontWeight = if (block.level <= 4) FontWeight.Bold else FontWeight.SemiBold,
                            lineHeight = (fontSize.value + 6f).sp,
                            color = headingColor,
                        )
                    }

                    is MarkdownBlock.Paragraph -> {
                        val styled = remember(block.text, palette, openHref) {
                            buildInlineMarkdown(block.text, palette, openHref)
                        }
                        Text(
                            text = styled,
                            fontSize = 15.sp,
                            lineHeight = 23.sp,
                            color = palette.textPrimary,
                        )
                    }

                    is MarkdownBlock.CodeBlock -> {
                        CodeBlockCard(
                            lang = block.lang,
                            code = block.code,
                            codeFontSizeSp = codeFontSizeSp,
                            onExpandFullscreen = { onExpandCode(block.lang.ifBlank { "Code" }, block.code) },
                        )
                    }

                    is MarkdownBlock.MermaidBlock -> {
                        MermaidDiagramCard(
                            code = block.code,
                            codeFontSizeSp = codeFontSizeSp,
                        )
                    }

                    is MarkdownBlock.MathBlock -> {
                        MathBlockCard(latex = block.formula)
                    }

                    is MarkdownBlock.CollapsibleBlock -> {
                        CollapsibleDetailsCard(
                            summary = block.summary,
                            initiallyOpen = block.initiallyOpen,
                            onLinkClick = openHref,
                        ) {
                            MarkdownBlocksColumn(
                                blocks = block.innerBlocks,
                                codeFontSizeSp = codeFontSizeSp,
                                palette = palette,
                                openHref = openHref,
                                mediaBaseUrl = mediaBaseUrl,
                                accessToken = accessToken,
                                httpClient = httpClient,
                                onExpandCode = onExpandCode,
                                onExpandTable = onExpandTable,
                            )
                        }
                    }

                    is MarkdownBlock.TableBlock -> {
                        MarkdownTableView(
                            table = block,
                            onLinkClick = openHref,
                            onExpandFullscreen = { onExpandTable(block) },
                        )
                    }

                    is MarkdownBlock.ImageBlock -> {
                        RemoteAuthImage(
                            rawUrl = block.src,
                            alt = block.alt,
                            baseUrl = mediaBaseUrl,
                            accessToken = accessToken,
                            httpClient = httpClient,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    is MarkdownBlock.CalloutBlock -> {
                        CalloutCard(
                            kind = block.kind,
                            body = block.body,
                            onLinkClick = openHref,
                        )
                    }

                    is MarkdownBlock.TaskListBlock -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.items.forEachIndexed { itemIdx, (checked, itemText) ->
                                val level = block.indentLevels.getOrElse(itemIdx) { 0 }.coerceAtLeast(0)
                                MarkdownListRow(
                                    item = MarkdownListItem(level, ListItemKind.Task(checked), itemText),
                                    palette = palette,
                                    openHref = openHref,
                                )
                            }
                        }
                    }

                    is MarkdownBlock.BulletListBlock -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.items.forEachIndexed { itemIdx, itemText ->
                                val level = block.indentLevels.getOrElse(itemIdx) { 0 }.coerceAtLeast(0)
                                MarkdownListRow(
                                    item = MarkdownListItem(level, ListItemKind.Bullet, itemText),
                                    palette = palette,
                                    openHref = openHref,
                                )
                            }
                        }
                    }

                    is MarkdownBlock.OrderedListBlock -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.items.forEachIndexed { itemIdx, (num, itemText) ->
                                val level = block.indentLevels.getOrElse(itemIdx) { 0 }.coerceAtLeast(0)
                                MarkdownListRow(
                                    item = MarkdownListItem(level, ListItemKind.Ordered(num), itemText),
                                    palette = palette,
                                    openHref = openHref,
                                )
                            }
                        }
                    }

                    is MarkdownBlock.MixedListBlock -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.items.forEach { entry ->
                                MarkdownListRow(
                                    item = entry,
                                    palette = palette,
                                    openHref = openHref,
                                )
                            }
                        }
                    }

                    is MarkdownBlock.QuoteBlock -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.panelElevated.copy(alpha = 0.65f))
                                .height(IntrinsicSize.Min),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(palette.accent),
                            )
                            Text(
                                text = remember(block.text, palette, openHref) { buildInlineMarkdown(block.text, palette, openHref) },
                                fontSize = 14.5.sp,
                                fontStyle = FontStyle.Italic,
                                lineHeight = 21.sp,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }

                    MarkdownBlock.DividerBlock -> {
                        HorizontalDivider(
                            color = palette.border.copy(alpha = 0.7f),
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownListRow(
    item: MarkdownListItem,
    palette: GravityPalette,
    openHref: (String) -> Unit,
) {
    val startPad = (item.indentLevel.coerceIn(0, 6) * 16).dp
    Row(
        modifier = Modifier.padding(start = startPad),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (val kind = item.kind) {
            is ListItemKind.Task -> {
                Icon(
                    imageVector = if (kind.checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = null,
                    tint = if (kind.checked) palette.ok else palette.textMuted,
                    modifier = Modifier.padding(top = 3.dp).size(17.dp),
                )
                Text(
                    text = remember(item.text, palette, openHref) { buildInlineMarkdown(item.text, palette, openHref) },
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                    color = if (kind.checked) palette.textSecondary else palette.textPrimary,
                )
            }
            ListItemKind.Bullet -> {
                val bulletChar = when (item.indentLevel % 3) {
                    0 -> "•"
                    1 -> "◦"
                    else -> "▪"
                }
                Text(
                    text = bulletChar,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                )
                Text(
                    text = remember(item.text, palette, openHref) { buildInlineMarkdown(item.text, palette, openHref) },
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = palette.textPrimary,
                )
            }
            is ListItemKind.Ordered -> {
                Text(
                    text = "${kind.number}.",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    modifier = Modifier.widthIn(min = 20.dp),
                )
                Text(
                    text = remember(item.text, palette, openHref) { buildInlineMarkdown(item.text, palette, openHref) },
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = palette.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun CodeBlockCard(
    lang: String,
    code: String,
    codeFontSizeSp: Int,
    onExpandFullscreen: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val clipboard = LocalClipboardManager.current
    var wrapLines by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }

    val syncHighlight = remember(code, lang, palette) {
        if (code.length <= 2_500) highlightCodeEnhanced(code, lang, palette) else null
    }
    val asyncHighlight by produceState(
        initialValue = syncHighlight ?: AnnotatedString(code),
        key1 = code,
        key2 = lang,
        key3 = palette,
    ) {
        value = syncHighlight ?: withContext(Dispatchers.Default) {
            highlightCodeEnhanced(code, lang, palette)
        }
    }
    val highlighted = syncHighlight ?: asyncHighlight

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.codeBg)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.codeHeaderBg)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lang.ifBlank { "code" },
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                IconButton(onClick = { wrapLines = !wrapLines }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.WrapText,
                        contentDescription = "Wrap lines",
                        tint = if (wrapLines) palette.accent else palette.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(onClick = onExpandFullscreen, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInFull,
                        contentDescription = "Fullscreen",
                        tint = palette.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = strings.copyCodeCd,
                        tint = if (copied) palette.ok else palette.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Text(
            text = highlighted,
            fontFamily = FontFamily.Monospace,
            fontSize = codeFontSizeSp.sp,
            lineHeight = (codeFontSizeSp + 6).sp,
            color = palette.textPrimary,
            softWrap = wrapLines,
            modifier = Modifier
                .fillMaxWidth()
                .let { if (wrapLines) it else it.horizontalScroll(rememberScrollState()) }
                .padding(12.dp),
        )
    }
}

@Composable
private fun MarkdownTableView(
    table: MarkdownBlock.TableBlock,
    onLinkClick: (String) -> Unit,
    onExpandFullscreen: () -> Unit,
) {
    val palette = GravityTheme.colors
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }

    val colCount = maxOf(table.headers.size, table.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    val isOversizedTable = colCount > 24 || table.rows.size > 200

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.panelSurface)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.codeHeaderBg)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Table · ${table.rows.size}×$colCount",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                IconButton(onClick = onExpandFullscreen, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.OpenInFull, contentDescription = "Fullscreen", tint = palette.textMuted, modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(table.rawMarkdown))
                        copied = true
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = "Copy table",
                        tint = if (copied) palette.ok else palette.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (isOversizedTable) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = table.rawMarkdown,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = palette.textPrimary,
                )
            }
        } else {
            SyncedMarkdownTableGrid(
                table = table,
                onLinkClick = onLinkClick,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 2-pass column-synchronized GFM table layout (BUG-01 / EC-28):
 * measures natural max intrinsic width per column across header + all rows so every row
 * aligns with 0px drift, dividers span exact table width, and fade edges indicate horizontal scroll.
 */
@Composable
private fun SyncedMarkdownTableGrid(
    table: MarkdownBlock.TableBlock,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val hScrollState = rememberScrollState()
    val colCount = remember(table) {
        maxOf(table.headers.size, table.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    }
    val allRows = remember(table, colCount) {
        buildList {
            add(List(colCount) { c -> table.headers.getOrNull(c).orEmpty() })
            table.rows.forEach { row ->
                add(List(colCount) { c -> row.getOrNull(c).orEmpty() })
            }
        }
    }
    val rowCount = allRows.size

    Box(
        modifier = modifier.drawWithContent {
            drawContent()
            val fadePx = 16.dp.toPx().coerceAtMost(size.width / 3f)
            if (fadePx > 0f && hScrollState.canScrollBackward) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(palette.panelSurface.copy(alpha = 0.9f), Color.Transparent),
                        startX = 0f,
                        endX = fadePx,
                    ),
                    size = Size(fadePx, size.height),
                )
            }
            if (fadePx > 0f && hScrollState.canScrollForward) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, palette.panelSurface.copy(alpha = 0.9f)),
                        startX = size.width - fadePx,
                        endX = size.width,
                    ),
                    topLeft = Offset(size.width - fadePx, 0f),
                    size = Size(fadePx, size.height),
                )
            }
        },
    ) {
        Box(modifier = Modifier.fillMaxWidth().horizontalScroll(hScrollState)) {
            Layout(
                content = {
                    // 1. Row backgrounds (rowCount items)
                    for (rIdx in 0 until rowCount) {
                        val rowBg = when {
                            rIdx == 0 -> palette.panelElevated
                            rIdx % 2 == 0 -> palette.panelElevated.copy(alpha = 0.32f)
                            else -> Color.Transparent
                        }
                        Box(modifier = Modifier.background(rowBg))
                    }
                    // 2. Full-width horizontal dividers (rowCount - 1 items)
                    for (dIdx in 0 until (rowCount - 1).coerceAtLeast(0)) {
                        val divColor = if (dIdx == 0) palette.border else palette.border.copy(alpha = 0.5f)
                        Box(modifier = Modifier.background(divColor))
                    }
                    // 3. Cells in row-major order (rowCount * colCount items)
                    allRows.forEachIndexed { rIdx, row ->
                        row.forEachIndexed { cIdx, cell ->
                            val align = when (table.alignments.getOrNull(cIdx)) {
                                TableColumnAlign.CENTER -> TextAlign.Center
                                TableColumnAlign.RIGHT -> TextAlign.End
                                else -> TextAlign.Start
                            }
                            Text(
                                text = remember(cell, palette, onLinkClick) {
                                    buildInlineMarkdown(cell, palette, onLinkClick)
                                },
                                fontSize = 12.5.sp,
                                lineHeight = if (rIdx == 0) 17.sp else 18.sp,
                                fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                color = palette.textPrimary,
                                textAlign = align,
                                modifier = Modifier.padding(
                                    horizontal = 10.dp,
                                    vertical = if (rIdx == 0) 8.dp else 7.dp,
                                ),
                            )
                        }
                    }
                },
            ) { measurables, constraints ->
                val minColPx = 72.dp.roundToPx()
                val maxColPx = 260.dp.roundToPx()
                val dividerPx = 1.dp.roundToPx().coerceAtLeast(1)
                val dividerCount = (rowCount - 1).coerceAtLeast(0)
                val cellStartOffset = rowCount + dividerCount
                val expectedMeasurables = cellStartOffset + rowCount * colCount
                if (measurables.size < expectedMeasurables || rowCount <= 0 || colCount <= 0) {
                    return@Layout layout(0, 0) {}
                }

                // Pass 1: measure natural intrinsic width per column across header + all rows
                val colWidths = IntArray(colCount) { minColPx }
                for (c in 0 until colCount) {
                    var best = minColPx
                    for (r in 0 until rowCount) {
                        val cellMeasurable = measurables[cellStartOffset + r * colCount + c]
                        val natural = cellMeasurable.maxIntrinsicWidth(Constraints.Infinity)
                        if (natural > best) best = natural
                    }
                    colWidths[c] = best.coerceIn(minColPx, maxColPx)
                }

                // If viewport minimum width exceeds natural table width, distribute gently
                val rawTotalWidth = colWidths.sum()
                val minWidthPx = constraints.minWidth
                val totalWidth = if (minWidthPx > rawTotalWidth && colCount > 0) {
                    val extra = (minWidthPx - rawTotalWidth) / colCount
                    var rem = (minWidthPx - rawTotalWidth) % colCount
                    for (c in 0 until colCount) {
                        colWidths[c] += extra + if (rem > 0) 1 else 0
                        if (rem > 0) rem--
                    }
                    colWidths.sum()
                } else {
                    rawTotalWidth
                }

                // Pass 2: measure every cell at its exact synced column width
                val cellPlaceables = Array(rowCount) { r ->
                    Array(colCount) { c ->
                        measurables[cellStartOffset + r * colCount + c].measure(
                            Constraints.fixedWidth(colWidths[c].coerceAtLeast(1))
                        )
                    }
                }
                val rowHeights = IntArray(rowCount) { r ->
                    (cellPlaceables[r].maxOfOrNull { it.height } ?: 0).coerceAtLeast(0)
                }
                val safeTotalWidth = totalWidth.coerceAtLeast(1)
                val bgPlaceables = Array(rowCount) { r ->
                    measurables[r].measure(Constraints.fixed(safeTotalWidth, rowHeights[r]))
                }
                val dividerPlaceables = Array(dividerCount) { d ->
                    measurables[rowCount + d].measure(Constraints.fixed(safeTotalWidth, dividerPx))
                }

                val totalHeight = (rowHeights.sum() + dividerCount * dividerPx).coerceAtLeast(0)
                layout(safeTotalWidth, totalHeight) {
                    var y = 0
                    for (r in 0 until rowCount) {
                        bgPlaceables[r].placeRelative(0, y)
                        var x = 0
                        for (c in 0 until colCount) {
                            cellPlaceables[r][c].placeRelative(x, y)
                            x += colWidths[c]
                        }
                        y += rowHeights[r]
                        if (r < dividerCount) {
                            dividerPlaceables[r].placeRelative(0, y)
                            y += dividerPx
                        }
                    }
                }
            }
        }
    }
}

fun tableToCsv(table: MarkdownBlock.TableBlock): String {
    fun csvEscape(value: String): String {
        val clean = value.replace("\r\n", "\n")
        return if (clean.contains(',') || clean.contains('"') || clean.contains('\n')) {
            "\"${clean.replace("\"", "\"\"")}\""
        } else {
            clean
        }
    }
    return buildString {
        appendLine(table.headers.joinToString(",") { csvEscape(it) })
        table.rows.forEach { row ->
            appendLine(row.joinToString(",") { csvEscape(it) })
        }
    }.trimEnd()
}

@Composable
private fun FullscreenTableDialog(
    table: MarkdownBlock.TableBlock,
    onLinkClick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val clipboard = LocalClipboardManager.current
    var copiedKind by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(copiedKind) {
        if (copiedKind != null) {
            delay(1500L)
            copiedKind = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bgCanvas)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Table · ${table.rows.size}×${table.headers.size.coerceAtLeast(1)}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GravityTonalButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(table.rawMarkdown))
                            copiedKind = "MD"
                        },
                    ) {
                        Text(
                            text = if (copiedKind == "MD") "✓ MD" else if (strings.isVietnamese) "Chép MD" else "Copy MD",
                            fontSize = 12.sp,
                        )
                    }
                    GravityTonalButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(tableToCsv(table)))
                            copiedKind = "CSV"
                        },
                    ) {
                        Text(
                            text = if (copiedKind == "CSV") "✓ CSV" else if (strings.isVietnamese) "Chép CSV" else "Copy CSV",
                            fontSize = 12.sp,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = palette.textPrimary)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.panelSurface)
                    .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                    .verticalScroll(rememberScrollState()),
            ) {
                SyncedMarkdownTableGrid(
                    table = table,
                    onLinkClick = onLinkClick,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CalloutCard(
    kind: String,
    body: String,
    onLinkClick: (String) -> Unit,
) {
    val palette = GravityTheme.colors
    val normalized = kind.uppercase()
    val (bg, fg, borderCol) = when (normalized) {
        "TIP" -> Triple(palette.okContainer, palette.onOkContainer, palette.okBorder)
        "WARNING" -> Triple(palette.warnContainer, palette.onWarnContainer, palette.warnBorder)
        "CAUTION" -> Triple(palette.dangerContainer, palette.onDangerContainer, palette.dangerBorder)
        "IMPORTANT" -> Triple(palette.accentContainer, palette.onAccentContainer, palette.accentBorder)
        else -> Triple(palette.infoContainer, palette.onInfoContainer, palette.infoBorder)
    }
    val icon = when (normalized) {
        "TIP" -> Icons.Outlined.Lightbulb
        "WARNING" -> Icons.Outlined.WarningAmber
        "CAUTION" -> Icons.Outlined.ErrorOutline
        "IMPORTANT" -> Icons.Outlined.PriorityHigh
        else -> Icons.Outlined.Info
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, borderCol, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = normalized,
                tint = fg,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = normalized,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = fg,
            )
        }
        if (body.isNotBlank()) {
            Text(
                text = remember(body, palette, onLinkClick) { buildInlineMarkdown(body, palette, onLinkClick) },
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = fg,
            )
        }
    }
}

private val TABLE_SEP_REGEX = Regex("^\\s*\\|?[\\s:-]+\\|[\\s|:-]*$")
private val HEADING_REGEX = Regex("^(#{1,6})\\s+(.+)$")
private val CALLOUT_REGEX = Regex("^>\\s*\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]\\s*(.*)$", RegexOption.IGNORE_CASE)
private val IMAGE_LINE_REGEX = Regex("^!\\[([^\\]]*)\\]\\(([^)]+)\\)$")
private val TASK_LINE_REGEX = Regex("^([ \\t]*)[-*+]\\s+\\[([ xX])\\]\\s+(.*)$")
private val BULLET_LINE_REGEX = Regex("^([ \\t]*)[-*+]\\s+(.*)$")
private val ORDERED_LINE_REGEX = Regex("^([ \\t]*)(\\d+)\\.\\s+(.*)$")
private val DIVIDER_REGEX = Regex("^\\s*(?:---+|\\*\\*\\*+|___+)\\s*$")
private val BR_TAG_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)

private fun measureLeadingIndentSpaces(prefix: String): Int {
    var count = 0
    for (ch in prefix) {
        count += if (ch == '\t') 2 else 1
    }
    return count
}

internal fun isTableSeparatorLine(line: String): Boolean = TABLE_SEP_REGEX.matches(line)

internal fun matchHeadingLine(trimmed: String): Pair<Int, String>? {
    val m = HEADING_REGEX.matchEntire(trimmed) ?: return null
    return m.groupValues[1].length.coerceIn(1, 6) to m.groupValues[2].trim()
}

internal fun matchCalloutLine(trimmed: String): Pair<String, String>? {
    val m = CALLOUT_REGEX.matchEntire(trimmed) ?: return null
    return m.groupValues[1].uppercase() to m.groupValues[2].trim()
}

internal fun matchStandaloneImage(trimmed: String): Pair<String, String>? {
    val m = IMAGE_LINE_REGEX.matchEntire(trimmed) ?: return null
    return m.groupValues[1] to m.groupValues[2].trim()
}

internal fun isDividerLine(trimmed: String): Boolean = DIVIDER_REGEX.matches(trimmed)

internal data class RawListEntry(
    val indentSpaces: Int,
    val kind: ListItemKind,
    val text: String,
)

internal fun matchMarkdownListLine(line: String): RawListEntry? {
    TASK_LINE_REGEX.matchEntire(line)?.let { m ->
        return RawListEntry(
            indentSpaces = measureLeadingIndentSpaces(m.groupValues[1]),
            kind = ListItemKind.Task(m.groupValues[2].equals("x", ignoreCase = true)),
            text = m.groupValues[3],
        )
    }
    BULLET_LINE_REGEX.matchEntire(line)?.let { m ->
        return RawListEntry(
            indentSpaces = measureLeadingIndentSpaces(m.groupValues[1]),
            kind = ListItemKind.Bullet,
            text = m.groupValues[2],
        )
    }
    ORDERED_LINE_REGEX.matchEntire(line)?.let { m ->
        return RawListEntry(
            indentSpaces = measureLeadingIndentSpaces(m.groupValues[1]),
            kind = ListItemKind.Ordered(m.groupValues[2].toIntOrNull() ?: 1),
            text = m.groupValues[3],
        )
    }
    return null
}

internal fun buildNormalizedListBlock(rawEntries: List<RawListEntry>): MarkdownBlock {
    val indentStack = mutableListOf<Int>()
    val normalized = rawEntries.map { entry ->
        while (indentStack.isNotEmpty() && entry.indentSpaces < indentStack.last()) {
            indentStack.removeAt(indentStack.lastIndex)
        }
        if (indentStack.isEmpty() || entry.indentSpaces > indentStack.last()) {
            indentStack.add(entry.indentSpaces)
        }
        val level = (indentStack.size - 1).coerceAtLeast(0)
        MarkdownListItem(indentLevel = level, kind = entry.kind, text = entry.text)
    }

    val allTasks = normalized.all { it.kind is ListItemKind.Task }
    val allBullets = normalized.all { it.kind is ListItemKind.Bullet }
    val allOrdered = normalized.all { it.kind is ListItemKind.Ordered }

    return when {
        allTasks -> MarkdownBlock.TaskListBlock(
            items = normalized.map { (it.kind as ListItemKind.Task).checked to it.text },
            indentLevels = normalized.map { it.indentLevel },
        )
        allBullets -> MarkdownBlock.BulletListBlock(
            items = normalized.map { it.text },
            indentLevels = normalized.map { it.indentLevel },
        )
        allOrdered -> MarkdownBlock.OrderedListBlock(
            items = normalized.map { (it.kind as ListItemKind.Ordered).number to it.text },
            indentLevels = normalized.map { it.indentLevel },
        )
        else -> MarkdownBlock.MixedListBlock(normalized)
    }
}

/**
 * Streaming-safe block Markdown parser backed by the AST + Math + Mermaid + `<details>` engine.
 */
fun parseMarkdownBlocks(input: String): List<MarkdownBlock> =
    parseMarkdownBlocksAst(input, isStreaming = false)

/**
 * Splits a GFM table row into cells while respecting backtick code spans (e.g. `` `"a" | "b"` ``),
 * escaped pipes (`\|`), and converting HTML `<br>` / `<br/>` tags into newlines (BUG-01 / EC-28).
 */
internal fun splitTableRow(raw: String): List<String> {
    var s = raw.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|") && !s.endsWith("\\|")) s = s.substring(0, s.length - 1)
    val cells = mutableListOf<String>()
    val buf = StringBuilder()
    var inCode = false
    var i = 0
    while (i < s.length) {
        val ch = s[i]
        when {
            ch == '\\' && i + 1 < s.length && s[i + 1] == '|' -> {
                buf.append('|')
                i += 2
            }
            ch == '`' -> {
                inCode = !inCode
                buf.append(ch)
                i++
            }
            ch == '|' && !inCode -> {
                cells += BR_TAG_REGEX.replace(buf.toString().trim(), "\n")
                buf.clear()
                i++
            }
            else -> {
                buf.append(ch)
                i++
            }
        }
    }
    cells += BR_TAG_REGEX.replace(buf.toString().trim(), "\n")
    return cells
}

private fun buildInlineMarkdown(
    text: String,
    palette: GravityPalette,
    onLinkClick: (String) -> Unit,
): AnnotatedString = buildInlineMarkdownAst(text, palette, onLinkClick)
