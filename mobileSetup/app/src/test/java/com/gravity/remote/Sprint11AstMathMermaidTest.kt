package com.gravity.remote

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.ChatItem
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
import com.gravity.remote.ui.components.parseMarkdownBlocksAst
import com.gravity.remote.ui.components.parseMermaidDiagram
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.ui.i18n.LocalAppStrings
import com.gravity.remote.ui.screens.collapseChatDisplayItems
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

    @Test
    fun conversationTurn2RichFormatsAndMermaidDiamondRenderWithoutCrash() {
        val turn2Markdown = """
            Dưới đây là các định dạng nâng cao bổ sung để bạn kiểm tra:

            ---

            ### 1. Biểu đồ Mermaid
            ```mermaid
            flowchart LR
                A["Mobile App"] -->|WebSocket| B("PC Server")
                B --> C{"Xử lý lệnh"}
                C -->|Thành công| D["Trả kết quả"]
                C -->|Lỗi| E["Báo lỗi"]
            ```

            ---

            ### 2. GitHub Alerts
            > [!NOTE]
            > Đây là thông báo dạng **NOTE**.

            > [!TIP]
            > Mẹo: Bạn có thể nhấn `Ctrl + C` để hủy lệnh.

            > [!WARNING]
            > Cảnh báo: Kiểm tra kỹ trước khi chạy.

            ---

            ### 3. Công thức Toán học (LaTeX / KaTeX)
            - Inline: ${'$'}E = mc^2${'$'} và ${'$'}\sum_{i=1}^{n} i = \frac{n(n+1)}{2}${'$'}
            - Block:
            ${'$'}${'$'}
            f(x) = \int_{-\infty}^{\infty} \hat{f}(\xi)\,e^{2\pi i \xi x}\,d\xi
            ${'$'}${'$'}

            ---

            ### 4. Khối Diff (So sánh code)
            ```diff
            - let old_version = "1.2.0";
            + let new_version = "1.3.0";
              println!("Updated!");
            ```

            ---

            ### 5. Thẻ HTML phổ biến (`<details>`, `<kbd>`, `<sub>`/`<sup>`)
            <details>
            <summary>Nhấn để mở rộng nội dung ẩn (Collapsible)</summary>

            Nội dung bên trong `<details>` gồm **chữ đậm** và `code`.

            </details>

            Phím tắt: <kbd>Ctrl</kbd> + <kbd>Shift</kbd> + <kbd>P</kbd>  
            Chỉ số: H<sub>2</sub>O và X<sup>2</sup> + Y<sup>2</sup>

            ---

            ### 6. Chú thích cuối trang (Footnotes)
            Đây là câu có gắn chú thích[^1] và một chú thích khác[^note].

            [^1]: Nội dung chú thích số 1.
            [^note]: Nội dung chú thích dạng chữ.

            ---

            ### 7. Bảng căn lề & Ký tự đặc biệt

            | Trái | Giữa | Phải | Ký tự thoát |
            | :--- | :---: | ---: | :--- |
            | Left | Center | Right | \*không nghiêng\* |
            | 100 | 200 | 300 | \`không phải code\` |
        """.trimIndent()

        // Verify Mermaid diamond node parses cleanly
        val diagram = parseMermaidDiagram(
            """
            flowchart LR
                A["Mobile App"] -->|WebSocket| B("PC Server")
                B --> C{"Xử lý lệnh"}
                C -->|Thành công| D["Trả kết quả"]
                C -->|Lỗi| E["Báo lỗi"]
            """.trimIndent()
        ) as? MermaidDiagram.Flowchart
        assertNotNull(diagram)
        assertEquals(5, diagram!!.nodes.size)
        assertEquals(4, diagram.edges.size)

        // Verify incremental cache never throws across progressive streaming prefixes
        val cache = IncrementalMarkdownCache()
        for (len in 40..turn2Markdown.length step 45) {
            val res = cache.parseSafe(turn2Markdown.substring(0, len), isStreaming = true)
            assertTrue(res.blocks.isNotEmpty())
        }
        val finalResult = cache.parseSafe(turn2Markdown, isStreaming = false)
        assertFalse(finalResult.isPlainTextFallback)
        assertTrue(finalResult.blocks.any { it is MarkdownBlock.MermaidBlock })
        assertTrue(finalResult.blocks.any { it is MarkdownBlock.MathBlock })
        assertTrue(finalResult.blocks.any { it is MarkdownBlock.CollapsibleBlock })
        assertTrue(finalResult.blocks.any { it is MarkdownBlock.TableBlock })

        // Render complete Turn 2 in Compose
        val strings = AppStrings.resolve(AppLanguage.VI, Locale("vi"))
        composeRule.setContent {
            GravityRemoteTheme(themePreference = ThemePreference.DARK, language = AppLanguage.VI) {
                CompositionLocalProvider(LocalAppStrings provides strings) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        MarkdownCodeView(markdown = turn2Markdown, isStreaming = false)
                    }
                }
            }
        }
        composeRule.onNodeWithText("Mermaid · Flowchart LR").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("NOTE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Nhấn để mở rộng nội dung ẩn (Collapsible)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pathologicalAndMalformedInputsFallBackToSafeTextWithoutThrowing() {
        // Deeply nested <details> should be depth-capped cleanly
        val deepDetails = "<details><summary>top</summary>\n".repeat(14) + "leaf" + "\n</details>".repeat(14)
        val deepBlocks = parseMarkdownBlocksAst(deepDetails, isStreaming = false)
        assertTrue(deepBlocks.isNotEmpty())

        // Deeply nested brackets in inline markdown should not StackOverflow
        val deepBrackets = "[".repeat(120) + "text" + "]".repeat(120)
        val inlineRes = buildInlineMarkdownAst(deepBrackets, LightGravityPalette) {}
        assertTrue(inlineRes.text.contains("text"))

        // Malformed LaTeX matrix & inline formulas fall back cleanly
        assertNull(parseLatexToAst("""\begin{pmatrix} \frac{1}{ & 2 \end{pmatrix}"""))
        val badInline = formatInlineLatex("""\frac{1}{""", LightGravityPalette)
        assertTrue(badInline.text.contains("frac"))

        // Duplicate ChatItem IDs produce unique LazyColumn keys
        val dupItems = listOf(
            ChatItem.UserMessage(id = "same", text = "one"),
            ChatItem.AssistantMessage(id = "same", text = "two"),
        )
        val rows = collapseChatDisplayItems(dupItems)
        assertEquals(2, rows.map { it.id }.distinct().size)
    }
}
