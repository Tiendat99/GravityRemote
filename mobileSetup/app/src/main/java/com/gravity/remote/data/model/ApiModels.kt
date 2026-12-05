package com.gravity.remote.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class HealthResponse(
    val status: String = "",
    val protocol_version: Int = 1,
    val agent_version: String = "",
    val agy_version: String = "unknown",
    val host_name: String = "windows-pc",
    val port: Int = 8765,
    val active_sessions: Int = 0,
    val gaming_mode: Boolean = false,
    val gaming_mode_manual: Boolean = false,
    val mac_addresses: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
)

@Serializable
data class PairRequest(
    val pin: String,
    val device_name: String? = null,
)

@Serializable
data class PairResponse(
    val access_token: String,
    val expires_at: String = "",
)

@Serializable
data class PairedDeviceDto(
    val token_id: String,
    val device_name: String = "Mobile Device",
    val created_at: String = "",
    val last_used_at: String = "",
    val last_ip: String = "",
    val expires_at: String = "",
)

@Serializable
data class DevicesResponse(
    val devices: List<PairedDeviceDto> = emptyList(),
)

@Serializable
data class RevokeDeviceResponse(
    val revoked: Boolean = false,
)

@Serializable
data class ApiErrorResponse(
    val error: String? = null,
    val message: String? = null,
)

@Serializable
data class ProjectDto(
    val id: String,
    val name: String,
    val path: String,
    val git_branch: String? = null,
    val dirty: Boolean = false,
    val source: String = "root",
    val is_managed: Boolean = false,
    val pinned: Boolean = false,
    val default_model: String? = null,
    val default_mode: String? = null,
    val active_session_count: Int = 0,
    val conversation_count: Int = 0,
)

@Serializable
data class ProjectsResponse(
    val projects: List<ProjectDto> = emptyList(),
    val gaming_mode: Boolean = false,
)

@Serializable
data class DesktopProjectDto(
    val id: String,
    val name: String,
    val path: String,
    val conversation_count: Int = 0,
    val last_active_at: String = "",
    val is_managed: Boolean = false,
    val is_git: Boolean = false,
)

@Serializable
data class DesktopProjectsResponse(
    val desktop_projects: List<DesktopProjectDto> = emptyList(),
)

@Serializable
data class CreateProjectRequest(
    val path: String,
    val name: String? = null,
    val source: String = "custom",
    val default_model: String? = null,
    val default_mode: String? = null,
    val pinned: Boolean? = null,
    val create_if_missing: Boolean = false,
    val init_git: Boolean = false,
)

@Serializable
data class PatchProjectRequest(
    val name: String? = null,
    val path: String? = null,
    val default_model: String? = null,
    val default_mode: String? = null,
    val pinned: Boolean? = null,
)

@Serializable
data class ProjectMutationResponse(
    val project: ProjectDto,
)

@Serializable
data class DeleteProjectResponse(
    val removed: Boolean = false,
    val id: String = "",
)

@Serializable
data class DiffFileDto(
    val status: String,
    val path: String,
)

@Serializable
data class ProjectDiffResponse(
    val branch: String = "",
    val files: List<DiffFileDto> = emptyList(),
    val diff_text: String = "",
    val truncated: Boolean = false,
)

@Serializable
data class FileTreeEntryDto(
    val path: String,
    val name: String,
    val is_dir: Boolean = false,
    val size: Long = 0L,
)

@Serializable
data class ProjectTreeResponse(
    val files: List<FileTreeEntryDto> = emptyList(),
)

@Serializable
data class ProjectFileResponse(
    val path: String = "",
    val is_binary: Boolean = false,
    val truncated: Boolean = false,
    val size_bytes: Long = 0L,
    val content: String = "",
)

@Serializable
data class SkillDto(
    val name: String,
    val description: String = "",
    val source: String = "user",
)

@Serializable
data class McpServerDto(
    val name: String,
    val enabled: Boolean = true,
)

@Serializable
data class AcpCommandDto(
    val name: String,
    val description: String = "",
)

@Serializable
data class QuickCommandDto(
    val label: String,
    val prompt: String,
)

@Serializable
data class ProjectCapabilitiesResponse(
    val skills: List<SkillDto> = emptyList(),
    val mcp_servers: List<McpServerDto> = emptyList(),
    val has_agents_md: Boolean = false,
    val acp_commands: List<AcpCommandDto> = emptyList(),
    val quick_commands: List<QuickCommandDto> = emptyList(),
)

@Serializable
data class GitStageRequest(
    val paths: List<String> = emptyList(),
)

@Serializable
data class GitCommitRequest(
    val message: String,
)

@Serializable
data class GitActionResponse(
    val ok: Boolean = false,
    val message: String = "",
)

@Serializable
data class ModelInfoDto(
    val id: String,
    val name: String = "",
)

@Serializable
data class ModelsResponse(
    val models: List<ModelInfoDto> = emptyList(),
    val default_model: String = "",
)

@Serializable
data class UsageBucketDto(
    val name: String = "",
    val remaining_fraction: Double = 0.0,
    val disabled: Boolean = false,
    val reset_time: String? = null,
    val resetTime: String? = null,
    val token_limit: Long? = null,
    val tokens_remaining: Long? = null,
) {
    val effectiveResetTime: String? get() = reset_time ?: resetTime
}

@Serializable
data class UsageGroupDto(
    val name: String = "",
    val buckets: List<UsageBucketDto> = emptyList(),
)

@Serializable
data class UsageParsedDto(
    val groups: List<UsageGroupDto> = emptyList(),
)

@Serializable
data class UsageResponse(
    val cached_at: String = "",
    val parsed: UsageParsedDto? = null,
    val raw_text: String = "",
    val raw_json: JsonElement? = null,
)

@Serializable
data class SessionSummaryDto(
    val id: String,
    val project_id: String,
    val project_name: String = "",
    val model: String = "",
    val mode: String = "default",
    val status: String = "idle",
    val pending_approval: JsonObject? = null,
    val title: String = "",
    val updated_at: String = "",
    val acp_session_id: String? = null,
    val cwd: String = "",
    val source: String = "mobile",
    val app_data_dir: String = "",
    val context_used: Long? = null,
    val context_size: Long? = null,
)

@Serializable
data class SessionsResponse(
    val sessions: List<SessionSummaryDto> = emptyList(),
)

@Serializable
data class ConversationDto(
    val id: String,
    val acp_session_id: String? = null,
    val title: String = "",
    val project_id: String = "",
    val project_name: String = "",
    val cwd: String = "",
    val model: String = "",
    val mode: String = "default",
    val status: String = "dormant",
    val source: String = "pc",
    val app_data_dir: String = "",
    val updated_at: String = "",
    val in_allowed_roots: Boolean = true,
    val active_session_id: String? = null,
    val pending_approval: JsonObject? = null,
)

@Serializable
data class ConversationsResponse(
    val conversations: List<ConversationDto> = emptyList(),
    val gaming_mode: Boolean = false,
)

@Serializable
data class OpenConversationResponse(
    val session_id: String,
    val project_id: String,
    val project_name: String = "",
    val model: String = "",
    val mode: String = "default",
    val title: String = "",
    val status: String = "initializing",
    val acp_session_id: String? = null,
    val app_data_dir: String = "",
)

@Serializable
data class CreateSessionRequest(
    val project_id: String,
    val model: String? = null,
    val mode: String? = null,
)

@Serializable
data class CreateSessionResponse(
    val session_id: String,
    val project_id: String,
    val model: String = "",
    val mode: String = "default",
    val title: String = "",
    val status: String = "initializing",
)

@Serializable
data class PatchSessionRequest(
    val model: String? = null,
    val mode: String? = null,
)

@Serializable
data class SessionHistoryResponse(
    val events: List<JsonObject> = emptyList(),
)

@Serializable
data class DeleteSessionResponse(
    val closed: Boolean = false,
)

@Serializable
data class ApprovalDecisionRequest(
    val decision: String,
)

@Serializable
data class ApprovalDecisionResponse(
    val resolved: Boolean = false,
    val session_id: String = "",
    val request_id: String = "",
    val decision: String = "",
)

@Serializable
data class GamingModeRequest(
    val enabled: Boolean,
)

@Serializable
data class GamingModeResponse(
    val gaming_mode: Boolean = false,
    val gaming_mode_manual: Boolean = false,
    val gaming_mode_auto: Boolean = true,
)

@Serializable
data class GitBranchesResponse(
    val current: String = "",
    val branches: List<String> = emptyList(),
)

@Serializable
data class GitCheckoutRequest(
    val branch: String,
)

@Serializable
data class GitCheckoutResponse(
    val output: String = "",
    val branch: String = "",
)

@Serializable
data class GitSuggestCommitResponse(
    val message: String = "",
)

@Serializable
data class ProjectTaskDto(
    val id: String,
    val label: String,
    val command: String = "",
)

@Serializable
data class ProjectTasksResponse(
    val tasks: List<ProjectTaskDto> = emptyList(),
)

@Serializable
data class RunTaskRequest(
    val task_id: String,
)

@Serializable
data class RunTaskResponse(
    val task_id: String = "",
    val exit_code: Int = -1,
    val success: Boolean = false,
    val timed_out: Boolean = false,
    val duration_ms: Long = 0L,
    val output: String = "",
)
