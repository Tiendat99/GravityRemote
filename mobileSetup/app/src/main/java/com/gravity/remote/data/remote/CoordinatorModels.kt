package com.gravity.remote.data.remote

import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.AsideEntryDto
import com.gravity.remote.data.model.BurnForecastDto
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.CodeReviewSnapshotDto
import com.gravity.remote.data.model.CostInsightsResponse
import com.gravity.remote.data.model.HostUpdateInfoResponse
import com.gravity.remote.data.model.ModelInfoDto
import com.gravity.remote.data.model.PairedDeviceDto
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.PlanStepItem
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.PromptImageAttachment
import com.gravity.remote.data.model.ProviderStatusDto
import com.gravity.remote.data.model.QueuedPromptEntryDto
import com.gravity.remote.data.model.SessionSummaryDto
import com.gravity.remote.data.model.SteerEntryDto
import com.gravity.remote.data.model.TransportPathMode
import com.gravity.remote.data.model.UsageResponse
import com.gravity.remote.data.model.WrapUpCardDto
import com.gravity.remote.data.model.WsEvent
import kotlinx.coroutines.Job
import java.util.UUID

data class SessionKey(
    val pcId: String,
    val sessionId: String,
)

data class DeepLinkTarget(
    val pcId: String,
    val sessionId: String? = null,
    val conversationId: String? = null,
    val projectId: String? = null,
    val providerId: String? = null,
    val nonce: String = UUID.randomUUID().toString(),
)

data class SmartStartupNotice(
    val kind: String, // "auto_switched" | "preferred_online"
    val previousPcId: String,
    val previousPcName: String,
    val currentPcId: String,
    val currentPcName: String,
)

data class TaskTerminalState(
    val taskId: String,
    val taskLabel: String,
    val command: String = "",
    val output: String = "",
    val isRunning: Boolean = false,
    val exitCode: Int? = null,
    val success: Boolean = false,
    val cancelled: Boolean = false,
    val durationMs: Long = 0L,
    val error: String? = null,
    val runId: String? = null,
    val serviceUrl: String? = null,
    val stdinPromptLine: String? = null,
    val stdinQuickReplies: List<com.gravity.remote.data.model.QuickReplyOptionDto> = emptyList(),
    val diagnosis: com.gravity.remote.data.model.FailureDiagnosisDto? = null,
    val terminalId: String? = null,
    val osc133Phase: String? = null,
    val osc133PromptState: String? = null,
    val backpressurePaused: Boolean = false,
    val unackedBytes: Long = 0L,
)

internal data class PcSyncVersions(
    val projectsV: Long = 0L,
    val conversationsV: Long = 0L,
    val sessionsV: Long = 0L,
    val configV: Long = 0L,
    val providersV: Long = 0L,
)

data class PcRuntimeState(
    val profile: PcProfile,
    val isOnline: Boolean = false,
    val latencyMs: Long = -1L,
    val activeUrl: String = profile.activeBaseUrl,
    val agentVersion: String = "",
    val agyVersion: String = profile.lastAgyVersion,
    val gamingMode: Boolean = false,
    val focusMode: Boolean = false,
    val blackOverlayActive: Boolean = false,
    val focusStartedAt: String? = null,
    val powerWarnings: List<String> = emptyList(),
    val hostUpdateInfo: HostUpdateInfoResponse? = null,
    val hostUpdateStatus: String = "idle",
    val hostUpdateMessage: String? = null,
    val transportMode: TransportPathMode = TransportPathMode.OFFLINE,
    val rttMs: Long? = null,
    val remotePaused: Boolean = false,
    val projects: List<ProjectDto> = emptyList(),
    val models: List<ModelInfoDto> = emptyList(),
    val defaultModel: String = "",
    val modelsByProvider: Map<String, List<ModelInfoDto>> = emptyMap(),
    val defaultModelByProvider: Map<String, String> = emptyMap(),
    val providers: List<ProviderStatusDto> = emptyList(),
    val defaultProvider: String = AiProvider.ANTIGRAVITY.id,
    val runningSessionsCount: Int = 0,
    val lastActivityAt: String? = null,
    val usage: UsageResponse? = null,
    val costInsights: CostInsightsResponse? = null,
    val sessions: List<SessionSummaryDto> = emptyList(),
    val devices: List<PairedDeviceDto> = emptyList(),
    val tokenExpired: Boolean = false,
    val isLoading: Boolean = false,
    val lastError: String? = null,
)

data class SessionLiveState(
    val key: SessionKey,
    val pcName: String,
    val projectId: String,
    val projectName: String,
    val title: String = "",
    val model: String,
    val mode: String,
    val provider: String = AiProvider.ANTIGRAVITY.id,
    val reasoningEffort: String? = null,
    val wsState: WsConnectionState = WsConnectionState.DISCONNECTED,
    val isRunning: Boolean = false,
    val isHistoryLoading: Boolean = false,
    val isSendingApproval: Boolean = false,
    val chatItems: List<ChatItem> = emptyList(),
    val planSteps: List<PlanStepItem> = emptyList(),
    val pendingApproval: WsEvent.ApprovalRequired? = null,
    val activeToolCallId: String? = null,
    val contextUsed: Long? = null,
    val contextSize: Long? = null,
    val worktreePath: String? = null,
    val worktreeBranch: String? = null,
    val worktreeOwnerSessionId: String? = null,
    val burnForecast: BurnForecastDto? = null,
    val effectiveStatus: String = "idle",
    val statusEpoch: Long = 1L,
    val wrapUpCard: WrapUpCardDto? = null,
    val asides: List<AsideEntryDto> = emptyList(),
    val steers: List<SteerEntryDto> = emptyList(),
    val queuedPrompts: List<QueuedPromptEntryDto> = emptyList(),
    val queuePaused: Boolean = false,
    val unsentPromptRestore: String? = null,
    val codeReview: CodeReviewSnapshotDto? = null,
    val canonicalId: String = key.sessionId,
    val accessMode: String = "ready",
    val resumeCapable: Boolean = true,
    val resumeError: String? = null,
    val hasOlderMessages: Boolean = false,
    val oldestLoadedSeq: Long? = null,
    val syncRevision: Long = 0L,
    val isLoadingOlder: Boolean = false,
)

internal data class PendingOutgoingPrompt(
    val finalPrompt: String,
    val images: List<PromptImageAttachment>,
    val clientMsgId: String,
)

internal class DeltaBuffer {
    val lock = Any()
    val thought = StringBuilder()
    val text = StringBuilder()
    var flushJob: Job? = null
}

sealed class PairV2UiState {
    data object Idle : PairV2UiState()
    data class Connecting(val pcName: String) : PairV2UiState()
    data class WaitingPcConfirm(
        val pcName: String,
        val sas: String,
        val challengeId: String,
        val expiresAtUnix: Long,
        val overIroh: Boolean,
    ) : PairV2UiState()
    data class Approved(val pcName: String, val pcId: String) : PairV2UiState()
    data class Failed(val pcName: String, val message: String) : PairV2UiState()
}
