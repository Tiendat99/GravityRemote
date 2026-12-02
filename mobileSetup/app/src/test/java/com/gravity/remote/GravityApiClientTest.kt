package com.gravity.remote

import com.gravity.remote.data.remote.ApiException
import com.gravity.remote.data.remote.GravityApiClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GravityApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: GravityApiClient
    private lateinit var baseUrl: String

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        client = GravityApiClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun healthAndPairSuccess_andRateLimitLockout() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"status":"ok","protocol_version":2,"agy_version":"1.5.21","host_name":"DEV-PC","port":8765,"mac_addresses":["AA:BB:CC:DD:EE:FF"],"capabilities":["mdns","conversations_sync"]}"""
            )
        )
        val (health, latency) = client.health(baseUrl)
        assertEquals("DEV-PC", health.host_name)
        assertEquals("1.5.21", health.agy_version)
        assertEquals(2, health.protocol_version)
        assertEquals("AA:BB:CC:DD:EE:FF", health.mac_addresses.first())
        assertTrue(latency >= 1L)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"access_token":"tok_abc123","expires_at":"2026-12-07T00:00:00Z"}"""
            )
        )
        val pair = client.pair(baseUrl, "482910")
        assertEquals("tok_abc123", pair.access_token)

        server.enqueue(
            MockResponse().setResponseCode(429).setBody(
                """{"error":"Too many failed PIN attempts. Locked for 300s."}"""
            )
        )
        val locked = runCatching { client.pair(baseUrl, "000000") }.exceptionOrNull()
        assertTrue(locked is ApiException.LockedOut)
    }

    @Test
    fun projectsModelsUsageAndSessionLifecycle() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"projects":[{"id":"p1","name":"remote-antigravity","path":"D:\\remote-antigravity","git_branch":"main","dirty":true}]}"""
            )
        )
        val projs = client.getProjects(baseUrl, "tok_abc123")
        val req1 = server.takeRequest()
        assertEquals("Bearer tok_abc123", req1.getHeader("Authorization"))
        assertEquals(1, projs.projects.size)
        assertTrue(projs.projects[0].dirty)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"models":[{"id":"gemini-4-hydrogen-high","name":"Gemini 4 Hydrogen (High)"}],"default_model":"gemini-4-hydrogen-high"}"""
            )
        )
        val models = client.getModels(baseUrl, "tok_abc123")
        assertEquals("gemini-4-hydrogen-high", models.default_model)
        assertEquals(1, models.models.size)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"cached_at":"2026-11-30T10:00:00Z","parsed":{"groups":[{"name":"Gemini Models","buckets":[{"name":"Flash","remaining_fraction":0.82,"disabled":false,"resetTime":"2h 10m"}]}]},"raw_text":"Flash 82%"}"""
            )
        )
        val usage = client.getUsage(baseUrl, "tok_abc123")
        assertNotNull(usage.parsed)
        assertEquals(0.82, usage.parsed!!.groups[0].buckets[0].remaining_fraction, 0.001)
        assertEquals("2h 10m", usage.parsed!!.groups[0].buckets[0].effectiveResetTime)

        server.enqueue(
            MockResponse().setResponseCode(401).setBody("""{"error":"Unauthorized"}""")
        )
        val unauth = runCatching { client.getSessions(baseUrl, "bad") }.exceptionOrNull()
        assertTrue(unauth is ApiException.Unauthorized)
    }

    @Test
    fun conversationsPatchTreeCapabilitiesAndDevices() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"conversations":[{"id":"c1","acp_session_id":"c1","title":"Fix UI","project_id":"p1","project_name":"remote-antigravity","source":"pc","updated_at":"2026-12-01T10:00:00Z"}]}"""
            )
        )
        val convs = client.getConversations(baseUrl, "tok_1", refresh = true)
        assertEquals(1, convs.conversations.size)
        assertEquals("Fix UI", convs.conversations[0].title)
        assertTrue(server.takeRequest().path!!.contains("refresh=1"))

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"s1","project_id":"p1","model":"gemini-4-hydrogen-xhigh","mode":"plan","status":"idle"}"""
            )
        )
        val patched = client.patchSession(baseUrl, "tok_1", "s1", model = "gemini-4-hydrogen-xhigh", mode = "plan")
        assertEquals("plan", patched.mode)
        assertEquals("PATCH", server.takeRequest().method)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"files":[{"path":"README.md","name":"README.md","is_dir":false,"size":120}]}"""
            )
        )
        val tree = client.getProjectTree(baseUrl, "tok_1", "p1")
        assertEquals("README.md", tree.files.first().path)
        server.takeRequest()

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"devices":[{"token_id":"t1","device_name":"Pixel","last_ip":"192.168.1.5"}]}"""
            )
        )
        val devs = client.getDevices(baseUrl, "tok_1")
        assertEquals("Pixel", devs.devices.first().device_name)
    }

    @Test
    fun desktopProjectsAndProjectCrudLifecycle() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"desktop_projects":[{"id":"dp1","name":"gravity-remote","path":"E:\\Anti\\gravity-remote","conversation_count":12,"last_active_at":"2026-12-02T10:00:00Z","is_managed":false,"is_git":true}]}"""
            )
        )
        val desktop = client.getDesktopProjects(baseUrl, "tok_1")
        assertEquals(1, desktop.desktop_projects.size)
        assertEquals("gravity-remote", desktop.desktop_projects[0].name)
        assertEquals(12, desktop.desktop_projects[0].conversation_count)
        assertEquals("/api/desktop/projects", server.takeRequest().path)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"project":{"id":"p_new","name":"MyApp","path":"E:\\Work\\MyApp","git_branch":"main","dirty":false,"source":"custom","is_managed":true,"pinned":true,"default_model":"gemini-4-hydrogen-high","default_mode":"plan","conversation_count":2}}"""
            )
        )
        val created = client.createProject(
            baseUrl = baseUrl,
            token = "tok_1",
            req = com.gravity.remote.data.model.CreateProjectRequest(
                path = "E:\\Work\\MyApp",
                name = "MyApp",
                source = "custom",
                default_model = "gemini-4-hydrogen-high",
                default_mode = "plan",
                pinned = true,
                create_if_missing = true,
                init_git = true,
            ),
        )
        assertEquals("p_new", created.project.id)
        assertTrue(created.project.is_managed)
        assertTrue(created.project.pinned)
        assertEquals("plan", created.project.default_mode)
        assertEquals("POST", server.takeRequest().method)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"project":{"id":"p_new","name":"RenamedApp","path":"E:\\Work\\MyApp","source":"desktop","is_managed":true,"pinned":false}}"""
            )
        )
        val patched = client.patchProject(
            baseUrl = baseUrl,
            token = "tok_1",
            projectId = "p_new",
            req = com.gravity.remote.data.model.PatchProjectRequest(name = "RenamedApp", pinned = false),
        )
        assertEquals("RenamedApp", patched.project.name)
        val patchReq = server.takeRequest()
        assertEquals("PATCH", patchReq.method)
        assertEquals("/api/projects/p_new", patchReq.path)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"removed":true,"id":"p_new"}""")
        )
        val deleted = client.deleteProject(baseUrl, "tok_1", "p_new")
        assertTrue(deleted.removed)
        assertEquals("DELETE", server.takeRequest().method)
    }
}
