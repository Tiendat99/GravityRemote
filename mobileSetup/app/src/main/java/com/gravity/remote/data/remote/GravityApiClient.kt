package com.gravity.remote.data.remote

import android.os.Build
import com.gravity.remote.data.model.ApiErrorResponse
import com.gravity.remote.data.model.ApprovalDecisionRequest
import com.gravity.remote.data.model.ApprovalDecisionResponse
import com.gravity.remote.data.model.ConversationsResponse
import com.gravity.remote.data.model.CreateProjectRequest
import com.gravity.remote.data.model.CreateSessionRequest
import com.gravity.remote.data.model.CreateSessionResponse
import com.gravity.remote.data.model.DeleteProjectResponse
import com.gravity.remote.data.model.DeleteSessionResponse
import com.gravity.remote.data.model.DesktopProjectsResponse
import com.gravity.remote.data.model.DevicesResponse
import com.gravity.remote.data.model.GamingModeRequest
import com.gravity.remote.data.model.GamingModeResponse
import com.gravity.remote.data.model.GitActionResponse
import com.gravity.remote.data.model.GitBranchesResponse
import com.gravity.remote.data.model.GitCheckoutRequest
import com.gravity.remote.data.model.GitCheckoutResponse
import com.gravity.remote.data.model.GitCommitRequest
import com.gravity.remote.data.model.GitStageRequest
import com.gravity.remote.data.model.GitSuggestCommitResponse
import com.gravity.remote.data.model.HealthResponse
import com.gravity.remote.data.model.ModelsResponse
import com.gravity.remote.data.model.OpenConversationResponse
import com.gravity.remote.data.model.PairRequest
import com.gravity.remote.data.model.PairResponse
import com.gravity.remote.data.model.PatchProjectRequest
import com.gravity.remote.data.model.PatchSessionRequest
import com.gravity.remote.data.model.ProjectCapabilitiesResponse
import com.gravity.remote.data.model.ProjectDiffResponse
import com.gravity.remote.data.model.ProjectFileResponse
import com.gravity.remote.data.model.ProjectMutationResponse
import com.gravity.remote.data.model.ProjectTasksResponse
import com.gravity.remote.data.model.ProjectTreeResponse
import com.gravity.remote.data.model.ProjectsResponse
import com.gravity.remote.data.model.RevokeDeviceResponse
import com.gravity.remote.data.model.RunTaskRequest
import com.gravity.remote.data.model.RunTaskResponse
import com.gravity.remote.data.model.SessionHistoryResponse
import com.gravity.remote.data.model.SessionSummaryDto
import com.gravity.remote.data.model.SessionsResponse
import com.gravity.remote.data.model.UsageResponse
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
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build(),
) {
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
    ): ProjectCapabilitiesResponse {
        val enc = encSeg(projectId)
        return executeJson(baseUrl, "/api/projects/$enc/capabilities", "GET", token) {
            json.decodeFromString<ProjectCapabilitiesResponse>(it)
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

    suspend fun getModels(baseUrl: String, token: String): ModelsResponse =
        executeJson(baseUrl, "/api/models", "GET", token) {
            json.decodeFromString<ModelsResponse>(it)
        }

    suspend fun getUsage(baseUrl: String, token: String): UsageResponse =
        executeJson(baseUrl, "/api/usage", "GET", token) {
            json.decodeFromString<UsageResponse>(it)
        }

    suspend fun getConversations(
        baseUrl: String,
        token: String,
        refresh: Boolean = false,
    ): ConversationsResponse {
        val q = if (refresh) "?refresh=1" else ""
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
    ): CreateSessionResponse =
        executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions",
            method = "POST",
            token = token,
            bodyJson = json.encodeToString(CreateSessionRequest(projectId, model, mode)),
        ) { json.decodeFromString<CreateSessionResponse>(it) }

    suspend fun patchSession(
        baseUrl: String,
        token: String,
        sessionId: String,
        model: String? = null,
        mode: String? = null,
    ): SessionSummaryDto {
        val enc = encSeg(sessionId)
        return executeJson(
            baseUrl = baseUrl,
            path = "/api/sessions/$enc",
            method = "PATCH",
            token = token,
            bodyJson = json.encodeToString(PatchSessionRequest(model, mode)),
        ) { json.decodeFromString<SessionSummaryDto>(it) }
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

    private fun parseError(raw: String, code: Int): String {
        val decoded = runCatching { json.decodeFromString<ApiErrorResponse>(raw) }.getOrNull()
        return decoded?.error ?: decoded?.message ?: "HTTP $code"
    }

    private fun encSeg(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    private fun cleanBase(url: String): String = url.trim().trimEnd('/')
}
