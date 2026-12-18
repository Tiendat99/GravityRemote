package com.gravity.remote

import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import com.gravity.remote.data.remote.GravityApiClient
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.security.StepUpDangerClassifier
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class Sprint16SecurityHardeningTest {

    @Test
    fun `QrPayloadParser parses gravity pair v2 URI validates 256-bit OTPT and computes SAS`() {
        val secretBytes = ByteArray(32) { (it + 1).toByte() }
        val secB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(secretBytes)
        val pcNid = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwxyz23"
        val expUnix = 2_000_000_000L
        val uri = "gravity://pair/v2?nid=$pcNid&sec=$secB64&exp=$expUnix" +
            "&lan=http%3A%2F%2F192.168.1.10%3A8765&relay=https%3A%2F%2Frelay.example.com&name=Workstation-PC"

        val parsed = QrPayloadParser.parse(uri)
        assertNotNull(parsed)
        assertTrue(parsed!!.isPairV2)
        assertEquals(pcNid, parsed.pcNodeId)
        assertEquals(secB64, parsed.otptSecretB64)
        assertEquals(expUnix, parsed.expiresAtUnix)
        assertEquals("http://192.168.1.10:8765", parsed.baseUrl)
        assertEquals("https://relay.example.com", parsed.customRelayUrl)
        assertEquals("Workstation-PC", parsed.pcName)
        assertNull(parsed.pin)
        assertFalse(parsed.isExpired(1_999_999_000L))
        assertTrue(parsed.isExpired(2_000_000_001L))
        assertEquals(32, parsed.decodeOtptSecretBytes()?.size)

        // Deterministic HMAC-SHA256 proof + 6-char SAS (XXX-XXX)
        val mobileNid = "mobile_node_1234567890"
        val proof1 = QrPayloadParser.computePairV2Proof(secretBytes, pcNid, mobileNid)
        val proof2 = QrPayloadParser.computePairV2Proof(secretBytes, pcNid, mobileNid)
        assertEquals(64, proof1.length)
        assertEquals(proof1, proof2)

        val sas1 = QrPayloadParser.computePairV2Sas(secretBytes, pcNid, mobileNid)
        val sas2 = QrPayloadParser.computePairV2Sas(secretBytes, pcNid, mobileNid)
        assertEquals(sas1, sas2)
        assertTrue(sas1.matches(Regex("[A-Z2-9]{3}-[A-Z2-9]{3}")))
    }

    @Test
    fun `QrPayloadParser rejects pair v2 with short OTPT or insecure http relay`() {
        val shortSec = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16))
        val badUri = "gravity://pair/v2?nid=abcdefghijklmnopqrstuvwxyz234567&sec=$shortSec&exp=2000000000"
        assertNull("16-byte secret must be rejected (requires 256-bit)", QrPayloadParser.parse(badUri))

        val goodSec = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { 7 })
        val httpRelayUri = "gravity://pair/v2?nid=abcdefghijklmnopqrstuvwxyz234567&sec=$goodSec&exp=2000000000&relay=http%3A%2F%2Finsecure.local"
        val parsed = QrPayloadParser.parse(httpRelayUri)
        assertNotNull(parsed)
        assertNull("Non-HTTPS custom relay URL must be ignored", parsed!!.customRelayUrl)

        assertNull("Legacy gravity://pair must fail closed (EC-114)", QrPayloadParser.parse("gravity://pair?pin=123456"))
        assertTrue(QrPayloadParser.isLegacyPairingQr("gravity://pair?pin=123456"))
    }

    @Test
    fun `EC-73 Step-Up Danger Classifier detects server flags and dangerous commands and blocks on cancel`() {
        val rawApprovalJson = """
            {
              "type": "approval_required",
              "event_id": 11,
              "request_id": "req_99",
              "title": "Claude Code · Bash",
              "detail": "{\"command\":\"rm -rf /tmp/project\"}",
              "options": [
                {"optionId": "allow_once", "name": "Allow once", "kind": "allow_once"},
                {"optionId": "deny", "name": "Deny", "kind": "reject_once"}
              ],
              "timeout_seconds": 300,
              "is_dangerous": true,
              "danger_kinds": ["deletes-files"],
              "requires_step_up": true,
              "clamp_to_allow_once": true,
              "command_prefix": "rm -rf",
              "danger_reason": "High-risk operation detected: deletes-files"
            }
        """.trimIndent()

        val parsed = WsProtocol.parseIncoming(rawApprovalJson) as WsEvent.ApprovalRequired
        assertTrue(parsed.isDangerous)
        assertTrue(parsed.requiresStepUp)
        assertTrue(parsed.clampToAllowOnce)
        assertEquals(listOf("deletes-files"), parsed.dangerKinds)
        assertEquals("rm -rf", parsed.commandPrefix)
        assertTrue(StepUpDangerClassifier.requiresStepUpForApproval(parsed))

        // Client-side defense-in-depth detects git push --force even if older PC omits server flags
        assertTrue(StepUpDangerClassifier.requiresStepUpForText("git push --force origin main"))
        assertTrue(StepUpDangerClassifier.requiresStepUpForText("del /s /q C:\\work"))
        assertTrue(StepUpDangerClassifier.requiresStepUpForText("powershell -EncodedCommand SQBFAFgA"))
        assertFalse(StepUpDangerClassifier.requiresStepUpForText("cargo test --workspace"))

        // EC-73: Cancelling biometric NEVER executes the approval callback
        var executed = false
        var cancelledReason = ""
        StepUpDangerClassifier.executeWithStepUpGate(
            requiresStepUp = true,
            authenticator = { _, onCancel -> onCancel("User cancelled") },
            onApproved = { executed = true },
            onCancelled = { cancelledReason = it },
        )
        assertFalse("Cancelling biometric must NOT send request", executed)
        assertEquals("User cancelled", cancelledReason)

        // Succeeding biometric executes the callback
        StepUpDangerClassifier.executeWithStepUpGate(
            requiresStepUp = true,
            authenticator = { onSuccess, _ -> onSuccess() },
            onApproved = { executed = true },
        )
        assertTrue(executed)
    }

    @Test
    fun `EC-72 GravityApiClient requests 30s ws-ticket and approves project mcp config`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"ticket":"tkt_12345","expires_at":"2026-12-09T11:00:30Z","ttl_seconds":30}"""),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"approved":true,"project_id":"proj_1","sha256":"abc123","servers":["custom_mcp"]}"""),
            )

            val client = GravityApiClient()
            val base = server.url("").toString().trimEnd('/')

            val ticket = client.requestWsTicket(base, "bearer_tok")
            assertEquals("tkt_12345", ticket.ticket)
            assertEquals(30, ticket.ttl_seconds)
            val req1 = server.takeRequest()
            assertEquals("/api/auth/ws-ticket", req1.path)
            assertEquals("Bearer bearer_tok", req1.getHeader("Authorization"))

            val mcp = client.approveProjectMcp(base, "bearer_tok", "proj_1")
            assertTrue(mcp.approved)
            assertEquals(listOf("custom_mcp"), mcp.servers)
            val req2 = server.takeRequest()
            assertEquals("/api/projects/proj_1/mcp/approve", req2.path)
        } finally {
            server.shutdown()
        }
    }
}
