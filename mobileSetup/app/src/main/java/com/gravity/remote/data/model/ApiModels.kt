package com.gravity.remote.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class ProviderCapabilitiesDto(
    val streaming_thoughts: Boolean = false,
    val interactive_approval: Boolean = false,
    val interactive_choice: Boolean = false,
    val multimodal_images: Boolean = false,
    val live_model_switch: Boolean = false,
    val live_mode_switch: Boolean = false,
    val reasoning_effort: Boolean = false,
    val local_history_zero_spawn: Boolean = false,
    val inline_diff: Boolean = false,
    val modes: List<String> = emptyList(),
    val efforts: List<String> = emptyList(),
    val steer_lands: Boolean = false,
    val steer_withdrawable: Boolean = false,
    val asides: Boolean = false,
    val rewind: Boolean = false,
    val fork: Boolean = false,
    val carry_to: Boolean = false,
    val limits: Boolean = false,
    val schedules: Boolean = false,
    val idle_compact: Boolean = false,
    val in_app_mcp: Boolean = false,
)

@Serializable
data class ProviderStatusDto(
    val id: String = "antigravity",
    val display_name: String = "Antigravity",
    val enabled: Boolean = true,
    val installed: Boolean = false,
    val executable: String? = null,
    val version: String? = null,
    val min_supported_version: String = "",
    val version_ok: Boolean = true,
    val auth_state: String = "unknown",
    val auth_kind: String = "none",
    val auth_detail: String = "",
    val capabilities: ProviderCapabilitiesDto = ProviderCapabilitiesDto(),
    val last_checked_at: String = "",
    val error: String? = null,
)

@Serializable
data class ProvidersListResponse(
    val default_provider: String = "antigravity",
    val effective_default_provider: String? = null,
    val providers: List<ProviderStatusDto> = emptyList(),
    val gaming_mode: Boolean = false,
)

@Serializable
data class RefreshProviderResponse(
    val provider: ProviderStatusDto = ProviderStatusDto(),
    val providers: List<ProviderStatusDto> = emptyList(),
    val sync_version: Long = 0L,
)

@Serializable
data class HealthResponse(
    val status: String = "",
    val protocol_version: Int = 1,
    val agent_version: String = "",
    val agy_version: String = "unknown",
    val host_name: String = "windows-pc",
    val port: Int = 8765,
    val active_sessions: Int = 0,
    val running_sessions_count: Int = 0,
    val last_activity_at: String? = null,
    val default_provider: String = "antigravity",
    val effective_default_provider: String? = null,
    val providers: List<ProviderStatusDto> = emptyList(),
    val gaming_mode: Boolean = false,
    val gaming_mode_manual: Boolean = false,
    val focus_mode: Boolean = false,
    val black_overlay_active: Boolean = false,
    val focus_started_at: String? = null,
    val power_warnings: List<String> = emptyList(),
    val host_update_status: String = "idle",
    val pc_fingerprint: String? = null,
    val mac_addresses: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
)

@Serializable
data class FocusModeRequest(
    val enabled: Boolean,
    val black_overlay: Boolean = false,
    val turn_off_display: Boolean = false,
)

@Serializable
data class FocusOverlayRequest(
    val enabled: Boolean,
)

@Serializable
data class FocusModeResponse(
    val focus_mode: Boolean = false,
    val black_overlay_active: Boolean = false,
    val started_at: String? = null,
    val gaming_mode: Boolean = false,
    val overlay_supported: Boolean = true,
    val display_off_supported: Boolean = true,
    val power_warnings: List<String> = emptyList(),
)

@Serializable
data class FocusDisplayOffResponse(
    val ok: Boolean = false,
    val focus_mode: Boolean = false,
    val black_overlay_active: Boolean = false,
    val display_off_supported: Boolean = true,
)

@Serializable
data class HostUpdateInfoResponse(
    val current_version: String = "",
    val latest_version: String = "",
    val update_available: Boolean = false,
    val release_name: String = "",
    val release_notes: String = "",
    val release_url: String = "",
    val published_at: String = "",
    val asset_name: String? = null,
    val asset_size: Long = 0L,
    val has_checksum: Boolean = false,
    val has_signature: Boolean = false,
    val state: String = "idle",
    val message: String = "",
    val error: String? = null,
    val running_sessions_count: Int = 0,
)

@Serializable
data class HostUpdateApplyRequest(
    val force: Boolean = false,
)

@Serializable
data class HostUpdateApplyResponse(
    val status: String = "",
    val target_version: String = "",
    val message: String = "",
    val error: String? = null,
    val requires_force: Boolean = false,
    val running_sessions_count: Int = 0,
)

@Serializable
data class PairRequest(
    val pin: String,
    val device_name: String? = null,
)

@Serializable
data class PairResponse(
    val access_token: String,
    val refresh_token: String? = null,
    val expires_at: String = "",
    val scopes: List<String> = emptyList(),
)

@Serializable
data class WsTicketResponse(
    val ticket: String = "",
    val expires_at: String = "",
    val ttl_seconds: Int = 30,
)

@Serializable
data class PairV2HelloRequest(
    val mobile_node_id: String,
    val proof: String,
    val device_name: String? = null,
)

@Serializable
data class PairV2HelloResponse(
    val status: String = "",
    val challenge_id: String = "",
    val sas: String = "",
    val error: String? = null,
)

@Serializable
data class PairV2PollResponse(
    val status: String = "",
    val sas: String = "",
    val access_token: String? = null,
    val refresh_token: String? = null,
    val expires_at: String? = null,
    val token_id: String? = null,
    val scopes: List<String> = emptyList(),
    val error: String? = null,
)

@Serializable
data class SecurityStatusResponse(
    val pc_node_id: String = "",
    val remote_enabled: Boolean = true,
    val allow_lan: Boolean = true,
    val relay_mode: String = "default",
    val custom_relay_url: String? = null,
    val remote_paused: Boolean = false,
    val active_remote_peers: Int = 0,
    val paired_devices: Int = 0,
)

@Serializable
data class ApproveMcpResponse(
    val approved: Boolean = false,
    val project_id: String = "",
    val sha256: String = "",
    val servers: List<String> = emptyList(),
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
    val default_provider: String? = null,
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
    val provider: String = "antigravity",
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
    val models_by_provider: Map<String, List<ModelInfoDto>> = emptyMap(),
    val default_model_by_provider: Map<String, String> = emptyMap(),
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
data class BurnForecastDto(
    val is_cold: Boolean = false,
    val reason: String? = null,
    val idle_minutes: Long = 0L,
    val estimated_cold_write_tokens: Long = 0L,
    val message_vi: String = "",
    val message_en: String = "",
)

@Serializable
data class ProviderQuotaBucketDto(
    val provider: String = "",
    val bucket: String = "",
    val plan_tier: String = "",
    val remaining_pct: Double = 100.0,
    val resets_at: String? = null,
    val resets_at_unix: Long? = null,
    val updated_at: String = "",
)

@Serializable
data class NearLimitAlertDto(
    val provider: String = "",
    val bucket: String = "",
    val plan_tier: String = "",
    val remaining_pct: Double = 0.0,
    val threshold_pct: Double = 0.0,
    val resets_at: String? = null,
    val resets_at_unix: Long = 0L,
    val message: String = "",
)

@Serializable
data class ProviderCostBreakdownDto(
    val provider: String = "",
    val warm_tokens: Long = 0L,
    val cold_tokens: Long = 0L,
    val output_tokens: Long = 0L,
    val warm_usd: Double = 0.0,
    val cold_usd: Double = 0.0,
    val output_usd: Double = 0.0,
)

@Serializable
data class CostInsightsResponse(
    val warm_usd: Double = 0.0,
    val cold_usd: Double = 0.0,
    val output_usd: Double = 0.0,
    val cache_hit_pct: Double = 0.0,
    val guardrails_saved_tokens: Long = 0L,
    val guardrails_saved_usd: Double = 0.0,
    val total_warm_tokens: Long = 0L,
    val total_cold_tokens: Long = 0L,
    val total_output_tokens: Long = 0L,
    val hourly_heatmap: List<Int> = emptyList(),
    val by_provider: List<ProviderCostBreakdownDto> = emptyList(),
    val updated_at: String = "",
)

@Serializable
data class TriageStopResponse(
    val stopped: Boolean = false,
    val session: SessionSummaryDto? = null,
)

@Serializable
data class UsageResponse(
    val cached_at: String = "",
    val parsed: UsageParsedDto? = null,
    val raw_text: String = "",
    val raw_json: JsonElement? = null,
    val by_provider: Map<String, JsonElement> = emptyMap(),
    val buckets: List<ProviderQuotaBucketDto> = emptyList(),
    val history_8d: List<ProviderQuotaBucketDto> = emptyList(),
    val near_limit: List<NearLimitAlertDto> = emptyList(),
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
    val provider: String = "antigravity",
    val provider_session_id: String? = null,
    val reasoning_effort: String? = null,
    val worktree_path: String? = null,
    val worktree_branch: String? = null,
    val worktree_repo_root: String? = null,
    val worktree_owner_session_id: String? = null,
    val worktree_created_at: String? = null,
    val burn_forecast: BurnForecastDto? = null,
    val canonical_id: String? = null,
    val access_mode: String = "ready",
    val resume_capable: Boolean = true,
    val resume_error: String? = null,
    val sync_revision: Long = 0L,
    val total_events: Int = 0,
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
    val provider: String = "antigravity",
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
    val provider: String = "antigravity",
    val provider_session_id: String? = null,
    val canonical_id: String? = null,
    val access_mode: String = "ready",
    val resume_capable: Boolean = true,
    val resume_error: String? = null,
    val sync_revision: Long = 0L,
    val total_events: Int = 0,
)

@Serializable
data class ConversationMessagesResponse(
    val canonical_id: String = "",
    val sync_revision: Long = 0L,
    val access_mode: String = "ready",
    val resume_capable: Boolean = true,
    val resume_error: String? = null,
    val total_events: Int = 0,
    val has_more: Boolean = false,
    val oldest_seq: Long? = null,
    val newest_seq: Long? = null,
    val events: List<JsonObject> = emptyList(),
)

@Serializable
data class CreateSessionRequest(
    val project_id: String,
    val model: String? = null,
    val mode: String? = null,
    val provider: String? = null,
    val reasoning_effort: String? = null,
    val use_worktree: Boolean = false,
    val carry_changes: Boolean = false,
    val worktree_from_session_id: String? = null,
)

@Serializable
data class CreateSessionResponse(
    val session_id: String,
    val project_id: String,
    val model: String = "",
    val mode: String = "default",
    val title: String = "",
    val status: String = "initializing",
    val provider: String = "antigravity",
    val reasoning_effort: String? = null,
    val cwd: String = "",
    val worktree_path: String? = null,
    val worktree_branch: String? = null,
    val worktree_owner_session_id: String? = null,
    val seeded_files: List<String> = emptyList(),
    val carried_changes: Boolean = false,
)

@Serializable
data class PatchSessionRequest(
    val model: String? = null,
    val mode: String? = null,
    val reasoning_effort: String? = null,
)

@Serializable
data class HandoffSessionRequest(
    val target_provider: String,
    val model: String? = null,
    val mode: String? = null,
)

@Serializable
data class HandoffSessionResponse(
    val session_id: String,
    val source_session_id: String = "",
    val project_id: String = "",
    val project_name: String = "",
    val provider: String = "antigravity",
    val model: String = "",
    val mode: String = "default",
    val title: String = "",
    val status: String = "initializing",
    val handoff_context_bytes: Int = 0,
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
    val was_clamped: Boolean = false,
    val clamp_reason: String? = null,
    val command_prefix: String? = null,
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

@Serializable
data class PushVapidKeyResponse(
    val public_key: String = "",
    val pc_fingerprint: String = "",
    val enabled: Boolean = true,
)

@Serializable
data class PushSubscriptionRequest(
    val channel: String,
    val endpoint: String,
    val p256dh: String? = null,
    val auth: String? = null,
    val auth_token: String? = null,
    val device_name: String? = null,
)

@Serializable
data class PushSubscriptionViewDto(
    val id: String = "",
    val channel: String = "",
    val endpoint_preview: String = "",
    val device_name: String = "",
    val created_at: String = "",
)

@Serializable
data class PushSubscriptionsListResponse(
    val subscriptions: List<PushSubscriptionViewDto> = emptyList(),
    val pc_fingerprint: String = "",
)

@Serializable
data class PushRegisterResponse(
    val subscription: PushSubscriptionViewDto = PushSubscriptionViewDto(),
    val pc_fingerprint: String = "",
)

@Serializable
data class PushTestResponse(
    val attempted: Int = 0,
    val delivered: Int = 0,
    val pruned: Int = 0,
    val errors: List<String> = emptyList(),
)

@Serializable
data class WorktreeFactsResponse(
    val worktree_path: String = "",
    val branch: String = "",
    val repo_root: String = "",
    val uncommitted_files: Int = 0,
    val untracked_files: Int = 0,
    val branch_only_commits: Int = 0,
    val active_sessions: Int = 0,
    val age_days: Long = 0L,
    val stale_warning_gt_7d: Boolean = false,
    val exists: Boolean = false,
    val owner_session_id: String? = null,
)

@Serializable
data class WorktreeCarryResponse(
    val session_id: String,
    val project_id: String = "",
    val model: String = "",
    val mode: String = "default",
    val title: String = "",
    val status: String = "initializing",
    val provider: String = "antigravity",
    val cwd: String = "",
    val worktree_path: String? = null,
    val worktree_branch: String? = null,
    val worktree_owner_session_id: String? = null,
    val carried_changes: Boolean = false,
    val seeded_files: List<String> = emptyList(),
)

@Serializable
data class WorktreeMergeRequest(
    val dry_run: Boolean = true,
    val confirm: Boolean = false,
)

@Serializable
data class WorktreeMergeResponse(
    val dry_run: Boolean = true,
    val has_conflicts: Boolean = false,
    val conflict_files: List<String> = emptyList(),
    val commits_to_merge: Int = 0,
    val commit_subjects: List<String> = emptyList(),
    val merged: Boolean = false,
    val message: String = "",
)

@Serializable
data class WorktreeDeleteResponse(
    val removed: Boolean = false,
    val handed_over_to: String? = null,
    val worktree_path: String = "",
    val branch: String = "",
    val message: String = "",
)

@Serializable
data class TranscribeRequest(
    val audio_base64: String,
    val mime_type: String? = null,
    val language: String? = null,
)

@Serializable
data class TranscribeResponse(
    val text: String = "",
    val engine: String = "",
    val language: String = "auto",
)

// ── Sprint 22 DTOs ──────────────────────────────────────────────────────────

@Serializable
data class WrapUpActionDto(
    val label: String = "",
    val prompt: String = "",
    val kind: String = "prompt",
)

@Serializable
data class WrapUpCardDto(
    val run_id: String = "",
    val summary: String = "",
    val question: String? = null,
    val actions: List<WrapUpActionDto> = emptyList(),
)

@Serializable
data class CodeReviewFindingDto(
    val id: String = "",
    val severity: String = "medium",
    val title: String = "",
    val file: String = "",
    val line_start: Int = 0,
    val line_end: Int = 0,
    val description: String = "",
    val suggested_fix: String = "",
    val is_fixed: Boolean = false,
)

@Serializable
data class CodeReviewSnapshotDto(
    val summary: String = "",
    val branch: String? = null,
    val base_branch: String = "main",
    val findings: List<CodeReviewFindingDto> = emptyList(),
    val findings_count: Int = 0,
    val created_at: String = "",
)

@Serializable
data class AsideEntryDto(
    val aside_id: String = "",
    val anchor_message_id: String? = null,
    val anchor_snippet: String? = null,
    val question: String = "",
    val answer: String = "",
    val decision_needed: String? = null,
    val simple_mode: Boolean = true,
    val read_only: Boolean = true,
    val created_at: String = "",
)

@Serializable
data class AsideQueryRequest(
    val anchor_message_id: String? = null,
    val anchor_snippet: String? = null,
    val question: String,
    val simple_mode: Boolean = true,
    val break_down: Boolean = false,
)

@Serializable
data class AsideQueryResponse(
    val aside: AsideEntryDto,
)

@Serializable
data class AsidesListResponse(
    val asides: List<AsideEntryDto> = emptyList(),
)

@Serializable
data class SteerEntryDto(
    val steer_id: String = "",
    val text: String = "",
    val mode: String = "next_stop",
    val status: String = "pending",
    val created_at: String = "",
)

@Serializable
data class QueuedPromptEntryDto(
    val queue_id: String = "",
    val text: String = "",
    val client_msg_id: String? = null,
)

@Serializable
data class SteerRequest(
    val action: String = "steer",
    val text: String? = null,
    val mode: String? = null,
    val steer_id: String? = null,
    val queue_id: String? = null,
    val direction: String? = null,
)

@Serializable
data class SteerResponse(
    val ok: Boolean = true,
    val steer: SteerEntryDto? = null,
    val paused: Boolean = false,
    val queue: List<QueuedPromptEntryDto> = emptyList(),
)

@Serializable
data class ForkSessionRequest(
    val turn_index: Int = 0,
    val target_provider: String? = null,
    val model: String? = null,
    val mode: String? = null,
    val use_worktree: Boolean = false,
)

@Serializable
data class ForkSessionResponse(
    val session_id: String = "",
    val source_session_id: String = "",
    val turn_index: Int = 0,
    val project_id: String = "",
    val provider: String = "",
    val model: String = "",
    val mode: String = "",
    val title: String = "",
    val status: String = "",
    val carry_bytes: Int = 0,
)

@Serializable
data class ReconcileSnapshotDto(
    val session_id: String = "",
    val epoch: Long = 1L,
    val seq: Long = 0L,
    val effective_status: String = "idle",
    val base_activity: String = "idle",
    val cancelled_gate_ids: List<String> = emptyList(),
    val plan_steps: List<PlanStepItem> = emptyList(),
    val queue: List<QueuedPromptEntryDto> = emptyList(),
    val queue_paused: Boolean = false,
    val steers: List<SteerEntryDto> = emptyList(),
    val asides_count: Int = 0,
    val code_review: CodeReviewSnapshotDto? = null,
)

// ── Sprint 23 DTOs ──────────────────────────────────────────────────────────

@Serializable
data class TimelineIndexEntryDto(
    val entry_id: String = "",
    val session_id: String = "",
    val turn_index: Int = 0,
    val timestamp_unix: Long = 0L,
    val provider: String = "",
    val summary: String = "",
    val gloss: String = "",
    val files: List<String> = emptyList(),
    val byte_offset: Long = 0L,
    val byte_len: Int = 0,
)

@Serializable
data class TimelineListResponse(
    val project_id: String = "",
    val entries: List<TimelineIndexEntryDto> = emptyList(),
)

@Serializable
data class TimelineEntryDetailDto(
    val entry_id: String = "",
    val project_id: String = "",
    val session_id: String = "",
    val turn_index: Int = 0,
    val timestamp_unix: Long = 0L,
    val provider: String = "",
    val summary: String = "",
    val gloss: String = "",
    val diff_preview: String = "",
)

@Serializable
data class TimelineEntryDetailResponse(
    val entry: TimelineEntryDetailDto,
)

@Serializable
data class RewindFileCheckDto(
    val path: String = "",
    val status: String = "",
    val recorded_sha256: String = "",
    val current_sha256: String? = null,
    val safe_to_restore: Boolean = true,
)

@Serializable
data class RewindPreviewRequest(
    val entry_id: String,
    val tier: Int = 1,
    val force_overwrite: Boolean = false,
    val project_id: String? = null,
)

@Serializable
data class RewindPreviewDto(
    val entry_id: String = "",
    val session_id: String = "",
    val turn_index: Int = 0,
    val tier: Int = 1,
    val has_provenance_conflict: Boolean = false,
    val blocked_files: List<RewindFileCheckDto> = emptyList(),
    val all_files: List<RewindFileCheckDto> = emptyList(),
    val summary: String = "",
)

@Serializable
data class RewindExecuteResponse(
    val entry_id: String = "",
    val session_id: String = "",
    val turn_index: Int = 0,
    val tier: Int = 1,
    val restored_files: List<String> = emptyList(),
    val conversation_rewound: Boolean = true,
    val message: String = "",
)

@Serializable
data class DiffHunkDto(
    val hunk_id: String = "",
    val file: String = "",
    val header: String = "",
    val old_start: Int = 0,
    val old_count: Int = 0,
    val new_start: Int = 0,
    val new_count: Int = 0,
    val lines: List<String> = emptyList(),
)

@Serializable
data class GitHunksResponse(
    val project_id: String = "",
    val hunks: List<DiffHunkDto> = emptyList(),
)

@Serializable
data class PartialCommitRequest(
    val hunk_ids: List<String>,
    val message: String,
    val ignore_warnings: Boolean = false,
)

@Serializable
data class PartialCommitResponse(
    val commit_oid: String = "",
    val committed_hunks: Int = 0,
    val warnings: List<String> = emptyList(),
    val message: String = "",
)

@Serializable
data class PushDiagnosisDto(
    val kind: String = "",
    val summary: String = "",
    val recommended_action: String = "",
    val actions: List<String> = emptyList(),
    val raw_error: String = "",
)

@Serializable
data class PushRecoverRequest(
    val action: String,
    val remote: String? = null,
)

@Serializable
data class PushRecoverResponse(
    val ok: Boolean = false,
    val action: String = "",
    val output: String = "",
    val diagnosis: PushDiagnosisDto? = null,
)

@Serializable
data class StartReviewRequest(
    val session_id: String? = null,
    val base_branch: String? = null,
)

@Serializable
data class StartReviewResponse(
    val ok: Boolean = true,
    val review: CodeReviewSnapshotDto = CodeReviewSnapshotDto(),
)

// --- Stage 11 (Sprint 24-25 · v2.4.0 · EC-92..EC-98) ---

@Serializable
data class SmartRunStepDto(
    val id: String = "",
    val label: String = "",
    val kind: String = "task",
    val command: String = "",
    val program: String = "",
    val args: List<String> = emptyList(),
    val cwd_rel: String = "",
    val stop_command: String? = null,
    val risk_tags: List<String> = emptyList(),
    val source: String = "",
)

@Serializable
data class SmartRunContractResponse(
    val project_dir: String = "",
    val package_manager: String? = null,
    val steps: List<SmartRunStepDto> = emptyList(),
    val fingerprint_notes: List<String> = emptyList(),
)

@Serializable
data class QuickReplyOptionDto(
    val label: String = "",
    val input: String = "",
)

@Serializable
data class InteractiveStdinPromptDto(
    val prompt_line: String = "",
    val quick_replies: List<QuickReplyOptionDto> = emptyList(),
    val masked: Boolean = false,
)

@Serializable
data class FailureDiagnosisDto(
    val exit_code: Int = 1,
    val cache_key: String = "",
    val cached: Boolean = false,
    val summary: String = "",
    val likely_cause: String = "",
    val suggested_fix: String = "",
    val chat_prompt_draft: String = "",
)

@Serializable
data class SmartRunStatusDto(
    val run_id: String = "",
    val project_id: String = "",
    val step_id: String = "",
    val label: String = "",
    val kind: String = "task",
    val command: String = "",
    val state: String = "starting",
    val service_url: String? = null,
    val exit_code: Int? = null,
    val stdin_prompt: InteractiveStdinPromptDto? = null,
    val diagnosis: FailureDiagnosisDto? = null,
    val risk_tags: List<String> = emptyList(),
    val output_bytes: Long = 0L,
    val duration_ms: Long = 0L,
)

@Serializable
data class SmartRunStartRequest(
    val step_id: String? = null,
)

@Serializable
data class SmartRunStartResponse(
    val run: SmartRunStatusDto = SmartRunStatusDto(),
)

@Serializable
data class SmartRunRunsResponse(
    val runs: List<SmartRunStatusDto> = emptyList(),
)

@Serializable
data class SmartRunStdinRequest(
    val input: String,
)

@Serializable
data class SmartRunOutputResponse(
    val run_id: String = "",
    val step_id: String = "",
    val state: String = "",
    val exit_code: Int? = null,
    val service_url: String? = null,
    val truncated: Boolean = false,
    val output: String = "",
    val diagnosis: FailureDiagnosisDto? = null,
)

@Serializable
data class TerminalSummaryDto(
    val id: String = "",
    val project_id: String = "",
    val cwd: String = "",
    val title: String = "",
    val shell: String = "powershell-osc133",
    val prompt_state: String = "starting",
    val last_exit_code: Int? = null,
    val backpressure_paused: Boolean = false,
    val unacked_bytes: Long = 0L,
    val backlog_bytes: Long = 0L,
    val latest_seq: Long = 0L,
    val alive: Boolean = true,
    val pid: Long = 0L,
)

@Serializable
data class TerminalsListResponse(
    val terminals: List<TerminalSummaryDto> = emptyList(),
)

@Serializable
data class OpenTerminalRequest(
    val title: String? = null,
    val cols: Int = 120,
    val rows: Int = 32,
)

@Serializable
data class OpenTerminalResponse(
    val terminal: TerminalSummaryDto = TerminalSummaryDto(),
)

@Serializable
data class TerminalBufferResponse(
    val latest_seq: Long = 0L,
    val output: String = "",
    val terminal: TerminalSummaryDto = TerminalSummaryDto(),
)

@Serializable
data class TerminalInputRequest(
    val data: String? = null,
    val command: String? = null,
    val ack_chars: Int? = null,
    val ack_seq: Long? = null,
)

@Serializable
data class ScheduleTriggerDto(
    val kind: String = "every",
    val expression: String? = null,
    val minutes: Long? = null,
    val run_at: String? = null,
    val session_id: String? = null,
    val interval_minutes: Long? = null,
    val expires_at: String? = null,
)

@Serializable
data class ScheduleRunRecordDto(
    val run_id: String = "",
    val ran_at: String = "",
    val session_id: String? = null,
    val status: String = "",
    val summary: String = "",
    val worktree_cleaned: Boolean = false,
)

@Serializable
data class ScheduledTaskDto(
    val id: String = "",
    val name: String = "",
    val project_id: String = "",
    val prompt: String = "",
    val trigger: ScheduleTriggerDto = ScheduleTriggerDto(),
    val provider: String? = null,
    val model: String? = null,
    val mode: String = "default",
    val use_worktree: Boolean = false,
    val enabled: Boolean = true,
    val created_by_ai: Boolean = false,
    val pending_confirmation: Boolean = false,
    val last_run_at: String? = null,
    val last_status: String? = null,
    val last_error: String? = null,
    val run_history: List<ScheduleRunRecordDto> = emptyList(),
)

@Serializable
data class EngineHoldDto(
    val provider: String = "",
    val reason: String = "",
    val resets_at: String? = null,
    val recorded_at: String = "",
)

@Serializable
data class SchedulesListResponse(
    val schedules: List<ScheduledTaskDto> = emptyList(),
    val holds: List<EngineHoldDto> = emptyList(),
)

@Serializable
data class CreateScheduleRequest(
    val name: String,
    val project_id: String,
    val prompt: String,
    val trigger_kind: String,
    val expression: String? = null,
    val minutes: Long? = null,
    val run_at: String? = null,
    val session_id: String? = null,
    val provider: String? = null,
    val mode: String = "default",
    val use_worktree: Boolean = false,
)

@Serializable
data class ScheduleMutationResponse(
    val schedule: ScheduledTaskDto? = null,
)

@Serializable
data class PatchScheduleRequest(
    val enabled: Boolean? = null,
    val confirm: Boolean? = null,
)

@Serializable
data class PeerMessageRequest(
    val to_session_id: String,
    val message: String,
    val confirmed_by_user: Boolean = false,
)

@Serializable
data class StartChildSessionRequest(
    val provider: String? = null,
    val model: String? = null,
    val prompt: String = "",
    val parallel_count: Int = 1,
)

@Serializable
data class SearchHitDto(
    val session_id: String = "",
    val provider: String = "antigravity",
    val title: String = "",
    val project_path: String = "",
    val updated_at: String = "",
    val snippet: String = "",
    val match_count: Int = 0,
    val path: String = "",
)

@Serializable
data class SearchResponse(
    val query: String = "",
    val hits: List<SearchHitDto> = emptyList(),
    val files_scanned: Int = 0,
    val prefilter_skipped: Int = 0,
    val delta_reads: Int = 0,
    val cache_hits: Int = 0,
    val cancelled: Boolean = false,
    val duration_ms: Long = 0L,
)

@Serializable
data class ProviderProxyStatusDto(
    val enabled: Boolean = false,
    val listening_url: String? = null,
    val upstream_url: String = "http://127.0.0.1:11434/v1",
    val model_override: String? = null,
    val allow_insecure_http_remote: Boolean = false,
    val has_api_key: Boolean = false,
    val masked_api_key: String? = null,
)

@Serializable
data class ProviderProxyResponse(
    val proxy: ProviderProxyStatusDto = ProviderProxyStatusDto(),
)

@Serializable
data class ConfigureProviderProxyRequest(
    val enabled: Boolean,
    val upstream_url: String,
    val model_override: String? = null,
    val api_key: String? = null,
    val allow_insecure_http_remote: Boolean = false,
)

@Serializable
data class ArenaContenderDto(
    val provider: String = "",
    val display_name: String = "",
    val session_id: String = "",
    val worktree_path: String? = null,
    val branch: String? = null,
    val status: String = "running",
    val elapsed_ms: Long = 0L,
    val files_changed: Int = 0,
    val insertions: Int = 0,
    val deletions: Int = 0,
    val merge_clean: Boolean? = null,
    val error: String? = null,
)

@Serializable
data class ArenaRunDto(
    val id: String = "",
    val project_id: String = "",
    val project_name: String = "",
    val prompt: String = "",
    val status: String = "running",
    val created_at_ms: Long = 0L,
    val winner_session_id: String? = null,
    val winner_provider: String? = null,
    val contenders: List<ArenaContenderDto> = emptyList(),
)

@Serializable
data class ArenasListResponse(
    val arenas: List<ArenaRunDto> = emptyList(),
)

@Serializable
data class ArenaStartRequest(
    val project_id: String,
    val prompt: String,
    val providers: List<String> = emptyList(),
    val carry_changes: Boolean = false,
)

@Serializable
data class ArenaPickRequest(
    val winner: String,
    val dry_run: Boolean = false,
)

@Serializable
data class ArenaPickResponse(
    val arena_id: String = "",
    val winner_session_id: String = "",
    val winner_provider: String = "",
    val merged: Boolean = false,
    val has_conflicts: Boolean = false,
    val conflict_files: List<String> = emptyList(),
    val pruned_losers: List<String> = emptyList(),
    val message: String = "",
)

