package com.gravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityPalette
import com.gravity.remote.ui.theme.GravityTheme

private sealed class MdSegment {
    data class Prose(val text: String) : MdSegment()
    data class CodeBlock(val lang: String, val code: String) : MdSegment()
}

@Composable
fun MarkdownCodeView(
    markdown: String,
    codeFontSizeSp: Int = 12,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val segments = remember(markdown) { splitMarkdownSegments(markdown) }
    val clipboard = LocalClipboardManager.current

    val content: @Composable () -> Unit = {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            segments.forEachIndexed { idx, seg ->
                key(idx, seg is MdSegment.CodeBlock) {
                    when (seg) {
                        is MdSegment.Prose -> {
                            val styled = remember(seg.text, palette) { formatInlineMarkdown(seg.text, palette) }
                            Text(
                                text = styled,
                                fontSize = 15.sp,
                                lineHeight = 23.sp,
                                color = palette.textPrimary,
                            )
                        }
                        is MdSegment.CodeBlock -> {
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
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = seg.lang.ifBlank { "code" },
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textSecondary,
                                    )
                                    IconButton(
                                        onClick = { clipboard.setText(AnnotatedString(seg.code)) },
                                        modifier = Modifier.size(26.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = strings.copyCodeCd,
                                            tint = palette.textMuted,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = seg.code,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = codeFontSizeSp.sp,
                                    lineHeight = (codeFontSizeSp + 6).sp,
                                    color = palette.textPrimary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp),
                                )
                            }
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
}

private fun splitMarkdownSegments(input: String): List<MdSegment> {
    val lines = input.lines()
    val out = mutableListOf<MdSegment>()
    val proseBuf = StringBuilder()
    val codeBuf = StringBuilder()
    var inCode = false
    var codeLang = ""

    fun flushProse() {
        val text = proseBuf.toString().trimEnd()
        if (text.isNotEmpty()) out += MdSegment.Prose(text)
        proseBuf.clear()
    }

    for (line in lines) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                flushProse()
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
                codeBuf.clear()
            } else {
                out += MdSegment.CodeBlock(codeLang, codeBuf.toString().trimEnd('\n'))
                inCode = false
                codeLang = ""
                codeBuf.clear()
            }
        } else if (inCode) {
            codeBuf.append(line).append('\n')
        } else {
            proseBuf.append(line).append('\n')
        }
    }

    if (inCode) {
        out += MdSegment.CodeBlock(codeLang, codeBuf.toString().trimEnd('\n'))
    } else {
        flushProse()
    }
    return out
}

private fun formatInlineMarkdown(text: String, palette: GravityPalette): AnnotatedString = buildAnnotatedString {
    val lines = text.lines()
    lines.forEachIndexed { idx, rawLine ->
        val line = rawLine.trimStart()
        when {
            line.startsWith("### ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = palette.textPrimary)) {
                    appendInlineSpans(line.removePrefix("### "), palette)
                }
            }
            line.startsWith("## ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 17.sp, color = palette.textPrimary)) {
                    appendInlineSpans(line.removePrefix("## "), palette)
                }
            }
            line.startsWith("# ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, color = palette.textPrimary)) {
                    appendInlineSpans(line.removePrefix("# "), palette)
                }
            }
            line.startsWith("> ") -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = palette.textSecondary)) {
                    append("│ ")
                    appendInlineSpans(line.removePrefix("> "), palette)
                }
            }
            line.startsWith("- ") || line.startsWith("* ") -> {
                append("• ")
                appendInlineSpans(line.drop(2), palette)
            }
            else -> appendInlineSpans(rawLine, palette)
        }
        if (idx < lines.lastIndex) append('\n')
    }
}

private fun AnnotatedString.Builder.appendInlineSpans(line: String, palette: GravityPalette) {
    var i = 0
    while (i < line.length) {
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
