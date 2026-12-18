package com.gravity.remote

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import coil3.annotation.ExperimentalCoilApi
import com.gravity.remote.data.local.AppPreferencesRepository
import com.gravity.remote.data.local.CryptoTokenVault
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.HealthResponse
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.model.TransportPathMode
import com.gravity.remote.data.remote.GravityApiClient
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.data.remote.PairV2UiState
import com.gravity.remote.data.remote.WsSessionClient
import com.gravity.remote.discovery.NetworkTransportKind
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.discovery.TransportFailoverPolicy
import com.gravity.remote.tunnel.LocalProxySecretInterceptor
import com.gravity.remote.tunnel.LocalProxySecretRegistry
import com.gravity.remote.tunnel.NativePairHelloResult
import com.gravity.remote.tunnel.NativePairPollResult
import com.gravity.remote.tunnel.NativePeerStatus
import com.gravity.remote.tunnel.NativeProxyEndpoint
import com.gravity.remote.tunnel.NativeTunnelBridge
import com.gravity.remote.tunnel.TunnelBridgeBackend
import com.gravity.remote.ui.components.GravityMediaLoader
import com.gravity.remote.ui.components.PairV2ProgressDialog
import com.gravity.remote.ui.components.TransportModeBadge
import com.gravity.remote.ui.theme.GravityRemoteTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h915dp")
class Sprint17bTunnelFailoverTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setupVaultAndRegistry() {
        LocalProxySecretRegistry.unregisterAll()
        val kg = KeyGenerator.getInstance("AES")
        kg.init(256)
        val key = kg.generateKey()
        CryptoTokenVault.keyProvider = { key }
    }

    @After
    fun cleanupVaultAndRegistry() {
        LocalProxySecretRegistry.unregisterAll()
        CryptoTokenVault.resetKeyProvider()
    }

    @Test
    fun ec66_sharedOkHttpInterceptorInjectsSecretForLocalProxyAndStripsForLanAndExternal() = runBlocking {
        val proxyServer = MockWebServer()
        val lanServer = MockWebServer()
        proxyServer.start()
        lanServer.start()
        try {
            val expectedSecret = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
            LocalProxySecretRegistry.register(proxyServer.port, expectedSecret)

            proxyServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok","protocol_version":2}"""))
            lanServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok","protocol_version":2}"""))

            val apiClient = GravityApiClient()
            val proxyBaseUrl = "http://127.0.0.1:${proxyServer.port}"
            val lanUnregisteredUrl = "http://127.0.0.1:${lanServer.port}"

            // 1. GravityApiClient injects X-Gravity-Local-Secret for registered 127.0.0.1 proxy
            val (h, _) = apiClient.health(proxyBaseUrl)
            assertEquals("ok", h.status)
            val capturedProxyReq = proxyServer.takeRequest(2, TimeUnit.SECONDS)
            assertNotNull(capturedProxyReq)
            assertEquals(expectedSecret, capturedProxyReq!!.getHeader(NativeTunnelBridge.LOCAL_SECRET_HEADER))

            // 2. Non-proxy host/port NEVER receives X-Gravity-Local-Secret (even if pre-populated manually)
            val leakedAttempt = Request.Builder()
                .url("$lanUnregisteredUrl/api/health")
                .header(NativeTunnelBridge.LOCAL_SECRET_HEADER, "spoofed_leak")
                .get()
                .build()
            apiClient.httpClient().newCall(leakedAttempt).execute().use { resp ->
                assertTrue(resp.isSuccessful)
            }
            val capturedLanReq = lanServer.takeRequest(2, TimeUnit.SECONDS)
            assertNotNull(capturedLanReq)
            assertNull(capturedLanReq!!.getHeader(NativeTunnelBridge.LOCAL_SECRET_HEADER))

            // 3. WsSessionClient shares the same OkHttpClient and carries X-Gravity-Local-Secret on WS upgrade
            proxyServer.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                        }
                    },
                ),
            )
            val wsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val wsClient = WsSessionClient(
                httpClient = apiClient.httpClient(),
                baseUrl = proxyBaseUrl,
                sessionId = "s_test",
                token = "tok_abc",
                scope = wsScope,
            )
            wsClient.connect()
            val wsUpgradeReq = proxyServer.takeRequest(3, TimeUnit.SECONDS)
            assertNotNull(wsUpgradeReq)
            assertEquals(expectedSecret, wsUpgradeReq!!.getHeader(NativeTunnelBridge.LOCAL_SECRET_HEADER))
            wsClient.close()
            wsScope.cancel()

            // 4. Coil 3 GravityMediaLoader shares live OkHttpClient + injects X-Gravity-Local-Secret
            val ctx = ApplicationProvider.getApplicationContext<Application>()
            GravityMediaLoader.get(ctx, apiClient.httpClient())
            val oneByOnePng = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
            )
            proxyServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "image/png")
                    .setBody(okio.Buffer().write(oneByOnePng)),
            )
            val coilHttpReq = Request.Builder()
                .url("$proxyBaseUrl/api/media?path=shot.png")
                .header("Authorization", "Bearer tok_abc")
                .get()
                .build()
            apiClient.httpClient().newCall(coilHttpReq).execute().use { resp ->
                assertTrue(resp.isSuccessful)
            }
            val capturedMediaReq = proxyServer.takeRequest(2, TimeUnit.SECONDS)
            assertNotNull(capturedMediaReq)
            assertEquals(expectedSecret, capturedMediaReq!!.getHeader(NativeTunnelBridge.LOCAL_SECRET_HEADER))

            // 5. After unregister, secret is no longer attached
            LocalProxySecretRegistry.unregister(proxyServer.port)
            assertFalse(LocalProxySecretRegistry.isRegisteredPort(proxyServer.port))
            proxyServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
            apiClient.health(proxyBaseUrl)
            val afterUnreg = proxyServer.takeRequest(2, TimeUnit.SECONDS)
            assertNull(afterUnreg!!.getHeader(NativeTunnelBridge.LOCAL_SECRET_HEADER))

            // 6. Interceptor refuses non-loopback hostnames even if secret exists for same port number
            LocalProxySecretRegistry.register(8765, expectedSecret)
            assertNull(LocalProxySecretRegistry.secretForRequest("192.168.1.10", 8765))
            assertNull(LocalProxySecretRegistry.secretForRequest("evil.example.com", 8765))
            assertEquals(expectedSecret, LocalProxySecretRegistry.secretForRequest("127.0.0.1", 8765))
            assertEquals(expectedSecret, LocalProxySecretRegistry.secretForRequest("localhost", 8765))
            apiClient.httpClient().connectionPool.evictAll()
        } finally {
            runCatching { proxyServer.shutdown() }
            runCatching { lanServer.shutdown() }
        }
    }

    @Test
    fun ec70_transportFailoverPolicySwitchesLanToIrohAndEnforces10sHysteresis() = runBlocking {
        var nowMs = 1_000_000L
        val policy = TransportFailoverPolicy(clockMs = { nowMs })
        val profile = PcProfile(
            id = "pc_work",
            displayName = "Workstation",
            hostName = "WORKSTATION",
            lanUrl = "http://192.168.1.10:8765",
            tailscaleUrl = "http://100.64.0.9:8765",
            pcNodeId = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwxyz23",
            allowLan = true,
        )
        var lanAlive = true
        var irohKind = "DirectP2p"
        val probedUrls = mutableListOf<Pair<String, Long>>()

        val probe: suspend (String, Long) -> Pair<HealthResponse, Long>? = { url, timeoutMs ->
            probedUrls += (url to timeoutMs)
            when {
                url == profile.lanUrl && lanAlive -> HealthResponse(status = "ok", host_name = "WORKSTATION") to 2L
                url == "http://127.0.0.1:44123" -> HealthResponse(status = "ok") to 18L
                url == profile.tailscaleUrl -> HealthResponse(status = "ok", host_name = "WORKSTATION") to 22L
                else -> null
            }
        }
        val openProxy: suspend (PcProfile) -> NativeProxyEndpoint = {
            NativeProxyEndpoint(port = 44123, localSecretHex = "aa".repeat(32), pcNodeId = profile.pcNodeId!!)
        }
        val peerStatus: (String) -> NativePeerStatus = { nid ->
            NativePeerStatus(nodeId = nid, connected = true, transportKind = irohKind, rttMs = 18L)
        }

        // 1. On Wi-Fi: probes LAN with 600ms timeout -> Direct LAN
        val d1 = policy.resolveForPc(profile, NetworkTransportKind.WIFI_OR_LAN, probe, openProxy, peerStatus)
        assertNotNull(d1)
        assertEquals(TransportPathMode.DIRECT_LAN, d1!!.mode)
        assertEquals("http://192.168.1.10:8765", d1.activeUrl)
        assertEquals(TransportFailoverPolicy.LAN_PROBE_TIMEOUT_MS, probedUrls.last().second)

        // 2. Switch to Cellular: fails over immediately to Iroh P2P
        probedUrls.clear()
        val d2 = policy.resolveForPc(profile, NetworkTransportKind.CELLULAR_OR_VPN, probe, openProxy, peerStatus)
        assertNotNull(d2)
        assertEquals(TransportPathMode.IROH_P2P, d2!!.mode)
        assertEquals("http://127.0.0.1:44123", d2.activeUrl)
        assertTrue(probedUrls.none { it.first == profile.lanUrl })

        // 3. Wi-Fi returns at +4s (< 10s hysteresis): stays pinned on Remote Tunnel without probing LAN
        nowMs += 4_000L
        probedUrls.clear()
        irohKind = "Relay"
        val d3 = policy.resolveForPc(profile, NetworkTransportKind.WIFI_OR_LAN, probe, openProxy, peerStatus)
        assertNotNull(d3)
        assertEquals(TransportPathMode.IROH_RELAY, d3!!.mode)
        assertTrue(d3.hysteresisHeld)
        assertTrue("Hysteresis must suppress LAN probing within 10s window", probedUrls.none { it.first == profile.lanUrl })

        // 4. Wi-Fi stable after >= 10s (total +10.5s): returns cleanly to Direct LAN
        nowMs += 6_500L
        probedUrls.clear()
        val d4 = policy.resolveForPc(profile, NetworkTransportKind.WIFI_OR_LAN, probe, openProxy, peerStatus)
        assertNotNull(d4)
        assertEquals(TransportPathMode.DIRECT_LAN, d4!!.mode)
        assertFalse(d4.hysteresisHeld)
        assertEquals(profile.lanUrl, d4.activeUrl)

        // 5. EC-71 strict LAN-off: allowLan=false skips LAN probe even on WIFI_OR_LAN
        probedUrls.clear()
        val lanOffProfile = profile.copy(id = "pc_lan_off", allowLan = false)
        val d5 = policy.resolveForPc(lanOffProfile, NetworkTransportKind.WIFI_OR_LAN, probe, openProxy, peerStatus)
        assertNotNull(d5)
        assertEquals(TransportPathMode.IROH_RELAY, d5!!.mode)
        assertTrue(probedUrls.none { it.first == profile.lanUrl })

        // 6. Offline returns null immediately with zero network probes
        probedUrls.clear()
        val d6 = policy.resolveForPc(profile, NetworkTransportKind.OFFLINE, probe, openProxy, peerStatus)
        assertNull(d6)
        assertTrue(probedUrls.isEmpty())
    }

    @Test
    fun coordinatorPairV2OverEmbeddedIrohPersistsProfileAndOpensLocalProxy() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val testStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val testStoreFile = File(ctx.cacheDir, "pairv2_test_${UUID.randomUUID()}.preferences_pb")
        val testDataStore = PreferenceDataStoreFactory.create(
            scope = testStoreScope,
            produceFile = { testStoreFile },
        )
        val prefs = AppPreferencesRepository(ctx, testDataStore)
        val mockPcServer = MockWebServer()
        mockPcServer.start()
        var coord: MultiPcCoordinator? = null
        var pairedProfile: PcProfile? = null
        try {
            mockPcServer.enqueue(
                MockResponse().setResponseCode(200).setBody("""{"status":"ok","protocol_version":2}"""),
            )
            mockPcServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"pc_node_id":"pc_test_nid","remote_enabled":true,"allow_lan":false,"relay_mode":"default","remote_paused":false}""",
                ),
            )

            val secretBytes = ByteArray(32) { (it + 11).toByte() }
            val secB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(secretBytes)
            val pcNid = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwxyz23"
            val mobileNid = "mobile_ed25519_node_id_0123456789"
            val expUnix = (System.currentTimeMillis() / 1000L) + 120L
            val uri = "gravity://pair/v2?nid=$pcNid&sec=$secB64&exp=$expUnix&name=RemoteRig"
            val parsed = QrPayloadParser.parse(uri)!!

            var pollCount = 0
            val proxySecret = "ff".repeat(32)
            val fakeBridge = object : TunnelBridgeBackend {
                override fun isNativeAvailable(): Boolean = true
                override fun start(seed32: ByteArray, customRelayUrl: String?): String = mobileNid
                override fun stop() {}
                override fun mobileNodeId(): String = mobileNid
                override fun pairHello(
                    pcNodeId: String,
                    proofHex: String,
                    deviceName: String,
                    directAddrs: List<String>,
                    relayUrl: String?,
                ): NativePairHelloResult {
                    val expectedProof = QrPayloadParser.computePairV2Proof(secretBytes, pcNid, mobileNid)
                    assertEquals(expectedProof, proofHex)
                    val sas = QrPayloadParser.computePairV2Sas(secretBytes, pcNid, mobileNid)
                    return NativePairHelloResult("pending_pc_confirm", "ch_123", sas)
                }

                override fun pairPoll(
                    pcNodeId: String,
                    challengeId: String,
                    directAddrs: List<String>,
                    relayUrl: String?,
                ): NativePairPollResult {
                    pollCount++
                    val sas = QrPayloadParser.computePairV2Sas(secretBytes, pcNid, mobileNid)
                    return if (pollCount == 1) {
                        NativePairPollResult(status = "pending", sas = sas)
                    } else {
                        NativePairPollResult(
                            status = "approved",
                            sas = sas,
                            accessToken = "tok_iroh_access",
                            refreshToken = "tok_iroh_refresh",
                            expiresAt = "2027-01-01T00:00:00Z",
                            tokenId = "tid_1",
                        )
                    }
                }

                override fun openLocalProxyForPc(
                    pcNodeId: String,
                    directAddrs: List<String>,
                    relayUrl: String?,
                ): NativeProxyEndpoint {
                    LocalProxySecretRegistry.register(mockPcServer.port, proxySecret)
                    return NativeProxyEndpoint(mockPcServer.port, proxySecret, pcNodeId)
                }

                override fun closeLocalProxy(pcNodeId: String) {
                    LocalProxySecretRegistry.unregister(mockPcServer.port)
                }

                override fun getPeerStatus(pcNodeId: String): NativePeerStatus =
                    NativePeerStatus(pcNodeId, connected = true, transportKind = "DirectP2p", rttMs = 15L)

                override fun notifyNetworkChanged() {}
            }

            val c = MultiPcCoordinator(
                appContext = ctx,
                prefs = prefs,
                apiClient = GravityApiClient(),
                tunnelBridge = fakeBridge,
                pairV2PollIntervalMs = 50L,
            )
            coord = c

            c.beginPairV2(parsed, deviceName = "Pixel 9") { prof ->
                pairedProfile = prof
            }

            // Advance Robolectric main looper + IO/DataStore worker threads
            val pairDeadline = System.currentTimeMillis() + 15_000L
            while (pairedProfile == null && c.pairV2State.value !is PairV2UiState.Failed && System.currentTimeMillis() < pairDeadline) {
                ShadowLooper.idleMainLooper(100L, TimeUnit.MILLISECONDS)
                Thread.sleep(25L)
            }

            assertNotNull("Pair v2 flow should complete approval (state=${c.pairV2State.value})", pairedProfile)
            assertEquals("RemoteRig", pairedProfile!!.displayName)
            assertEquals(pcNid, pairedProfile!!.pcNodeId)
            assertEquals("tok_iroh_access", pairedProfile!!.accessToken)
            assertEquals("tok_iroh_refresh", pairedProfile!!.refreshToken)
            assertTrue(c.pairV2State.value is PairV2UiState.Approved)

            // Wait for failover probe against mock proxy server
            val failoverDeadline = System.currentTimeMillis() + 10_000L
            while (c.pcStates.value[pairedProfile!!.id]?.transportMode != TransportPathMode.IROH_P2P && System.currentTimeMillis() < failoverDeadline) {
                ShadowLooper.idleMainLooper(100L, TimeUnit.MILLISECONDS)
                Thread.sleep(25L)
            }
            val rt = c.pcStates.value[pairedProfile!!.id]
            assertNotNull(rt)
            assertTrue(rt!!.isOnline)
            assertEquals(TransportPathMode.IROH_P2P, rt.transportMode)
        } finally {
            coord?.cancelPairV2()
            coord?.shutdown()
            runCatching { mockPcServer.shutdown() }
            val cleanupJob = CoroutineScope(Dispatchers.IO).launch {
                pairedProfile?.let { prof -> prefs.removeProfile(prof.id) }
                prefs.getProfilesOnce().forEach { prefs.removeProfile(it.id) }
                prefs.setActivePcId(null)
                prefs.updateWorkspaceState { com.gravity.remote.data.model.WorkspaceSessionState() }
            }
            val deadline = System.currentTimeMillis() + 5_000L
            while (cleanupJob.isActive && System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper(50L, TimeUnit.MILLISECONDS)
                Thread.sleep(20L)
            }
            cleanupJob.cancel()
            testStoreScope.cancel()
            runCatching { testStoreFile.delete() }
        }
    }

    @Test
    fun composeUiDisplaysTransportModeBadgeAndPairV2SasDialog() {
        composeRule.setContent {
            GravityRemoteTheme(themePreference = ThemePreference.DARK, language = AppLanguage.VI) {
                TransportModeBadge(
                    mode = TransportPathMode.IROH_P2P,
                    isOnline = true,
                    isVietnamese = true,
                    rttMs = 24L,
                )
                PairV2ProgressDialog(
                    state = PairV2UiState.WaitingPcConfirm(
                        pcName = "Workstation-PC",
                        sas = "ABC-7XY",
                        challengeId = "ch_1",
                        expiresAtUnix = 2_000_000_000L,
                        overIroh = true,
                    ),
                    isVietnamese = true,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Iroh P2P · 24ms").assertIsDisplayed()
        composeRule.onNodeWithText("ABC-7XY").assertIsDisplayed()
    }

    @Test
    fun legacyConversationCacheDirIsPurgedOnInitAndSyncEventsDecodeCleanly() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val legacyDir = java.io.File(ctx.filesDir, "gravity_conversations")
        legacyDir.mkdirs()
        java.io.File(legacyDir, "stale_chat.json").writeText("[]")
        assertTrue("Legacy dir should exist before coordinator init", legacyDir.exists())

        val testStoreFile = java.io.File(ctx.filesDir, "test_prefs_purge_${System.nanoTime()}.preferences_pb")
        val testScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
        )
        val ds = PreferenceDataStoreFactory.create(scope = testScope) { testStoreFile }
        val prefs = AppPreferencesRepository(ctx, ds)
        val c = MultiPcCoordinator(
            appContext = ctx,
            prefs = prefs,
            apiClient = GravityApiClient(),
        )
        try {
            val deadline = System.currentTimeMillis() + 3_000L
            while (legacyDir.exists() && System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper(50L, TimeUnit.MILLISECONDS)
                Thread.sleep(20L)
            }
            assertFalse("Legacy gravity_conversations dir must be deleted on init (EC-106)", legacyDir.exists())

            val deltaJson = """
                {
                  "type": "history_sync_delta",
                  "canonical_id": "conv_1",
                  "sync_revision": 12,
                  "events": [
                    { "type": "user_message", "event_id": 11, "text": "Synced from PC" },
                    { "type": "text_delta", "event_id": 12, "text": "Answer from PC" }
                  ]
                }
            """.trimIndent()
            val deltaEv = com.gravity.remote.data.model.WsProtocol.parseIncoming(deltaJson) as? com.gravity.remote.data.model.WsEvent.HistorySyncDelta
            assertNotNull("history_sync_delta must decode", deltaEv)
            assertEquals("conv_1", deltaEv!!.canonicalId)
            assertEquals(12L, deltaEv.syncRevision)
            assertEquals(2, deltaEv.events.size)

            val accessEv = com.gravity.remote.data.model.WsProtocol.parseIncoming(
                """{"type":"session_access_updated","canonical_id":"conv_1","access_mode":"ready"}"""
            ) as? com.gravity.remote.data.model.WsEvent.SessionAccessUpdated
            assertEquals("ready", accessEv?.accessMode)

            val resumeEv = com.gravity.remote.data.model.WsProtocol.parseIncoming(
                """{"type":"resume_unavailable","canonical_id":"conv_1","reason":"CLI locked"}"""
            ) as? com.gravity.remote.data.model.WsEvent.ResumeUnavailable
            assertEquals("CLI locked", resumeEv?.reason)
        } finally {
            c.shutdown()
            testScope.cancel()
            runCatching { testStoreFile.delete() }
        }
    }
}
