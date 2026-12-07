package com.gravity.remote.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityPalette
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.delay
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

// =================================================================================================
// 1. NATIVE COMPOSE LATEX / MATH AST PARSER & RENDERER (EC-31 — Zero WebView, Light/Dark native)
// =================================================================================================

sealed class MathNode {
    data class Symbol(val text: String, val italic: Boolean = false, val bold: Boolean = false) : MathNode()
    data class TextRun(val text: String) : MathNode()
    data class Group(val children: List<MathNode>) : MathNode()
    data class Fraction(val num: List<MathNode>, val den: List<MathNode>) : MathNode()
    data class Sqrt(val index: List<MathNode>?, val body: List<MathNode>) : MathNode()
    data class Script(
        val base: MathNode,
        val sub: List<MathNode>? = null,
        val sup: List<MathNode>? = null,
    ) : MathNode()
    data class BigOp(
        val symbol: String,
        val lower: List<MathNode>? = null,
        val upper: List<MathNode>? = null,
    ) : MathNode()
    data class Accent(val mark: String, val body: List<MathNode>) : MathNode()
    data class Delimited(val open: String, val close: String, val body: List<MathNode>) : MathNode()
    data class Matrix(val open: String, val close: String, val rows: List<List<List<MathNode>>>) : MathNode()
}

private val LATEX_SYMBOLS: Map<String, String> = mapOf(
    // Greek lowercase
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ϵ",
    "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ",
    "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν",
    "xi" to "ξ", "pi" to "π", "varpi" to "ϖ", "rho" to "ρ", "varrho" to "ϱ",
    "sigma" to "σ", "varsigma" to "ς", "tau" to "τ", "upsilon" to "υ", "phi" to "ϕ",
    "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
    // Greek uppercase
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ",
    "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
    // Operators & relations
    "pm" to "±", "mp" to "∓", "times" to "×", "cdot" to "·", "div" to "÷", "ast" to "∗",
    "star" to "⋆", "circ" to "∘", "bullet" to "•", "oplus" to "⊕", "otimes" to "⊗",
    "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠",
    "approx" to "≈", "equiv" to "≡", "sim" to "∼", "simeq" to "≃", "cong" to "≅",
    "propto" to "∝", "ll" to "≪", "gg" to "≫", "perp" to "⊥", "parallel" to "∥",
    "in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂", "subseteq" to "⊆",
    "supset" to "⊃", "supseteq" to "⊇", "cup" to "∪", "cap" to "∩", "setminus" to "∖",
    "emptyset" to "∅", "varnothing" to "∅", "forall" to "∀", "exists" to "∃", "nexists" to "∄",
    "neg" to "¬", "lnot" to "¬", "land" to "∧", "lor" to "∨", "wedge" to "∧", "vee" to "∨",
    "implies" to "⟹", "iff" to "⟺", "therefore" to "∴", "because" to "∵",
    // Arrows
    "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "leftrightarrow" to "↔",
    "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔", "mapsto" to "↦",
    "uparrow" to "↑", "downarrow" to "↓", "longrightarrow" to "⟶",
    // Calculus & misc
    "infty" to "∞", "partial" to "∂", "nabla" to "∇", "hbar" to "ℏ", "ell" to "ℓ",
    "Re" to "ℜ", "Im" to "ℑ", "aleph" to "ℵ", "angle" to "∠", "degree" to "°",
    "ldots" to "…", "cdots" to "⋯", "vdots" to "⋮", "ddots" to "⋱", "dots" to "…",
    "quad" to "  ", "qquad" to "    ", "," to " ", ";" to " ", ":" to " ", "!" to "",
    "{" to "{", "}" to "}", "%" to "%", "_" to "_", "&" to "&", "#" to "#", "$" to "$",
    "|" to "‖", "langle" to "⟨", "rangle" to "⟩", "lfloor" to "⌊", "rfloor" to "⌋",
    "lceil" to "⌈", "rceil" to "⌉", "mid" to "∣",
    // Standard functions (upright)
    "sin" to "sin", "cos" to "cos", "tan" to "tan", "cot" to "cot", "sec" to "sec", "csc" to "csc",
    "arcsin" to "arcsin", "arccos" to "arccos", "arctan" to "arctan", "sinh" to "sinh", "cosh" to "cosh", "tanh" to "tanh",
    "log" to "log", "ln" to "ln", "exp" to "exp", "det" to "det", "dim" to "dim", "gcd" to "gcd",
    "deg" to "deg", "arg" to "arg", "ker" to "ker", "mod" to "mod", "bmod" to "mod", "pmod" to "mod",
)

private val BIG_OPERATORS: Map<String, String> = mapOf(
    "sum" to "∑", "prod" to "∏", "coprod" to "∐", "int" to "∫", "iint" to "∬",
    "iiint" to "∭", "oint" to "∮", "bigcup" to "⋃", "bigcap" to "⋂",
    "bigoplus" to "⨁", "bigotimes" to "⨂", "lim" to "lim", "limsup" to "lim sup",
    "liminf" to "lim inf", "max" to "max", "min" to "min", "sup" to "sup", "inf" to "inf",
)

private val BLACKBOARD_MAP: Map<Char, String> = mapOf(
    'R' to "ℝ", 'N' to "ℕ", 'Z' to "ℤ", 'Q' to "ℚ", 'C' to "ℂ", 'P' to "ℙ", 'E' to "𝔼", 'F' to "𝔽",
)

/**
 * Recursive-descent LaTeX math parser producing a safe [MathNode] AST.
 * Returns null only if the expression has severe structural errors (e.g. unclosed braces > safety cap),
 * allowing callers to fall back gracefully to raw text (EC-31).
 */
fun parseLatexToAst(raw: String): List<MathNode>? {
    val src = raw.trim()
    if (src.isEmpty() || src.length > 2000) return null
    return runCatching {
        val parser = LatexRecursiveParser(src)
        val nodes = parser.parseSequence(stopAt = null, depth = 0)
        if (parser.hadFatalError) null else nodes
    }.getOrNull()
}

private class LatexRecursiveParser(private val s: String) {
    var pos: Int = 0
    var hadFatalError: Boolean = false

    fun parseSequence(stopAt: String?, depth: Int): List<MathNode> {
        if (depth > 24) {
            hadFatalError = true
            return emptyList()
        }
        val out = mutableListOf<MathNode>()
        while (pos < s.length) {
            skipWhitespace()
            if (pos >= s.length) break
            if (stopAt != null && s.startsWith(stopAt, pos)) {
                pos += stopAt.length
                return out
            }
            if (s[pos] == '}') {
                if (stopAt == "}") {
                    pos++
                    return out
                }
                hadFatalError = true
                pos++
                continue
            }
            if (stopAt == "\\right" && s.startsWith("\\right", pos)) {
                return out
            }
            if (stopAt != null && stopAt.startsWith("\\end{") && s.startsWith(stopAt, pos)) {
                return out
            }
            val atom = parseAtom(depth) ?: break
            val attached = attachScripts(atom, depth)
            out += attached
        }
        if (stopAt == "}") {
            // Unclosed brace -> mark fatal so caller can fall back cleanly on broken LaTeX
            hadFatalError = true
        }
        return out
    }

    private fun attachScripts(base: MathNode, depth: Int): MathNode {
        var sub: List<MathNode>? = null
        var sup: List<MathNode>? = null
        while (pos < s.length) {
            skipWhitespace()
            if (pos >= s.length) break
            when (s[pos]) {
                '_' -> {
                    pos++
                    sub = parseRequiredArg(depth + 1)
                }
                '^' -> {
                    pos++
                    sup = parseRequiredArg(depth + 1)
                }
                else -> break
            }
        }
        if (sub == null && sup == null) return base
        return if (base is MathNode.BigOp) {
            base.copy(lower = sub ?: base.lower, upper = sup ?: base.upper)
        } else {
            MathNode.Script(base = base, sub = sub, sup = sup)
        }
    }

    private fun parseAtom(depth: Int): MathNode? {
        skipWhitespace()
        if (pos >= s.length) return null
        val ch = s[pos]
        return when (ch) {
            '{' -> {
                pos++
                MathNode.Group(parseSequence(stopAt = "}", depth = depth + 1))
            }
            '\\' -> parseCommand(depth)
            '+' , '-', '=', '<', '>', ',', ';', ':', '(', ')', '[', ']', '|', '/', '!' -> {
                pos++
                val display = if (ch == '-') "−" else ch.toString()
                MathNode.Symbol(display, italic = false)
            }
            else -> {
                pos++
                MathNode.Symbol(ch.toString(), italic = ch.isLetter())
            }
        }
    }

    private fun parseRequiredArg(depth: Int): List<MathNode> {
        skipWhitespace()
        if (pos >= s.length) {
            hadFatalError = true
            return emptyList()
        }
        return if (s[pos] == '{') {
            pos++
            parseSequence(stopAt = "}", depth = depth + 1)
        } else {
            val single = parseAtom(depth + 1)
            if (single != null) listOf(single) else emptyList()
        }
    }

    private fun parseOptionalBracketArg(depth: Int): List<MathNode>? {
        skipWhitespace()
        if (pos >= s.length || s[pos] != '[') return null
        pos++
        return parseSequence(stopAt = "]", depth = depth + 1)
    }

    private fun parseCommand(depth: Int): MathNode {
        pos++ // skip '\'
        if (pos >= s.length) {
            hadFatalError = true
            return MathNode.Symbol("\\")
        }
        // Single non-letter escaped command like \, \; \{ \} \\
        if (!s[pos].isLetter()) {
            val sym = s[pos].toString()
            pos++
            if (sym == "\\") return MathNode.Symbol("\n")
            return MathNode.Symbol(LATEX_SYMBOLS[sym] ?: sym)
        }
        val start = pos
        while (pos < s.length && s[pos].isLetter()) pos++
        val cmd = s.substring(start, pos)

        return when (cmd) {
            "frac", "dfrac", "tfrac", "cfrac" -> {
                val num = parseRequiredArg(depth + 1)
                val den = parseRequiredArg(depth + 1)
                if (num.isEmpty() || den.isEmpty()) hadFatalError = true
                MathNode.Fraction(num, den)
            }
            "sqrt" -> {
                val idx = parseOptionalBracketArg(depth + 1)
                val body = parseRequiredArg(depth + 1)
                if (body.isEmpty()) hadFatalError = true
                MathNode.Sqrt(idx, body)
            }
            "text", "textrm", "mathrm", "operatorname", "mbox" -> {
                val text = readRawBraceGroup()
                MathNode.TextRun(text)
            }
            "mathbf", "textbf", "boldsymbol", "bm" -> {
                val text = readRawBraceGroup()
                MathNode.Symbol(text, italic = false, bold = true)
            }
            "mathbb" -> {
                val text = readRawBraceGroup()
                val mapped = text.map { BLACKBOARD_MAP[it] ?: it.toString() }.joinToString("")
                MathNode.Symbol(mapped, italic = false, bold = true)
            }
            "hat", "bar", "overline", "vec", "tilde", "dot" -> {
                val body = parseRequiredArg(depth + 1)
                val mark = when (cmd) {
                    "hat" -> "̂"
                    "vec" -> "→"
                    "tilde" -> "̃"
                    "dot" -> "˙"
                    else -> "¯"
                }
                MathNode.Accent(mark, body)
            }
            "left" -> {
                val openDelim = readDelimiterToken()
                val body = parseSequence(stopAt = "\\right", depth = depth + 1)
                var closeDelim = ""
                if (s.startsWith("\\right", pos)) {
                    pos += "\\right".length
                    closeDelim = readDelimiterToken()
                } else {
                    hadFatalError = true
                }
                MathNode.Delimited(
                    open = if (openDelim == ".") "" else openDelim,
                    close = if (closeDelim == ".") "" else closeDelim,
                    body = body,
                )
            }
            "begin" -> parseEnvironment(depth)
            "limits", "nolimits", "displaystyle", "textstyle", "scriptstyle" -> MathNode.TextRun("")
            else -> {
                BIG_OPERATORS[cmd]?.let { return MathNode.BigOp(it) }
                LATEX_SYMBOLS[cmd]?.let { return MathNode.Symbol(it, italic = false) }
                // Unknown command: flag malformed if clearly broken command like \invalidcmd{
                if (pos < s.length && s[pos] == '{') {
                    val inner = parseRequiredArg(depth + 1)
                    MathNode.Group(inner)
                } else {
                    MathNode.Symbol(cmd, italic = false)
                }
            }
        }
    }

    private fun parseEnvironment(depth: Int): MathNode {
        val envName = readRawBraceGroup().trim()
        val endTag = "\\end{$envName}"
        val endIdx = s.indexOf(endTag, pos)
        if (endIdx < 0) {
            hadFatalError = true
            return MathNode.TextRun(envName)
        }
        val innerRaw = s.substring(pos, endIdx)
        pos = endIdx + endTag.length

        val (open, close) = when (envName) {
            "pmatrix" -> "(" to ")"
            "bmatrix" -> "[" to "]"
            "Bmatrix" -> "{" to "}"
            "vmatrix" -> "|" to "|"
            "Vmatrix" -> "‖" to "‖"
            "cases" -> "{" to ""
            else -> "" to ""
        }
        val rows = innerRaw.split("\\\\").mapNotNull { rowStr ->
            val trimmedRow = rowStr.trim()
            if (trimmedRow.isEmpty()) null
            else trimmedRow.split("&").map { cellStr ->
                val cellParser = LatexRecursiveParser(cellStr.trim())
                val cellNodes = cellParser.parseSequence(stopAt = null, depth = depth + 1)
                if (cellParser.hadFatalError) hadFatalError = true
                cellNodes
            }
        }
        return MathNode.Matrix(open, close, rows)
    }

    private fun readRawBraceGroup(): String {
        skipWhitespace()
        if (pos >= s.length) return ""
        if (s[pos] != '{') {
            val ch = s[pos]
            pos++
            return ch.toString()
        }
        pos++
        val start = pos
        var nesting = 1
        while (pos < s.length && nesting > 0) {
            when (s[pos]) {
                '{' -> nesting++
                '}' -> nesting--
            }
            if (nesting > 0) pos++
        }
        val content = s.substring(start, pos)
        if (pos < s.length && s[pos] == '}') pos++ else hadFatalError = true
        return content
    }

    private fun readDelimiterToken(): String {
        skipWhitespace()
        if (pos >= s.length) return ""
        if (s[pos] == '\\') {
            pos++
            if (pos >= s.length) return ""
            if (!s[pos].isLetter()) {
                val c = s[pos].toString()
                pos++
                return LATEX_SYMBOLS[c] ?: c
            }
            val start = pos
            while (pos < s.length && s[pos].isLetter()) pos++
            val cmd = s.substring(start, pos)
            return LATEX_SYMBOLS[cmd] ?: cmd
        }
        val c = s[pos].toString()
        pos++
        return c
    }

    private fun skipWhitespace() {
        while (pos < s.length && s[pos].isWhitespace()) pos++
    }
}

/**
 * Formats an inline LaTeX expression (e.g. `$E = mc^2$`, `$\sum_{i=1}^n i = \frac{n(n+1)}{2}$`)
 * into a crisp serif/italic [AnnotatedString] with proper Unicode symbols and super/subscripts
 * so it flows inline inside prose, lists, and tables with zero clipping (EC-31).
 */
fun formatInlineLatex(raw: String, palette: GravityPalette): AnnotatedString {
    val ast = parseLatexToAst(raw)
    if (ast == null) {
        return buildAnnotatedString {
            withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = palette.textSecondary,
                    background = palette.panelElevated,
                )
            ) {
                append(raw)
            }
        }
    }
    return runCatching {
        buildAnnotatedString {
            appendInlineMathNodes(ast, palette, baseScale = 1f, depth = 0)
        }
    }.getOrElse { AnnotatedString(raw) }
}

private fun AnnotatedString.Builder.appendInlineMathNodes(
    nodes: List<MathNode>,
    palette: GravityPalette,
    baseScale: Float,
    depth: Int = 0,
) {
    if (depth > 24) {
        append("…")
        return
    }
    nodes.forEach { node ->
        when (node) {
            is MathNode.Symbol -> {
                val spaced = node.text in setOf("=", "+", "−", "≤", "≥", "≠", "≈", "≡", "→", "⇒", "⇔", "∈", "∉", "×")
                if (spaced) append(" ")
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Serif,
                        fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                        fontWeight = if (node.bold) FontWeight.Bold else FontWeight.Normal,
                        color = palette.textPrimary,
                    )
                ) {
                    append(node.text)
                }
                if (spaced) append(" ")
            }
            is MathNode.TextRun -> {
                withStyle(SpanStyle(fontFamily = FontFamily.Default, color = palette.textPrimary)) {
                    append(node.text)
                }
            }
            is MathNode.Group -> appendInlineMathNodes(node.children, palette, baseScale, depth + 1)
            is MathNode.Fraction -> {
                append("(")
                appendInlineMathNodes(node.num, palette, baseScale * 0.9f, depth + 1)
                append(" / ")
                appendInlineMathNodes(node.den, palette, baseScale * 0.9f, depth + 1)
                append(")")
            }
            is MathNode.Sqrt -> {
                if (!node.index.isNullOrEmpty()) {
                    withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 10.sp)) {
                        appendInlineMathNodes(node.index, palette, baseScale * 0.75f, depth + 1)
                    }
                }
                append("√(")
                appendInlineMathNodes(node.body, palette, baseScale, depth + 1)
                append(")")
            }
            is MathNode.Script -> {
                appendInlineMathNodes(listOf(node.base), palette, baseScale, depth + 1)
                if (!node.sub.isNullOrEmpty()) {
                    withStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = (11.5f * baseScale).coerceAtLeast(9f).sp)) {
                        appendInlineMathNodes(node.sub, palette, baseScale * 0.8f, depth + 1)
                    }
                }
                if (!node.sup.isNullOrEmpty()) {
                    withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = (11.5f * baseScale).coerceAtLeast(9f).sp)) {
                        appendInlineMathNodes(node.sup, palette, baseScale * 0.8f, depth + 1)
                    }
                }
            }
            is MathNode.BigOp -> {
                withStyle(SpanStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = 16.sp)) {
                    append(node.symbol)
                }
                if (!node.lower.isNullOrEmpty()) {
                    withStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 10.5.sp)) {
                        appendInlineMathNodes(node.lower, palette, 0.78f, depth + 1)
                    }
                }
                if (!node.upper.isNullOrEmpty()) {
                    withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 10.5.sp)) {
                        appendInlineMathNodes(node.upper, palette, 0.78f, depth + 1)
                    }
                }
                append(" ")
            }
            is MathNode.Accent -> {
                appendInlineMathNodes(node.body, palette, baseScale, depth + 1)
                append(node.mark)
            }
            is MathNode.Delimited -> {
                append(node.open)
                appendInlineMathNodes(node.body, palette, baseScale, depth + 1)
                append(node.close)
            }
            is MathNode.Matrix -> {
                append(node.open)
                node.rows.forEachIndexed { rIdx, row ->
                    if (rIdx > 0) append("; ")
                    row.forEachIndexed { cIdx, cell ->
                        if (cIdx > 0) append(", ")
                        appendInlineMathNodes(cell, palette, baseScale * 0.9f, depth + 1)
                    }
                }
                append(node.close)
            }
        }
    }
}

/**
 * Pure-Compose 2D Display Math renderer for block formulas (`$$...$$` / `\[...\]`).
 * Renders true stacked fractions, Canvas square-root radicals, big operators with upper/lower limits,
 * and matrices — syncing automatically with Light/Dark palette and safely falling back on syntax errors (EC-31).
 */
@Composable
fun MathBlockCard(
    latex: String,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val ast = remember(latex) { parseLatexToAst(latex) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1400L)
            copied = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.panelSurface)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.codeHeaderBg)
                .padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (ast != null) "LaTeX" else "LaTeX (raw)",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted,
            )
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(latex))
                    copied = true
                },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = "Copy LaTeX",
                    tint = if (copied) palette.ok else palette.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (ast != null && ast.isNotEmpty()) {
                MathNodeRow(nodes = ast, fontSize = 17.sp, color = palette.textPrimary)
            } else {
                Text(
                    text = latex,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = palette.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun MathNodeRow(
    nodes: List<MathNode>,
    fontSize: TextUnit,
    color: Color,
    depth: Int = 0,
) {
    if (depth > 16) {
        Text(text = "…", fontSize = fontSize, color = color)
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        nodes.forEach { node ->
            MathNodeView(node = node, fontSize = fontSize, color = color, depth = depth + 1)
        }
    }
}

@Composable
private fun MathNodeView(
    node: MathNode,
    fontSize: TextUnit,
    color: Color,
    depth: Int = 0,
) {
    if (depth > 16) {
        Text(text = "…", fontSize = fontSize, color = color)
        return
    }
    val subSize = (fontSize.value * 0.70f).coerceAtLeast(10f).sp
    when (node) {
        is MathNode.Symbol -> {
            val isBinaryOp = node.text in setOf("=", "+", "−", "≤", "≥", "≠", "≈", "≡", "→", "⇒", "⇔", "∈", "∉", "×", "±")
            Text(
                text = node.text,
                fontSize = fontSize,
                fontFamily = FontFamily.Serif,
                fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                fontWeight = if (node.bold) FontWeight.Bold else FontWeight.Normal,
                color = color,
                modifier = if (isBinaryOp) Modifier.padding(horizontal = 4.dp) else Modifier,
            )
        }
        is MathNode.TextRun -> {
            if (node.text.isNotEmpty()) {
                Text(
                    text = node.text,
                    fontSize = (fontSize.value * 0.9f).coerceAtLeast(10f).sp,
                    fontFamily = FontFamily.Default,
                    color = color,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
        is MathNode.Group -> MathNodeRow(nodes = node.children, fontSize = fontSize, color = color, depth = depth + 1)
        is MathNode.Fraction -> {
            val fracSize = (fontSize.value * 0.85f).coerceAtLeast(11f).sp
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .padding(horizontal = 4.dp),
            ) {
                Box(modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)) {
                    MathNodeRow(nodes = node.num, fontSize = fracSize, color = color, depth = depth + 1)
                }
                HorizontalDivider(
                    modifier = Modifier.fillMaxWidth(),
                    thickness = 1.2.dp,
                    color = color,
                )
                Box(modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)) {
                    MathNodeRow(nodes = node.den, fontSize = fracSize, color = color, depth = depth + 1)
                }
            }
        }
        is MathNode.Sqrt -> {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 2.dp)) {
                if (!node.index.isNullOrEmpty()) {
                    Box(modifier = Modifier.padding(bottom = 10.dp)) {
                        MathNodeRow(nodes = node.index, fontSize = subSize, color = color, depth = depth + 1)
                    }
                }
                Text(
                    text = "√",
                    fontSize = (fontSize.value * 1.15f).sp,
                    fontFamily = FontFamily.Serif,
                    color = color,
                )
                Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                    HorizontalDivider(modifier = Modifier.fillMaxWidth(), thickness = 1.1.dp, color = color)
                    Box(modifier = Modifier.padding(start = 2.dp, end = 3.dp, top = 2.dp)) {
                        MathNodeRow(nodes = node.body, fontSize = fontSize, color = color, depth = depth + 1)
                    }
                }
            }
        }
        is MathNode.Script -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MathNodeView(node = node.base, fontSize = fontSize, color = color, depth = depth + 1)
                Column(
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.Start,
                    modifier = Modifier.padding(start = 1.dp),
                ) {
                    if (!node.sup.isNullOrEmpty()) {
                        Box(modifier = Modifier.padding(bottom = if (node.sub != null) 2.dp else 8.dp)) {
                            MathNodeRow(nodes = node.sup, fontSize = subSize, color = color, depth = depth + 1)
                        }
                    }
                    if (!node.sub.isNullOrEmpty()) {
                        Box(modifier = Modifier.padding(top = if (node.sup != null) 2.dp else 8.dp)) {
                            MathNodeRow(nodes = node.sub, fontSize = subSize, color = color, depth = depth + 1)
                        }
                    }
                }
            }
        }
        is MathNode.BigOp -> {
            val isWordOp = node.symbol.length > 1
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                if (!node.upper.isNullOrEmpty()) {
                    MathNodeRow(nodes = node.upper, fontSize = subSize, color = color, depth = depth + 1)
                }
                Text(
                    text = node.symbol,
                    fontSize = if (isWordOp) fontSize else (fontSize.value * 1.45f).sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = if (isWordOp) FontWeight.Medium else FontWeight.Normal,
                    color = color,
                )
                if (!node.lower.isNullOrEmpty()) {
                    MathNodeRow(nodes = node.lower, fontSize = subSize, color = color, depth = depth + 1)
                }
            }
        }
        is MathNode.Accent -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = node.mark, fontSize = subSize, color = color)
                MathNodeRow(nodes = node.body, fontSize = fontSize, color = color, depth = depth + 1)
            }
        }
        is MathNode.Delimited -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (node.open.isNotEmpty()) {
                    Text(node.open, fontSize = (fontSize.value * 1.15f).sp, fontFamily = FontFamily.Serif, color = color)
                }
                MathNodeRow(nodes = node.body, fontSize = fontSize, color = color, depth = depth + 1)
                if (node.close.isNotEmpty()) {
                    Text(node.close, fontSize = (fontSize.value * 1.15f).sp, fontFamily = FontFamily.Serif, color = color)
                }
            }
        }
        is MathNode.Matrix -> {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                if (node.open.isNotEmpty()) {
                    Text(node.open, fontSize = (fontSize.value * 1.6f).sp, fontFamily = FontFamily.Serif, color = color)
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) {
                    node.rows.forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            row.forEach { cell ->
                                MathNodeRow(nodes = cell, fontSize = (fontSize.value * 0.88f).coerceAtLeast(10f).sp, color = color, depth = depth + 1)
                            }
                        }
                    }
                }
                if (node.close.isNotEmpty()) {
                    Text(node.close, fontSize = (fontSize.value * 1.6f).sp, fontFamily = FontFamily.Serif, color = color)
                }
            }
        }
    }
}

// =================================================================================================
// 2. NATIVE COMPOSE MERMAID DIAGRAM PARSER & CANVAS CARD (EC-32 — Zero WebView in LazyColumn)
// =================================================================================================

enum class MermaidNodeShape { RECT, ROUNDED, DIAMOND, CIRCLE }

data class MermaidGraphNode(
    val id: String,
    val label: String,
    val shape: MermaidNodeShape = MermaidNodeShape.RECT,
)

data class MermaidGraphEdge(
    val from: String,
    val to: String,
    val label: String = "",
    val dashed: Boolean = false,
)

data class MermaidSequenceStep(
    val from: String,
    val to: String,
    val message: String,
    val dashed: Boolean = false,
)

sealed class MermaidDiagram {
    abstract val kindLabel: String

    data class Flowchart(
        val horizontal: Boolean,
        val nodes: List<MermaidGraphNode>,
        val edges: List<MermaidGraphEdge>,
        override val kindLabel: String = "Flowchart",
    ) : MermaidDiagram()

    data class Sequence(
        val participants: List<String>,
        val steps: List<MermaidSequenceStep>,
        override val kindLabel: String = "Sequence",
    ) : MermaidDiagram()
}

private val FLOW_HEADER_REGEX = Regex("^(?:flowchart|graph)\\s+(LR|RL|TD|TB|BT)\\b", RegexOption.IGNORE_CASE)
private val FLOW_EDGE_REGEX = Regex(
    """^(.+?)\s*(?:-->|==>|-\.->|---)(?:\|([^|]*)\|)?\s*(.+)$"""
)
private val FLOW_EDGE_ALT_LABEL_REGEX = Regex(
    """^(.+?)\s*--\s+(.+?)\s*-->\s*(.+)$"""
)
private val SEQ_PARTICIPANT_REGEX = Regex("""^(?:participant|actor)\s+([^\s]+)(?:\s+as\s+(.+))?$""", RegexOption.IGNORE_CASE)
private val SEQ_MSG_REGEX = Regex("""^([^\s:-]+)\s*(-->>|->>|-->|->)\s*([^\s:]+)\s*:\s*(.*)$""")
private val STATE_EDGE_REGEX = Regex("""^(\[\*\]|[A-Za-z0-9_.-]+)\s*-->\s*(\[\*\]|[A-Za-z0-9_.-]+)(?:\s*:\s*(.*))?$""")
private val MERMAID_NODE_PATTERNS: List<Pair<Regex, MermaidNodeShape>> = listOf(
    Regex("""^([A-Za-z0-9_.-]+)\(\(\s*"?(.+?)"?\s*\)\)$""") to MermaidNodeShape.CIRCLE,
    Regex("""^([A-Za-z0-9_.-]+)\(\[\s*"?(.+?)"?\s*\]\)$""") to MermaidNodeShape.ROUNDED,
    Regex("""^([A-Za-z0-9_.-]+)\{\s*"?(.+?)"?\s*\}$""") to MermaidNodeShape.DIAMOND,
    Regex("""^([A-Za-z0-9_.-]+)\[\(\s*"?(.+?)"?\s*\)\]$""") to MermaidNodeShape.ROUNDED,
    Regex("""^([A-Za-z0-9_.-]+)\[\s*"?(.+?)"?\s*\]$""") to MermaidNodeShape.RECT,
    Regex("""^([A-Za-z0-9_.-]+)\(\s*"?(.+?)"?\s*\)$""") to MermaidNodeShape.ROUNDED,
)

/**
 * Parses common Mermaid diagrams (`flowchart`/`graph`, `sequenceDiagram`, `stateDiagram`/`stateDiagram-v2`)
 * with full Vietnamese UTF-8 & quoted label support (EC-32).
 * Returns null for unsupported diagram types or parse/size errors so [MermaidDiagramCard] gracefully shows Source view.
 */
fun parseMermaidDiagram(rawCode: String): MermaidDiagram? = runCatching {
    if (rawCode.length > 16_000) return@runCatching null
    val lines = rawCode
        .replace("\r\n", "\n")
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("%%") }
    if (lines.isEmpty()) return@runCatching null

    val header = lines.first()
    FLOW_HEADER_REGEX.find(header)?.let { m ->
        val dir = m.groupValues[1].uppercase()
        val horizontal = dir == "LR" || dir == "RL"
        return@runCatching parseFlowchartBody(lines.drop(1), horizontal, "Flowchart $dir")
    }
    if (header.startsWith("sequenceDiagram", ignoreCase = true)) {
        return@runCatching parseSequenceBody(lines.drop(1))
    }
    if (header.startsWith("stateDiagram", ignoreCase = true)) {
        return@runCatching parseStateBody(lines.drop(1))
    }
    null
}.getOrNull()

private fun parseNodeToken(rawToken: String): MermaidGraphNode {
    val t = rawToken.trim().trimEnd(';')
    // Match id["label"], id(["label"]), id((label)), id{label}, id(label), id[label]
    for ((regex, shape) in MERMAID_NODE_PATTERNS) {
        val m = regex.matchEntire(t)
        if (m != null) {
            val id = m.groupValues[1]
            val lbl = m.groupValues[2]
                .replace("<br/>", "\n", ignoreCase = true)
                .replace("<br>", "\n", ignoreCase = true)
                .trim()
            return MermaidGraphNode(id = id, label = lbl.ifEmpty { id }, shape = shape)
        }
    }
    val cleanId = t.substringBefore(' ').trim()
    return MermaidGraphNode(id = cleanId, label = cleanId, shape = MermaidNodeShape.RECT)
}

private fun parseFlowchartBody(
    lines: List<String>,
    horizontal: Boolean,
    kindLabel: String,
): MermaidDiagram.Flowchart? {
    val nodeMap = linkedMapOf<String, MermaidGraphNode>()
    val edges = mutableListOf<MermaidGraphEdge>()

    fun register(node: MermaidGraphNode) {
        val existing = nodeMap[node.id]
        if (existing == null || (existing.label == existing.id && node.label != node.id)) {
            nodeMap[node.id] = node
        }
    }

    for (rawLine in lines) {
        val line = rawLine.trimEnd(';')
        if (line.startsWith("subgraph ", ignoreCase = true) ||
            line.equals("end", ignoreCase = true) ||
            line.startsWith("style ", ignoreCase = true) ||
            line.startsWith("classDef ", ignoreCase = true) ||
            line.startsWith("class ", ignoreCase = true) ||
            line.startsWith("direction ", ignoreCase = true)
        ) {
            continue
        }
        val altMatch = FLOW_EDGE_ALT_LABEL_REGEX.matchEntire(line)
        if (altMatch != null) {
            val fromNode = parseNodeToken(altMatch.groupValues[1])
            val label = altMatch.groupValues[2].trim().trim('"')
            val toNode = parseNodeToken(altMatch.groupValues[3])
            register(fromNode)
            register(toNode)
            edges += MermaidGraphEdge(fromNode.id, toNode.id, label, dashed = false)
            continue
        }
        val edgeMatch = FLOW_EDGE_REGEX.matchEntire(line)
        if (edgeMatch != null) {
            val leftPart = edgeMatch.groupValues[1]
            val label = edgeMatch.groupValues[2].trim().trim('"')
            val rightPart = edgeMatch.groupValues[3]
            val dashed = line.contains("-.->")
            val fromTokens = leftPart.split('&').map { parseNodeToken(it) }
            val toTokens = rightPart.split('&').map { parseNodeToken(it) }
            fromTokens.forEach(::register)
            toTokens.forEach(::register)
            for (f in fromTokens) {
                for (t in toTokens) {
                    edges += MermaidGraphEdge(f.id, t.id, label, dashed = dashed)
                }
            }
            continue
        }
        // Standalone node declaration
        if (line.contains('[') || line.contains('(') || line.contains('{')) {
            val node = parseNodeToken(line)
            if (node.id.isNotBlank()) register(node)
        }
    }

    if (nodeMap.isEmpty() || nodeMap.size > 80 || edges.size > 160) return null
    return MermaidDiagram.Flowchart(
        horizontal = horizontal,
        nodes = nodeMap.values.toList(),
        edges = edges,
        kindLabel = kindLabel,
    )
}

private fun parseSequenceBody(lines: List<String>): MermaidDiagram.Sequence? {
    val participants = linkedMapOf<String, String>()
    val steps = mutableListOf<MermaidSequenceStep>()

    for (line in lines) {
        val partMatch = SEQ_PARTICIPANT_REGEX.matchEntire(line)
        if (partMatch != null) {
            val id = partMatch.groupValues[1]
            val alias = partMatch.groupValues[2].trim().ifEmpty { id }
            participants[id] = alias
            continue
        }
        val msgMatch = SEQ_MSG_REGEX.matchEntire(line)
        if (msgMatch != null) {
            val from = msgMatch.groupValues[1]
            val arrow = msgMatch.groupValues[2]
            val to = msgMatch.groupValues[3]
            val msg = msgMatch.groupValues[4].replace("<br/>", " ", ignoreCase = true).replace("<br>", " ", ignoreCase = true).trim()
            participants.putIfAbsent(from, from)
            participants.putIfAbsent(to, to)
            steps += MermaidSequenceStep(
                from = participants[from] ?: from,
                to = participants[to] ?: to,
                message = msg,
                dashed = arrow.startsWith("--"),
            )
        }
    }
    if (participants.isEmpty() || steps.isEmpty() || participants.size > 30 || steps.size > 120) return null
    return MermaidDiagram.Sequence(
        participants = participants.values.distinct(),
        steps = steps,
    )
}

private fun parseStateBody(lines: List<String>): MermaidDiagram.Flowchart? {
    val nodeMap = linkedMapOf<String, MermaidGraphNode>()
    val edges = mutableListOf<MermaidGraphEdge>()
    var startCount = 0

    for (line in lines) {
        val m = STATE_EDGE_REGEX.matchEntire(line) ?: continue
        val rawFrom = m.groupValues[1]
        val rawTo = m.groupValues[2]
        val label = m.groupValues[3].trim()
        val fromId = if (rawFrom == "[*]") "start_${++startCount}" else rawFrom
        val toId = if (rawTo == "[*]") "end_${++startCount}" else rawTo
        nodeMap.putIfAbsent(
            fromId,
            MermaidGraphNode(
                id = fromId,
                label = if (rawFrom == "[*]") "●" else rawFrom,
                shape = if (rawFrom == "[*]") MermaidNodeShape.CIRCLE else MermaidNodeShape.ROUNDED,
            )
        )
        nodeMap.putIfAbsent(
            toId,
            MermaidGraphNode(
                id = toId,
                label = if (rawTo == "[*]") "◎" else rawTo,
                shape = if (rawTo == "[*]") MermaidNodeShape.CIRCLE else MermaidNodeShape.ROUNDED,
            )
        )
        edges += MermaidGraphEdge(fromId, toId, label)
    }
    if (nodeMap.isEmpty() || nodeMap.size > 80 || edges.size > 160) return null
    return MermaidDiagram.Flowchart(
        horizontal = false,
        nodes = nodeMap.values.toList(),
        edges = edges,
        kindLabel = "State Diagram",
    )
}

@Composable
fun MermaidDiagramCard(
    code: String,
    codeFontSizeSp: Int = 12,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val clipboard = LocalClipboardManager.current
    val diagram = remember(code) { parseMermaidDiagram(code) }
    var showSource by remember(code, diagram) { mutableStateOf(diagram == null) }
    var copied by remember { mutableStateOf(false) }
    var fullscreenOpen by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1400L)
            copied = false
        }
    }

    Column(
        modifier = modifier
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccountTree,
                    contentDescription = "Mermaid",
                    tint = palette.accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = diagram?.let { "Mermaid · ${it.kindLabel}" } ?: "Mermaid",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (diagram != null) {
                    val tabBg = palette.panelSurface
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(tabBg)
                            .border(1.dp, palette.border, RoundedCornerShape(99.dp))
                            .padding(2.dp),
                    ) {
                        val diagLabel = if (strings.isVietnamese) "Sơ đồ" else "Diagram"
                        val srcLabel = if (strings.isVietnamese) "Mã nguồn" else "Source"
                        Text(
                            text = diagLabel,
                            fontSize = 10.5.sp,
                            fontWeight = if (!showSource) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (!showSource) palette.primaryButtonText else palette.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (!showSource) palette.primaryButtonBg else Color.Transparent)
                                .clickable { showSource = false }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                        Text(
                            text = srcLabel,
                            fontSize = 10.5.sp,
                            fontWeight = if (showSource) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (showSource) palette.primaryButtonText else palette.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (showSource) palette.primaryButtonBg else Color.Transparent)
                                .clickable { showSource = true }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    IconButton(onClick = { fullscreenOpen = true }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Outlined.OpenInFull,
                            contentDescription = "Fullscreen diagram",
                            tint = palette.textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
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
                        contentDescription = "Copy mermaid",
                        tint = if (copied) palette.ok else palette.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (!showSource && diagram != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 340.dp)
                    .horizontalScroll(rememberScrollState())
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                MermaidCanvasView(diagram = diagram, palette = palette)
            }
        } else {
            val highlighted = remember(code, palette) { highlightCodeEnhanced(code, "mermaid", palette) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.codeBg)
                    .horizontalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                Text(
                    text = highlighted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = codeFontSizeSp.sp,
                    lineHeight = (codeFontSizeSp + 6).sp,
                    color = palette.textPrimary,
                )
            }
        }
    }

    if (fullscreenOpen && diagram != null) {
        FullscreenMermaidDialog(
            diagram = diagram,
            rawCode = code,
            onDismiss = { fullscreenOpen = false },
        )
    }
}

@Composable
private fun MermaidCanvasView(
    diagram: MermaidDiagram,
    palette: GravityPalette,
) {
    val textMeasurer = rememberTextMeasurer()
    when (diagram) {
        is MermaidDiagram.Flowchart -> FlowchartCanvas(diagram, palette, textMeasurer)
        is MermaidDiagram.Sequence -> SequenceCanvas(diagram, palette, textMeasurer)
    }
}

@Composable
private fun FlowchartCanvas(
    diagram: MermaidDiagram.Flowchart,
    palette: GravityPalette,
    textMeasurer: TextMeasurer,
) {
    // Topological layering (BFS from root nodes)
    val layers = remember(diagram) {
        val inDegree = diagram.nodes.associate { it.id to 0 }.toMutableMap()
        val adj = mutableMapOf<String, MutableList<String>>()
        diagram.edges.forEach { e ->
            adj.getOrPut(e.from) { mutableListOf() }.add(e.to)
            inDegree[e.to] = (inDegree[e.to] ?: 0) + 1
        }
        val depthMap = linkedMapOf<String, Int>()
        val queue = ArrayDeque<String>()
        diagram.nodes.filter { (inDegree[it.id] ?: 0) == 0 }.forEach {
            depthMap[it.id] = 0
            queue.add(it.id)
        }
        if (queue.isEmpty() && diagram.nodes.isNotEmpty()) {
            depthMap[diagram.nodes.first().id] = 0
            queue.add(diagram.nodes.first().id)
        }
        var steps = 0
        while (queue.isNotEmpty() && steps < diagram.nodes.size * 4) {
            steps++
            val u = queue.removeFirst()
            val d = depthMap[u] ?: 0
            adj[u].orEmpty().forEach { v ->
                val prev = depthMap[v]
                if (prev == null || (prev < d + 1 && d + 1 < diagram.nodes.size)) {
                    depthMap[v] = d + 1
                    queue.add(v)
                }
            }
        }
        diagram.nodes.forEach { n -> depthMap.putIfAbsent(n.id, 0) }
        diagram.nodes.groupBy { depthMap[it.id] ?: 0 }.toSortedMap().values.toList()
    }

    val nodeWidthDp = 128.dp
    val nodeHeightDp = 52.dp
    val gapMainDp = 62.dp
    val gapCrossDp = 24.dp
    val padDp = 16.dp

    val maxLayerSize = layers.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    val canvasWidthDp = if (diagram.horizontal) {
        padDp * 2 + nodeWidthDp * layers.size + gapMainDp * (layers.size - 1).coerceAtLeast(0)
    } else {
        padDp * 2 + nodeWidthDp * maxLayerSize + gapCrossDp * (maxLayerSize - 1).coerceAtLeast(0)
    }
    val canvasHeightDp = if (diagram.horizontal) {
        padDp * 2 + nodeHeightDp * maxLayerSize + gapCrossDp * (maxLayerSize - 1).coerceAtLeast(0)
    } else {
        padDp * 2 + nodeHeightDp * layers.size + gapMainDp * (layers.size - 1).coerceAtLeast(0)
    }

    val labelStyle = TextStyle(
        color = palette.textPrimary,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
    )
    val edgeLabelStyle = TextStyle(
        color = palette.textSecondary,
        fontSize = 10.sp,
        fontWeight = FontWeight.Normal,
    )

    Canvas(modifier = Modifier.size(width = canvasWidthDp, height = canvasHeightDp)) {
        val nw = nodeWidthDp.toPx()
        val nh = nodeHeightDp.toPx()
        val gMain = gapMainDp.toPx()
        val gCross = gapCrossDp.toPx()
        val pad = padDp.toPx()

        val nodeRects = mutableMapOf<String, Pair<Offset, Size>>()
        layers.forEachIndexed { layerIdx, layerNodes ->
            val crossSpan = layerNodes.size * (if (diagram.horizontal) nh else nw) +
                (layerNodes.size - 1).coerceAtLeast(0) * gCross
            val totalCross = if (diagram.horizontal) size.height - pad * 2 else size.width - pad * 2
            val crossStart = pad + ((totalCross - crossSpan) / 2f).coerceAtLeast(0f)

            layerNodes.forEachIndexed { itemIdx, node ->
                val x = if (diagram.horizontal) {
                    pad + layerIdx * (nw + gMain)
                } else {
                    crossStart + itemIdx * (nw + gCross)
                }
                val y = if (diagram.horizontal) {
                    crossStart + itemIdx * (nh + gCross)
                } else {
                    pad + layerIdx * (nh + gMain)
                }
                nodeRects[node.id] = Offset(x, y) to Size(nw, nh)
            }
        }

        // Draw edges first
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        diagram.edges.forEach { edge ->
            val fromBox = nodeRects[edge.from] ?: return@forEach
            val toBox = nodeRects[edge.to] ?: return@forEach
            val start = if (diagram.horizontal) {
                Offset(fromBox.first.x + fromBox.second.width, fromBox.first.y + fromBox.second.height / 2f)
            } else {
                Offset(fromBox.first.x + fromBox.second.width / 2f, fromBox.first.y + fromBox.second.height)
            }
            val end = if (diagram.horizontal) {
                Offset(toBox.first.x, toBox.first.y + toBox.second.height / 2f)
            } else {
                Offset(toBox.first.x + toBox.second.width / 2f, toBox.first.y)
            }
            drawArrowLine(
                start = start,
                end = end,
                color = palette.accent,
                dashed = edge.dashed,
                dashEffect = dashEffect,
            )
            if (edge.label.isNotBlank()) {
                runCatching {
                    val measured = textMeasurer.measure(
                        text = edge.label.take(24),
                        style = edgeLabelStyle,
                        maxLines = 1,
                    )
                    val mid = Offset((start.x + end.x) / 2f, (start.y + end.y) / 2f)
                    val pillW = measured.size.width + 12f
                    val pillH = measured.size.height + 6f
                    drawRoundRect(
                        color = palette.panelSurface,
                        topLeft = Offset(mid.x - pillW / 2f, mid.y - pillH / 2f),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(6f, 6f),
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(mid.x - measured.size.width / 2f, mid.y - measured.size.height / 2f),
                    )
                }
            }
        }

        // Draw nodes on top
        diagram.nodes.forEach { node ->
            val (topLeft, boxSize) = nodeRects[node.id] ?: return@forEach
            val fill = when (node.shape) {
                MermaidNodeShape.DIAMOND -> palette.warnContainer
                MermaidNodeShape.CIRCLE -> palette.accentContainer
                else -> palette.panelElevated
            }
            val strokeCol = when (node.shape) {
                MermaidNodeShape.DIAMOND -> palette.warnBorder
                MermaidNodeShape.CIRCLE -> palette.accent
                else -> palette.accentBorder
            }
            when (node.shape) {
                MermaidNodeShape.DIAMOND -> {
                    val cx = topLeft.x + boxSize.width / 2f
                    val cy = topLeft.y + boxSize.height / 2f
                    val diamondPath = Path().apply {
                        moveTo(cx, topLeft.y)
                        lineTo(topLeft.x + boxSize.width, cy)
                        lineTo(cx, topLeft.y + boxSize.height)
                        lineTo(topLeft.x, cy)
                        close()
                    }
                    drawPath(diamondPath, color = fill)
                    drawPath(diamondPath, color = strokeCol, style = Stroke(width = 2.5f))
                }
                MermaidNodeShape.CIRCLE -> {
                    val r = (minOf(boxSize.width, boxSize.height) / 2f).coerceAtLeast(18f)
                    val center = Offset(topLeft.x + boxSize.width / 2f, topLeft.y + boxSize.height / 2f)
                    drawCircle(color = fill, radius = r, center = center)
                    drawCircle(color = strokeCol, radius = r, center = center, style = Stroke(width = 2.5f))
                }
                MermaidNodeShape.ROUNDED -> {
                    val cr = CornerRadius(boxSize.height / 2f, boxSize.height / 2f)
                    drawRoundRect(color = fill, topLeft = topLeft, size = boxSize, cornerRadius = cr)
                    drawRoundRect(color = strokeCol, topLeft = topLeft, size = boxSize, cornerRadius = cr, style = Stroke(width = 2.5f))
                }
                MermaidNodeShape.RECT -> {
                    val cr = CornerRadius(12f, 12f)
                    drawRoundRect(color = fill, topLeft = topLeft, size = boxSize, cornerRadius = cr)
                    drawRoundRect(color = strokeCol, topLeft = topLeft, size = boxSize, cornerRadius = cr, style = Stroke(width = 2.5f))
                }
            }

            runCatching {
                val measured = textMeasurer.measure(
                    text = node.label,
                    style = labelStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = (boxSize.width - 14f).toInt().coerceAtLeast(24)),
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        topLeft.x + (boxSize.width - measured.size.width) / 2f,
                        topLeft.y + (boxSize.height - measured.size.height) / 2f,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SequenceCanvas(
    diagram: MermaidDiagram.Sequence,
    palette: GravityPalette,
    textMeasurer: TextMeasurer,
) {
    val colWidthDp = 128.dp
    val headerHeightDp = 40.dp
    val stepHeightDp = 48.dp
    val padDp = 16.dp

    val canvasW = padDp * 2 + colWidthDp * diagram.participants.size.coerceAtLeast(1)
    val canvasH = padDp * 2 + headerHeightDp + stepHeightDp * (diagram.steps.size + 1)

    val titleStyle = TextStyle(color = palette.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    val msgStyle = TextStyle(color = palette.textSecondary, fontSize = 10.5.sp)

    Canvas(modifier = Modifier.size(width = canvasW, height = canvasH)) {
        val cw = colWidthDp.toPx()
        val hh = headerHeightDp.toPx()
        val sh = stepHeightDp.toPx()
        val pad = padDp.toPx()
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

        val xByParticipant = mutableMapOf<String, Float>()
        diagram.participants.forEachIndexed { idx, name ->
            val cx = pad + idx * cw + cw / 2f
            xByParticipant[name] = cx
            val boxW = cw - 16f
            val topLeft = Offset(cx - boxW / 2f, pad)
            drawRoundRect(
                color = palette.panelElevated,
                topLeft = topLeft,
                size = Size(boxW, hh),
                cornerRadius = CornerRadius(10f, 10f),
            )
            drawRoundRect(
                color = palette.accentBorder,
                topLeft = topLeft,
                size = Size(boxW, hh),
                cornerRadius = CornerRadius(10f, 10f),
                style = Stroke(2f),
            )
            runCatching {
                val measured = textMeasurer.measure(
                    text = name,
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = (boxW - 10f).toInt().coerceAtLeast(24)),
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(cx - measured.size.width / 2f, pad + (hh - measured.size.height) / 2f),
                )
            }
            // Vertical lifeline
            drawLine(
                color = palette.border,
                start = Offset(cx, pad + hh),
                end = Offset(cx, size.height - pad),
                strokeWidth = 2f,
                pathEffect = dashEffect,
            )
        }

        diagram.steps.forEachIndexed { idx, step ->
            val y = pad + hh + (idx + 1) * sh
            val fromX = xByParticipant[step.from] ?: return@forEachIndexed
            val toX = xByParticipant[step.to] ?: return@forEachIndexed
            drawArrowLine(
                start = Offset(fromX, y),
                end = Offset(toX, y),
                color = palette.accent,
                dashed = step.dashed,
                dashEffect = dashEffect,
            )
            if (step.message.isNotBlank()) {
                runCatching {
                    val measured = textMeasurer.measure(
                        text = step.message.take(36),
                        style = msgStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val midX = (fromX + toX) / 2f
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(midX - measured.size.width / 2f, y - measured.size.height - 6f),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawArrowLine(
    start: Offset,
    end: Offset,
    color: Color,
    dashed: Boolean,
    dashEffect: PathEffect,
) {
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = 2.5f,
        cap = StrokeCap.Round,
        pathEffect = if (dashed) dashEffect else null,
    )
    val angle = atan2((end.y - start.y).toDouble(), (end.x - start.x).toDouble())
    val headLen = 12f
    val spread = 0.48
    val p1 = Offset(
        end.x - (headLen * cos(angle - spread)).toFloat(),
        end.y - (headLen * sin(angle - spread)).toFloat(),
    )
    val p2 = Offset(
        end.x - (headLen * cos(angle + spread)).toFloat(),
        end.y - (headLen * sin(angle + spread)).toFloat(),
    )
    val arrowPath = Path().apply {
        moveTo(end.x, end.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        close()
    }
    drawPath(arrowPath, color = color)
}

@Composable
private fun FullscreenMermaidDialog(
    diagram: MermaidDiagram,
    rawCode: String,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var showSource by remember { mutableStateOf(false) }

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
                    text = "Mermaid · ${diagram.kindLabel}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = { showSource = !showSource }) {
                        Icon(
                            imageVector = if (showSource) Icons.Outlined.AccountTree else Icons.Outlined.Code,
                            contentDescription = if (strings.isVietnamese) "Đổi chế độ xem" else "Toggle view",
                            tint = palette.textSecondary,
                        )
                    }
                    if (!showSource) {
                        IconButton(onClick = { scale = 1f; offset = Offset.Zero }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Reset zoom", tint = palette.textSecondary)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = palette.textPrimary)
                    }
                }
            }

            if (showSource) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.codeBg)
                        .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    Text(
                        text = highlightCodeEnhanced(rawCode, "mermaid", palette),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        color = palette.textPrimary,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.panelSurface)
                        .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(0.6f, 4f)
                                scale = nextScale
                                offset = offset + pan
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                    ) {
                        MermaidCanvasView(diagram = diagram, palette = palette)
                    }
                }
            }
        }
    }
}

// =================================================================================================
// 3. COLLAPSIBLE HTML <details> / <summary> CARD (EC-33)
// =================================================================================================

@Composable
fun CollapsibleDetailsCard(
    summary: String,
    initiallyOpen: Boolean,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = GravityTheme.colors
    var expanded by remember(summary, initiallyOpen) { mutableStateOf(initiallyOpen) }
    val chevronAngle by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(180),
        label = "details_chevron",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.panelSurface)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = palette.accent,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(chevronAngle),
            )
            Text(
                text = remember(summary, palette, onLinkClick) {
                    buildInlineMarkdownAst(summary.ifBlank { "Chi tiết" }, palette, onLinkClick)
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                modifier = Modifier.weight(1f),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(180)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(120)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 12.dp, bottom = 12.dp),
            ) {
                HorizontalDivider(
                    color = palette.border.copy(alpha = 0.6f),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                content()
            }
        }
    }
}
