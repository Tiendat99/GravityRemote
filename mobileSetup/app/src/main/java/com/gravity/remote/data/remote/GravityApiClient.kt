package com.gravity.remote.data.remote

import android.os.Build
import com.gravity.remote.data.model.*
import com.gravity.remote.data.model.ApprovalDecisionRequest
import com.gravity.remote.data.model.ApprovalDecisionResponse
import com.gravity.remote.data.model.ApproveMcpResponse
import com.gravity.remote.data.model.BurnForecastDto
import com.gravity.remote.data.model.ConversationsResponse
import com.gravity.remote.data.model.CostInsightsResponse
import com.gravity.remote.data.model.CreateProjectRequest
import com.gravity.remote.data.model.CreateSessionRequest
import com.gravity.remote.data.model.CreateSessionResponse
import com.gravity.remote.data.model.DeleteProjectResponse
import com.gravity.remote.data.model.DeleteSessionResponse
import com.gravity.remote.data.model.DesktopProjectsResponse
import com.gravity.remote.data.model.DevicesResponse
import com.gravity.remote.data.model.FocusDisplayOffResponse
import com.gravity.remote.data.model.FocusModeRequest
import com.gravity.remote.data.model.FocusModeResponse
import com.gravity.remote.data.model.GamingModeRequest
import com.gravity.remote.data.model.GamingModeResponse
import com.gravity.remote.data.model.GitActionResponse
import com.gravity.remote.data.model.GitBranchesResponse
import com.gravity.remote.data.model.GitCheckoutRequest
import com.gravity.remote.data.model.GitCheckoutResponse
import com.gravity.remote.data.model.GitCommitRequest
import com.gravity.remote.data.model.GitStageRequest
import com.gravity.remote.data.model.GitSuggestCommitResponse
import com.gravity.remote.data.model.HandoffSessionRequest
import com.gravity.remote.data.model.HandoffSessionResponse
import com.gravity.remote.data.model.HealthResponse
import com.gravity.remote.data.model.HostUpdateApplyRequest
import com.gravity.remote.data.model.HostUpdateApplyResponse
import com.gravity.remote.data.model.HostUpdateInfoResponse
import com.gravity.remote.data.model.ModelsResponse
import com.gravity.remote.data.model.OpenConversationResponse
import com.gravity.remote.data.model.PairRequest
import com.gravity.remote.data.model.PairResponse
import com.gravity.remote.data.model.PairV2HelloRequest
import com.gravity.remote.data.model.PairV2HelloResponse
import com.gravity.remote.data.model.PairV2PollResponse
import com.gravity.remote.data.model.PatchProjectRequest
import com.gravity.remote.data.model.PatchSessionRequest
import com.gravity.remote.data.model.ProjectCapabilitiesResponse
import com.gravity.remote.data.model.ProjectDiffResponse
import com.gravity.remote.data.model.ProjectFileResponse
import com.gravity.remote.data.model.ProjectMutationResponse
import com.gravity.remote.data.model.ProjectTasksResponse
import com.gravity.remote.data.model.ProjectTreeResponse
import com.gravity.remote.data.model.ProjectsResponse
import com.gravity.remote.data.model.ProvidersListResponse
import com.gravity.remote.data.model.PushRegisterResponse
import com.gravity.remote.data.model.PushSubscriptionRequest
import com.gravity.remote.data.model.PushSubscriptionsListResponse
import com.gravity.remote.data.model.PushTestResponse
import com.gravity.remote.data.model.PushVapidKeyResponse
import com.gravity.remote.data.model.RefreshProviderResponse
import com.gravity.remote.data.model.RevokeDeviceResponse
import com.gravity.remote.data.model.RunTaskRequest
import com.gravity.remote.data.model.RunTaskResponse
import com.gravity.remote.data.model.SecurityStatusResponse
import com.gravity.remote.data.model.SessionHistoryResponse
import com.gravity.remote.data.model.SessionSummaryDto
import com.gravity.remote.data.model.SessionsResponse
import com.gravity.remote.data.model.TranscribeRequest
import com.gravity.remote.data.model.TranscribeResponse
import com.gravity.remote.data.model.TriageStopResponse
import com.gravity.remote.data.model.UsageResponse
import com.gravity.remote.data.model.WorktreeCarryResponse
import com.gravity.remote.data.model.WorktreeDeleteResponse
import com.gravity.remote.data.model.WorktreeFactsResponse
import com.gravity.remote.data.model.WorktreeMergeRequest
import com.gravity.remote.data.model.WorktreeMergeResponse
import com.gravity.remote.data.model.WsTicketResponse
import com.gravity.remote.tunnel.LocalProxySecretInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed class ApiException(message: String, val code: Int = -1) : Exception(message) {
    class Unauthorized(message: String) : ApiException(message, 401)
    class LockedOut(message: String) : ApiException(message, 429)
    class HttpFailure(code: Int, message: String) : ApiException(message, code)
    class NetworkFailure(message: String) : ApiException(message, -1)
}

class GravityApiClient(
    private val baseClient: OkHttpClient = createDefaultHttpClient(),
) {
    companion object {
        /**
         * Shared OkHttpClient configured with [LocalProxySecretInterceptor] so REST APIs,
         * WebSocket handshakes, and Coil 3 media requests share a single connection pool
         * and inject `X-Gravity-Local-Secret` exclusively on active Iroh loopback proxies.
         */
        fun createDefaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .addInterceptor(LocalProxySecretInterceptor())
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = false
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val probeClients = java.util.concurrent.ConcurrentHashMap<Long, OkHttpClient>()

    fun httpClient(): OkHttpClient = baseClient

    private fun getProbeClient(timeoutMs: Long): OkHttpClient =
        probeClients.computeIfAbsent(timeoutMs) { t ->
            baseClient.newBuilder()
                .connectTimeout(t, TimeUnit.MILLISECONDS)
                .readTimeout(t, TimeUnit.MILLISECONDS)
                .callTimeout(t + 250L, TimeUnit.MILLISECONDS)
                .build()
        }

    suspend fun health(baseUrl: String, timeoutMs: Long = 800L): Pair<HealthResponse, Long> =
        withContext(Dispatchers.IO) {
            val probeClient = getProbeClient(timeoutMs)
            val start = System.nanoTime()
            val req = Request.Builder()
                .url("${cleanBase(baseUrl)}/api/health")
                .get()
                .build()
            probeClient.newCall(req).execute().use { resp ->
                val elapsedMs = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw ApiException.HttpFailure(resp.code, parseError(body, resp.code))
                }
                val parsed = json.decodeFromString<HealthResponse>(body)
                if (!parsed.status.equals("ok", ignoreCase = true)) {
                    throw ApiException.HttpFailure(resp.code, "Not a Gravity Remote health payload")
                }
                parsed to elapsedMs
            }
        }

    suspend fun pair(
        baseUrl: String,
        pin: String,
        deviceName: String? = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
    ): PairResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/pair",
            method = "POST",
            token = null,
            bodyJson = json.encodeToString(PairRequest(pin.trim(), deviceName?.takeIf { it.isNotBlank() })),
        ) { json.decodeFromString<PairResponse>(it) }

    suspend fun refreshAuth(baseUrl: String, token: String): PairResponse =
        executeJson(baseUrl, "/api/auth/refresh", "POST", token, "{}") {
            json.decodeFromString<PairResponse>(it)
        }

    suspend fun requestWsTicket(baseUrl: String, token: String): WsTicketResponse =
        executeJson(baseUrl, "/api/auth/ws-ticket", "POST", token, "{}") {
            json.decodeFromString<WsTicketResponse>(it)
        }

    suspend fun pairV2Hello(
        baseUrl: String,
        mobileNodeId: String,
        proofHex: String,
        deviceName: String? = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
    ): PairV2HelloResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/pair/v2/hello",
            method = "POST",
            token = null,
            bodyJson = json.encodeToString(
                PairV2HelloRequest(
                    mobile_node_id = mobileNodeId,
                    proof = proofHex,
                    device_name = deviceName?.takeIf { it.isNotBlank() },
                ),
            ),
        ) { json.decodeFromString<PairV2HelloResponse>(it) }

    suspend fun pairV2Poll(baseUrl: String, challengeId: String): PairV2PollResponse {
        val enc = encSeg(challengeId)
        return executeJson(baseUrl, "/api/pair/v2/poll/$enc", "GET", null) {
            json.decodeFromString<PairV2PollResponse>(it)
        }
    }

    suspend fun getSecurityStatus(baseUrl: String, token: String): SecurityStatusResponse =
        executeJson(baseUrl, "/api/security/status", "GET", token) {
            json.decodeFromString<SecurityStatusResponse>(it)
        }

    suspend fun approveProjectMcp(
        baseUrl: String,
        token: String,
        projectId: String,
    ): ApproveMcpResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/mcp/approve", "POST", token, "{}") {
            json.decodeFromString<ApproveMcpResponse>(it)
        }
    }

    suspend fun getDevices(baseUrl: String, token: String): DevicesResponse =
        executeJson(baseUrl, "/api/devices", "GET", token) {
            json.decodeFromString<DevicesResponse>(it)
        }

    suspend fun revokeDevice(baseUrl: String, token: String, tokenId: String): RevokeDeviceResponse {
        val enc = encSeg(tokenId)
        return executeJson(baseUrl, "/api/devices/$enc", "DELETE", token) {
            json.decodeFromString<RevokeDeviceResponse>(it)
        }
    }

    suspend fun getPushVapidPublicKey(baseUrl: String, token: String): PushVapidKeyResponse =
        executeJson(baseUrl, "/api/push/vapid-public-key", "GET", token) {
            json.decodeFromString<PushVapidKeyResponse>(it)
        }

    suspend fun listPushSubscriptions(baseUrl: String, token: String): PushSubscriptionsListResponse =
        executeJson(baseUrl, "/api/push/subscriptions", "GET", token) {
            json.decodeFromString<PushSubscriptionsListResponse>(it)
        }

    suspend fun registerPushSubscription(
        baseUrl: String,
        token: String,
        request: PushSubscriptionRequest,
    ): PushRegisterResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/push/subscriptions",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(request),
        ) { json.decodeFromString<PushRegisterResponse>(it) }

    suspend fun deletePushSubscription(baseUrl: String, token: String, subId: String): Boolean {
        val enc = encSeg(subId)
        return executeJson(baseUrl, "/api/push/subscriptions/$enc", "DELETE", token) { raw ->
            raw.contains("\"deleted\":true") || raw.contains("\"deleted\": true")
        }
    }

    suspend fun sendTestPush(baseUrl: String, token: String): PushTestResponse =
        executeJson(baseUrl, "/api/push/test", "POST", token, "{}") {
            json.decodeFromString<PushTestResponse>(it)
        }

    suspend fun getProjects(baseUrl: String, token: String): ProjectsResponse =
        executeJson(baseUrl, "/api/projects", "GET", token) {
            json.decodeFromString<ProjectsResponse>(it)
        }

    suspend fun getDesktopProjects(baseUrl: String, token: String): DesktopProjectsResponse =
        executeJson(baseUrl, "/api/desktop/projects", "GET", token) {
            json.decodeFromString<DesktopProjectsResponse>(it)
        }

    suspend fun createProject(
        baseUrl: String,
        token: String,
        req: CreateProjectRequest,
    ): ProjectMutationResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/projects",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(req),
        ) { json.decodeFromString<ProjectMutationResponse>(it) }

    suspend fun patchProject(
        baseUrl: String,
        token: String,
        projectId: String,
        req: PatchProjectRequest,
    ): ProjectMutationResponse {
        val enc = encSeg(projectId)
        return executeJson(
            baseUrl = baseUrl,
            path = "/api/projects/$enc",
            method = "PATCH",
            token = token,
            bodyJson = json.encodeToString(req),
        ) { json.decodeFromString<ProjectMutationResponse>(it) }
    }

    suspend fun deleteProject(
        baseUrl: String,
        token: String,
        projectId: String,
    ): DeleteProjectResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc", "DELETE", token) {
            json.decodeFromString<DeleteProjectResponse>(it)
        }
    }

    suspend fun getProjectDiff(
        baseUrl: String,
        token: String,
        projectId: String,
        file: String? = null,
    ): ProjectDiffResponse {
        val enc = encSeg(projectId)
        val query = if (!file.isNullOrBlank()) "?file=${encSeg(file)}" else ""
        return executeJson(baseUrl, "/api/projects/$enc/diff$query", "GET", token) {
            json.decodeFromString<ProjectDiffResponse>(it)
        }
    }

    suspend fun getProjectTree(baseUrl: String, token: String, projectId: String): ProjectTreeResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/tree", "GET", token) {
            json.decodeFromString<ProjectTreeResponse>(it)
        }
    }

    suspend fun getProjectFile(
        baseUrl: String,
        token: String,
        projectId: String,
        relPath: String,
    ): ProjectFileResponse {
        val encProj = encSeg(projectId)
        val encPath = encSeg(relPath)
        return executeJson(baseUrl, "/api/projects/$encProj/file?path=$encPath", "GET", token) {
            json.decodeFromString<ProjectFileResponse>(it)
        }
    }

    suspend fun getProjectCapabilities(
        baseUrl: String,
        token: String,
        projectId: String,
        provider: String? = null,
    ): ProjectCapabilitiesResponse {
        val enc = encSeg(projectId)
        val q = if (!provider.isNullOrBlank()) "?provider=${encSeg(provider)}" else ""
        return executeJson(baseUrl, "/api/projects/$enc/capabilities$q", "GET", token) {
            json.decodeFromString<ProjectCapabilitiesResponse>(it)
        }
    }

    suspend fun getProviders(
        baseUrl: String,
        token: String,
        refresh: Boolean = false,
    ): ProvidersListResponse {
        val q = if (refresh) "?refresh=1" else ""
        return executeJson(baseUrl, "/api/providers$q", "GET", token) {
            json.decodeFromString<ProvidersListResponse>(it)
        }
    }

    suspend fun refreshProvider(
        baseUrl: String,
        token: String,
        providerId: String,
        deepAuth: Boolean = true,
    ): RefreshProviderResponse {
        val enc = encSeg(providerId)
        val q = if (deepAuth) "?deep_auth=1" else "?deep_auth=0"
        return executeJson(baseUrl, "/api/providers/$enc/refresh$q", "POST", token, "{}") {
            json.decodeFromString<RefreshProviderResponse>(it)
        }
    }

    suspend fun getFocusMode(baseUrl: String, token: String): FocusModeResponse =
        executeJson(baseUrl, "/api/focus-mode", "GET", token) {
            json.decodeFromString<FocusModeResponse>(it)
        }

    suspend fun setFocusMode(
        baseUrl: String,
        token: String,
        enabled: Boolean,
        blackOverlay: Boolean = false,
    ): FocusModeResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/focus-mode",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(
                FocusModeRequest(
                    enabled = enabled,
                    black_overlay = blackOverlay,
                    turn_off_display = false,
                ),
            ),
        ) { json.decodeFromString<FocusModeResponse>(it) }

    suspend fun setFocusOverlay(
        baseUrl: String,
        token: String,
        enabled: Boolean,
    ): FocusModeResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/focus-mode/overlay",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(FocusOverlayRequest(enabled = enabled)),
        ) { json.decodeFromString<FocusModeResponse>(it) }

    suspend fun turnOffHostDisplay(baseUrl: String, token: String): FocusDisplayOffResponse =
        executeJson(baseUrl, "/api/focus-mode/display-off", "POST", token, "{}") {
            json.decodeFromString<FocusDisplayOffResponse>(it)
        }

    suspend fun checkHostUpdate(
        baseUrl: String,
        token: String,
        refresh: Boolean = true,
    ): HostUpdateInfoResponse {
        val q = if (refresh) "?refresh=1" else ""
        return executeJson(baseUrl, "/api/host/update$q", "GET", token) {
            json.decodeFromString<HostUpdateInfoResponse>(it)
        }
    }

    suspend fun applyHostUpdate(
        baseUrl: String,
        token: String,
        force: Boolean = false,
    ): HostUpdateApplyResponse = withContext(Dispatchers.IO) {
        val bodyJson = json.encodeToString(HostUpdateApplyRequest(force = force))
        val req = Request.Builder()
            .url("${cleanBase(baseUrl)}/api/host/update/apply")
            .header("Authorization", "Bearer $token")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()
        try {
            baseClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) throw ApiException.Unauthorized(parseError(raw, 401))
                if (resp.code == 429) throw ApiException.LockedOut(parseError(raw, 429))
                if (resp.code == 409) {
                    return@withContext runCatching {
                        json.decodeFromString<HostUpdateApplyResponse>(raw)
                    }.getOrElse {
                        throw ApiException.HttpFailure(409, parseError(raw, 409))
                    }
                }
                if (!resp.isSuccessful) {
                    throw ApiException.HttpFailure(resp.code, parseError(raw, resp.code))
                }
                json.decodeFromString<HostUpdateApplyResponse>(raw)
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException.NetworkFailure(e.message ?: "Không thể kết nối tới PC")
        }
    }

    suspend fun gitStage(
        baseUrl: String,
        token: String,
        projectId: String,
        paths: List<String> = emptyList(),
    ): GitActionResponse {
        val enc = encSeg(projectId)
        return executeJson(
            baseUrl,
            "/api/projects/$enc/git/stage",
            "POST",
            token,
            json.encodeToString(GitStageRequest(paths)),
        ) { json.decodeFromString<GitActionResponse>(it) }
    }

    suspend fun gitCommit(
        baseUrl: String,
        token: String,
        projectId: String,
        message: String,
    ): GitActionResponse {
        val enc = encSeg(projectId)
        return executeJson(
            baseUrl,
            "/api/projects/$enc/git/commit",
            "POST",
            token,
            json.encodeToString(GitCommitRequest(message)),
        ) { json.decodeFromString<GitActionResponse>(it) }
    }

    suspend fun gitPull(baseUrl: String, token: String, projectId: String): GitActionResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/git/pull", "POST", token, "{}") {
            json.decodeFromString<GitActionResponse>(it)
        }
    }

    suspend fun gitPush(baseUrl: String, token: String, projectId: String): GitActionResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/git/push", "POST", token, "{}") {
            json.decodeFromString<GitActionResponse>(it)
        }
    }

    suspend fun getModels(baseUrl: String, token: String, provider: String? = null): ModelsResponse {
        val q = if (!provider.isNullOrBlank()) "?provider=${encSeg(provider)}" else ""
        return executeJson(baseUrl, "/api/models$q", "GET", token) {
            json.decodeFromString<ModelsResponse>(it)
        }
    }

    suspend fun getUsage(baseUrl: String, token: String, provider: String? = null): UsageResponse {
        val q = if (!provider.isNullOrBlank()) "?provider=${encSeg(provider)}" else ""
        return executeJson(baseUrl, "/api/usage$q", "GET", token) {
            json.decodeFromString<UsageResponse>(it)
        }
    }

    suspend fun getStatsInsights(baseUrl: String, token: String): CostInsightsResponse =
        executeJson(baseUrl, "/api/stats/insights", "GET", token) {
            json.decodeFromString<CostInsightsResponse>(it)
        }

    suspend fun getSessionBurnForecast(
        baseUrl: String,
        token: String,
        sessionId: String,
    ): BurnForecastDto {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc/burn-forecast", "GET", token) {
            json.decodeFromString<BurnForecastDto>(it)
        }
    }

    suspend fun triageStopSession(
        baseUrl: String,
        token: String,
        sessionId: String,
    ): TriageStopResponse {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc/triage-stop", "POST", token, "{}") {
            json.decodeFromString<TriageStopResponse>(it)
        }
    }

    suspend fun getConversations(
        baseUrl: String,
        token: String,
        refresh: Boolean = false,
        provider: String? = null,
    ): ConversationsResponse {
        val params = buildList {
            if (refresh) add("refresh=1")
            if (!provider.isNullOrBlank()) add("provider=${encSeg(provider)}")
        }
        val q = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        return executeJson(baseUrl, "/api/conversations$q", "GET", token) {
            json.decodeFromString<ConversationsResponse>(it)
        }
    }

    suspend fun openConversation(
        baseUrl: String,
        token: String,
        conversationId: String,
    ): OpenConversationResponse {
        val enc = encSeg(conversationId)
        return executeJson(baseUrl, "/api/conversations/$enc/open", "POST", token, "{}") {
            json.decodeFromString<OpenConversationResponse>(it)
        }
    }

    suspend fun getSessions(baseUrl: String, token: String): SessionsResponse =
        executeJson(baseUrl, "/api/sessions", "GET", token) {
            json.decodeFromString<SessionsResponse>(it)
        }

    suspend fun createSession(
        baseUrl: String,
        token: String,
        projectId: String,
        model: String? = null,
        mode: String? = null,
        provider: String? = null,
        reasoningEffort: String? = null,
        useWorktree: Boolean = false,
        carryChanges: Boolean = false,
    ): CreateSessionResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(
                CreateSessionRequest(
                    project_id = projectId,
                    model = model,
                    mode = mode,
                    provider = provider,
                    reasoning_effort = reasoningEffort,
                    use_worktree = useWorktree,
                    carry_changes = carryChanges,
                )
            ),
        ) { json.decodeFromString<CreateSessionResponse>(it) }

    suspend fun getSessionDiff(
        baseUrl: String,
        token: String,
        sessionId: String,
        file: String? = null,
    ): ProjectDiffResponse {
        val enc = encSeg(sessionId)
        val q = if (!file.isNullOrBlank()) "?file=${encSeg(file)}" else ""
        return executeJson(baseUrl, "/api/sessions/$enc/diff$q", "GET", token) {
            json.decodeFromString<ProjectDiffResponse>(it)
        }
    }

    suspend fun getWorktreeFacts(
        baseUrl: String,
        token: String,
        sessionId: String,
    ): WorktreeFactsResponse {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc/worktree/facts", "GET", token) {
            json.decodeFromString<WorktreeFactsResponse>(it)
        }
    }

    suspend fun carrySessionToWorktree(
        baseUrl: String,
        token: String,
        sessionId: String,
    ): WorktreeCarryResponse {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc/worktree/carry", "POST", token, "{}") {
            json.decodeFromString<WorktreeCarryResponse>(it)
        }
    }

    suspend fun sendAside(
        baseUrl: String,
        token: String,
        sessionId: String,
        req: AsideQueryRequest,
    ): AsideQueryResponse {
        val enc = encSeg(sessionId)
        return executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions/$enc/aside",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(req),
        ) { json.decodeFromString<AsideQueryResponse>(it) }
    }

    suspend fun listAsides(
        baseUrl: String,
        token: String,
        sessionId: String,
    ): AsidesListResponse {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc/asides", "GET", token) {
            json.decodeFromString<AsidesListResponse>(it)
        }
    }

    suspend fun steerSession(
        baseUrl: String,
        token: String,
        sessionId: String,
        req: SteerRequest,
    ): SteerResponse {
        val enc = encSeg(sessionId)
        return executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions/$enc/steer",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(req),
        ) { json.decodeFromString<SteerResponse>(it) }
    }

    suspend fun forkSession(
        baseUrl: String,
        token: String,
        sessionId: String,
        req: ForkSessionRequest,
    ): ForkSessionResponse {
        val enc = encSeg(sessionId)
        return executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions/$enc/fork",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(req),
        ) { json.decodeFromString<ForkSessionResponse>(it) }
    }

    suspend fun reconcileSession(
        baseUrl: String,
        token: String,
        sessionId: String,
    ): ReconcileSnapshotDto {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc/reconcile", "GET", token) {
            json.decodeFromString<ReconcileSnapshotDto>(it)
        }
    }

    suspend fun getProjectTimeline(
        baseUrl: String,
        token: String,
        projectId: String,
        sessionId: String? = null,
    ): TimelineListResponse {
        val enc = encSeg(projectId)
        val q = if (!sessionId.isNullOrBlank()) "?session_id=${encSeg(sessionId)}" else ""
        return executeJson(baseUrl, "/api/projects/$enc/timeline$q", "GET", token) {
            json.decodeFromString<TimelineListResponse>(it)
        }
    }

    suspend fun getProjectTimelineEntry(
        baseUrl: String,
        token: String,
        projectId: String,
        entryId: String,
    ): TimelineEntryDetailResponse {
        return executeJson(
            baseUrl,
            "/api/projects/${encSeg(projectId)}/timeline/${encSeg(entryId)}",
            "GET",
            token,
        ) { json.decodeFromString<TimelineEntryDetailResponse>(it) }
    }

    suspend fun previewSessionRewind(
        baseUrl: String,
        token: String,
        sessionId: String,
        req: RewindPreviewRequest,
    ): RewindPreviewDto {
        val enc = encSeg(sessionId)
        return executeJson(
            baseUrl,
            "/api/sessions/$enc/rewind/preview",
            "POST",
            token,
            json.encodeToString(req),
        ) { json.decodeFromString<RewindPreviewDto>(it) }
    }

    suspend fun executeSessionRewind(
        baseUrl: String,
        token: String,
        sessionId: String,
        req: RewindPreviewRequest,
    ): RewindExecuteResponse {
        val enc = encSeg(sessionId)
        return executeJson(
            baseUrl,
            "/api/sessions/$enc/rewind/execute",
            "POST",
            token,
            json.encodeToString(req),
        ) { json.decodeFromString<RewindExecuteResponse>(it) }
    }

    suspend fun getGitHunks(
        baseUrl: String,
        token: String,
        projectId: String,
    ): GitHunksResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/git/hunks", "GET", token) {
            json.decodeFromString<GitHunksResponse>(it)
        }
    }

    suspend fun partialHunkCommit(
        baseUrl: String,
        token: String,
        projectId: String,
        req: PartialCommitRequest,
    ): PartialCommitResponse {
        val enc = encSeg(projectId)
        return executeJson(
            baseUrl,
            "/api/projects/$enc/git/partial-commit",
            "POST",
            token,
            json.encodeToString(req),
        ) { json.decodeFromString<PartialCommitResponse>(it) }
    }

    suspend fun recoverGitPush(
        baseUrl: String,
        token: String,
        projectId: String,
        req: PushRecoverRequest,
    ): PushRecoverResponse {
        val enc = encSeg(projectId)
        return executeJson(
            baseUrl,
            "/api/projects/$enc/git/push-recover",
            "POST",
            token,
            json.encodeToString(req),
        ) { json.decodeFromString<PushRecoverResponse>(it) }
    }

    suspend fun startProjectReview(
        baseUrl: String,
        token: String,
        projectId: String,
        sessionId: String? = null,
    ): StartReviewResponse {
        val enc = encSeg(projectId)
        return executeJson(
            baseUrl,
            "/api/projects/$enc/review/start",
            "POST",
            token,
            json.encodeToString(StartReviewRequest(session_id = sessionId)),
        ) { json.decodeFromString<StartReviewResponse>(it) }
    }

    suspend fun mergeWorktree(
        baseUrl: String,
        token: String,
        sessionId: String,
        dryRun: Boolean = true,
        confirm: Boolean = false,
    ): WorktreeMergeResponse = withContext(Dispatchers.IO) {
        val enc = encSeg(sessionId)
        val bodyJson = json.encodeToString(WorktreeMergeRequest(dry_run = dryRun, confirm = confirm))
        val req = Request.Builder()
            .url("${cleanBase(baseUrl)}/api/sessions/$enc/worktree/merge")
            .header("Authorization", "Bearer $token")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()
        try {
            baseClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) throw ApiException.Unauthorized(parseError(raw, 401))
                if (resp.code == 429) throw ApiException.LockedOut(parseError(raw, 429))
                if (resp.code == 409) {
                    return@withContext runCatching {
                        json.decodeFromString<WorktreeMergeResponse>(raw)
                    }.getOrElse {
                        throw ApiException.HttpFailure(409, parseError(raw, 409))
                    }
                }
                if (!resp.isSuccessful) {
                    throw ApiException.HttpFailure(resp.code, parseError(raw, resp.code))
                }
                json.decodeFromString<WorktreeMergeResponse>(raw)
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException.NetworkFailure(e.message ?: "Không thể kết nối tới PC")
        }
    }

    suspend fun deleteWorktree(
        baseUrl: String,
        token: String,
        sessionId: String,
    ): WorktreeDeleteResponse {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc/worktree", "DELETE", token) {
            json.decodeFromString<WorktreeDeleteResponse>(it)
        }
    }

    suspend fun transcribeAudio(
        baseUrl: String,
        token: String,
        audioBase64: String,
        mimeType: String? = "audio/wav",
        language: String? = "auto",
    ): TranscribeResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/transcribe",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(TranscribeRequest(audioBase64, mimeType, language)),
        ) { json.decodeFromString<TranscribeResponse>(it) }

    suspend fun patchSession(
        baseUrl: String,
        token: String,
        sessionId: String,
        model: String? = null,
        mode: String? = null,
        reasoningEffort: String? = null,
    ): SessionSummaryDto {
        val enc = encSeg(sessionId)
        return executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions/$enc",
            method = "PATCH",
            token = token,
            bodyJson = json.encodeToString(PatchSessionRequest(model, mode, reasoningEffort)),
        ) { json.decodeFromString<SessionSummaryDto>(it) }
    }

    suspend fun handoffSession(
        baseUrl: String,
        token: String,
        sessionId: String,
        targetProvider: String,
        model: String? = null,
        mode: String? = null,
    ): HandoffSessionResponse {
        val enc = encSeg(sessionId)
        return executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions/$enc/handoff",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(HandoffSessionRequest(targetProvider, model, mode)),
        ) { json.decodeFromString<HandoffSessionResponse>(it) }
    }

    suspend fun getSessionHistory(
        baseUrl: String,
        token: String,
        sessionId: String,
    ): SessionHistoryResponse {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc/history", "GET", token) {
            json.decodeFromString<SessionHistoryResponse>(it)
        }
    }

    suspend fun getConversationMessages(
        baseUrl: String,
        token: String,
        convId: String,
        beforeSeq: Long? = null,
        afterSeq: Long? = null,
        limit: Int = 80,
    ): ConversationMessagesResponse {
        val enc = encSeg(convId)
        val params = buildList {
            beforeSeq?.let { add("before_seq=$it") }
            afterSeq?.let { add("after_seq=$it") }
            add("limit=${limit.coerceIn(1, 200)}")
        }
        val query = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        return executeJson(baseUrl, "/api/conversations/$enc/messages$query", "GET", token) {
            json.decodeFromString<ConversationMessagesResponse>(it)
        }
    }

    suspend fun trustProjectFromConversation(
        baseUrl: String,
        token: String,
        convId: String,
    ): SessionSummaryDto {
        val enc = encSeg(convId)
        return executeJson(baseUrl, "/api/projects/trust-from-conversation/$enc", "POST", token) {
            json.decodeFromString<SessionSummaryDto>(it)
        }
    }

    suspend fun continueConversationWithContext(
        baseUrl: String,
        token: String,
        convId: String,
    ): SessionSummaryDto {
        val enc = encSeg(convId)
        return executeJson(baseUrl, "/api/conversations/$enc/continue-context", "POST", token) {
            json.decodeFromString<SessionSummaryDto>(it)
        }
    }

    suspend fun deleteSession(baseUrl: String, token: String, sessionId: String): DeleteSessionResponse {
        val enc = encSeg(sessionId)
        return executeJson(baseUrl, "/api/sessions/$enc", "DELETE", token) {
            json.decodeFromString<DeleteSessionResponse>(it)
        }
    }

    suspend fun resolveApprovalRest(
        baseUrl: String,
        token: String,
        sessionId: String,
        requestId: String,
        decision: String,
    ): ApprovalDecisionResponse {
        val encSess = encSeg(sessionId)
        val encReq = encSeg(requestId)
        return executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions/$encSess/approvals/$encReq",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(ApprovalDecisionRequest(decision)),
        ) { json.decodeFromString<ApprovalDecisionResponse>(it) }
    }

    suspend fun setGamingMode(
        baseUrl: String,
        token: String,
        enabled: Boolean,
    ): GamingModeResponse = executeJson(
        baseUrl = baseUrl,
        path = "/api/gaming-mode",
        method = "POST",
        token = token,
        bodyJson = json.encodeToString(GamingModeRequest(enabled)),
    ) { json.decodeFromString<GamingModeResponse>(it) }

    suspend fun getGitBranches(
        baseUrl: String,
        token: String,
        projectId: String,
    ): GitBranchesResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/git/branches", "GET", token) {
            json.decodeFromString<GitBranchesResponse>(it)
        }
    }

    suspend fun gitCheckout(
        baseUrl: String,
        token: String,
        projectId: String,
        branch: String,
    ): GitCheckoutResponse {
        val enc = encSeg(projectId)
        return executeJson(
            baseUrl,
            "/api/projects/$enc/git/checkout",
            "POST",
            token,
            json.encodeToString(GitCheckoutRequest(branch)),
        ) { json.decodeFromString<GitCheckoutResponse>(it) }
    }

    suspend fun gitSuggestCommit(
        baseUrl: String,
        token: String,
        projectId: String,
    ): GitSuggestCommitResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/git/suggest-commit", "POST", token, "{}") {
            json.decodeFromString<GitSuggestCommitResponse>(it)
        }
    }

    suspend fun getProjectTasks(
        baseUrl: String,
        token: String,
        projectId: String,
    ): ProjectTasksResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/tasks", "GET", token) {
            json.decodeFromString<ProjectTasksResponse>(it)
        }
    }

    suspend fun runProjectTask(
        baseUrl: String,
        token: String,
        projectId: String,
        taskId: String,
    ): RunTaskResponse {
        val enc = encSeg(projectId)
        return executeJson(
            baseUrl,
            "/api/projects/$enc/tasks/run",
            "POST",
            token,
            json.encodeToString(RunTaskRequest(taskId)),
        ) { json.decodeFromString<RunTaskResponse>(it) }
    }

    fun openTaskStreamWebSocket(
        baseUrl: String,
        projectId: String,
        listener: WebSocketListener,
    ): WebSocket {
        val enc = encSeg(projectId)
        val clean = cleanBase(baseUrl)
        val wsBase = when {
            clean.startsWith("https://", ignoreCase = true) -> "wss://" + clean.substring(8)
            clean.startsWith("http://", ignoreCase = true) -> "ws://" + clean.substring(7)
            else -> "ws://$clean"
        }
        val streamClient = baseClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url("$wsBase/ws/projects/$enc/tasks/stream")
            .build()
        return streamClient.newWebSocket(req, listener)
    }

    // --- Stage 11 APIs: Smart Run, PowerShell OSC 133 Terminals, Schedules, Orchestration, 3-CLI Search & Proxy ---

    suspend fun getSmartRunContract(baseUrl: String, token: String, projectId: String): SmartRunContractResponse =
        executeJson(baseUrl, "/api/projects/${encSeg(projectId)}/smart-run/contract", "GET", token) {
            json.decodeFromString<SmartRunContractResponse>(it)
        }

    suspend fun listSmartRunRuns(baseUrl: String, token: String, projectId: String): SmartRunRunsResponse =
        executeJson(baseUrl, "/api/projects/${encSeg(projectId)}/smart-run/runs", "GET", token) {
            json.decodeFromString<SmartRunRunsResponse>(it)
        }

    suspend fun startSmartRun(baseUrl: String, token: String, projectId: String, stepId: String): SmartRunStartResponse =
        executeJson(
            baseUrl,
            "/api/projects/${encSeg(projectId)}/smart-run/start",
            "POST",
            token,
            json.encodeToString(SmartRunStartRequest(step_id = stepId)),
        ) { json.decodeFromString<SmartRunStartResponse>(it) }

    suspend fun sendSmartRunStdin(baseUrl: String, token: String, runId: String, input: String) {
        executeJson(
            baseUrl,
            "/api/smart-run/runs/${encSeg(runId)}/stdin",
            "POST",
            token,
            json.encodeToString(SmartRunStdinRequest(input = input)),
        ) {}
    }

    suspend fun stopSmartRun(baseUrl: String, token: String, runId: String): SmartRunStartResponse =
        executeJson(baseUrl, "/api/smart-run/runs/${encSeg(runId)}/stop", "POST", token, "{}") {
            json.decodeFromString<SmartRunStartResponse>(it)
        }

    suspend fun restartSmartRun(baseUrl: String, token: String, runId: String): SmartRunStartResponse =
        executeJson(baseUrl, "/api/smart-run/runs/${encSeg(runId)}/restart", "POST", token, "{}") {
            json.decodeFromString<SmartRunStartResponse>(it)
        }

    suspend fun getSmartRunOutput(baseUrl: String, token: String, runId: String): SmartRunOutputResponse =
        executeJson(baseUrl, "/api/smart-run/runs/${encSeg(runId)}/output", "GET", token) {
            json.decodeFromString<SmartRunOutputResponse>(it)
        }

    fun openSmartRunWebSocket(baseUrl: String, runId: String, listener: WebSocketListener): WebSocket {
        val enc = encSeg(runId)
        val clean = cleanBase(baseUrl)
        val wsBase = when {
            clean.startsWith("https://", ignoreCase = true) -> "wss://" + clean.substring(8)
            clean.startsWith("http://", ignoreCase = true) -> "ws://" + clean.substring(7)
            else -> "ws://$clean"
        }
        val streamClient = baseClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        return streamClient.newWebSocket(Request.Builder().url("$wsBase/ws/smart-run/runs/$enc").build(), listener)
    }

    suspend fun listTerminals(baseUrl: String, token: String, projectId: String): TerminalsListResponse =
        executeJson(baseUrl, "/api/projects/${encSeg(projectId)}/terminals", "GET", token) {
            json.decodeFromString<TerminalsListResponse>(it)
        }

    suspend fun openTerminal(baseUrl: String, token: String, projectId: String, title: String? = null): OpenTerminalResponse =
        executeJson(
            baseUrl,
            "/api/projects/${encSeg(projectId)}/terminals",
            "POST",
            token,
            json.encodeToString(OpenTerminalRequest(title = title)),
        ) { json.decodeFromString<OpenTerminalResponse>(it) }

    suspend fun getTerminalBuffer(baseUrl: String, token: String, terminalId: String, sinceSeq: Long = 0L): TerminalBufferResponse =
        executeJson(baseUrl, "/api/terminals/${encSeg(terminalId)}/buffer?since=$sinceSeq&strip_ansi=true", "GET", token) {
            json.decodeFromString<TerminalBufferResponse>(it)
        }

    suspend fun sendTerminalInput(baseUrl: String, token: String, terminalId: String, req: TerminalInputRequest) {
        executeJson(
            baseUrl,
            "/api/terminals/${encSeg(terminalId)}/input",
            "POST",
            token,
            json.encodeToString(req),
        ) {}
    }

    suspend fun closeTerminal(baseUrl: String, token: String, terminalId: String) {
        executeJson(baseUrl, "/api/terminals/${encSeg(terminalId)}", "DELETE", token) {}
    }

    fun openTerminalWebSocket(baseUrl: String, terminalId: String, listener: WebSocketListener): WebSocket {
        val enc = encSeg(terminalId)
        val clean = cleanBase(baseUrl)
        val wsBase = when {
            clean.startsWith("https://", ignoreCase = true) -> "wss://" + clean.substring(8)
            clean.startsWith("http://", ignoreCase = true) -> "ws://" + clean.substring(7)
            else -> "ws://$clean"
        }
        val streamClient = baseClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        return streamClient.newWebSocket(Request.Builder().url("$wsBase/ws/terminals/$enc").build(), listener)
    }

    suspend fun listSchedules(baseUrl: String, token: String): SchedulesListResponse =
        executeJson(baseUrl, "/api/schedules", "GET", token) {
            json.decodeFromString<SchedulesListResponse>(it)
        }

    suspend fun createSchedule(baseUrl: String, token: String, req: CreateScheduleRequest): ScheduleMutationResponse =
        executeJson(baseUrl, "/api/schedules", "POST", token, json.encodeToString(req)) {
            json.decodeFromString<ScheduleMutationResponse>(it)
        }

    suspend fun patchSchedule(baseUrl: String, token: String, id: String, req: PatchScheduleRequest): ScheduleMutationResponse =
        executeJson(baseUrl, "/api/schedules/${encSeg(id)}", "PATCH", token, json.encodeToString(req)) {
            json.decodeFromString<ScheduleMutationResponse>(it)
        }

    suspend fun deleteSchedule(baseUrl: String, token: String, id: String) {
        executeJson(baseUrl, "/api/schedules/${encSeg(id)}", "DELETE", token) {}
    }

    suspend fun runScheduleNow(baseUrl: String, token: String, id: String) {
        executeJson(baseUrl, "/api/schedules/${encSeg(id)}/run-now", "POST", token, "{}") {}
    }

    suspend fun clearEngineHold(baseUrl: String, token: String, provider: String) {
        executeJson(baseUrl, "/api/schedules/holds/${encSeg(provider)}", "DELETE", token) {}
    }

    suspend fun sendPeerMessage(baseUrl: String, token: String, fromSessionId: String, req: PeerMessageRequest) {
        executeJson(baseUrl, "/api/sessions/${encSeg(fromSessionId)}/message-peer", "POST", token, json.encodeToString(req)) {}
    }

    suspend fun startChildSession(baseUrl: String, token: String, parentSessionId: String, req: StartChildSessionRequest) {
        executeJson(baseUrl, "/api/sessions/${encSeg(parentSessionId)}/children", "POST", token, json.encodeToString(req)) {}
    }

    suspend fun searchConversations(
        baseUrl: String,
        token: String,
        query: String,
        provider: String? = null,
        limit: Int = 20,
        cancelKey: String = "android",
    ): SearchResponse {
        val provParam = if (!provider.isNullOrBlank()) "&provider=${encSeg(provider)}" else ""
        return executeJson(
            baseUrl,
            "/api/search?q=${encSeg(query)}&limit=$limit&cancel_key=${encSeg(cancelKey)}$provParam",
            "GET",
            token,
        ) { json.decodeFromString<SearchResponse>(it) }
    }

    suspend fun getProviderProxy(baseUrl: String, token: String): ProviderProxyResponse =
        executeJson(baseUrl, "/api/provider-proxy", "GET", token) {
            json.decodeFromString<ProviderProxyResponse>(it)
        }

    suspend fun configureProviderProxy(baseUrl: String, token: String, req: ConfigureProviderProxyRequest): ProviderProxyResponse =
        executeJson(baseUrl, "/api/provider-proxy", "POST", token, json.encodeToString(req)) {
            json.decodeFromString<ProviderProxyResponse>(it)
        }

    private suspend fun <T> executeJson(
        baseUrl: String,
        path: String,
        method: String,
        token: String?,
        bodyJson: String? = null,
        decoder: (String) -> T,
    ): T = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url("${cleanBase(baseUrl)}$path")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        when (method) {
            "POST" -> builder.post((bodyJson ?: "{}").toRequestBody(jsonMediaType))
            "PATCH" -> builder.patch((bodyJson ?: "{}").toRequestBody(jsonMediaType))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }

        try {
            baseClient.newCall(builder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    throw ApiException.Unauthorized(parseError(raw, 401))
                }
                if (resp.code == 429) {
                    throw ApiException.LockedOut(parseError(raw, 429))
                }
                if (!resp.isSuccessful) {
                    throw ApiException.HttpFailure(resp.code, parseError(raw, resp.code))
                }
                decoder(raw)
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException.NetworkFailure(e.message ?: "Không thể kết nối tới PC")
        }
    }

    suspend fun listArenas(baseUrl: String, token: String): ArenasListResponse =
        executeJson(baseUrl, "/api/arena", "GET", token) {
            json.decodeFromString<ArenasListResponse>(it)
        }

    suspend fun startArena(
        baseUrl: String,
        token: String,
        req: ArenaStartRequest,
    ): ArenaRunDto = executeJson(
        baseUrl,
        "/api/arena/start",
        "POST",
        token,
        json.encodeToString(ArenaStartRequest.serializer(), req),
    ) {
        json.decodeFromString<ArenaRunDto>(it)
    }

    suspend fun getArena(baseUrl: String, token: String, arenaId: String): ArenaRunDto =
        executeJson(baseUrl, "/api/arena/${encSeg(arenaId)}", "GET", token) {
            json.decodeFromString<ArenaRunDto>(it)
        }

    suspend fun pickArenaWinner(
        baseUrl: String,
        token: String,
        arenaId: String,
        winner: String,
        dryRun: Boolean = false,
    ): ArenaPickResponse = executeJson(
        baseUrl,
        "/api/arena/${encSeg(arenaId)}/pick",
        "POST",
        token,
        json.encodeToString(ArenaPickRequest.serializer(), ArenaPickRequest(winner, dryRun)),
    ) {
        json.decodeFromString<ArenaPickResponse>(it)
    }

    suspend fun deleteArena(baseUrl: String, token: String, arenaId: String): ArenaRunDto =
        executeJson(baseUrl, "/api/arena/${encSeg(arenaId)}", "DELETE", token) {
            json.decodeFromString<ArenaRunDto>(it)
        }

    private fun parseError(raw: String, code: Int): String {
        val decoded = runCatching { json.decodeFromString<ApiErrorResponse>(raw) }.getOrNull()
        return decoded?.error ?: decoded?.message ?: "HTTP $code"
    }

    private fun encSeg(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    private fun cleanBase(url: String): String = url.trim().trimEnd('/')
}
