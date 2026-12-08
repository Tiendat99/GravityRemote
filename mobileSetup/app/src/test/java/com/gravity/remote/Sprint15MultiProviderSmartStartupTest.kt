package com.gravity.remote

import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.CliAccountKey
import com.gravity.remote.data.model.WorkspaceSessionState
import com.gravity.remote.data.remote.GravityApiClient
import com.gravity.remote.data.remote.SmartStartupDecision
import com.gravity.remote.data.remote.SmartStartupResolver
import com.gravity.remote.data.remote.StartupPcCandidate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint15MultiProviderSmartStartupTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun ec51_preferredPcOnline_keepsPreferredPcAndProvider() {
        val candidates = listOf(
            StartupPcCandidate(
                pcId = "pc-home",
                pcName = "Home PC",
                isOnline = true,
                availableProviders = listOf("antigravity", "claude_code"),
            ),
            StartupPcCandidate(
                pcId = "pc-office",
                pcName = "Office PC",
                isOnline = true,
                hasPendingApproval = true,
                availableProviders = listOf("codex"),
            ),
        )

        val decision = SmartStartupResolver.resolve(
            preferredPcId = "pc-home",
            preferredProviderId = "claude_code",
            candidates = candidates,
            autoSwitchEnabled = true,
            hasPendingDeepLink = false,
        )

        assertTrue(decision is SmartStartupDecision.KeepPreferred)
        val keep = decision as SmartStartupDecision.KeepPreferred
        assertEquals("pc-home", keep.pcId)
        assertEquals("claude_code", keep.providerId)
        assertTrue(keep.isOnline)
    }

    @Test
    fun ec52_pendingDeepLink_overridesAutoSwitch() {
        val candidates = listOf(
            StartupPcCandidate(pcId = "pc-home", pcName = "Home", isOnline = false),
            StartupPcCandidate(pcId = "pc-office", pcName = "Office", isOnline = true),
        )

        val decision = SmartStartupResolver.resolve(
            preferredPcId = "pc-home",
            preferredProviderId = "antigravity",
            candidates = candidates,
            autoSwitchEnabled = true,
            hasPendingDeepLink = true,
        )

        assertEquals(SmartStartupDecision.DeferredToDeepLink, decision)
    }

    @Test
    fun ec58_preferredPcOffline_softAutoSwitchesByPriority() {
        val candidates = listOf(
            StartupPcCandidate(
                pcId = "pc-home",
                pcName = "Home PC",
                isOnline = false,
                lastInteractionAtMs = 5_000L,
            ),
            StartupPcCandidate(
                pcId = "pc-lab",
                pcName = "Lab PC",
                isOnline = true,
                runningSessionsCount = 2,
                lastInteractionAtMs = 4_000L,
                availableProviders = listOf("antigravity", "codex"),
            ),
            StartupPcCandidate(
                pcId = "pc-office",
                pcName = "Office PC",
                isOnline = true,
                hasPendingApproval = true,
                runningSessionsCount = 1,
                lastInteractionAtMs = 2_000L,
                availableProviders = listOf("antigravity", "claude_code"),
            ),
        )

        val decision = SmartStartupResolver.resolve(
            preferredPcId = "pc-home",
            preferredProviderId = "antigravity",
            candidates = candidates,
            autoSwitchEnabled = true,
            hasPendingDeepLink = false,
            lastInteractionBySubAccount = mapOf(
                "pc-office:antigravity" to 1_000L,
                "pc-office:claude_code" to 9_000L,
            ),
        )

        assertTrue(decision is SmartStartupDecision.SoftAutoSwitch)
        val sw = decision as SmartStartupDecision.SoftAutoSwitch
        assertEquals("pc-home", sw.previousPcId)
        assertEquals("pc-office", sw.targetPcId)
        assertEquals("claude_code", sw.targetProviderId)
    }

    @Test
    fun ec59_graceWindowConstantAndAutoSwitchDisabledRespectsPreferred() {
        assertEquals(1_500L, SmartStartupResolver.GRACE_WINDOW_MS)

        val candidates = listOf(
            StartupPcCandidate(pcId = "pc-tailscale", pcName = "Tailscale PC", isOnline = false),
            StartupPcCandidate(pcId = "pc-lan", pcName = "LAN PC", isOnline = true),
        )
        val decision = SmartStartupResolver.resolve(
            preferredPcId = "pc-tailscale",
            preferredProviderId = "codex",
            candidates = candidates,
            autoSwitchEnabled = false,
            hasPendingDeepLink = false,
        )
        assertTrue(decision is SmartStartupDecision.KeepPreferred)
        val keep = decision as SmartStartupDecision.KeepPreferred
        assertEquals("pc-tailscale", keep.pcId)
        assertEquals("codex", keep.providerId)
        assertFalse(keep.isOnline)
    }

    @Test
    fun ec60_allPcsOffline_keepsPreferredOfflineCache() {
        val candidates = listOf(
            StartupPcCandidate(pcId = "pc-a", pcName = "PC A", isOnline = false),
            StartupPcCandidate(pcId = "pc-b", pcName = "PC B", isOnline = false),
        )
        val decision = SmartStartupResolver.resolve(
            preferredPcId = "pc-a",
            preferredProviderId = "claude_code",
            candidates = candidates,
            autoSwitchEnabled = true,
            hasPendingDeepLink = false,
        )
        assertTrue(decision is SmartStartupDecision.KeepPreferred)
        val keep = decision as SmartStartupDecision.KeepPreferred
        assertEquals("pc-a", keep.pcId)
        assertEquals("claude_code", keep.providerId)
        assertFalse(keep.isOnline)
    }

    @Test
    fun ec61_antiSurpriseLateOnlineChipOnlyForSoftSwitchedPc() {
        assertTrue(
            SmartStartupResolver.shouldOfferLateOnlineChip(
                softSwitchedFromPcId = "pc-home",
                activePcId = "pc-office",
                newlyOnlinePcId = "pc-home",
            )
        )
        assertFalse(
            SmartStartupResolver.shouldOfferLateOnlineChip(
                softSwitchedFromPcId = "pc-home",
                activePcId = "pc-home",
                newlyOnlinePcId = "pc-home",
            )
        )
        assertFalse(
            SmartStartupResolver.shouldOfferLateOnlineChip(
                softSwitchedFromPcId = null,
                activePcId = "pc-office",
                newlyOnlinePcId = "pc-home",
            )
        )
    }

    @Test
    fun ec56_aiProviderAliasesAndLegacyV15WorkspaceStateDeserialization() {
        assertEquals(AiProvider.ANTIGRAVITY, AiProvider.fromId("antigravity"))
        assertEquals(AiProvider.ANTIGRAVITY, AiProvider.fromId(null))
        assertEquals(AiProvider.CLAUDE_CODE, AiProvider.fromId("claude"))
        assertEquals(AiProvider.CLAUDE_CODE, AiProvider.fromId("claude-code"))
        assertEquals(AiProvider.CODEX, AiProvider.fromId("openai_codex"))
        assertEquals(AiProvider.CODEX, AiProvider.fromId("cdx"))

        val key = CliAccountKey("pc-1", "claude_code")
        assertEquals(AiProvider.CLAUDE_CODE, key.provider)
        assertEquals("pc-1:claude_code", key.scopePrefix)

        // Legacy v1.5 JSON without any Sprint 15 multi-provider fields must decode cleanly
        val legacyJson = """{"lastActivePcId":"pc-1","lastProjectByPc":{"pc-1":"proj-a"}}"""
        val decoded = json.decodeFromString<WorkspaceSessionState>(legacyJson)
        assertEquals("pc-1", decoded.lastActivePcId)
        assertEquals("antigravity", decoded.lastActiveProviderId)
        assertEquals("proj-a", decoded.lastProjectByPc["pc-1"])
        assertFalse(decoded.drawerScopeAllProviders)
        assertTrue(decoded.autoSwitchToOnlinePcOnStart)
    }

    @Test
    fun ec57_apiClientProvidersRefreshAndHandoffViaMockWebServer() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val client = GravityApiClient()

            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{
                      "default_provider":"antigravity",
                      "gaming_mode":false,
                      "providers":[
                        {"id":"antigravity","display_name":"Antigravity","installed":true,"enabled":true,"version":"1.5.21","version_ok":true,"auth_state":"authenticated"},
                        {"id":"claude_code","display_name":"Claude Code","installed":true,"enabled":true,"version":"2.1.4","version_ok":true,"auth_state":"authenticated"},
                        {"id":"codex","display_name":"OpenAI Codex","installed":false,"enabled":true,"auth_state":"unauthenticated"}
                      ]
                    }"""
                )
            )
            val listResp = client.getProviders(baseUrl, "tok_s15", refresh = true)
            val req1 = server.takeRequest()
            assertEquals("/api/providers?refresh=1", req1.path)
            assertEquals(3, listResp.providers.size)
            assertEquals("authenticated", listResp.providers[1].auth_state)

            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{
                      "provider":{"id":"codex","display_name":"OpenAI Codex","installed":true,"enabled":true,"version":"0.36.0","version_ok":true,"auth_state":"authenticated"},
                      "providers":[],
                      "sync_version":4
                    }"""
                )
            )
            val refResp = client.refreshProvider(baseUrl, "tok_s15", "codex", deepAuth = false)
            val req2 = server.takeRequest()
            assertEquals("POST", req2.method)
            assertEquals("/api/providers/codex/refresh?deep_auth=0", req2.path)
            assertEquals("0.36.0", refResp.provider.version)
            assertEquals(4L, refResp.sync_version)

            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{
                      "session_id":"sess-new-cld",
                      "source_session_id":"sess-old-agy",
                      "project_id":"p1",
                      "project_name":"Gravity",
                      "provider":"claude_code",
                      "model":"sonnet",
                      "mode":"plan",
                      "title":"Handoff · Debug",
                      "status":"idle",
                      "handoff_context_bytes":512
                    }"""
                )
            )
            val handoff = client.handoffSession(
                baseUrl = baseUrl,
                token = "tok_s15",
                sessionId = "sess-old-agy",
                targetProvider = "claude_code",
                model = "sonnet",
                mode = "plan",
            )
            val req3 = server.takeRequest()
            assertEquals("POST", req3.method)
            assertEquals("/api/sessions/sess-old-agy/handoff", req3.path)
            assertTrue(req3.body.readUtf8().contains("claude_code"))
            assertEquals("sess-new-cld", handoff.session_id)
            assertEquals("claude_code", handoff.provider)
            assertEquals("sonnet", handoff.model)
            assertEquals(512, handoff.handoff_context_bytes)
        } finally {
            server.shutdown()
        }
    }
}
