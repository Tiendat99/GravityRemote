package com.gravity.remote

import com.gravity.remote.data.model.HealthResponse
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import com.gravity.remote.data.remote.GravityApiClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostControlAndFocusModeTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun healthResponseBackwardCompatAndFocusModeFields() {
        val legacy = json.decodeFromString<HealthResponse>(
            """{"status":"ok","protocol_version":2,"agy_version":"1.5.21","host_name":"OLD-PC","port":8765}"""
        )
        assertFalse(legacy.focus_mode)
        assertNull(legacy.focus_started_at)
        assertEquals("idle", legacy.host_update_status)

        val modern = json.decodeFromString<HealthResponse>(
            """{"status":"ok","protocol_version":2,"agent_version":"2.0.0","focus_mode":true,"focus_started_at":"2026-12-08T12:00:00Z","host_update_status":"downloading","capabilities":["focus_mode","remote_host_update"]}"""
        )
        assertTrue(modern.focus_mode)
        assertEquals("2026-12-08T12:00:00Z", modern.focus_started_at)
        assertEquals("downloading", modern.host_update_status)
        assertEquals("2.0.0", modern.agent_version)
    }

    @Test
    fun wsProtocolParsesFocusModeAndHostUpdateEvents() {
        val fmObj = json.decodeFromString<JsonObject>(
            """{"type":"focus_mode_changed","enabled":true,"started_at":"2026-12-08T12:05:00Z"}"""
        )
        val fmEv = WsProtocol.parseObject(fmObj)
        assertTrue(fmEv is WsEvent.FocusModeChanged)
        val fm = fmEv as WsEvent.FocusModeChanged
        assertTrue(fm.enabled)
        assertEquals("2026-12-08T12:05:00Z", fm.startedAt)

        val updObj = json.decodeFromString<JsonObject>(
            """{"type":"host_update_status","status":"restarting","target_version":"2.0.1","message":"Restarting Agent"}"""
        )
        val updEv = WsProtocol.parseObject(updObj)
        assertTrue(updEv is WsEvent.HostUpdateStatus)
        val upd = updEv as WsEvent.HostUpdateStatus
        assertEquals("restarting", upd.status)
        assertEquals("2.0.1", upd.targetVersion)
        assertEquals("Restarting Agent", upd.message)
        assertNull(upd.error)

        val statusObj = json.decodeFromString<JsonObject>(
            """{"type":"pc_status_updated","gaming_mode":false,"gaming_mode_manual":false,"focus_mode":true,"active_sessions_count":2}"""
        )
        val stEv = WsProtocol.parseObject(statusObj) as WsEvent.PcStatusUpdated
        assertEquals(true, stEv.focusMode)
        assertEquals(2, stEv.activeSessionsCount)
    }

    @Test
    fun apiClientFocusModeAndHostUpdateEndpoints() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val client = GravityApiClient()

            // 1. Enable Focus Mode
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"focus_mode":true,"started_at":"2026-12-08T12:10:00Z","gaming_mode":false,"display_off_supported":true}"""
                )
            )
            val fm = client.setFocusMode(baseUrl, "tok_hc", enabled = true, turnOffDisplay = true)
            val req1 = server.takeRequest()
            assertEquals("POST", req1.method)
            assertEquals("/api/focus-mode", req1.path)
            assertTrue(req1.body.readUtf8().contains("\"enabled\":true"))
            assertTrue(fm.focus_mode)
            assertFalse(fm.gaming_mode)

            // 2. Display off trigger
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"ok":true,"focus_mode":true,"display_off_supported":true}"""
                )
            )
            val disp = client.turnOffHostDisplay(baseUrl, "tok_hc")
            val req2 = server.takeRequest()
            assertEquals("POST", req2.method)
            assertEquals("/api/focus-mode/display-off", req2.path)
            assertTrue(disp.ok)

            // 3. Check Host Update
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"current_version":"1.5.1","latest_version":"2.0.0","update_available":true,"release_name":"v2.0.0","release_notes":"Focus Mode","asset_size":5242880,"has_checksum":true,"state":"idle","running_sessions_count":1}"""
                )
            )
            val check = client.checkHostUpdate(baseUrl, "tok_hc", refresh = true)
            val req3 = server.takeRequest()
            assertEquals("/api/host/update?refresh=1", req3.path)
            assertTrue(check.update_available)
            assertEquals("2.0.0", check.latest_version)
            assertEquals(1, check.running_sessions_count)

            // 4. Apply Host Update -> 409 requires_force when running session exists
            server.enqueue(
                MockResponse().setResponseCode(409).setBody(
                    """{"status":"confirm_required","target_version":"2.0.0","requires_force":true,"running_sessions_count":1,"error":"Running sessions"}"""
                )
            )
            val needForce = client.applyHostUpdate(baseUrl, "tok_hc", force = false)
            assertTrue(needForce.requires_force)
            assertEquals(1, needForce.running_sessions_count)
            server.takeRequest()

            // 5. Apply Host Update with force = true -> 202 Accepted
            server.enqueue(
                MockResponse().setResponseCode(202).setBody(
                    """{"status":"downloading","target_version":"2.0.0","message":"Downloading v2.0.0","requires_force":false}"""
                )
            )
            val accepted = client.applyHostUpdate(baseUrl, "tok_hc", force = true)
            val req5 = server.takeRequest()
            assertTrue(req5.body.readUtf8().contains("\"force\":true"))
            assertEquals("downloading", accepted.status)
            assertFalse(accepted.requires_force)
        } finally {
            server.shutdown()
        }
    }
}
