package com.gravity.remote

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.ui.components.IncrementalMarkdownCache
import com.gravity.remote.ui.components.MarkdownBlock
import com.gravity.remote.ui.components.MarkdownCodeView
import com.gravity.remote.ui.components.MathNode
import com.gravity.remote.ui.components.MermaidDiagram
import com.gravity.remote.ui.components.buildInlineMarkdownAst
import com.gravity.remote.ui.components.closeUnfinishedMarkdownSyntax
import com.gravity.remote.ui.components.formatInlineLatex
import com.gravity.remote.ui.components.highlightCodeEnhanced
import com.gravity.remote.ui.components.parseLatexToAst
import com.gravity.remote.ui.components.parseMarkdownBlocks
import com.gravity.remote.ui.components.parseMermaidDiagram
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.ui.i18n.LocalAppStrings
import com.gravity.remote.ui.theme.DarkGravityPalette
import com.gravity.remote.ui.theme.GravityRemoteTheme
import com.gravity.remote.ui.theme.LightGravityPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = GravityRemoteApp::class, qualifiers = "w411dp-h915dp")
class Sprint11AstMathMermaidTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ec30_recursiveInlineAstHandlesNestedBoldCodeBalancedParensLinksEscapesAndDoubleBackticks() {
        val raw = """**bold với `code` và [link (wiki)](https://en.wikipedia.org/wiki/Kotlin_(programming_language))** _italic_ __bold2__ \*escaped\* ``a ` b`` ![logo](file:///D:/logo.png)"""
        val annotated = buildInlineMarkdownAst(raw, LightGravityPalette) {}
        val text = annotated.text

        // No raw markdown syntax leaks and no fake extra space around inline code
        assertFalse("Should not contain raw **", text.contains("**"))
        assertFalse("Should not contain raw __", text.contains("__"))
        assertTrue("Inline code should not add fake spaces", text.contains("với code và"))
        assertTrue("Escaped asterisks should render cleanly", text.contains("*escaped*"))
        assertTrue("Double backtick span should keep inner backtick", text.contains("a ` b"))
        assertTrue("Inline image should render cleanly without stray !", text.contains("[🖼 logo]"))

        val links = annotated.getLinkAnnotations(0, annotated.length)
        assertTrue(
            "Wiki link must keep balanced parentheses",
            links.any { it.item.toString().contains("Kotlin_(programming_language)") }
        )
    }

    @Test
    fun bug06_fourBacktickAndTildeFencesStayIntactAndEnhancedHighlighterStylesCommentsNumbersJson() {
        val md = """
            ````markdown
            ```kotlin
            val x = 42 // inline comment
            ```
            ````

            ~~~python
            # python comment
            def run():
                return 3.14
            ~~~
        """.trimIndent()
        val blocks = parseMarkdownBlocks(md)
        val codes = blocks.filterIsInstance<MarkdownBlock.CodeBlock>()
        assertEquals(2, codes.size)
        assertEquals("markdown", codes[0].lang)
        assertTrue(codes[0].code.contains("```kotlin"))
        assertEquals("python", codes[1].lang)
        assertTrue(codes[1].code.contains("return 3.14"))

        val ktHighlighted = highlightCodeEnhanced(
            "@Composable fun test() { /* block */ val n = 42 // end\n}",
            "kotlin",
            DarkGravityPalette,
        )
        assertTrue(ktHighlighted.spanStyles.size >= 5)

        val jsonHighlighted = highlightCodeEnhanced("""{"status": "ok", "count": 99}""", "json", LightGravityPalette)
        assertTrue(jsonHighlighted.spanStyles.size >= 4)
    }

    @Test
    fun ec31_latexParserHandlesInlineDisplayFractionsSqrtBigOpsMatricesAndInvalidFallback() {
        val sumAst = parseLatexToAst("""\sum_{i=1}^{n} i = \frac{n(n+1)}{2}""")
        assertNotNull(sumAst)
        assertTrue(sumAst!!.any { it is MathNode.BigOp && it.symbol == "∑" })
        assertTrue(sumAst.any { it is MathNode.Fraction })

        val intAst = parseLatexToAst("""\int_{-\infty}^{\infty} e^{-x^2} dx = \sqrt{\pi}""")
        assertNotNull(intAst)
        assertTrue(intAst!!.any { it is MathNode.BigOp && it.symbol == "∫" })
        assertTrue(intAst.any { it is MathNode.Sqrt })

        val matAst = parseLatexToAst("""\begin{pmatrix} 1 & 2 \\ 3 & 4 \end{pmatrix}""")
        assertNotNull(matAst)
        assertTrue(matAst!!.any { it is MathNode.Matrix && it.rows.size == 2 })

        // Broken LaTeX must return null so UI safely falls back to raw text without crashing
        assertNull(parseLatexToAst("""\frac{1}{"""))

        val inlineFormatted = formatInlineLatex("""E = mc^2""", LightGravityPalette)
        assertTrue(inlineFormatted.text.contains("E"))
        assertTrue(inlineFormatted.text.contains("mc"))

        val blocks = parseMarkdownBlocks(
            """
            Công thức inline ${'$'}E = mc^2${'$'} và \(a + b\).

            ${'$'}${'$'}
            f(x) = \frac{1}{\sqrt{2\pi}}
            ${'$'}${'$'}
            """.trimIndent()
        )
        assertEquals(1, blocks.filterIsInstance<MarkdownBlock.MathBlock>().size)
    }

    @Test
    fun ec32_mermaidParserHandlesFlowchartSequenceStateAndCardTogglesSourceAndFullscreen() {
        val flowCode = """
            flowchart LR
                A["Điện thoại (Android)"] -->|Gửi lệnh| B["PC Agent"]
                B -.-> C{"Duyệt lệnh?"}
        """.trimIndent()
        val flow = parseMermaidDiagram(flowCode) as? MermaidDiagram.Flowchart
        assertNotNull(flow)
        assertTrue(flow!!.horizontal)
        assertEquals(3, flow.nodes.size)
        assertEquals(2, flow.edges.size)
        assertEquals("Gửi lệnh", flow.edges[0].label)

        val seq = parseMermaidDiagram(
            """
            sequenceDiagram
                participant Mobile as Android App
                participant PC as PC Agent
                Mobile->>PC: POST /api/sessions
                PC-->>Mobile: 200 OK
            """.trimIndent()
        ) as? MermaidDiagram.Sequence
        assertNotNull(seq)
        assertEquals(listOf("Android App", "PC Agent"), seq!!.participants)
        assertEquals(2, seq.steps.size)

        val state = parseMermaidDiagram(
            """
            stateDiagram-v2
                [*] --> Idle
                Idle --> Running : prompt
            """.trimIndent()
        ) as? MermaidDiagram.Flowchart
        assertNotNull(state)
        assertEquals(2, state!!.edges.size)

        val strings = AppStrings.resolve(AppLanguage.VI, Locale("vi"))
        composeRule.setContent {
            GravityRemoteTheme(themePreference = ThemePreference.DARK, language = AppLanguage.VI) {
                CompositionLocalProvider(LocalAppStrings provides strings) {
                    MarkdownCodeView(markdown = "```mermaid\n$flowCode\n```")
                }
            }
        }
        composeRule.onNodeWithText("Mermaid · Flowchart LR").assertIsDisplayed()
        composeRule.onNodeWithText("Mã nguồn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sơ đồ").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Fullscreen diagram").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Close").assertIsDisplayed()
    }

    @Test
    fun ec33_htmlDetailsBlockParsesRecursivelyAndExpandsOnTap() {
        val md = """
            <details>
            <summary>Mở rộng chi tiết</summary>

            Nội dung ẩn có **markdown đậm** và `inlineCode`.
            </details>
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        val details = blocks.filterIsInstance<MarkdownBlock.CollapsibleBlock>().single()
        assertEquals("Mở rộng chi tiết", details.summary)
        assertFalse(details.initiallyOpen)
        assertEquals(1, details.innerBlocks.size)

        val strings = AppStrings.resolve(AppLanguage.VI, Locale("vi"))
        composeRule.setContent {
            GravityRemoteTheme(themePreference = ThemePreference.LIGHT, language = AppLanguage.VI) {
                CompositionLocalProvider(LocalAppStrings provides strings) {
                    MarkdownCodeView(markdown = md)
                }
            }
        }

        // Collapsed by default
        composeRule.onNodeWithText("Mở rộng chi tiết").assertIsDisplayed()
        composeRule.onNodeWithText("Nội dung ẩn có markdown đậm và inlineCode.").assertDoesNotExist()

        // Tap summary -> expands and renders inner markdown
        composeRule.onNodeWithText("Mở rộng chi tiết").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nội dung ẩn có markdown đậm và inlineCode.").assertIsDisplayed()
    }

    @Test
    fun bug10_bug12_incrementalCacheAndStreamingClosureBufferPreventFlicker() {
        val closedBold = closeUnfinishedMarkdownSyntax("Đang gõ **chữ đậm")
        assertTrue(closedBold.endsWith("**"))

        val closedFence = closeUnfinishedMarkdownSyntax("```kotlin\nval a = 1")
        assertTrue(closedFence.endsWith("```"))

        val cache = IncrementalMarkdownCache()
        val part1 = "# Tiêu đề\n\nĐoạn hoàn tất.\n\nĐang stream **chữ"
        val blocks1 = cache.parse(part1, isStreaming = true)
        assertEquals(3, blocks1.size)

        val part2 = "# Tiêu đề\n\nĐoạn hoàn tất.\n\nĐang stream **chữ đậm** xong rồi."
        val blocks2 = cache.parse(part2, isStreaming = true)
        assertEquals(3, blocks2.size)
        // Frozen prefix blocks are identical across streaming updates
        assertEquals(blocks1[0], blocks2[0])
        assertEquals(blocks1[1], blocks2[1])
    }
}
