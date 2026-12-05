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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityPalette
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

enum class TableColumnAlign { LEFT, CENTER, RIGHT }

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
    data class TaskListBlock(val items: List<Pair<Boolean, String>>) : MarkdownBlock()
    data class BulletListBlock(val items: List<String>) : MarkdownBlock()
    data class OrderedListBlock(val items: List<Pair<Int, String>>) : MarkdownBlock()
    data class QuoteBlock(val text: String) : MarkdownBlock()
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
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    var fullscreenPayload by remember { mutableStateOf<Pair<String, String>?>(null) }

    val openUrl: (String) -> Unit = { url ->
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

    val openHref: (String) -> Unit = { href ->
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

    val content: @Composable () -> Unit = {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEachIndexed { idx, block ->
                key(idx, block::class) {
                    when (block) {
                        is MarkdownBlock.Heading -> {
                            val fontSize = when (block.level) {
                                1 -> 19.sp
                                2 -> 17.sp
                                else -> 15.5.sp
                            }
                            val styled = remember(block.text, palette) {
                                buildInlineMarkdown(block.text, palette, openHref)
                            }
                            Text(
                                text = styled,
                                fontSize = fontSize,
                                fontWeight = FontWeight.Bold,
                                lineHeight = (fontSize.value + 6f).sp,
                                color = palette.textPrimary,
                            )
                        }

                        is MarkdownBlock.Paragraph -> {
                            val styled = remember(block.text, palette) {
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
                                onExpandFullscreen = {
                                    fullscreenPayload = (block.lang.ifBlank { "Code" }) to block.code
                                },
                            )
                        }

                        is MarkdownBlock.TableBlock -> {
                            MarkdownTableView(
                                table = block,
                                onLinkClick = openHref,
                                onExpandFullscreen = {
                                    fullscreenPayload = "Table" to block.rawMarkdown
                                },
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
                                block.items.forEach { (checked, itemText) ->
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                            contentDescription = null,
                                            tint = if (checked) palette.ok else palette.textMuted,
                                            modifier = Modifier.padding(top = 3.dp).size(17.dp),
                                        )
                                        Text(
                                            text = remember(itemText, palette) { buildInlineMarkdown(itemText, palette, openHref) },
                                            fontSize = 14.5.sp,
                                            lineHeight = 22.sp,
                                            color = if (checked) palette.textSecondary else palette.textPrimary,
                                        )
                                    }
                                }
                            }
                        }

                        is MarkdownBlock.BulletListBlock -> {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                block.items.forEach { itemText ->
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text("•", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                                        Text(
                                            text = remember(itemText, palette) { buildInlineMarkdown(itemText, palette, openHref) },
                                            fontSize = 15.sp,
                                            lineHeight = 22.sp,
                                            color = palette.textPrimary,
                                        )
                                    }
                                }
                            }
                        }

                        is MarkdownBlock.OrderedListBlock -> {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                block.items.forEach { (num, itemText) ->
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "$num.",
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.accent,
                                            modifier = Modifier.widthIn(min = 20.dp),
                                        )
                                        Text(
                                            text = remember(itemText, palette) { buildInlineMarkdown(itemText, palette, openHref) },
                                            fontSize = 15.sp,
                                            lineHeight = 22.sp,
                                            color = palette.textPrimary,
                                        )
                                    }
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
                                        .height(IntrinsicSize.Max)
                                        .background(palette.accent),
                                )
                                Text(
                                    text = remember(block.text, palette) { buildInlineMarkdown(block.text, palette, openHref) },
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

    if (isStreaming) {
        content()
    } else {
        SelectionContainer { content() }
    }

    val fs = fullscreenPayload
    if (fs != null) {
        FullscreenContentDialog(
            title = fs.first,
            content = fs.second,
            isCode = true,
            onDismiss = { fullscreenPayload = null },
        )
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

    val highlighted = remember(code, lang, palette) { highlightCodeLightweight(code, lang, palette) }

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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = { wrapLines = !wrapLines }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.WrapText,
                        contentDescription = "Wrap lines",
                        tint = if (wrapLines) palette.accent else palette.textMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
                IconButton(onClick = onExpandFullscreen, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInFull,
                        contentDescription = "Fullscreen",
                        tint = palette.textMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = strings.copyCodeCd,
                        tint = if (copied) palette.ok else palette.textMuted,
                        modifier = Modifier.size(14.dp),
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

    val colCount = table.headers.size.coerceAtLeast(1)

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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onExpandFullscreen, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Outlined.OpenInFull, contentDescription = "Fullscreen", tint = palette.textMuted, modifier = Modifier.size(14.dp))
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(table.rawMarkdown))
                        copied = true
                    },
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = "Copy table",
                        tint = if (copied) palette.ok else palette.textMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            // Header row
            Row(modifier = Modifier.background(palette.panelElevated)) {
                table.headers.forEachIndexed { cIdx, cell ->
                    val align = when (table.alignments.getOrNull(cIdx)) {
                        TableColumnAlign.CENTER -> TextAlign.Center
                        TableColumnAlign.RIGHT -> TextAlign.End
                        else -> TextAlign.Start
                    }
                    Text(
                        text = remember(cell, palette) { buildInlineMarkdown(cell, palette, onLinkClick) },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        textAlign = align,
                        modifier = Modifier
                            .widthIn(min = 110.dp, max = 240.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
            HorizontalDivider(color = palette.border)
            table.rows.forEachIndexed { rIdx, row ->
                Row(
                    modifier = Modifier.background(
                        if (rIdx % 2 == 1) palette.panelElevated.copy(alpha = 0.32f) else Color.Transparent
                    ),
                ) {
                    for (cIdx in 0 until colCount) {
                        val cell = row.getOrNull(cIdx).orEmpty()
                        val align = when (table.alignments.getOrNull(cIdx)) {
                            TableColumnAlign.CENTER -> TextAlign.Center
                            TableColumnAlign.RIGHT -> TextAlign.End
                            else -> TextAlign.Start
                        }
                        Text(
                            text = remember(cell, palette) { buildInlineMarkdown(cell, palette, onLinkClick) },
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = palette.textPrimary,
                            textAlign = align,
                            modifier = Modifier
                                .widthIn(min = 110.dp, max = 240.dp)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
                if (rIdx < table.rows.lastIndex) {
                    HorizontalDivider(color = palette.border.copy(alpha = 0.5f))
                }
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
    val (bg, fg, borderCol) = when (kind.uppercase()) {
        "TIP" -> Triple(palette.okContainer, palette.onOkContainer, palette.okBorder)
        "WARNING" -> Triple(palette.warnContainer, palette.onWarnContainer, palette.warnBorder)
        "CAUTION" -> Triple(palette.dangerContainer, palette.onDangerContainer, palette.dangerBorder)
        "IMPORTANT" -> Triple(palette.accentContainer, palette.onAccentContainer, palette.accentBorder)
        else -> Triple(palette.infoContainer, palette.onInfoContainer, palette.infoBorder)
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
        Text(
            text = kind.uppercase(),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
        )
        if (body.isNotBlank()) {
            Text(
                text = remember(body, palette) { buildInlineMarkdown(body, palette, onLinkClick) },
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = fg,
            )
        }
    }
}

private val TABLE_SEP_REGEX = Regex("^\\s*\\|?[\\s:-]+\\|[\\s|:-]*$")
private val CALLOUT_REGEX = Regex("^>\\s*\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\\s*(.*)$", RegexOption.IGNORE_CASE)
private val IMAGE_LINE_REGEX = Regex("^!\\[([^\\]]*)]\\(([^)]+)\\)$")
private val TASK_LINE_REGEX = Regex("^\\s*[-*]\\s+\\[([ xX])]\\s+(.*)$")
private val BULLET_LINE_REGEX = Regex("^\\s*[-*+]\\s+(.*)$")
private val ORDERED_LINE_REGEX = Regex("^\\s*(\\d+)\\.\\s+(.*)$")
private val DIVIDER_REGEX = Regex("^\\s*(?:---+|\\*\\*\\*+|___+)\\s*$")

/**
 * Streaming-safe block Markdown parser supporting GFM Tables, Code fences (including unclosed during streaming),
 * Images, GitHub Callouts, Task/Bullet/Ordered lists, Headings, Blockquotes, and Dividers (EC-20, EC-21).
 */
fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
    if (input.isEmpty()) return emptyList()
    val lines = input.replace("\r\n", "\n").lines()
    val out = mutableListOf<MarkdownBlock>()
    val paraBuf = mutableListOf<String>()

    fun flushParagraph() {
        val text = paraBuf.joinToString("\n").trim()
        if (text.isNotEmpty()) out += MarkdownBlock.Paragraph(text)
        paraBuf.clear()
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.isEmpty()) {
            flushParagraph()
            i++
            continue
        }

        // Fenced code block (safe when unclosed during streaming!)
        if (trimmed.startsWith("```")) {
            flushParagraph()
            val lang = trimmed.removePrefix("```").trim()
            val codeBuf = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeBuf.append(lines[i]).append('\n')
                i++
            }
            if (i < lines.size) i++
            out += MarkdownBlock.CodeBlock(lang, codeBuf.toString().trimEnd('\n'))
            continue
        }

        // GFM Table
        if (line.contains('|') && i + 1 < lines.size && TABLE_SEP_REGEX.matches(lines[i + 1])) {
            flushParagraph()
            val headers = splitTableRow(line)
            val sepCells = splitTableRow(lines[i + 1])
            val aligns = sepCells.map { cell ->
                val t = cell.trim()
                when {
                    t.startsWith(":") && t.endsWith(":") -> TableColumnAlign.CENTER
                    t.endsWith(":") -> TableColumnAlign.RIGHT
                    else -> TableColumnAlign.LEFT
                }
            }
            val rawLines = mutableListOf(line, lines[i + 1])
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].contains('|') && lines[i].trim().isNotEmpty()) {
                rawLines += lines[i]
                rows += splitTableRow(lines[i])
                i++
            }
            if (headers.isNotEmpty()) {
                out += MarkdownBlock.TableBlock(headers, aligns, rows, rawLines.joinToString("\n"))
            }
            continue
        }

        // Standalone Image line
        val imgMatch = IMAGE_LINE_REGEX.matchEntire(trimmed)
        if (imgMatch != null) {
            flushParagraph()
            out += MarkdownBlock.ImageBlock(imgMatch.groupValues[1], imgMatch.groupValues[2].trim())
            i++
            continue
        }

        // Horizontal rule
        if (DIVIDER_REGEX.matches(trimmed)) {
            flushParagraph()
            out += MarkdownBlock.DividerBlock
            i++
            continue
        }

        // Heading
        if (trimmed.startsWith("### ")) {
            flushParagraph()
            out += MarkdownBlock.Heading(3, trimmed.removePrefix("### ").trim())
            i++
            continue
        }
        if (trimmed.startsWith("## ")) {
            flushParagraph()
            out += MarkdownBlock.Heading(2, trimmed.removePrefix("## ").trim())
            i++
            continue
        }
        if (trimmed.startsWith("# ")) {
            flushParagraph()
            out += MarkdownBlock.Heading(1, trimmed.removePrefix("# ").trim())
            i++
            continue
        }

        // GitHub Callout > [!NOTE] ...
        val calloutMatch = CALLOUT_REGEX.matchEntire(trimmed)
        if (calloutMatch != null) {
            flushParagraph()
            val kind = calloutMatch.groupValues[1].uppercase()
            val bodyLines = mutableListOf<String>()
            if (calloutMatch.groupValues[2].isNotBlank()) bodyLines += calloutMatch.groupValues[2].trim()
            i++
            while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                bodyLines += lines[i].trimStart().removePrefix(">").trimStart()
                i++
            }
            out += MarkdownBlock.CalloutBlock(kind, bodyLines.joinToString("\n").trim())
            continue
        }

        // Blockquote
        if (trimmed.startsWith(">")) {
            flushParagraph()
            val qLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                qLines += lines[i].trimStart().removePrefix(">").trimStart()
                i++
            }
            out += MarkdownBlock.QuoteBlock(qLines.joinToString("\n").trim())
            continue
        }

        // Task list
        if (TASK_LINE_REGEX.matches(line)) {
            flushParagraph()
            val items = mutableListOf<Pair<Boolean, String>>()
            while (i < lines.size) {
                val m = TASK_LINE_REGEX.matchEntire(lines[i]) ?: break
                items += (m.groupValues[1].equals("x", ignoreCase = true) to m.groupValues[2])
                i++
            }
            out += MarkdownBlock.TaskListBlock(items)
            continue
        }

        // Bullet list
        if (BULLET_LINE_REGEX.matches(line)) {
            flushParagraph()
            val items = mutableListOf<String>()
            while (i < lines.size) {
                val m = BULLET_LINE_REGEX.matchEntire(lines[i]) ?: break
                if (TASK_LINE_REGEX.matches(lines[i])) break
                items += m.groupValues[1]
                i++
            }
            out += MarkdownBlock.BulletListBlock(items)
            continue
        }

        // Ordered list
        if (ORDERED_LINE_REGEX.matches(line)) {
            flushParagraph()
            val items = mutableListOf<Pair<Int, String>>()
            while (i < lines.size) {
                val m = ORDERED_LINE_REGEX.matchEntire(lines[i]) ?: break
                items += ((m.groupValues[1].toIntOrNull() ?: (items.size + 1)) to m.groupValues[2])
                i++
            }
            out += MarkdownBlock.OrderedListBlock(items)
            continue
        }

        paraBuf += line
        i++
    }

    flushParagraph()
    return out
}

private fun splitTableRow(raw: String): List<String> {
    var s = raw.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|")) s = s.substring(0, s.length - 1)
    return s.split("|").map { it.trim() }
}

private fun buildInlineMarkdown(
    text: String,
    palette: GravityPalette,
    onLinkClick: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    appendInlineSpans(text, palette, onLinkClick)
}

private fun AnnotatedString.Builder.appendInlineSpans(
    line: String,
    palette: GravityPalette,
    onLinkClick: (String) -> Unit,
) {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = palette.accent,
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.Medium,
        )
    )
    var i = 0
    while (i < line.length) {
        // Inline Markdown link: [label](href)
        if (line[i] == '[') {
            val closeBracket = line.indexOf(']', i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < line.length && line[closeBracket + 1] == '(') {
                val closeParen = line.indexOf(')', closeBracket + 2)
                if (closeParen > closeBracket + 2) {
                    val label = line.substring(i + 1, closeBracket)
                    val href = line.substring(closeBracket + 2, closeParen).trim()
                    if (href.isNotEmpty() && !href.startsWith("javascript:", ignoreCase = true)) {
                        withLink(LinkAnnotation.Clickable(tag = href, styles = linkStyles) { onLinkClick(href) }) {
                            append(label)
                        }
                        i = closeParen + 1
                        continue
                    }
                }
            }
        }

        // Bare https:// or http:// URL
        if (line.startsWith("https://", i, ignoreCase = true) || line.startsWith("http://", i, ignoreCase = true)) {
            var end = i
            while (end < line.length && !line[end].isWhitespace() && line[end] != ')' && line[end] != ']' && line[end] != '>') {
                end++
            }
            val url = line.substring(i, end).trimEnd('.', ',', ';', ':')
            if (url.length > 8) {
                withLink(LinkAnnotation.Clickable(tag = url, styles = linkStyles) { onLinkClick(url) }) {
                    append(url)
                }
                i += url.length
                continue
            }
        }

        // Bold + Italic ***...***
        if (line.startsWith("***", i)) {
            val end = line.indexOf("***", i + 3)
            if (end > i + 3) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                    append(line.substring(i + 3, end))
                }
                i = end + 3
                continue
            }
        }

        // Bold **...**
        if (line.startsWith("**", i)) {
            val end = line.indexOf("**", i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(line.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }

        // Strikethrough ~~...~~
        if (line.startsWith("~~", i)) {
            val end = line.indexOf("~~", i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = palette.textMuted)) {
                    append(line.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }

        // Italic *...*
        if (line[i] == '*' && (i + 1 < line.length && line[i + 1] != ' ' && line[i + 1] != '*')) {
            val end = line.indexOf('*', i + 1)
            if (end > i + 1) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(line.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }

        // Inline code `...`
        if (line[i] == '`') {
            val end = line.indexOf('`', i + 1)
            if (end > i + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        background = palette.panelElevated,
                        color = palette.accent,
                    )
                ) {
                    append(" ${line.substring(i + 1, end)} ")
                }
                i = end + 1
                continue
            }
        }

        append(line[i])
        i++
    }
}

private val CODE_KEYWORDS = setOf(
    "fun", "val", "var", "class", "object", "interface", "return", "if", "else", "when", "for", "while",
    "import", "package", "private", "public", "suspend", "data", "sealed", "enum", "override",
    "fn", "let", "mut", "pub", "struct", "impl", "match", "async", "await", "use", "mod", "const",
    "function", "export", "default", "from", "try", "catch", "def", "class", "SELECT", "FROM", "WHERE",
)

private fun highlightCodeLightweight(code: String, lang: String, palette: GravityPalette): AnnotatedString {
    if (code.length > 12_000) return AnnotatedString(code)
    val kwStyle = SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold)
    val commentStyle = SpanStyle(color = palette.textMuted, fontStyle = FontStyle.Italic)
    val stringStyle = SpanStyle(color = palette.ok)

    return buildAnnotatedString {
        val lines = code.lines()
        lines.forEachIndexed { idx, line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("//") || (trimmed.startsWith("#") && !lang.equals("css", true))) {
                withStyle(commentStyle) { append(line) }
            } else {
                var i = 0
                while (i < line.length) {
                    val c = line[i]
                    if (c == '"' || c == '\'') {
                        val quote = c
                        var j = i + 1
                        while (j < line.length && line[j] != quote) {
                            if (line[j] == '\\' && j + 1 < line.length) j += 2 else j++
                        }
                        if (j < line.length) j++
                        withStyle(stringStyle) { append(line.substring(i, j)) }
                        i = j
                    } else if (c.isLetter() || c == '_') {
                        var j = i + 1
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                        val word = line.substring(i, j)
                        if (word in CODE_KEYWORDS) {
                            withStyle(kwStyle) { append(word) }
                        } else {
                            append(word)
                        }
                        i = j
                    } else {
                        append(c)
                        i++
                    }
                }
            }
            if (idx < lines.lastIndex) append('\n')
        }
    }
}
