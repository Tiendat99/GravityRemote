package com.gravity.remote.data.model

import kotlinx.serialization.Serializable

enum class ThemePreference(val label: String) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Giao diện Sáng"),
    DARK("Giao diện Tối"),
}

enum class AppLanguage {
    SYSTEM,
    VI,
    EN,
}

@Serializable
enum class DrawerViewMode {
    BY_PROJECT,
    RUNNING_ONLY,
    RECENT,
}

@Serializable
enum class AiProvider(
    val id: String,
    val displayName: String,
    val shortBadge: String,
) {
    ANTIGRAVITY("antigravity", "Antigravity", "AGY"),
    CLAUDE_CODE("claude_code", "Claude Code", "CLD"),
    CODEX("codex", "OpenAI Codex", "CDX");

    companion object {
        fun fromId(raw: String?): AiProvider {
            val norm = raw?.trim()?.lowercase().orEmpty()
            return when (norm) {
                "claude_code", "claude-code", "claude", "cld" -> CLAUDE_CODE
                "codex", "openai_codex", "openai-codex", "cdx" -> CODEX
                else -> ANTIGRAVITY
            }
        }
    }
}

@Serializable
data class CliAccountKey(
    val pcId: String,
    val providerId: String = AiProvider.ANTIGRAVITY.id,
) {
    val provider: AiProvider get() = AiProvider.fromId(providerId)
    val scopePrefix: String get() = "$pcId:$providerId"
}

@Serializable
data class WorkspaceSessionState(
    val lastActivePcId: String? = null,
    val lastActiveProviderId: String = AiProvider.ANTIGRAVITY.id,
    val lastProjectByPc: Map<String, String> = emptyMap(),
    val lastProjectBySubAccount: Map<String, String> = emptyMap(),
    val lastConversationByScope: Map<String, String> = emptyMap(),
    val lastActiveConversationId: String? = null,
    val lastModelByScope: Map<String, String> = emptyMap(),
    val lastModeByScope: Map<String, String> = emptyMap(),
    val lastEffortByScope: Map<String, String> = emptyMap(),
    val lastInteractionAtByPc: Map<String, Long> = emptyMap(),
    val lastInteractionAtBySubAccount: Map<String, Long> = emptyMap(),
    val drawerViewMode: DrawerViewMode = DrawerViewMode.BY_PROJECT,
    val drawerScopeAllProviders: Boolean = false,
    val autoSwitchToOnlinePcOnStart: Boolean = true,
    val collapsedProjectIdsByPc: Map<String, Set<String>> = emptyMap(),
    val composerDraftByScope: Map<String, String> = emptyMap(),
)

@Serializable
data class MediaAttachmentRef(
    val mediaId: String = "",
    val url: String = "",
    val mimeType: String = "image/png",
    val filename: String = "",
)

@Serializable
data class PlanStepItem(
    val title: String,
    val status: String = "pending",
)

@Serializable
data class InteractiveQuestionItem(
    val question: String,
    val options: List<String> = emptyList(),
    val isMultiSelect: Boolean = false,
)

enum class AgentMode(
    val cliValue: String,
    val shortLabel: String,
    val label: String,
    val description: String,
) {
    DEFAULT(
        cliValue = "default",
        shortLabel = "Default",
        label = "Default (An toàn)",
        description = "Hỏi xác nhận trên điện thoại trước khi chạy lệnh hoặc sửa file nhạy cảm.",
    ),
    PLAN(
        cliValue = "plan",
        shortLabel = "Plan",
        label = "Plan (Lên kế hoạch)",
        description = "Ưu tiên phân tích và lập kế hoạch trước khi chỉnh sửa mã nguồn.",
    ),
    ACCEPT_EDITS(
        cliValue = "accept-edits",
        shortLabel = "Accept Edits",
        label = "Accept Edits",
        description = "Tự động chấp nhận sửa file trong workspace, vẫn hỏi khi chạy lệnh shell.",
    ),
    AUTO(
        cliValue = "auto",
        shortLabel = "Auto",
        label = "Auto (Skip Confirm)",
        description = "Tự động phê duyệt toàn bộ thao tác. Chỉ dùng trong môi trường tin cậy.",
    );

    companion object {
        fun fromCli(value: String?): AgentMode =
            entries.firstOrNull { it.cliValue.equals(value, ignoreCase = true) } ?: DEFAULT
    }
}

@Serializable
enum class TransportPathMode(
    val shortLabelVi: String,
    val shortLabelEn: String,
    val isRemote: Boolean,
) {
    DIRECT_LAN("LAN trực tiếp", "Direct LAN", false),
    TAILSCALE("Tailscale", "Tailscale", true),
    IROH_P2P("Iroh P2P", "Iroh P2P", true),
    IROH_RELAY("Iroh Relay", "Iroh Relay", true),
    CONNECTING("Đang nối...", "Connecting...", true),
    OFFLINE("Ngoại tuyến", "Offline", false);

    val isIrohTunnel: Boolean
        get() = this == IROH_P2P || this == IROH_RELAY || this == CONNECTING
}

@Serializable
data class PcProfile(
    val id: String,
    val displayName: String,
    val hostName: String,
    val lanUrl: String,
    val tailscaleUrl: String? = null,
    val port: Int = 8765,
    val accessToken: String = "",
    val refreshToken: String = "",
    val tokenExpiresAt: String = "",
    val lastAgyVersion: String = "",
    val lastSeenAtMs: Long = 0L,
    val preferredProjectId: String? = null,
    val preferredModelId: String? = null,
    val preferredMode: String = AgentMode.DEFAULT.cliValue,
    val macAddress: String? = null,
    val iconKey: String = "",
    val pcNodeId: String? = null,
    val pcFingerprint: String? = null,
    val customRelayUrl: String? = null,
    val allowLan: Boolean = true,
) {
    val activeBaseUrl: String
        get() = lanUrl.ifBlank { tailscaleUrl.orEmpty() }.trimEnd('/')

    val hasValidToken: Boolean
        get() = accessToken.isNotBlank()

    val hasRemoteTunnelConfig: Boolean
        get() = !pcNodeId.isNullOrBlank()
}

data class DiscoveredPc(
    val key: String,
    val hostName: String,
    val baseUrl: String,
    val ip: String,
    val port: Int,
    val agyVersion: String,
    val latencyMs: Long,
    val isTailscale: Boolean,
    val isOnline: Boolean,
    val macAddress: String? = null,
    val savedProfile: PcProfile? = null,
)

@Serializable
data class RulePreset(
    val id: String,
    val title: String,
    val promptPrefix: String,
    val enabled: Boolean = false,
)

@Serializable
data class SlashTemplate(
    val id: String,
    val command: String,
    val description: String,
    val templateText: String,
)

@Serializable
data class AppSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val defaultMode: String = AgentMode.DEFAULT.cliValue,
    val preferredModelId: String = "",
    val extraPortsCsv: String = "8765",
    val scanTimeoutMs: Int = 350,
    val autoScanOnStart: Boolean = true,
    val backgroundServiceEnabled: Boolean = true,
    val vibrateOnApproval: Boolean = true,
    val vibrateOnComplete: Boolean = true,
    val soundOnApproval: Boolean = true,
    val keepScreenAwake: Boolean = true,
    val autoExpandThinking: Boolean = false,
    val codeFontSizeSp: Int = 12,
    val quickReplySuggestionsEnabled: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val pushEnabled: Boolean = false,
    val pushEndpoint: String = "",
    val pushAuthToken: String = "",
    val pushDistributorPackage: String = "",
    val adaptiveBatteryEnabled: Boolean = true,
    val rulePresets: List<RulePreset> = defaultRulePresets(),
    val slashTemplates: List<SlashTemplate> = defaultSlashTemplates(),
)

fun defaultRulePresets(): List<RulePreset> = listOf(
    RulePreset(
        id = "concise_vi",
        title = "Trả lời ngắn gọn (Tiếng Việt)",
        promptPrefix = "[Yêu cầu phong cách: Trả lời ngắn gọn, súc tích bằng tiếng Việt, chỉ sửa file liên quan và chạy test kiểm chứng.]",
        enabled = false,
    ),
    RulePreset(
        id = "verify_first",
        title = "Kiểm tra & Test sau khi sửa",
        promptPrefix = "[Kỷ luật kỹ thuật: Đọc kỹ file liên quan trước khi sửa, sau khi sửa bắt buộc chạy test/build để xác nhận PASS.]",
        enabled = false,
    ),
    RulePreset(
        id = "explain_diff",
        title = "Giải thích rõ mọi thay đổi",
        promptPrefix = "[Báo cáo: Liệt kê rõ file đã sửa, hành vi thay đổi và kết quả lệnh kiểm tra.]",
        enabled = false,
    ),
)

fun defaultSlashTemplates(): List<SlashTemplate> = listOf(
    SlashTemplate("usage", "/usage", "Kiểm tra hạn mức quota & token", "/usage"),
    SlashTemplate("plan", "/plan", "Lập kế hoạch chi tiết trước khi code", "Hãy phân tích codebase và lập kế hoạch triển khai chi tiết (chưa sửa file vội) cho yêu cầu: "),
    SlashTemplate("review", "/review", "Review git diff & tìm bug tiềm ẩn", "Kiểm tra git diff hiện tại, tìm bug, edge case và đề xuất cải thiện."),
    SlashTemplate("test", "/test", "Chạy test & sửa lỗi nếu fail", "Chạy toàn bộ test suite hiện tại, phân tích lỗi (nếu có) và đề xuất hướng sửa."),
    SlashTemplate("status", "/status", "Tóm tắt trạng thái git & workspace", "Kiểm tra git status, các thay đổi chưa commit và tóm tắt hiện trạng dự án."),
)

@Serializable
data class ConversationRecord(
    val id: String,
    val pcId: String,
    val pcName: String,
    val acpSessionId: String? = null,
    val title: String,
    val projectId: String,
    val projectName: String,
    val cwd: String = "",
    val model: String = "",
    val mode: String = AgentMode.DEFAULT.cliValue,
    val status: String = "dormant",
    val source: String = "mobile",
    val appDataDir: String = "",
    val updatedAt: String = "",
    val inAllowedRoots: Boolean = true,
    val activeSessionId: String? = null,
    val provider: String = AiProvider.ANTIGRAVITY.id,
)

data class PromptImageAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val base64Data: String,
)

@Serializable
sealed class ChatItem {
    abstract val id: String

    @Serializable
    data class UserMessage(
        override val id: String,
        val text: String,
        val clientMsgId: String? = null,
        val isPending: Boolean = false,
        val hasImages: Boolean = false,
        val attachments: List<MediaAttachmentRef> = emptyList(),
        val timestampMs: Long = System.currentTimeMillis(),
    ) : ChatItem()

    @Serializable
    data class ThoughtBlock(
        override val id: String,
        val text: String,
        val isStreaming: Boolean = true,
        val timestampMs: Long = System.currentTimeMillis(),
    ) : ChatItem()

    @Serializable
    data class ToolCallItem(
        override val id: String,
        val callId: String,
        val name: String,
        val argsPretty: String,
        val status: String,
        val kind: String = "",
        val locations: List<String> = emptyList(),
        val diffOld: String? = null,
        val diffNew: String? = null,
        val outputPreview: String? = null,
        val timestampMs: Long = System.currentTimeMillis(),
    ) : ChatItem()

    @Serializable
    data class AssistantMessage(
        override val id: String,
        val text: String,
        val isStreaming: Boolean = true,
        val timestampMs: Long = System.currentTimeMillis(),
        val startedAtMs: Long? = null,
        val completedAtMs: Long? = null,
        val durationMs: Long? = null,
    ) : ChatItem()

    @Serializable
    data class MediaBlock(
        override val id: String,
        val url: String,
        val mimeType: String = "image/png",
        val alt: String = "",
        val role: String = "assistant",
        val timestampMs: Long = System.currentTimeMillis(),
    ) : ChatItem()

    @Serializable
    data class ResourceCard(
        override val id: String,
        val uri: String,
        val name: String,
        val mimeType: String = "",
        val previewText: String = "",
        val timestampMs: Long = System.currentTimeMillis(),
    ) : ChatItem()

    @Serializable
    data class ChoicePrompt(
        override val id: String,
        val callId: String,
        val questions: List<InteractiveQuestionItem>,
        val submittedSummary: String? = null,
        val timestampMs: Long = System.currentTimeMillis(),
    ) : ChatItem()

    @Serializable
    data class SystemNotice(
        override val id: String,
        val text: String,
        val isError: Boolean = false,
        val timestampMs: Long = System.currentTimeMillis(),
    ) : ChatItem()
}

data class CrossPcAlert(
    val pcId: String,
    val pcName: String,
    val sessionId: String,
    val projectName: String,
    val approval: WsEvent.ApprovalRequired,
    val receivedAtMs: Long = System.currentTimeMillis(),
)
