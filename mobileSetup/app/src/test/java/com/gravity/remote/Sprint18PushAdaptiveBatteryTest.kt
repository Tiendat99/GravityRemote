package com.gravity.remote

import android.app.Application
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.CrossPcAlert
import com.gravity.remote.data.model.PushSubscriptionRequest
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.remote.GravityApiClient
import com.gravity.remote.service.AdaptivePowerPolicy
import com.gravity.remote.service.NeedsYouPriority
import com.gravity.remote.service.PowerMode
import com.gravity.remote.service.PushWakeupManager
import com.gravity.remote.ui.components.groupPcConversationsByProjectAndTime
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Sprint18PushAdaptiveBatteryTest {

    @Test
    fun zeroPayloadEnvelopeParsingAndValidationEnforcesZeroLeakContract() {
        val validJson = """{"v":1,"kind":"approval_required","pc_fp":"deadbeef1234","session_id":"s-1","provider":"claude_code","ts":1700000000,"extra_ignored":true}"""
        val parsed = PushWakeupManager.parseEnvelope(validJson)
        assertNotNull(parsed)
        assertEquals(1, parsed?.v)
        assertEquals("approval_required", parsed?.kind)
        assertEquals("deadbeef1234", parsed?.pc_fp)
        assertEquals("s-1", parsed?.session_id)
        assertEquals("claude_code", parsed?.provider)

        // Reject unsupported version, unknown kind, and oversized payload
        assertNull(PushWakeupManager.parseEnvelope("""{"v":2,"kind":"approval_required"}"""))
        assertNull(PushWakeupManager.parseEnvelope("""{"v":1,"kind":"arbitrary_code"}"""))
        assertNull(PushWakeupManager.parseEnvelope("x".repeat(1500)))

        val t1 = PushWakeupManager.generateRandomNtfyTopicUrl()
        val t2 = PushWakeupManager.generateRandomNtfyTopicUrl()
        assertTrue(t1.startsWith("https://ntfy.sh/gr_"))
        assertTrue(t1.length >= "https://ntfy.sh/gr_".length + 40)
        assertNotEquals(t1, t2)

        assertTrue(PushWakeupManager.isValidPushEndpoint(t1))
        assertFalse(PushWakeupManager.isValidPushEndpoint("http://ntfy.sh/insecure"))
        assertFalse(PushWakeupManager.isValidPushEndpoint("not a url"))
    }

    @Test
    fun adaptivePowerPolicySleepsOnlyWhenIdleScreenOffOver5MinAndPushConfigured() {
        // 1. Push enabled + screen off >= 5m + idle -> PUSH_SLEEP
        assertEquals(
            PowerMode.PUSH_SLEEP,
            AdaptivePowerPolicy.evaluate(
                pushChannelConfigured = true,
                adaptiveBatteryEnabled = true,
                isScreenInteractive = false,
                screenOffElapsedMs = AdaptivePowerPolicy.IDLE_SCREEN_OFF_THRESHOLD_MS,
                hasRunningSessions = false,
                hasPendingApprovals = false,
            ),
        )

        // 2. Running session keeps LIVE_WS
        assertEquals(
            PowerMode.LIVE_WS,
            AdaptivePowerPolicy.evaluate(
                pushChannelConfigured = true,
                adaptiveBatteryEnabled = true,
                isScreenInteractive = false,
                screenOffElapsedMs = AdaptivePowerPolicy.IDLE_SCREEN_OFF_THRESHOLD_MS + 60_000L,
                hasRunningSessions = true,
                hasPendingApprovals = false,
            ),
        )

        // 3. Pending approval keeps LIVE_WS
        assertEquals(
            PowerMode.LIVE_WS,
            AdaptivePowerPolicy.evaluate(
                pushChannelConfigured = true,
                adaptiveBatteryEnabled = true,
                isScreenInteractive = false,
                screenOffElapsedMs = AdaptivePowerPolicy.IDLE_SCREEN_OFF_THRESHOLD_MS + 60_000L,
                hasRunningSessions = false,
                hasPendingApprovals = true,
            ),
        )

        // 4. Screen interactive or <5m off or push unconfigured keeps LIVE_WS
        assertEquals(
            PowerMode.LIVE_WS,
            AdaptivePowerPolicy.evaluate(
                pushChannelConfigured = true,
                adaptiveBatteryEnabled = true,
                isScreenInteractive = true,
                screenOffElapsedMs = AdaptivePowerPolicy.IDLE_SCREEN_OFF_THRESHOLD_MS,
                hasRunningSessions = false,
                hasPendingApprovals = false,
            ),
        )
        assertEquals(
            PowerMode.LIVE_WS,
            AdaptivePowerPolicy.evaluate(
                pushChannelConfigured = true,
                adaptiveBatteryEnabled = true,
                isScreenInteractive = false,
                screenOffElapsedMs = 60_000L,
                hasRunningSessions = false,
                hasPendingApprovals = false,
            ),
        )
        assertEquals(
            PowerMode.LIVE_WS,
            AdaptivePowerPolicy.evaluate(
                pushChannelConfigured = false,
                adaptiveBatteryEnabled = true,
                isScreenInteractive = false,
                screenOffElapsedMs = AdaptivePowerPolicy.IDLE_SCREEN_OFF_THRESHOLD_MS,
                hasRunningSessions = false,
                hasPendingApprovals = false,
            ),
        )
    }

    @Test
    fun needsYouPriorityHoistsAwaitingSessionsAndFormatsWaitLabels() {
        val normalRecent = ConversationRecord(
            id = "c-normal",
            pcId = "pc-1",
            pcName = "PC",
            title = "Normal",
            projectId = "p-recent",
            projectName = "RecentApp",
            status = "idle",
            updatedAt = "2026-12-14T10:00:00Z",
        )
        val waitingOlder = ConversationRecord(
            id = "c-wait",
            pcId = "pc-1",
            pcName = "PC",
            title = "Needs Approval",
            projectId = "p-older",
            projectName = "OlderApp",
            status = "awaiting_permission",
            updatedAt = "2026-12-14T08:00:00Z",
        )
        val alert = CrossPcAlert(
            pcId = "pc-1",
            pcName = "PC",
            sessionId = "c-wait",
            projectName = "OlderApp",
            approval = WsEvent.ApprovalRequired(
                eventId = 1L,
                requestId = "r1",
                title = "Run cargo test",
                detail = "",
                readableSummary = "cargo test",
                options = emptyList(),
                timeoutSeconds = 300L,
            ),
            receivedAtMs = 1_000_000L,
        )

        assertTrue(NeedsYouPriority.isNeedsYou(waitingOlder, listOf(alert)))
        assertFalse(NeedsYouPriority.isNeedsYou(normalRecent, listOf(alert)))

        assertEquals(
            "Cần bạn duyệt · 2p",
            NeedsYouPriority.formatWaitLabel(1_000_000L, 1_000_000L + 125_000L, isVietnamese = true),
        )
        assertEquals(
            "Needs you · 2m",
            NeedsYouPriority.formatWaitLabel(1_000_000L, 1_000_000L + 125_000L, isVietnamese = false),
        )

        val grouped = groupPcConversationsByProjectAndTime(
            list = listOf(normalRecent, waitingOlder),
            needsYouIds = setOf("c-wait"),
        )
        assertEquals(2, grouped.size)
        assertEquals("p-older", grouped.first().projectId)
    }

    @Test
    fun pushApiClientRoundtripWithMockWebServer() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setBody("""{"status":"ok","pc_fingerprint":"ab12cd34ef56","agent_version":"2.2.0"}""")
            )
            server.enqueue(
                MockResponse().setBody("""{"public_key":"BTestVapidKey","pc_fingerprint":"ab12cd34ef56","enabled":true}""")
            )
            server.enqueue(
                MockResponse().setBody("""{"subscription":{"id":"ps_1","channel":"unified_push","endpoint_preview":"https://ntfy.sh/...abcd","device_name":"Pixel","created_at":"2026-12-14T00:00:00Z"},"pc_fingerprint":"ab12cd34ef56"}""")
            )
            server.enqueue(
                MockResponse().setBody("""{"attempted":1,"delivered":1,"pruned":0,"errors":[]}""")
            )
            server.enqueue(
                MockResponse().setBody("""{"deleted":true}""")
            )

            val client = GravityApiClient()
            val base = server.url("/").toString().trimEnd('/')

            val (health, _) = client.health(base)
            assertEquals("ab12cd34ef56", health.pc_fingerprint)

            val vapid = client.getPushVapidPublicKey(base, "tok")
            assertEquals("BTestVapidKey", vapid.public_key)

            val reg = client.registerPushSubscription(
                base,
                "tok",
                PushSubscriptionRequest(
                    channel = "unified_push",
                    endpoint = "https://ntfy.sh/gr_secret_topic",
                    device_name = "Pixel",
                ),
            )
            assertEquals("ps_1", reg.subscription.id)

            val testResp = client.sendTestPush(base, "tok")
            assertEquals(1, testResp.delivered)

            assertTrue(client.deletePushSubscription(base, "tok", "ps_1"))
        } finally {
            server.shutdown()
        }
    }
}
