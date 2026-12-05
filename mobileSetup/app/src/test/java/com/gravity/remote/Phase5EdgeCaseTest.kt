package com.gravity.remote

import androidx.compose.ui.graphics.Color
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.DrawerViewMode
import com.gravity.remote.data.model.WorkspaceSessionState
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.security.BiometricLockHelper
import com.gravity.remote.ui.components.MarkdownBlock
import com.gravity.remote.ui.components.TableColumnAlign
import com.gravity.remote.ui.components.extractQuickReplySuggestions
import com.gravity.remote.ui.components.formatTurnStats
import com.gravity.remote.ui.components.parseAnsiAnnotatedString
import com.gravity.remote.ui.components.parseFileLinkUri
import com.gravity.remote.ui.components.parseMarkdownBlocks
import com.gravity.remote.ui.components.stripMarkdownToPlainText
import com.gravity.remote.widget.GravityStatusWidgetProvider
import com.gravity.remote.widget.WidgetSnapshot
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5EdgeCaseTest {
    @Test
    fun ec01_workspaceSessionStateRoundTripsAllFields() {
        val original = WorkspaceSessionState(
            lastActivePcId = "pc-2",
            lastProjectByPc = mapOf("pc-2" to "proj-b"),
            lastConversationByScope = mapOf("pc-2:proj-b" to "conv-x"),
            lastActiveConversationId = "conv-x",
            lastModelByScope = mapOf("pc-2:proj-b" to "gemini-4-neon-high"),
            lastModeByScope = mapOf("pc-2:proj-b" to "plan"),
            drawerViewMode = DrawerViewMode.RUNNING_ONLY,
            collapsedProjectIdsByPc = mapOf("pc-2" to setOf("proj-a", "proj-c")),
            composerDraftByScope = mapOf("pc-2:proj-b:conv-x" to "Đang gõ dở tiếng Việt"),
        )
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<WorkspaceSessionState>(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun ec14_wsProtocolParsesTopLevelAutoSyncAndRichEvents() {
        val delta = WsProtocol.parseIncoming(
            """{"type":"sync_delta","versions":{"projects_v":3,"conversations_v":7,"sessions_v":2,"config_v":1},"projects_changed":true,"conversations_changed":true,"sessions_changed":false,"config_changed":false,"gaming_mode":true,"active_sessions_count":1}"""
        ) as WsEvent.SyncDelta
        assertEquals(3L, delta.projectsV)
        assertEquals(7L, delta.conversationsV)
        assertTrue(delta.projectsChanged)
        assertTrue(delta.gamingMode)

        val media = WsProtocol.parseIncoming(
            """{"type":"media_block","event_id":9,"role":"assistant","media_id":"m1.png","url":"/api/sessions/s1/media/m1.png","mime_type":"image/png","alt":"Diagram"}"""
        ) as WsEvent.MediaBlockEvent
        assertEquals("/api/sessions/s1/media/m1.png", media.url)
        assertEquals("Diagram", media.alt)

        val plan = WsProtocol.parseIncoming(
            """{"type":"plan_updated","event_id":10,"steps":[{"title":"Build","status":"done"},{"title":"Test","status":"in_progress"}]}"""
        ) as WsEvent.PlanUpdated
        assertEquals(2, plan.steps.size)
        assertEquals("in_progress", plan.steps[1].status)

        val choice = WsProtocol.parseIncoming(
            """{"type":"choice_prompt","event_id":11,"call_id":"c9","questions":[{"question":"Choose mode","options":["Fast","Safe"],"is_multi_select":false}]}"""
        ) as WsEvent.ChoicePromptEvent
        assertEquals("c9", choice.callId)
        assertEquals(listOf("Fast", "Safe"), choice.questions.first().options)
    }

    @Test
    fun ec20_ec21_markdownParserHandlesTablesCalloutsTaskListsAndUnclosedStreamingFences() {
        val md = """
            # Title

            > [!WARNING] Watch out for disk space

            | File | Lines | Status |
            | :--- | :---: | ---: |
            | `server.rs` | 120 | **OK** |

            - [x] Done task
            - [ ] Pending task

            ```kotlin
            fun unfinishedDuringStreaming() {
                val x = 1
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.level == 1 && it.text == "Title" })
        assertTrue(blocks.any { it is MarkdownBlock.CalloutBlock && it.kind == "WARNING" })
        val table = blocks.filterIsInstance<MarkdownBlock.TableBlock>().single()
        assertEquals(listOf("File", "Lines", "Status"), table.headers)
        assertEquals(listOf(TableColumnAlign.LEFT, TableColumnAlign.CENTER, TableColumnAlign.RIGHT), table.alignments)
        assertEquals(1, table.rows.size)

        val tasks = blocks.filterIsInstance<MarkdownBlock.TaskListBlock>().single()
        assertEquals(listOf(true to "Done task", false to "Pending task"), tasks.items)

        val code = blocks.filterIsInstance<MarkdownBlock.CodeBlock>().single()
        assertEquals("kotlin", code.lang)
        assertTrue(code.code.contains("unfinishedDuringStreaming"))
    }

    @Test
    fun ec22_parseFileLinkUriDecodesPercentSpacesVietnameseAndLineRanges() {
        val parsed = parseFileLinkUri("file:///D:/remote-antigravity/T%E1%BB%87p%20m%E1%BB%9Bi/PLAN.md#L10-L25")
        assertNotNull(parsed)
        assertEquals("D:/remote-antigravity/Tệp mới/PLAN.md", parsed!!.path)
        assertEquals(10, parsed.startLine)
        assertEquals(25, parsed.endLine)
        assertFalse(parsed.isImage)

        val img = parseFileLinkUri("file:///e%3A/shot.png")
        assertNotNull(img)
        assertTrue(img!!.isImage)

        assertNull(parseFileLinkUri("https://github.com/Tiendat99/GravityRemote"))
        assertNull(parseFileLinkUri("javascript:alert(1)"))
    }

    @Test
    fun quickReplyExtractorDetectsNumberedAndConfirmationPrompts() {
        val numbered = extractQuickReplySuggestions(
            "Bạn muốn làm bước nào tiếp theo?\n1. Build APK\n2. Chạy test\n3. Phát hành"
        )
        assertEquals(3, numbered.size)

        val confirmVi = extractQuickReplySuggestions("Tất cả đã sẵn sàng. Bạn có muốn tiếp tục triển khai không?")
        assertEquals(2, confirmVi.size)
    }

    @Test
    fun sprint9_stripMarkdownToPlainTextRemovesSyntaxCleanly() {
        val md = """
            ## Summary
            > [!NOTE] Check [PLAN.md](file:///D:/PLAN.md) and **bold** + `inline` + ~~old~~.

            | Key | Value |
            | :--- | ---: |
            | Status | OK |

            ```kotlin
            println("hi")
            ```
        """.trimIndent()
        val plain = stripMarkdownToPlainText(md)
        assertTrue(plain.contains("Summary"))
        assertTrue(plain.contains("Check PLAN.md and bold + inline + old."))
        assertTrue(plain.contains("Status\tOK"))
        assertTrue(plain.contains("println(\"hi\")"))
        assertFalse(plain.contains("```"))
        assertFalse(plain.contains("[!NOTE]"))
        assertFalse(plain.contains(":---"))
    }

    @Test
    fun sprint9_parseAnsiAnnotatedStringParsesColorsAndStripsControlCodes() {
        val ansi = "\u001B[1;32mPASS\u001B[0m \u001B[?25l\u001B[31mFAIL\u001B[0m"
        val rendered = parseAnsiAnnotatedString(ansi, isDark = true, defaultColor = Color.White)
        assertEquals("PASS FAIL", rendered.text)
        assertTrue(rendered.spanStyles.any { it.item.color == Color(0xFF4ADE80) })
        assertTrue(rendered.spanStyles.any { it.item.color == Color(0xFFF87171) })
    }

    @Test
    fun sprint9_turnTimingStatsTracksDurationAndThroughput() {
        val t0 = 1_000_000L
        val streaming = MultiPcCoordinator.applyCoalescedDeltas(
            existing = emptyList(),
            thoughtChunk = "",
            textChunk = "Hello world from Gravity Remote!",
            nowMs = t0,
        )
        val finalized = MultiPcCoordinator.finalizeStreamingItems(streaming, nowMs = t0 + 4_200L)
        val msg = finalized.single() as ChatItem.AssistantMessage
        assertFalse(msg.isStreaming)
        assertEquals(4_200L, msg.durationMs)
        val label = formatTurnStats(msg.durationMs, 777)
        assertEquals("4.2s · 185 ch/s", label)

        // Historical replay rebuild should not fabricate fake turn durations
        val rebuilt = MultiPcCoordinator.finalizeStreamingItems(streaming, nowMs = t0 + 4_200L, computeDuration = false)
        assertNull((rebuilt.single() as ChatItem.AssistantMessage).durationMs)
    }

    @Test
    fun sprint9_biometricRelockRespectsGracePeriod() {
        assertFalse(BiometricLockHelper.shouldRelockAfterBackground(false, 10_000L, 90_000L))
        assertFalse(BiometricLockHelper.shouldRelockAfterBackground(true, 10_000L, 25_000L))
        assertTrue(BiometricLockHelper.shouldRelockAfterBackground(true, 10_000L, 40_000L))
    }

    @Test
    fun sprint9_widgetSnapshotFormatsStatusAndQuota() {
        val onlinePending = WidgetSnapshot(
            pcName = "DESKTOP-MAIN",
            isOnline = true,
            pendingApprovals = 2,
            quotaPercent = 78,
            isVietnamese = true,
        )
        assertEquals("Trực tuyến · 2 lệnh chờ duyệt", GravityStatusWidgetProvider.formatStatusLine(onlinePending))
        assertEquals("78%", GravityStatusWidgetProvider.formatQuotaLabel(onlinePending.quotaPercent))

        val offlineEn = WidgetSnapshot(
            pcName = "WORK-PC",
            isOnline = false,
            pendingApprovals = 0,
            quotaPercent = null,
            isVietnamese = false,
        )
        assertEquals("Offline · Ready", GravityStatusWidgetProvider.formatStatusLine(offlineEn))
        assertEquals("--%", GravityStatusWidgetProvider.formatQuotaLabel(offlineEn.quotaPercent))
    }

    @Test
    fun ec14_ec18_topLevelSyncEventsAndClientMsgIdParseCorrectly() {
        val projUp = WsProtocol.parseIncoming("""{"type":"projects_updated","reason":"watcher"}""")
        assertTrue(projUp is WsEvent.ProjectsUpdated)

        val convUp = WsProtocol.parseIncoming("""{"type":"conversations_updated","reason":"desktop"}""")
        assertTrue(convUp is WsEvent.ConversationsUpdated)

        val userEv = WsProtocol.parseIncoming(
            """{"type":"user_message","event_id":5,"text":"hello","client_msg_id":"cid-123","has_images":false}"""
        ) as WsEvent.UserMessageEvent
        assertEquals("cid-123", userEv.clientMsgId)
    }
}
