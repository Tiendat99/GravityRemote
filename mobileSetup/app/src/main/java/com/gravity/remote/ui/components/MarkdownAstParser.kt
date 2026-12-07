package com.gravity.remote.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import com.gravity.remote.ui.theme.GravityPalette
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

private val GFM_FLAVOUR = GFMFlavourDescriptor()
private val FENCE_OPEN_REGEX = Regex("^(`{3,}|~{3,})(.*)$")
private val DETAILS_OPEN_REGEX = Regex("^<details(\\s+open(?:\\s*=\\s*[\"']?[^\"'>\\s]*[\"']?)?)?\\s*>(.*)$", RegexOption.IGNORE_CASE)
private val SUMMARY_INLINE_REGEX = Regex("<summary\\s*>(.*?)</summary>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val DETAILS_CLOSE_REGEX = Regex("</details\\s*>", RegexOption.IGNORE_CASE)

private val BOLD_TAIL_REGEX = Regex("""(?<!\\)\*\*""")
private val STRIKE_TAIL_REGEX = Regex("""(?<!\\)~~""")

private const val MATH_PLACEHOLDER_START = '\uE000'
private const val MATH_PLACEHOLDER_END = '\uE001'

/**
 * Streaming Closure Buffer (BUG-12):
 * Safely closes unclosed Markdown / LaTeX / fence delimiters at the tail of an in-progress stream
 * so raw syntax markers (`**`, `` ` ``, `~~`, `$`, ` ``` `) do not flicker while tokens arrive.
 */
fun closeUnfinishedMarkdownSyntax(raw: String): String {
    if (raw.isEmpty()) return raw
    return runCatching {
        val normalized = raw.replace("\r\n", "\n")
        val lines = normalized.lines()

        // 1. Track open code fences (``` or ~~~) and display math ($$)
        var openFenceChar: Char? = null
        var openFenceLen = 0
        var inDisplayMath = false
        for (line in lines) {
            val trimmed = line.trim()
            if (openFenceChar != null) {
                if (isFenceCloseLine(trimmed, openFenceChar, openFenceLen)) {
                    openFenceChar = null
                    openFenceLen = 0
                }
                continue
            }
            val fm = FENCE_OPEN_REGEX.matchEntire(trimmed)
            if (fm != null && !inDisplayMath) {
                val fence = fm.groupValues[1]
                openFenceChar = fence[0]
                openFenceLen = fence.length
                continue
            }
            if (trimmed == "$$") {
                inDisplayMath = !inDisplayMath
            } else if (trimmed.startsWith("$$") && !trimmed.drop(2).contains("$$")) {
                inDisplayMath = true
            } else if (inDisplayMath && trimmed.endsWith("$$")) {
                inDisplayMath = false
            }
        }

        if (openFenceChar != null) {
            return@runCatching normalized + "\n" + openFenceChar.toString().repeat(openFenceLen)
        }
        if (inDisplayMath) {
            return@runCatching "$normalized\n$$"
        }

        // 2. Balance inline delimiters on the trailing active line
        val lastNl = normalized.lastIndexOf('\n')
        val prefix = if (lastNl >= 0) normalized.substring(0, lastNl + 1) else ""
        var tail = if (lastNl >= 0) normalized.substring(lastNl + 1) else normalized

        // Unclosed inline code `
        var backticks = 0
        var idx = 0
        while (idx < tail.length) {
            if (tail[idx] == '\\' && idx + 1 < tail.length) {
                idx += 2
                continue
            }
            if (tail[idx] == '`') backticks++
            idx++
        }
        if (backticks % 2 == 1) {
            tail += "`"
        } else {
            // Only close bold/strike/math when not inside an unclosed code span
            val boldCount = BOLD_TAIL_REGEX.findAll(tail).count()
            if (boldCount % 2 == 1) tail += "**"

            val strikeCount = STRIKE_TAIL_REGEX.findAll(tail).count()
            if (strikeCount % 2 == 1) tail += "~~"

            val singleDollarCount = countUnescapedSingleDollars(tail)
            if (singleDollarCount % 2 == 1) tail += "$"
        }
        prefix + tail
    }.getOrDefault(raw)
}

private fun isFenceCloseLine(trimmed: String, fenceChar: Char, minLen: Int): Boolean {
    if (trimmed.length < minLen) return false
    var i = 0
    while (i < trimmed.length && trimmed[i] == fenceChar) i++
    return i >= minLen && trimmed.substring(i).isBlank()
}

private fun countUnescapedSingleDollars(line: String): Int {
    var count = 0
    var inCode = false
    var i = 0
    while (i < line.length) {
        val ch = line[i]
        if (ch == '\\' && i + 1 < line.length) {
            i += 2
            continue
        }
        if (ch == '`') {
            inCode = !inCode
            i++
            continue
        }
        if (!inCode && ch == '$') {
            if (i + 1 < line.length && line[i + 1] == '$') {
                i += 2
                continue
            }
            count++
        }
        i++
    }
    return count
}

/**
 * Splits top-level markdown into (frozenCompletedPrefix, activeTrailingChunk) at the last safe
 * blank-line boundary outside code fences, `<details>`, and `$$` display math blocks (BUG-10).
 */
fun splitStableMarkdownPrefix(raw: String): Pair<String, String> = runCatching {
    val text = raw.replace("\r\n", "\n")
    val lines = text.lines()
    if (lines.size < 4) return@runCatching "" to text

    var openFenceChar: Char? = null
    var openFenceLen = 0
    var inDisplayMath = false
    var detailsDepth = 0
    var lastSafeBoundaryLine = -1

    for (i in 0 until lines.lastIndex) {
        val trimmed = lines[i].trim()
        if (openFenceChar != null) {
            if (isFenceCloseLine(trimmed, openFenceChar, openFenceLen)) {
                openFenceChar = null
                openFenceLen = 0
            }
            continue
        }
        val fm = FENCE_OPEN_REGEX.matchEntire(trimmed)
        if (fm != null && !inDisplayMath) {
            val fence = fm.groupValues[1]
            openFenceChar = fence[0]
            openFenceLen = fence.length
            continue
        }
        if (trimmed == "$$") {
            inDisplayMath = !inDisplayMath
            continue
        } else if (trimmed.startsWith("$$") && !trimmed.drop(2).contains("$$")) {
            inDisplayMath = true
            continue
        } else if (inDisplayMath && trimmed.endsWith("$$")) {
            inDisplayMath = false
            continue
        }
        if (DETAILS_OPEN_REGEX.matches(trimmed) && !DETAILS_CLOSE_REGEX.containsMatchIn(trimmed)) {
            detailsDepth++
            continue
        }
        if (DETAILS_CLOSE_REGEX.containsMatchIn(trimmed) && detailsDepth > 0) {
            detailsDepth--
            continue
        }
        if (trimmed.isEmpty() && !inDisplayMath && detailsDepth == 0) {
            lastSafeBoundaryLine = i
        }
    }

    if (lastSafeBoundaryLine <= 0) return@runCatching "" to text
    val prefix = lines.subList(0, lastSafeBoundaryLine + 1).joinToString("\n")
    val tail = lines.subList(lastSafeBoundaryLine + 1, lines.size).joinToString("\n")
    prefix to tail
}.getOrDefault("" to raw)

data class MarkdownParseResult(
    val blocks: List<MarkdownBlock>,
    val isPlainTextFallback: Boolean = false,
)

/**
 * Stateful per-message incremental block cache (BUG-10):
 * freezes parsed blocks for completed paragraphs/tables/code fences and only re-parses
 * the trailing active block while tokens stream in.
 * Thread-safe and fail-safe: falls back to plain text on any unexpected parser failure.
 */
class IncrementalMarkdownCache {
    private var lastPrefix: String = ""
    private var cachedPrefixBlocks: List<MarkdownBlock> = emptyList()

    @Synchronized
    fun parse(markdown: String, isStreaming: Boolean): List<MarkdownBlock> =
        parseSafe(markdown, isStreaming).blocks

    @Synchronized
    fun parseSafe(markdown: String, isStreaming: Boolean): MarkdownParseResult {
        if (markdown.isEmpty()) {
            lastPrefix = ""
            cachedPrefixBlocks = emptyList()
            return MarkdownParseResult(emptyList(), isPlainTextFallback = false)
        }
        return try {
            if (!isStreaming) {
                lastPrefix = ""
                cachedPrefixBlocks = emptyList()
                MarkdownParseResult(parseMarkdownBlocksAst(markdown, isStreaming = false))
            } else {
                val (prefix, tail) = splitStableMarkdownPrefix(markdown)
                if (prefix != lastPrefix) {
                    cachedPrefixBlocks = if (prefix.isEmpty()) emptyList() else parseMarkdownBlocksAst(prefix, isStreaming = false)
                    lastPrefix = prefix
                }
                val tailBlocks = if (tail.isBlank()) {
                    emptyList()
                } else {
                    parseMarkdownBlocksAst(closeUnfinishedMarkdownSyntax(tail), isStreaming = true)
                }
                MarkdownParseResult(cachedPrefixBlocks + tailBlocks)
            }
        } catch (_: Throwable) {
            lastPrefix = ""
            cachedPrefixBlocks = emptyList()
            MarkdownParseResult(
                blocks = listOf(MarkdownBlock.Paragraph(markdown)),
                isPlainTextFallback = true,
            )
        }
    }
}

/**
 * Full CommonMark + GFM + Math + Mermaid + HTML `<details>` block parser.
 * Supports 4+ backtick and `~~~` fences (BUG-06), `mermaid` diagrams (EC-32), `$$...$$` / `\[...\]`
 * display math (EC-31), `<details><summary>` collapsible blocks (EC-33), GFM tables (EC-28),
 * nested lists (EC-29), callouts, blockquotes, and headings H1..H6 (BUG-04).
 */
fun parseMarkdownBlocksAst(
    input: String,
    isStreaming: Boolean = false,
    depth: Int = 0,
): List<MarkdownBlock> {
    if (input.isEmpty()) return emptyList()
    if (depth > 8) return listOf(MarkdownBlock.Paragraph(input))
    return try {
        val effective = if (isStreaming) closeUnfinishedMarkdownSyntax(input) else input
        val lines = effective.replace("\r\n", "\n").lines()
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

        // 1. Fenced code block: supports ``` (3, 4+ backticks) and ~~~ (BUG-06) + Mermaid (EC-32)
        val fenceMatch = FENCE_OPEN_REGEX.matchEntire(trimmed)
        if (fenceMatch != null) {
            flushParagraph()
            val fence = fenceMatch.groupValues[1]
            val fenceChar = fence[0]
            val fenceLen = fence.length
            val lang = fenceMatch.groupValues[2].trim().substringBefore(' ')
            val codeBuf = StringBuilder()
            i++
            while (i < lines.size && !isFenceCloseLine(lines[i].trim(), fenceChar, fenceLen)) {
                codeBuf.append(lines[i]).append('\n')
                i++
            }
            if (i < lines.size) i++
            val codeStr = codeBuf.toString().trimEnd('\n')
            if (lang.equals("mermaid", ignoreCase = true)) {
                out += MarkdownBlock.MermaidBlock(codeStr)
            } else {
                out += MarkdownBlock.CodeBlock(lang, codeStr)
            }
            continue
        }

        // 2. Display LaTeX block: $$ ... $$ or \[ ... \] (EC-31)
        if (trimmed.startsWith("$$")) {
            flushParagraph()
            val afterOpen = trimmed.removePrefix("$$")
            if (afterOpen.trimEnd().endsWith("$$") && afterOpen.trim().length > 2) {
                val formula = afterOpen.trimEnd().removeSuffix("$$").trim()
                if (formula.isNotEmpty()) out += MarkdownBlock.MathBlock(formula)
                i++
                continue
            }
            val mathBuf = StringBuilder()
            if (afterOpen.isNotBlank()) mathBuf.append(afterOpen).append('\n')
            i++
            while (i < lines.size) {
                val cur = lines[i].trim()
                if (cur.endsWith("$$")) {
                    val beforeClose = cur.removeSuffix("$$").trim()
                    if (beforeClose.isNotEmpty()) mathBuf.append(beforeClose).append('\n')
                    i++
                    break
                }
                mathBuf.append(lines[i]).append('\n')
                i++
            }
            val formula = mathBuf.toString().trim()
            if (formula.isNotEmpty()) out += MarkdownBlock.MathBlock(formula)
            continue
        }

        if (trimmed.startsWith("\\[")) {
            flushParagraph()
            val afterOpen = trimmed.removePrefix("\\[")
            if (afterOpen.trimEnd().endsWith("\\]")) {
                val formula = afterOpen.trimEnd().removeSuffix("\\]").trim()
                if (formula.isNotEmpty()) out += MarkdownBlock.MathBlock(formula)
                i++
                continue
            }
            val mathBuf = StringBuilder()
            if (afterOpen.isNotBlank()) mathBuf.append(afterOpen).append('\n')
            i++
            while (i < lines.size) {
                val cur = lines[i].trim()
                if (cur.endsWith("\\]")) {
                    val beforeClose = cur.removeSuffix("\\]").trim()
                    if (beforeClose.isNotEmpty()) mathBuf.append(beforeClose).append('\n')
                    i++
                    break
                }
                mathBuf.append(lines[i]).append('\n')
                i++
            }
            val formula = mathBuf.toString().trim()
            if (formula.isNotEmpty()) out += MarkdownBlock.MathBlock(formula)
            continue
        }

        // 3. HTML <details> / <summary> collapsible block (EC-33)
        val detailsMatch = DETAILS_OPEN_REGEX.matchEntire(trimmed)
        if (detailsMatch != null) {
            flushParagraph()
            val initiallyOpen = detailsMatch.groupValues[1].isNotBlank()
            val rawInner = StringBuilder()
            val firstRest = detailsMatch.groupValues[2]
            if (DETAILS_CLOSE_REGEX.containsMatchIn(firstRest)) {
                rawInner.append(DETAILS_CLOSE_REGEX.replace(firstRest, ""))
                i++
            } else {
                if (firstRest.isNotBlank()) rawInner.append(firstRest).append('\n')
                i++
                var depth = 1
                while (i < lines.size && depth > 0) {
                    val curLine = lines[i]
                    val curTrim = curLine.trim()
                    if (DETAILS_OPEN_REGEX.matches(curTrim) && !DETAILS_CLOSE_REGEX.containsMatchIn(curTrim)) {
                        depth++
                    }
                    if (DETAILS_CLOSE_REGEX.containsMatchIn(curTrim)) {
                        depth--
                        if (depth == 0) {
                            val beforeClose = curLine.substringBefore("</details").substringBefore("</DETAILS")
                            if (beforeClose.isNotBlank()) rawInner.append(beforeClose).append('\n')
                            i++
                            break
                        }
                    }
                    rawInner.append(curLine).append('\n')
                    i++
                }
            }
            val fullInner = rawInner.toString().trim()
            val summaryMatch = SUMMARY_INLINE_REGEX.find(fullInner)
            val summaryText = summaryMatch?.groupValues?.get(1)?.trim().orEmpty().ifEmpty { "Chi tiết" }
            val bodyMd = if (summaryMatch != null) {
                fullInner.removeRange(summaryMatch.range).trim()
            } else {
                fullInner
            }
            val innerBlocks = if (bodyMd.isNotEmpty()) {
                parseMarkdownBlocksAst(bodyMd, isStreaming = false, depth = depth + 1)
            } else emptyList()
            out += MarkdownBlock.CollapsibleBlock(
                summary = summaryText,
                innerBlocks = innerBlocks,
                initiallyOpen = initiallyOpen,
            )
            continue
        }

        // 4. GFM Table (EC-28)
        if (line.contains('|') && i + 1 < lines.size && isTableSeparatorLine(lines[i + 1])) {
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

        // 5. Standalone Image line
        val imgMatch = matchStandaloneImage(trimmed)
        if (imgMatch != null) {
            flushParagraph()
            out += MarkdownBlock.ImageBlock(imgMatch.first, imgMatch.second)
            i++
            continue
        }

        // 6. Horizontal rule
        if (isDividerLine(trimmed)) {
            flushParagraph()
            out += MarkdownBlock.DividerBlock
            i++
            continue
        }

        // 7. Heading H1..H6 (BUG-04)
        val heading = matchHeadingLine(trimmed)
        if (heading != null) {
            flushParagraph()
            out += MarkdownBlock.Heading(heading.first, heading.second)
            i++
            continue
        }

        // 8. GitHub Callout > [!NOTE] ...
        val callout = matchCalloutLine(trimmed)
        if (callout != null) {
            flushParagraph()
            val bodyLines = mutableListOf<String>()
            if (callout.second.isNotBlank()) bodyLines += callout.second
            i++
            while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                bodyLines += lines[i].trimStart().removePrefix(">").trimStart()
                i++
            }
            out += MarkdownBlock.CalloutBlock(callout.first, bodyLines.joinToString("\n").trim())
            continue
        }

        // 9. Blockquote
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

        // 10. Nested Lists (EC-29)
        val firstListEntry = matchMarkdownListLine(line)
        if (firstListEntry != null) {
            flushParagraph()
            val entries = mutableListOf(firstListEntry)
            i++
            while (i < lines.size) {
                val entry = matchMarkdownListLine(lines[i]) ?: break
                entries += entry
                i++
            }
            out += buildNormalizedListBlock(entries)
            continue
        }

        paraBuf += line
        i++
    }

    flushParagraph()
    out
    } catch (_: Throwable) {
        listOf(MarkdownBlock.Paragraph(input))
    }
}

// =================================================================================================
// RECURSIVE COMMONMARK + GFM AST INLINE ENGINE (BUG-05 / EC-30 / EC-31)
// =================================================================================================

private data class InlineMathExtraction(
    val sanitizedText: String,
    val expressions: List<String>,
)

/**
 * Extracts inline LaTeX (`$...$` and `\(...\)`) outside backtick code spans into private-use
 * placeholders so CommonMark AST never mangles underscores/backslashes inside math formulas.
 */
private fun extractInlineMath(text: String): InlineMathExtraction {
    if (!text.contains('$') && !text.contains("\\(")) {
        return InlineMathExtraction(text, emptyList())
    }
    val out = StringBuilder(text.length)
    val exprs = mutableListOf<String>()
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        // Keep code spans untouched
        if (ch == '`') {
            var tickLen = 0
            while (i + tickLen < text.length && text[i + tickLen] == '`') tickLen++
            val delim = "`".repeat(tickLen)
            val closeIdx = text.indexOf(delim, i + tickLen)
            if (closeIdx > 0) {
                out.append(text, i, closeIdx + tickLen)
                i = closeIdx + tickLen
                continue
            }
        }
        // Keep escaped \$ literal
        if (ch == '\\' && i + 1 < text.length && text[i + 1] == '$') {
            out.append("\\$")
            i += 2
            continue
        }
        // Inline \( ... \)
        if (ch == '\\' && i + 1 < text.length && text[i + 1] == '(') {
            val closeIdx = text.indexOf("\\)", i + 2)
            if (closeIdx > i + 2) {
                val expr = text.substring(i + 2, closeIdx).trim()
                if (expr.isNotEmpty()) {
                    val tokenIdx = exprs.size
                    exprs += expr
                    out.append(MATH_PLACEHOLDER_START).append(tokenIdx).append(MATH_PLACEHOLDER_END)
                    i = closeIdx + 2
                    continue
                }
            }
        }
        // Inline $ ... $ (not $$, not starting/ending with space, single-line)
        if (ch == '$' && (i + 1 < text.length && text[i + 1] != '$' && !text[i + 1].isWhitespace())) {
            var j = i + 1
            var foundEnd = -1
            while (j < text.length && text[j] != '\n') {
                if (text[j] == '\\' && j + 1 < text.length) {
                    j += 2
                    continue
                }
                if (text[j] == '$' && (j + 1 >= text.length || text[j + 1] != '$') && !text[j - 1].isWhitespace()) {
                    foundEnd = j
                    break
                }
                j++
            }
            if (foundEnd > i + 1) {
                val expr = text.substring(i + 1, foundEnd)
                // Avoid mis-parsing "$5 and $10" currency ranges as math
                val looksLikeCurrency = expr.all { it.isDigit() || it == ',' || it == '.' } &&
                    (foundEnd + 1 < text.length && text[foundEnd + 1].isLetterOrDigit())
                if (!looksLikeCurrency) {
                    val tokenIdx = exprs.size
                    exprs += expr
                    out.append(MATH_PLACEHOLDER_START).append(tokenIdx).append(MATH_PLACEHOLDER_END)
                    i = foundEnd + 1
                    continue
                }
            }
        }
        out.append(ch)
        i++
    }
    return InlineMathExtraction(out.toString(), exprs)
}

/**
 * Recursive CommonMark + GFM inline renderer powered by `org.jetbrains:markdown` AST (EC-30).
 * Supports arbitrarily nested bold/italic/strikethrough/code/links, `_italic_`, `__bold__`,
 * backslash escapes, double backticks, links with balanced parentheses, inline images, and inline LaTeX.
 */
fun buildInlineMarkdownAst(
    text: String,
    palette: GravityPalette,
    onLinkClick: (String) -> Unit,
): AnnotatedString {
    if (text.isEmpty()) return AnnotatedString("")
    return try {
        val extracted = extractInlineMath(text)
        val src = extracted.sanitizedText
        val tree = MarkdownParser(GFM_FLAVOUR).buildMarkdownTreeFromString(src)
        val linkStyles = TextLinkStyles(
            style = SpanStyle(
                color = palette.accent,
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium,
            )
        )
        buildAnnotatedString {
            renderAstChildren(
                node = tree,
                src = src,
                mathExprs = extracted.expressions,
                palette = palette,
                linkStyles = linkStyles,
                onLinkClick = onLinkClick,
                depth = 0,
            )
        }
    } catch (_: Throwable) {
        AnnotatedString(text)
    }
}

private fun safeNodeText(node: ASTNode, src: String): String {
    val start = node.startOffset
    val end = node.endOffset
    if (start < 0 || end < start || end > src.length) return ""
    return src.substring(start, end)
}

private fun AnnotatedString.Builder.renderAstChildren(
    node: ASTNode,
    src: String,
    mathExprs: List<String>,
    palette: GravityPalette,
    linkStyles: TextLinkStyles,
    onLinkClick: (String) -> Unit,
    depth: Int = 0,
) {
    if (depth > 32) {
        append(safeNodeText(node, src))
        return
    }
    val children = node.children
    for (idx in children.indices) {
        val child = children[idx]
        if (child.type == MarkdownElementTypes.PARAGRAPH && idx > 0 && length > 0) {
            append('\n')
        }
        renderAstNode(child, src, mathExprs, palette, linkStyles, onLinkClick, depth + 1)
    }
}

private fun AnnotatedString.Builder.renderAstNode(
    node: ASTNode,
    src: String,
    mathExprs: List<String>,
    palette: GravityPalette,
    linkStyles: TextLinkStyles,
    onLinkClick: (String) -> Unit,
    depth: Int = 0,
) {
    if (depth > 32) {
        append(safeNodeText(node, src))
        return
    }
    when (node.type) {
        MarkdownElementTypes.MARKDOWN_FILE,
        MarkdownElementTypes.PARAGRAPH,
        MarkdownElementTypes.BLOCK_QUOTE,
        MarkdownElementTypes.LIST_ITEM,
        MarkdownElementTypes.UNORDERED_LIST,
        MarkdownElementTypes.ORDERED_LIST -> {
            renderAstChildren(node, src, mathExprs, palette, linkStyles, onLinkClick, depth + 1)
        }

        MarkdownElementTypes.STRONG -> {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                renderDelimitedChildren(node, src, mathExprs, palette, linkStyles, onLinkClick, MarkdownTokenTypes.EMPH, depth + 1)
            }
        }

        MarkdownElementTypes.EMPH -> {
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                renderDelimitedChildren(node, src, mathExprs, palette, linkStyles, onLinkClick, MarkdownTokenTypes.EMPH, depth + 1)
            }
        }

        GFMElementTypes.STRIKETHROUGH -> {
            withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = palette.textMuted)) {
                renderDelimitedChildren(node, src, mathExprs, palette, linkStyles, onLinkClick, GFMTokenTypes.TILDE, depth + 1)
            }
        }

        MarkdownElementTypes.CODE_SPAN -> {
            val rawCodeSpan = safeNodeText(node, src)
            val cleaned = unwrapCodeSpan(rawCodeSpan)
            withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    background = palette.panelElevated,
                    color = palette.accent,
                )
            ) {
                append(cleaned)
            }
        }

        MarkdownElementTypes.INLINE_LINK -> {
            val linkTextNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
            val destNode = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
            val rawHref = destNode?.let { safeNodeText(it, src) }?.trim()?.removePrefix("<")?.removeSuffix(">").orEmpty()
            if (rawHref.isNotEmpty() && !rawHref.startsWith("javascript:", ignoreCase = true)) {
                val startLen = length
                withLink(LinkAnnotation.Clickable(tag = rawHref, styles = linkStyles) { onLinkClick(rawHref) }) {
                    if (linkTextNode != null) {
                        renderBracketInnerChildren(linkTextNode, src, mathExprs, palette, linkStyles, onLinkClick, depth + 1)
                    }
                    if (length == startLen) {
                        append(rawHref)
                    }
                }
            } else if (linkTextNode != null) {
                renderBracketInnerChildren(linkTextNode, src, mathExprs, palette, linkStyles, onLinkClick, depth + 1)
            }
        }

        MarkdownElementTypes.IMAGE -> {
            val linkNode = node.children.firstOrNull { it.type == MarkdownElementTypes.INLINE_LINK }
            val altTextNode = linkNode?.children?.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
            val destNode = linkNode?.children?.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
            val alt = altTextNode?.let { safeNodeText(it, src) }?.removePrefix("[")?.removeSuffix("]")?.trim().orEmpty()
            val href = destNode?.let { safeNodeText(it, src) }?.trim()?.removePrefix("<")?.removeSuffix(">").orEmpty()
            val label = alt.ifBlank { href.substringAfterLast('/').ifBlank { "Image" } }
            if (href.isNotEmpty() && !href.startsWith("javascript:", ignoreCase = true)) {
                withLink(LinkAnnotation.Clickable(tag = href, styles = linkStyles) { onLinkClick(href) }) {
                    append("[🖼 $label]")
                }
            } else {
                append("[🖼 $label]")
            }
        }

        MarkdownElementTypes.AUTOLINK -> {
            val url = safeNodeText(node, src).removePrefix("<").removeSuffix(">").trim()
            if (url.isNotEmpty() && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                withLink(LinkAnnotation.Clickable(tag = url, styles = linkStyles) { onLinkClick(url) }) {
                    append(url)
                }
            } else {
                append(url)
            }
        }

        GFMTokenTypes.GFM_AUTOLINK -> {
            val url = safeNodeText(node, src).trim()
            if (url.isNotEmpty() && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                withLink(LinkAnnotation.Clickable(tag = url, styles = linkStyles) { onLinkClick(url) }) {
                    append(url)
                }
            } else {
                append(url)
            }
        }

        MarkdownTokenTypes.HARD_LINE_BREAK, MarkdownTokenTypes.EOL -> {
            append('\n')
        }

        else -> {
            if (node.children.isEmpty()) {
                val rawPiece = safeNodeText(node, src)
                if (rawPiece == "\\" && node.endOffset in 0 until src.length && src[node.endOffset] in ASCII_PUNCTUATION) {
                    // Standalone escape slash token before ASCII punctuation
                } else {
                    appendTextWithMathPlaceholders(rawPiece, mathExprs, palette)
                }
            } else {
                renderAstChildren(node, src, mathExprs, palette, linkStyles, onLinkClick, depth + 1)
            }
        }
    }
}

private const val ASCII_PUNCTUATION = "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

private fun AnnotatedString.Builder.renderDelimitedChildren(
    node: ASTNode,
    src: String,
    mathExprs: List<String>,
    palette: GravityPalette,
    linkStyles: TextLinkStyles,
    onLinkClick: (String) -> Unit,
    delimiterType: IElementType,
    depth: Int = 0,
) {
    val children = node.children
    var start = 0
    var end = children.size
    while (start < end && children[start].type == delimiterType) start++
    while (end > start && children[end - 1].type == delimiterType) end--
    for (i in start until end) {
        renderAstNode(children[i], src, mathExprs, palette, linkStyles, onLinkClick, depth + 1)
    }
}

private fun AnnotatedString.Builder.renderBracketInnerChildren(
    linkTextNode: ASTNode,
    src: String,
    mathExprs: List<String>,
    palette: GravityPalette,
    linkStyles: TextLinkStyles,
    onLinkClick: (String) -> Unit,
    depth: Int = 0,
) {
    val children = linkTextNode.children
    for (child in children) {
        if (child.type == MarkdownTokenTypes.LBRACKET || child.type == MarkdownTokenTypes.RBRACKET) continue
        renderAstNode(child, src, mathExprs, palette, linkStyles, onLinkClick, depth + 1)
    }
}

private fun unwrapCodeSpan(raw: String): String {
    var tickCount = 0
    while (tickCount < raw.length && raw[tickCount] == '`') tickCount++
    if (tickCount == 0 || raw.length < tickCount * 2) return raw
    var inner = raw.substring(tickCount, raw.length - tickCount)
    // Per CommonMark §6.1: strip one leading & trailing space if both present and content isn't all spaces
    if (inner.length >= 2 && inner.startsWith(' ') && inner.endsWith(' ') && inner.any { it != ' ' }) {
        inner = inner.substring(1, inner.length - 1)
    }
    return inner.replace('\n', ' ')
}

private fun unescapeMarkdownPunctuation(raw: String): String {
    if (!raw.contains('\\')) return raw
    val sb = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
        if (raw[i] == '\\' && i + 1 < raw.length && raw[i + 1] in ASCII_PUNCTUATION) {
            sb.append(raw[i + 1])
            i += 2
        } else {
            sb.append(raw[i])
            i++
        }
    }
    return sb.toString()
}

private fun AnnotatedString.Builder.appendTextWithMathPlaceholders(
    piece: String,
    mathExprs: List<String>,
    palette: GravityPalette,
) {
    if (mathExprs.isEmpty() || !piece.contains(MATH_PLACEHOLDER_START)) {
        append(unescapeMarkdownPunctuation(piece))
        return
    }
    var i = 0
    while (i < piece.length) {
        val start = piece.indexOf(MATH_PLACEHOLDER_START, i)
        if (start < 0) {
            append(unescapeMarkdownPunctuation(piece.substring(i)))
            break
        }
        if (start > i) append(unescapeMarkdownPunctuation(piece.substring(i, start)))
        val end = piece.indexOf(MATH_PLACEHOLDER_END, start + 1)
        if (end < 0) {
            append(unescapeMarkdownPunctuation(piece.substring(start)))
            break
        }
        val idx = piece.substring(start + 1, end).toIntOrNull()
        val expr = idx?.let { mathExprs.getOrNull(it) }
        if (expr != null) {
            append(formatInlineLatex(expr, palette))
        } else {
            append(piece.substring(start, end + 1))
        }
        i = end + 1
    }
}

// =================================================================================================
// ENHANCED SYNTAX HIGHLIGHTER (BUG-06 — inline //, /* */, numbers, @Annotation, JSON keys, 10+ langs)
// =================================================================================================

private val ENHANCED_KEYWORDS = setOf(
    // Kotlin / Java
    "fun", "val", "var", "class", "object", "interface", "return", "if", "else", "when", "for", "while",
    "import", "package", "private", "public", "protected", "internal", "suspend", "data", "sealed",
    "enum", "override", "companion", "try", "catch", "finally", "throw", "true", "false", "null", "this",
    "super", "new", "void", "static", "final", "extends", "implements", "abstract", "in", "is", "as",
    // Rust
    "fn", "let", "mut", "pub", "struct", "impl", "match", "async", "await", "use", "mod", "const",
    "trait", "where", "type", "crate", "self", "Self", "Some", "None", "Ok", "Err", "Result", "Option",
    // JS / TS
    "function", "export", "default", "from", "extends", "interface", "readonly", "typeof", "keyof",
    "undefined", "switch", "case", "break", "continue", "of",
    // Python
    "def", "lambda", "with", "yield", "pass", "raise", "except", "elif", "and", "or", "not", "None",
    "True", "False", "global", "nonlocal",
    // Go / SQL / Shell / Mermaid
    "func", "go", "defer", "chan", "select", "range", "SELECT", "FROM", "WHERE", "JOIN", "INSERT",
    "INTO", "UPDATE", "DELETE", "CREATE", "TABLE", "ORDER", "BY", "GROUP", "LIMIT",
    "flowchart", "graph", "sequenceDiagram", "stateDiagram", "participant", "subgraph", "end",
)

fun highlightCodeEnhanced(code: String, lang: String, palette: GravityPalette): AnnotatedString {
    if (code.length > 18_000) return AnnotatedString(code)
    return runCatching {
        val kwStyle = SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold)
        val commentStyle = SpanStyle(color = palette.textMuted, fontStyle = FontStyle.Italic)
        val stringStyle = SpanStyle(color = palette.ok)
        val numberStyle = SpanStyle(color = palette.warn)
        val annotationStyle = SpanStyle(color = palette.warn, fontWeight = FontWeight.Medium)
        val jsonKeyStyle = SpanStyle(color = palette.accent)

        val isJson = lang.equals("json", true) || lang.equals("jsonc", true)
        val supportsHashComment = lang.lowercase() in setOf("py", "python", "sh", "bash", "zsh", "ps1", "powershell", "yaml", "yml", "toml", "rb", "ruby", "r")
        val supportsMermaidComment = lang.equals("mermaid", true)

        buildAnnotatedString {
            var i = 0
            var inBlockComment = false
            while (i < code.length) {
                if (inBlockComment) {
                    val end = code.indexOf("*/", i)
                    if (end < 0) {
                        withStyle(commentStyle) { append(code.substring(i)) }
                        break
                    }
                    withStyle(commentStyle) { append(code.substring(i, end + 2)) }
                    i = end + 2
                    inBlockComment = false
                    continue
                }

                val c = code[i]
                // Block comment /* ... */
                if (c == '/' && i + 1 < code.length && code[i + 1] == '*') {
                    inBlockComment = true
                    val end = code.indexOf("*/", i + 2)
                    if (end < 0) {
                        withStyle(commentStyle) { append(code.substring(i)) }
                        break
                    }
                    withStyle(commentStyle) { append(code.substring(i, end + 2)) }
                    i = end + 2
                    inBlockComment = false
                    continue
                }
                // Inline // comment
                if (c == '/' && i + 1 < code.length && code[i + 1] == '/') {
                    val nl = code.indexOf('\n', i).let { if (it < 0) code.length else it }
                    withStyle(commentStyle) { append(code.substring(i, nl)) }
                    i = nl
                    continue
                }
                // Mermaid %% comment
                if (supportsMermaidComment && c == '%' && i + 1 < code.length && code[i + 1] == '%') {
                    val nl = code.indexOf('\n', i).let { if (it < 0) code.length else it }
                    withStyle(commentStyle) { append(code.substring(i, nl)) }
                    i = nl
                    continue
                }
                // Hash # comment (Python / Bash / YAML / TOML)
                if (supportsHashComment && c == '#') {
                    val nl = code.indexOf('\n', i).let { if (it < 0) code.length else it }
                    withStyle(commentStyle) { append(code.substring(i, nl)) }
                    i = nl
                    continue
                }
                // Strings ("..." or '...') + JSON key detection
                if (c == '"' || c == '\'') {
                    val quote = c
                    var j = i + 1
                    while (j < code.length && code[j] != quote && code[j] != '\n') {
                        if (code[j] == '\\' && j + 1 < code.length) j += 2 else j++
                    }
                    if (j < code.length && code[j] == quote) j++
                    var lookahead = j
                    while (lookahead < code.length && (code[lookahead] == ' ' || code[lookahead] == '\t')) lookahead++
                    val style = if (isJson && quote == '"' && lookahead < code.length && code[lookahead] == ':') {
                        jsonKeyStyle
                    } else {
                        stringStyle
                    }
                    withStyle(style) { append(code.substring(i, j)) }
                    i = j
                    continue
                }
                // Annotations @Composable, @Test
                if (c == '@' && i + 1 < code.length && code[i + 1].isLetter()) {
                    var j = i + 2
                    while (j < code.length && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                    withStyle(annotationStyle) { append(code.substring(i, j)) }
                    i = j
                    continue
                }
                // Numbers (int / float / hex)
                if (c.isDigit() && (i == 0 || (!code[i - 1].isLetterOrDigit() && code[i - 1] != '_'))) {
                    var j = i + 1
                    while (j < code.length && (code[j].isLetterOrDigit() || code[j] == '.' || code[j] == '_')) j++
                    withStyle(numberStyle) { append(code.substring(i, j)) }
                    i = j
                    continue
                }
                // Identifiers & Keywords
                if (c.isLetter() || c == '_') {
                    var j = i + 1
                    while (j < code.length && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                    val word = code.substring(i, j)
                    if (word in ENHANCED_KEYWORDS) {
                        withStyle(kwStyle) { append(word) }
                    } else {
                        append(word)
                    }
                    i = j
                    continue
                }

                append(c)
                i++
            }
        }
    }.getOrElse { AnnotatedString(code) }
}
