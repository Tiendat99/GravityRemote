package com.gravity.remote

import androidx.compose.ui.graphics.Color
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.discovery.LanScanner
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.discovery.WolSender
import com.gravity.remote.ui.components.PcIdentityCatalog
import com.gravity.remote.ui.components.formatConversationTimeLabel
import com.gravity.remote.ui.components.groupConversationsByDate
import com.gravity.remote.ui.components.groupConversationsByDesktopAndProject
import com.gravity.remote.ui.components.groupPcConversationsByProjectAndTime
import com.gravity.remote.ui.components.parseConversationEpochMs
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.ui.screens.DisplayChatRow
import com.gravity.remote.ui.screens.collapseChatDisplayItems
import com.gravity.remote.ui.theme.DarkGravityPalette
import com.gravity.remote.ui.theme.GravityTypography
import com.gravity.remote.ui.theme.LightGravityPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class ProtocolAndParserTest {
    @Test
    fun qrParser_parsesPcSetupFormatWithPinAndDualTailscaleUrl() {
        val parsed = QrPayloadParser.parse("http://192.168.1.25:8765/?pin=482910&ts=http%3A%2F%2F100.88.1.2%3A8765")
        assertNotNull(parsed)
        assertEquals("http://192.168.1.25:8765", parsed!!.baseUrl)
        assertEquals("482910", parsed.pin)
        assertEquals("http://100.88.1.2:8765", parsed.tailscaleUrl)
    }

    @Test
    fun qrParser_parsesHostWithoutPinAndRejectsInvalidPin() {
        val noPin = QrPayloadParser.parse("100.70.12.9:8765?pin=12ab")
        assertNotNull(noPin)
        assertEquals("http://100.70.12.9:8765", noPin!!.baseUrl)
        assertNull(noPin.pin)
        assertNull(QrPayloadParser.parse("not a url at all"))
    }

    @Test
    fun tailscaleIpDetection_worksAccurately() {
        assertTrue(QrPayloadParser.isTailscaleIp("100.64.0.1"))
        assertTrue(QrPayloadParser.isTailscaleIp("100.127.255.254"))
        assertFalse(QrPayloadParser.isTailscaleIp("192.168.1.25"))
        assertFalse(QrPayloadParser.isTailscaleIp("100.128.0.1"))
    }

    @Test
    fun wolSender_buildsValidMagicPacket() {
        val pkt = WolSender.buildMagicPacket("AA:BB:CC:DD:EE:FF")
        assertNotNull(pkt)
        assertEquals(102, pkt!!.size)
        for (i in 0 until 6) {
            assertEquals(0xFF.toByte(), pkt[i])
        }
        assertEquals(0xAA.toByte(), pkt[6])
        assertEquals(0xFF.toByte(), pkt[11])
        assertEquals(0xAA.toByte(), pkt[96])
        assertNull(WolSender.buildMagicPacket("invalid-mac"))
    }

    @Test
    fun lanScanner_builds253OtherHostsFor24Subnet() {
        val hosts = LanScanner.buildSubnetHostIps("192.168.1.42", 24)
        assertEquals(253, hosts.size)
        assertFalse(hosts.contains("192.168.1.42"))
        assertFalse(hosts.contains("192.168.1.0"))
        assertFalse(hosts.contains("192.168.1.255"))
        assertTrue(hosts.contains("192.168.1.1"))
        assertTrue(hosts.contains("192.168.1.254"))
    }

    @Test
    fun wsProtocol_parsesApprovalHistoryReplaceAndPcEvent() {
        val raw = """
            {
              "event_id": 45,
              "type": "approval_required",
              "request_id": "req_12",
              "title": "Run shell command",
              "detail": "{\"toolCall\":{\"title\":\"Run pytest\",\"rawInput\":{\"CommandLine\":\"pytest -q\"}}}",
              "options": [{"optionId":"allow_once","kind":"allow_once","name":"Allow Once"}],
              "timeout_seconds": 300
            }
        """.trimIndent()
        val ev = WsProtocol.parseIncoming(raw) as? WsEvent.ApprovalRequired
        assertNotNull(ev)
        assertEquals(45L, ev!!.eventId)
        assertEquals("req_12", ev.requestId)
        assertEquals("pytest -q", ev.readableSummary)
        assertEquals(300L, ev.timeoutSeconds)
        assertEquals(1, ev.options.size)

        val histRaw = """
            {
              "event_id": 10,
              "type": "history_replace",
              "events": [
                {"event_id": 1, "type": "user_message", "text": "Hi"},
                {"event_id": 2, "type": "thought_delta", "text": "Thinking"},
                {"event_id": 3, "type": "text_delta", "text": "Hello!"}
              ]
            }
        """.trimIndent()
        val histEv = WsProtocol.parseIncoming(histRaw) as? WsEvent.HistoryReplace
        assertNotNull(histEv)
        val built = MultiPcCoordinator.buildChatItemsFromEvents(histEv!!.events)
        assertEquals(3, built.size)
        assertTrue(built[0] is ChatItem.UserMessage)
        assertTrue(built[1] is ChatItem.ThoughtBlock)
        assertTrue(built[2] is ChatItem.AssistantMessage)
        assertFalse((built[2] as ChatItem.AssistantMessage).isStreaming)

        val pcEvRaw = """
            {
              "type": "pc_event",
              "session_id": "s1",
              "project_id": "p1",
              "project_name": "app",
              "title": "Fix UI",
              "event": {"event_id": 9, "type": "turn_complete", "finish_reason": "stop"}
            }
        """.trimIndent()
        val pcEnv = WsProtocol.parseIncoming(pcEvRaw) as? WsEvent.PcEventEnvelope
        assertNotNull(pcEnv)
        assertEquals("s1", pcEnv!!.sessionId)
        assertTrue(pcEnv.inner is WsEvent.TurnComplete)
    }

    @Test
    fun coalescingAndDateGrouping_workCorrectly() {
        val afterThought = MultiPcCoordinator.applyCoalescedDeltas(emptyList(), "Step 1 ", "")
        val afterText = MultiPcCoordinator.applyCoalescedDeltas(afterThought, "", "Answer ")
        val afterMoreText = MultiPcCoordinator.applyCoalescedDeltas(afterText, "", "done.")
        assertEquals(2, afterMoreText.size)
        assertFalse((afterMoreText[0] as ChatItem.ThoughtBlock).isStreaming)
        assertEquals("Answer done.", (afterMoreText[1] as ChatItem.AssistantMessage).text)

        val today = LocalDate.of(2026, 12, 1)
        val convs = listOf(
            ConversationRecord("1", "pc", "PC", null, "Today chat", "p", "proj", updatedAt = "2026-12-01T10:00:00Z"),
            ConversationRecord("2", "pc", "PC", null, "Yesterday chat", "p", "proj", updatedAt = "2026-11-30T10:00:00Z"),
            ConversationRecord("3", "pc", "PC", null, "Old chat", "p", "proj", updatedAt = "2026-11-01T10:00:00Z"),
        )
        val grouped = groupConversationsByDate(convs, today = today)
        assertEquals(listOf("Hôm nay", "Hôm qua", "Cũ hơn"), grouped.map { it.first })
    }

    @Test
    fun agentMode_mapsCliValues() {
        assertEquals(AgentMode.AUTO, AgentMode.fromCli("auto"))
        assertEquals(AgentMode.ACCEPT_EDITS, AgentMode.fromCli("accept-edits"))
        assertEquals(AgentMode.PLAN, AgentMode.fromCli("plan"))
        assertEquals(AgentMode.DEFAULT, AgentMode.fromCli("unknown"))
    }

    @Test
    fun projectsUpdatedEvent_andDesktopProjectGrouping_areClearAndUnambiguous() {
        val ev = WsProtocol.parseIncoming("""{"event_id":99,"type":"projects_updated"}""")
        assertTrue(ev is WsEvent.ProjectsUpdated)
        assertEquals(99L, ev!!.eventId)

        val pcEv = WsProtocol.parseIncoming(
            """{"type":"pc_event","session_id":"s1","project_id":"p1","project_name":"app","title":"","event":{"event_id":100,"type":"projects_updated"}}"""
        ) as? WsEvent.PcEventEnvelope
        assertNotNull(pcEv)
        assertTrue(pcEv!!.inner is WsEvent.ProjectsUpdated)

        val convs = listOf(
            ConversationRecord("c1", "pc_a", "Workstation", null, "Fix API", "p1", "app", source = "pc", appDataDir = "antigravity"),
            ConversationRecord("c2", "pc_b", "Home Laptop", null, "Add UI", "p1", "app", source = "mobile", appDataDir = "antigravity-cli"),
            ConversationRecord("c3", "pc_a", "Workstation", null, "Refactor DB", "p2", "backend", source = "pc", appDataDir = "antigravity-cli"),
        )
        val grouped = groupConversationsByDesktopAndProject(convs)
        assertEquals(
            listOf("Workstation · app", "Home Laptop · app", "Workstation · backend"),
            grouped.map { it.first },
        )
        assertEquals("antigravity", grouped[0].second.first().appDataDir)
    }

    @Test
    fun collapseChatDisplayItems_mergesThoughtsAndToolsIntoSingleActivityLine() {
        val raw = listOf(
            ChatItem.UserMessage(id = "u1", text = "Run checks"),
            ChatItem.ThoughtBlock(id = "t1", text = "Checking files...", isStreaming = false),
            ChatItem.ToolCallItem(id = "tc1", callId = "c1", name = "Read file", argsPretty = "", status = "completed"),
            ChatItem.ThoughtBlock(id = "t2", text = "Running test...", isStreaming = false),
            ChatItem.ToolCallItem(id = "tc2", callId = "c2", name = "Run ps", argsPretty = "", status = "running"),
            ChatItem.AssistantMessage(id = "a1", text = "All done.", isStreaming = false),
        )
        val collapsed = collapseChatDisplayItems(raw)
        assertEquals(3, collapsed.size)
        assertTrue(collapsed[0] is DisplayChatRow.SingleItem)
        val act = collapsed[1] as DisplayChatRow.ActivityGroup
        assertEquals(4, act.steps.size)
        assertEquals(2, act.toolCount)
        assertEquals(2, act.thoughtCount)
        assertTrue(act.isActive)
        assertFalse(act.isCurrentlyThinking)
        assertTrue(collapsed[2] is DisplayChatRow.SingleItem)
    }

    @Test
    fun themeTypography_hasNoHardcodedColors_andPalettesHaveDistinctButtonContrast() {
        assertEquals(Color.Unspecified, GravityTypography.bodyLarge.color)
        assertEquals(Color.Unspecified, GravityTypography.bodyMedium.color)
        assertEquals(Color.Unspecified, GravityTypography.titleLarge.color)
        assertNotEquals(DarkGravityPalette.primaryButtonBg, DarkGravityPalette.primaryButtonText)
        assertNotEquals(LightGravityPalette.primaryButtonBg, LightGravityPalette.primaryButtonText)
        assertNotEquals(DarkGravityPalette.snackbarBg, DarkGravityPalette.snackbarText)
        assertNotEquals(LightGravityPalette.snackbarBg, LightGravityPalette.snackbarText)
    }

    @Test
    fun appStrings_resolvesVietnameseAndEnglishCleanly() {
        val vi = AppStrings.resolve(AppLanguage.VI, Locale.ENGLISH)
        val en = AppStrings.resolve(AppLanguage.EN, Locale("vi"))
        assertTrue(vi.isVietnamese)
        assertFalse(en.isVietnamese)
        assertEquals("Đang thực thi...", vi.activityExecutingNow)
        assertEquals("Executing...", en.activityExecutingNow)
    }

    @Test
    fun pcIdentityCatalog_assignsDistinctIconsAndRespectsExplicitSelection() {
        val pc1 = PcProfile(id = "pc-1", displayName = "Work", hostName = "WORK", lanUrl = "http://192.168.1.2:8765", iconKey = "desktop")
        val nextKey = PcIdentityCatalog.pickNextUnusedIconKey(listOf(pc1))
        assertNotEquals("desktop", nextKey)

        val resolvedExplicit = PcIdentityCatalog.resolveOption("pc-1", "terminal")
        assertEquals("terminal", resolvedExplicit.key)

        val resolvedFallback = PcIdentityCatalog.resolveOption("pc-99", "")
        assertTrue(PcIdentityCatalog.options.any { it.key == resolvedFallback.key })
    }

    @Test
    fun groupPcConversationsByProjectAndTime_sortsProjectsAndChatsNewestFirst() {
        val convs = listOf(
            ConversationRecord("c1", "pc1", "PC", null, "Older proj1", "p1", "alpha", updatedAt = "2026-12-01T08:00:00Z"),
            ConversationRecord("c2", "pc1", "PC", null, "Newest proj2", "p2", "beta", updatedAt = "2026-12-04T12:00:00Z"),
            ConversationRecord("c3", "pc1", "PC", null, "Newer proj1", "p1", "alpha", updatedAt = "2026-12-03T09:00:00Z"),
            ConversationRecord("c4", "pc1", "PC", null, "Older proj2", "p2", "beta", updatedAt = "2026-12-02T10:00:00Z"),
        )
        val groups = groupPcConversationsByProjectAndTime(convs, activeProjectId = "p1")
        assertEquals(listOf("p2", "p1"), groups.map { it.projectId })
        assertEquals(listOf("c2", "c4"), groups[0].items.map { it.id })
        assertEquals(listOf("c3", "c1"), groups[1].items.map { it.id })
        assertTrue(parseConversationEpochMs("2026-12-04T12:00:00Z") > parseConversationEpochMs("2026-12-03T09:00:00Z"))
        assertEquals(0L, parseConversationEpochMs("invalid"))

        val vi = AppStrings.resolve(AppLanguage.VI, Locale.ENGLISH)
        val today = LocalDate.of(2026, 12, 4)
        assertEquals(
            vi.dateYesterday,
            formatConversationTimeLabel("2026-12-03T10:00:00Z", vi, today = today, zone = java.time.ZoneOffset.UTC),
        )
    }
}
