package com.gravity.remote.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class ApprovalOption(
    val optionId: String,
    val kind: String,
    val name: String,
)

sealed class WsEvent {
    abstract val eventId: Long

    data class SessionState(
        override val eventId: Long,
        val status: String,
        val model: String,
        val mode: String,
        val title: String = "",
        val acpSessionId: String? = null,
        val contextUsed: Long? = null,
        val contextSize: Long? = null,
    ) : WsEvent()

    data class SessionConfigUpdated(
        override val eventId: Long,
        val model: String,
        val mode: String,
    ) : WsEvent()

    data class UserMessageEvent(
        override val eventId: Long,
        val text: String,
        val hasImages: Boolean = false,
        val attachments: List<MediaAttachmentRef> = emptyList(),
        val clientMsgId: String? = null,
    ) : WsEvent()

    data class ThoughtDelta(
        override val eventId: Long,
        val text: String,
    ) : WsEvent()

    data class TextDelta(
        override val eventId: Long,
        val text: String,
    ) : WsEvent()

    data class ToolCall(
        override val eventId: Long,
        val callId: String,
        val name: String,
        val argsPretty: String,
        val status: String,
        val kind: String = "",
        val locations: List<String> = emptyList(),
        val diffOld: String? = null,
        val diffNew: String? = null,
        val outputPreview: String? = null,
    ) : WsEvent()

    data class MediaBlockEvent(
        override val eventId: Long,
        val role: String = "assistant",
        val mediaId: String = "",
        val url: String = "",
        val mimeType: String = "image/png",
        val alt: String = "",
    ) : WsEvent()

    data class ResourceCardEvent(
        override val eventId: Long,
        val role: String = "assistant",
        val uri: String = "",
        val name: String = "",
        val mimeType: String = "",
        val previewText: String = "",
    ) : WsEvent()

    data class PlanUpdated(
        override val eventId: Long,
        val steps: List<PlanStepItem>,
    ) : WsEvent()

    data class ChoicePromptEvent(
        override val eventId: Long,
        val callId: String,
        val questions: List<InteractiveQuestionItem>,
    ) : WsEvent()

    data class ApprovalRequired(
        override val eventId: Long,
        val requestId: String,
        val title: String,
        val detail: String,
        val readableSummary: String,
        val options: List<ApprovalOption>,
        val timeoutSeconds: Long,
        val receivedAtMs: Long = System.currentTimeMillis(),
        val isDangerous: Boolean = false,
        val dangerKinds: List<String> = emptyList(),
        val requiresStepUp: Boolean = false,
        val clampToAllowOnce: Boolean = false,
        val commandPrefix: String? = null,
        val dangerReason: String = "",
    ) : WsEvent()

    data class ApprovalResolved(
        override val eventId: Long,
        val requestId: String,
        val decision: String,
    ) : WsEvent()

    data class TurnComplete(
        override val eventId: Long,
        val finishReason: String,
    ) : WsEvent()

    data class ErrorEvent(
        override val eventId: Long,
        val message: String,
    ) : WsEvent()

    data class CommandsUpdated(
        override val eventId: Long,
        val commands: List<AcpCommandDto>,
    ) : WsEvent()

    data class ContextUsage(
        override val eventId: Long,
        val used: Long?,
        val size: Long?,
    ) : WsEvent()

    data class HistoryReplace(
        override val eventId: Long,
        val events: List<WsEvent>,
    ) : WsEvent()

    data class ProjectsUpdated(
        override val eventId: Long,
        val syncVersion: Long = 0L,
    ) : WsEvent()

    data class ConversationsUpdated(
        override val eventId: Long = 0L,
        val syncVersion: Long = 0L,
    ) : WsEvent()

    data class SessionCreated(
        override val eventId: Long = 0L,
        val sessionId: String = "",
        val projectId: String = "",
        val syncVersion: Long = 0L,
    ) : WsEvent()

    data class SessionClosed(
        override val eventId: Long = 0L,
        val sessionId: String = "",
        val projectId: String = "",
        val syncVersion: Long = 0L,
    ) : WsEvent()

    data class ProjectGitUpdated(
        override val eventId: Long = 0L,
        val projectId: String = "",
        val branch: String = "",
    ) : WsEvent()

    data class PcStatusUpdated(
        override val eventId: Long = 0L,
        val gamingMode: Boolean = false,
        val gamingModeManual: Boolean = false,
        val focusMode: Boolean? = null,
        val blackOverlayActive: Boolean? = null,
        val activeSessionsCount: Int = 0,
    ) : WsEvent()

    data class FocusModeChanged(
        override val eventId: Long = 0L,
        val enabled: Boolean = false,
        val blackOverlayActive: Boolean? = null,
        val startedAt: String? = null,
    ) : WsEvent()

    data class HostUpdateStatus(
        override val eventId: Long = 0L,
        val status: String = "idle",
        val targetVersion: String = "",
        val message: String = "",
        val error: String? = null,
    ) : WsEvent()

    data class PcConfigUpdated(
        override val eventId: Long = 0L,
        val syncVersion: Long = 0L,
    ) : WsEvent()

    data class ProvidersUpdated(
        override val eventId: Long = 0L,
        val provider: String? = null,
        val syncVersion: Long = 0L,
    ) : WsEvent()

    data class QuotaNearLimit(
        override val eventId: Long = 0L,
        val provider: String = "",
        val bucket: String = "",
        val planTier: String = "",
        val remainingPct: Double = 0.0,
        val thresholdPct: Double = 0.0,
        val resetsAt: String? = null,
        val message: String = "",
    ) : WsEvent()

    data class RateLimitsUpdated(
        override val eventId: Long = 0L,
        val provider: String = "",
    ) : WsEvent()

    data class SyncDelta(
        override val eventId: Long = 0L,
        val projectsV: Long = 0L,
        val conversationsV: Long = 0L,
        val sessionsV: Long = 0L,
        val configV: Long = 0L,
        val providersV: Long = 0L,
        val projectsChanged: Boolean = false,
        val conversationsChanged: Boolean = false,
        val sessionsChanged: Boolean = false,
        val configChanged: Boolean = false,
        val providersChanged: Boolean = false,
        val gamingMode: Boolean = false,
        val activeSessionsCount: Int = 0,
    ) : WsEvent()

    data class Pong(
        override val eventId: Long = 0L,
        val ts: Long = 0L,
    ) : WsEvent()

    data class StateReconcile(
        override val eventId: Long = 0L,
        val epoch: Long = 1L,
        val seq: Long = 0L,
        val effectiveStatus: String = "idle",
        val baseActivity: String = "idle",
        val cancelledGateIds: List<String> = emptyList(),
        val planSteps: List<PlanStepItem> = emptyList(),
        val queue: List<QueuedPromptEntryDto> = emptyList(),
        val queuePaused: Boolean = false,
        val steers: List<SteerEntryDto> = emptyList(),
        val asidesCount: Int = 0,
        val codeReview: CodeReviewSnapshotDto? = null,
    ) : WsEvent()

    data class WrapUpCard(
        override val eventId: Long = 0L,
        val runId: String = "",
        val summary: String = "",
        val question: String? = null,
        val actions: List<WrapUpActionDto> = emptyList(),
    ) : WsEvent()

    data class CodeReviewReport(
        override val eventId: Long = 0L,
        val review: CodeReviewSnapshotDto,
    ) : WsEvent()

    data class AsideReply(
        override val eventId: Long = 0L,
        val aside: AsideEntryDto,
    ) : WsEvent()

    data class SteerUpdated(
        override val eventId: Long = 0L,
        val steer: SteerEntryDto? = null,
        val steers: List<SteerEntryDto> = emptyList(),
    ) : WsEvent()

    data class QueueUpdated(
        override val eventId: Long = 0L,
        val paused: Boolean = false,
        val reason: String? = null,
        val queue: List<QueuedPromptEntryDto> = emptyList(),
    ) : WsEvent()

    data class PromptUnsent(
        override val eventId: Long = 0L,
        val text: String = "",
        val clientMsgId: String? = null,
    ) : WsEvent()

    data class ForkContext(
        override val eventId: Long = 0L,
        val sourceSessionId: String = "",
        val sourceProvider: String = "",
        val targetProvider: String = "",
        val turnIndex: Int = 0,
        val carryBytes: Int = 0,
        val codexTwoHop: Boolean = false,
        val carryPreview: String = "",
    ) : WsEvent()

    data class PcEventEnvelope(
        override val eventId: Long = 0L,
        val sessionId: String,
        val projectId: String,
        val projectName: String,
        val title: String,
        val inner: WsEvent,
    ) : WsEvent()

    data class HistorySyncDelta(
        override val eventId: Long = 0L,
        val canonicalId: String = "",
        val syncRevision: Long = 0L,
        val events: List<WsEvent> = emptyList(),
    ) : WsEvent()

    data class ResumeUnavailable(
        override val eventId: Long = 0L,
        val canonicalId: String = "",
        val reason: String = "",
    ) : WsEvent()

    data class SessionAccessUpdated(
        override val eventId: Long = 0L,
        val canonicalId: String = "",
        val accessMode: String = "ready",
    ) : WsEvent()
}

object WsProtocol {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
    }

    fun encodeAuth(token: String, lastEventId: Long = 0L): String =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("auth"),
                "token" to JsonPrimitive(token),
                "last_event_id" to JsonPrimitive(lastEventId),
            )
        ).toString()

    fun encodePrompt(
        text: String,
        images: List<PromptImageAttachment> = emptyList(),
        clientMsgId: String? = null,
    ): String {
        val map = linkedMapOf<String, JsonElement>(
            "type" to JsonPrimitive("prompt"),
            "text" to JsonPrimitive(text),
        )
        if (!clientMsgId.isNullOrBlank()) {
            map["client_msg_id"] = JsonPrimitive(clientMsgId)
        }
        if (images.isNotEmpty()) {
            map["images"] = JsonArray(
                images.map { img ->
                    JsonObject(
                        mapOf(
                            "mime_type" to JsonPrimitive(img.mimeType),
                            "base64_data" to JsonPrimitive(img.base64Data),
                            "filename" to JsonPrimitive(img.name),
                        )
                    )
                }
            )
        }
        return JsonObject(map).toString()
    }

    fun encodeApprovalResponse(requestId: String, decision: String): String =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("approval_response"),
                "request_id" to JsonPrimitive(requestId),
                "decision" to JsonPrimitive(decision),
            )
        ).toString()

    fun encodeCancel(): String =
        JsonObject(mapOf("type" to JsonPrimitive("cancel"))).toString()

    fun encodePing(): String =
        JsonObject(mapOf("type" to JsonPrimitive("ping"))).toString()

    fun encodeSteer(text: String, mode: String = "next_stop"): String =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("steer"),
                "text" to JsonPrimitive(text),
                "mode" to JsonPrimitive(mode),
            )
        ).toString()

    fun encodeSteerWithdraw(steerId: String): String =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("steer_withdraw"),
                "steer_id" to JsonPrimitive(steerId),
            )
        ).toString()

    fun encodeSteerSendNow(steerId: String): String =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("steer_send_now"),
                "steer_id" to JsonPrimitive(steerId),
            )
        ).toString()

    fun encodeQueueAction(
        actionType: String,
        text: String? = null,
        queueId: String? = null,
        direction: String? = null,
    ): String {
        val map = linkedMapOf<String, JsonElement>("type" to JsonPrimitive(actionType))
        if (!text.isNullOrBlank()) map["text"] = JsonPrimitive(text)
        if (!queueId.isNullOrBlank()) map["queue_id"] = JsonPrimitive(queueId)
        if (!direction.isNullOrBlank()) map["direction"] = JsonPrimitive(direction)
        return JsonObject(map).toString()
    }

    fun encodeSyncHello(
        projectsV: Long,
        conversationsV: Long,
        sessionsV: Long,
        configV: Long,
    ): String = JsonObject(
        mapOf(
            "type" to JsonPrimitive("sync_hello"),
            "versions" to JsonObject(
                mapOf(
                    "projects_v" to JsonPrimitive(projectsV),
                    "conversations_v" to JsonPrimitive(conversationsV),
                    "sessions_v" to JsonPrimitive(sessionsV),
                    "config_v" to JsonPrimitive(configV),
                )
            ),
        )
    ).toString()

    fun parseIncoming(raw: String, nowMs: Long = System.currentTimeMillis()): WsEvent? {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        return parseObject(obj, nowMs)
    }

    fun parseObject(obj: JsonObject, nowMs: Long = System.currentTimeMillis()): WsEvent? {
        val eventId = obj["event_id"]?.jsonPrimitive?.longOrNull ?: 0L
        return when (obj.str("type")) {
            "session_state" -> WsEvent.SessionState(
                eventId = eventId,
                status = obj.str("status").ifBlank { "idle" },
                model = obj.str("model"),
                mode = obj.str("mode").ifBlank { "default" },
                title = obj.str("title"),
                acpSessionId = obj.str("acp_session_id").ifBlank { null },
                contextUsed = obj["context_used"]?.jsonPrimitive?.longOrNull,
                contextSize = obj["context_size"]?.jsonPrimitive?.longOrNull,
            )
            "session_config_updated" -> WsEvent.SessionConfigUpdated(
                eventId = eventId,
                model = obj.str("model"),
                mode = obj.str("mode").ifBlank { "default" },
            )
            "user_message" -> {
                val atts = (obj["attachments"] as? JsonArray)?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val url = o.str("url").ifBlank { return@mapNotNull null }
                    MediaAttachmentRef(
                        mediaId = o.str("media_id"),
                        url = url,
                        mimeType = o.str("mime_type").ifBlank { "image/png" },
                        filename = o.str("filename"),
                    )
                }.orEmpty()
                WsEvent.UserMessageEvent(
                    eventId = eventId,
                    text = obj.str("text"),
                    hasImages = obj["has_images"]?.jsonPrimitive?.booleanOrNull == true || atts.isNotEmpty(),
                    attachments = atts,
                    clientMsgId = obj.str("client_msg_id").ifBlank { null },
                )
            }
            "thought_delta" -> WsEvent.ThoughtDelta(
                eventId = eventId,
                text = obj.str("text"),
            )
            "text_delta" -> WsEvent.TextDelta(
                eventId = eventId,
                text = obj.str("text"),
            )
            "tool_call" -> {
                val argsEl = obj["args"]
                val argsPretty = formatJsonElement(argsEl)
                val locs = (obj["locations"] as? JsonArray)?.mapNotNull { el ->
                    when (el) {
                        is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotBlank() }
                        is JsonObject -> {
                            val p = el.str("path").ifBlank { el.str("uri") }
                            val line = el["line"]?.jsonPrimitive?.longOrNull
                            if (p.isBlank()) null else if (line != null) "$p:$line" else p
                        }
                        else -> null
                    }
                }.orEmpty()
                val diffObj = obj["diff"] as? JsonObject
                WsEvent.ToolCall(
                    eventId = eventId,
                    callId = obj.str("call_id"),
                    name = obj.str("name").ifBlank { "tool" },
                    argsPretty = argsPretty,
                    status = obj.str("status").ifBlank { "running" },
                    kind = obj.str("kind"),
                    locations = locs,
                    diffOld = diffObj?.str("oldText")?.ifBlank { null },
                    diffNew = diffObj?.str("newText")?.ifBlank { null },
                    outputPreview = obj.str("output_preview").ifBlank { null },
                )
            }
            "media_block" -> WsEvent.MediaBlockEvent(
                eventId = eventId,
                role = obj.str("role").ifBlank { "assistant" },
                mediaId = obj.str("media_id"),
                url = obj.str("url"),
                mimeType = obj.str("mime_type").ifBlank { "image/png" },
                alt = obj.str("alt"),
            )
            "resource_card" -> WsEvent.ResourceCardEvent(
                eventId = eventId,
                role = obj.str("role").ifBlank { "assistant" },
                uri = obj.str("uri"),
                name = obj.str("name").ifBlank { obj.str("uri") },
                mimeType = obj.str("mime_type"),
                previewText = obj.str("preview_text"),
            )
            "plan_updated" -> {
                val steps = (obj["steps"] as? JsonArray)?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val title = o.str("title").ifBlank { return@mapNotNull null }
                    PlanStepItem(title = title, status = o.str("status").ifBlank { "pending" })
                }.orEmpty()
                WsEvent.PlanUpdated(eventId = eventId, steps = steps)
            }
            "choice_prompt" -> {
                val questions = (obj["questions"] as? JsonArray)?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val qText = o.str("question").trim().ifBlank { return@mapNotNull null }
                    val seenOpts = linkedSetOf<String>()
                    val opts = (o["options"] as? JsonArray)?.mapNotNull { opt ->
                        val text = when (opt) {
                            is JsonPrimitive -> opt.contentOrNull?.trim().orEmpty()
                            is JsonObject -> {
                                val label = opt.str("label").trim()
                                val desc = opt.str("description").trim()
                                when {
                                    label.isNotBlank() && desc.isNotBlank() -> "$label — $desc"
                                    label.isNotBlank() -> label
                                    else -> opt.str("text").trim()
                                }
                            }
                            else -> ""
                        }
                        if (text.isBlank()) null
                        else if (seenOpts.add(text.lowercase())) text else null
                    }.orEmpty()
                    val multi = o["is_multi_select"]?.jsonPrimitive?.booleanOrNull == true ||
                        o["multiSelect"]?.jsonPrimitive?.booleanOrNull == true
                    InteractiveQuestionItem(
                        question = qText,
                        options = opts,
                        isMultiSelect = multi,
                    )
                }.orEmpty()
                if (questions.isEmpty()) null
                else WsEvent.ChoicePromptEvent(
                    eventId = eventId,
                    callId = obj.str("call_id").trim(),
                    questions = questions,
                )
            }
            "approval_required" -> parseApprovalObject(obj, nowMs)
            "approval_resolved" -> WsEvent.ApprovalResolved(
                eventId = eventId,
                requestId = obj.str("request_id"),
                decision = obj.str("decision").ifBlank { "deny" },
            )
            "turn_complete" -> WsEvent.TurnComplete(
                eventId = eventId,
                finishReason = obj.str("finish_reason").ifBlank { "stop" },
            )
            "error" -> WsEvent.ErrorEvent(
                eventId = eventId,
                message = obj.str("message").ifBlank { "Unknown error" },
            )
            "commands_updated" -> {
                val arr = obj["commands"] as? JsonArray
                val list = arr?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val name = o.str("name").ifBlank { return@mapNotNull null }
                    AcpCommandDto(name = name, description = o.str("description"))
                }.orEmpty()
                WsEvent.CommandsUpdated(eventId = eventId, commands = list)
            }
            "context_usage" -> WsEvent.ContextUsage(
                eventId = eventId,
                used = obj["used"]?.jsonPrimitive?.longOrNull,
                size = obj["size"]?.jsonPrimitive?.longOrNull,
            )
            "history_replace" -> {
                val arr = obj["events"] as? JsonArray
                val list = arr?.mapNotNull { el ->
                    (el as? JsonObject)?.let { parseObject(it, nowMs) }
                }.orEmpty()
                WsEvent.HistoryReplace(eventId = eventId, events = list)
            }
            "projects_updated" -> WsEvent.ProjectsUpdated(
                eventId = eventId,
                syncVersion = obj["sync_version"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
            "conversations_updated" -> WsEvent.ConversationsUpdated(
                eventId = eventId,
                syncVersion = obj["sync_version"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
            "session_created" -> WsEvent.SessionCreated(
                eventId = eventId,
                sessionId = obj.str("session_id"),
                projectId = obj.str("project_id"),
                syncVersion = obj["sync_version"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
            "session_closed" -> WsEvent.SessionClosed(
                eventId = eventId,
                sessionId = obj.str("session_id"),
                projectId = obj.str("project_id"),
                syncVersion = obj["sync_version"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
            "project_git_updated" -> WsEvent.ProjectGitUpdated(
                eventId = eventId,
                projectId = obj.str("project_id"),
                branch = obj.str("branch"),
            )
            "pc_status_updated" -> WsEvent.PcStatusUpdated(
                eventId = eventId,
                gamingMode = obj["gaming_mode"]?.jsonPrimitive?.booleanOrNull == true,
                gamingModeManual = obj["gaming_mode_manual"]?.jsonPrimitive?.booleanOrNull == true,
                focusMode = obj["focus_mode"]?.jsonPrimitive?.booleanOrNull,
                blackOverlayActive = obj["black_overlay_active"]?.jsonPrimitive?.booleanOrNull,
                activeSessionsCount = obj["active_sessions_count"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            )
            "focus_mode_changed" -> WsEvent.FocusModeChanged(
                eventId = eventId,
                enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull == true,
                blackOverlayActive = obj["black_overlay_active"]?.jsonPrimitive?.booleanOrNull,
                startedAt = obj.str("started_at").takeIf { it.isNotBlank() },
            )
            "host_update_status" -> WsEvent.HostUpdateStatus(
                eventId = eventId,
                status = obj.str("status").ifBlank { "idle" },
                targetVersion = obj.str("target_version"),
                message = obj.str("message"),
                error = obj.str("error").takeIf { it.isNotBlank() },
            )
            "pc_config_updated" -> WsEvent.PcConfigUpdated(
                eventId = eventId,
                syncVersion = obj["sync_version"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
            "providers_updated" -> WsEvent.ProvidersUpdated(
                eventId = eventId,
                provider = obj.str("provider").takeIf { it.isNotBlank() },
                syncVersion = obj["sync_version"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
            "quota_near_limit" -> WsEvent.QuotaNearLimit(
                eventId = eventId,
                provider = obj.str("provider"),
                bucket = obj.str("bucket"),
                planTier = obj.str("plan_tier"),
                remainingPct = obj["remaining_pct"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                thresholdPct = obj["threshold_pct"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                resetsAt = obj.str("resets_at").takeIf { it.isNotBlank() },
                message = obj.str("message"),
            )
            "rate_limits_updated" -> WsEvent.RateLimitsUpdated(
                eventId = eventId,
                provider = obj.str("provider"),
            )
            "sync_delta" -> {
                val v = obj["versions"] as? JsonObject
                WsEvent.SyncDelta(
                    eventId = eventId,
                    projectsV = v?.get("projects_v")?.jsonPrimitive?.longOrNull ?: 0L,
                    conversationsV = v?.get("conversations_v")?.jsonPrimitive?.longOrNull ?: 0L,
                    sessionsV = v?.get("sessions_v")?.jsonPrimitive?.longOrNull ?: 0L,
                    configV = v?.get("config_v")?.jsonPrimitive?.longOrNull ?: 0L,
                    providersV = v?.get("providers_v")?.jsonPrimitive?.longOrNull ?: 0L,
                    projectsChanged = obj["projects_changed"]?.jsonPrimitive?.booleanOrNull == true,
                    conversationsChanged = obj["conversations_changed"]?.jsonPrimitive?.booleanOrNull == true,
                    sessionsChanged = obj["sessions_changed"]?.jsonPrimitive?.booleanOrNull == true,
                    configChanged = obj["config_changed"]?.jsonPrimitive?.booleanOrNull == true,
                    providersChanged = obj["providers_changed"]?.jsonPrimitive?.booleanOrNull == true,
                    gamingMode = obj["gaming_mode"]?.jsonPrimitive?.booleanOrNull == true,
                    activeSessionsCount = obj["active_sessions_count"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                )
            }
            "pong" -> WsEvent.Pong(
                eventId = eventId,
                ts = obj["ts"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
            "state_reconcile" -> {
                val snap = runCatching {
                    json.decodeFromJsonElement(ReconcileSnapshotDto.serializer(), obj)
                }.getOrElse { ReconcileSnapshotDto() }
                WsEvent.StateReconcile(
                    eventId = eventId,
                    epoch = snap.epoch,
                    seq = snap.seq,
                    effectiveStatus = snap.effective_status,
                    baseActivity = snap.base_activity,
                    cancelledGateIds = snap.cancelled_gate_ids,
                    planSteps = snap.plan_steps,
                    queue = snap.queue,
                    queuePaused = snap.queue_paused,
                    steers = snap.steers,
                    asidesCount = snap.asides_count,
                    codeReview = snap.code_review,
                )
            }
            "wrap_up_card" -> {
                val dto = runCatching {
                    json.decodeFromJsonElement(WrapUpCardDto.serializer(), obj)
                }.getOrElse { WrapUpCardDto() }
                WsEvent.WrapUpCard(
                    eventId = eventId,
                    runId = dto.run_id,
                    summary = dto.summary,
                    question = dto.question,
                    actions = dto.actions,
                )
            }
            "code_review_report" -> {
                val revEl = obj["review"] ?: obj
                val rev = runCatching {
                    json.decodeFromJsonElement(CodeReviewSnapshotDto.serializer(), revEl)
                }.getOrElse { CodeReviewSnapshotDto() }
                WsEvent.CodeReviewReport(eventId = eventId, review = rev)
            }
            "aside_reply" -> {
                val asideEl = obj["aside"] ?: obj
                val entry = runCatching {
                    json.decodeFromJsonElement(AsideEntryDto.serializer(), asideEl)
                }.getOrElse { AsideEntryDto() }
                WsEvent.AsideReply(eventId = eventId, aside = entry)
            }
            "steer_updated" -> {
                val steer = obj["steer"]?.let {
                    runCatching { json.decodeFromJsonElement(SteerEntryDto.serializer(), it) }.getOrNull()
                }
                val steers = (obj["steers"] as? JsonArray)?.mapNotNull { el ->
                    runCatching { json.decodeFromJsonElement(SteerEntryDto.serializer(), el) }.getOrNull()
                }.orEmpty()
                WsEvent.SteerUpdated(eventId = eventId, steer = steer, steers = steers)
            }
            "queue_updated" -> {
                val queue = (obj["queue"] as? JsonArray)?.mapNotNull { el ->
                    runCatching { json.decodeFromJsonElement(QueuedPromptEntryDto.serializer(), el) }.getOrNull()
                }.orEmpty()
                WsEvent.QueueUpdated(
                    eventId = eventId,
                    paused = obj["paused"]?.jsonPrimitive?.booleanOrNull == true,
                    reason = obj.str("reason").takeIf { it.isNotBlank() },
                    queue = queue,
                )
            }
            "prompt_unsent" -> WsEvent.PromptUnsent(
                eventId = eventId,
                text = obj.str("text"),
                clientMsgId = obj.str("client_msg_id").takeIf { it.isNotBlank() },
            )
            "fork_context" -> WsEvent.ForkContext(
                eventId = eventId,
                sourceSessionId = obj.str("source_session_id"),
                sourceProvider = obj.str("source_provider"),
                targetProvider = obj.str("target_provider"),
                turnIndex = obj["turn_index"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                carryBytes = obj["carry_bytes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                codexTwoHop = obj["codex_two_hop"]?.jsonPrimitive?.booleanOrNull == true,
                carryPreview = obj.str("carry_preview"),
            )
            "pc_event" -> {
                val innerObj = obj["event"] as? JsonObject ?: return null
                val inner = parseObject(innerObj, nowMs) ?: return null
                WsEvent.PcEventEnvelope(
                    eventId = inner.eventId,
                    sessionId = obj.str("session_id"),
                    projectId = obj.str("project_id"),
                    projectName = obj.str("project_name"),
                    title = obj.str("title"),
                    inner = inner,
                )
            }
            "history_sync_delta" -> {
                val arr = obj["events"] as? JsonArray
                val list = arr?.mapNotNull { el ->
                    (el as? JsonObject)?.let { parseObject(it, nowMs) }
                }.orEmpty()
                WsEvent.HistorySyncDelta(
                    eventId = eventId,
                    canonicalId = obj.str("canonical_id"),
                    syncRevision = obj["sync_revision"]?.jsonPrimitive?.longOrNull ?: eventId,
                    events = list,
                )
            }
            "resume_unavailable" -> WsEvent.ResumeUnavailable(
                eventId = eventId,
                canonicalId = obj.str("canonical_id"),
                reason = obj.str("reason"),
            )
            "session_access_updated" -> WsEvent.SessionAccessUpdated(
                eventId = eventId,
                canonicalId = obj.str("canonical_id"),
                accessMode = obj.str("access_mode").ifBlank { "ready" },
            )
            else -> null
        }
    }

    fun parseApprovalObject(
        obj: JsonObject,
        nowMs: Long = System.currentTimeMillis(),
    ): WsEvent.ApprovalRequired {
        val eventId = obj["event_id"]?.jsonPrimitive?.longOrNull ?: 0L
        val requestId = obj.str("request_id")
        val title = obj.str("title").trim()
        val detail = obj.str("detail")
        val timeout = obj["timeout_seconds"]?.jsonPrimitive?.longOrNull ?: 300L
        val options = parseOptions(obj["options"])
        val readable = extractReadableApprovalSummary(detail, title)
        val isDangerous = obj["is_dangerous"]?.jsonPrimitive?.booleanOrNull == true
        val requiresStepUp = obj["requires_step_up"]?.jsonPrimitive?.booleanOrNull == true
        val clampToAllowOnce = obj["clamp_to_allow_once"]?.jsonPrimitive?.booleanOrNull == true
        val dangerKinds = (obj["danger_kinds"] as? JsonArray)?.mapNotNull { el ->
            (el as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        }.orEmpty()
        val commandPrefix = obj.str("command_prefix").takeIf { it.isNotBlank() }
        val dangerReason = obj.str("danger_reason")
        return WsEvent.ApprovalRequired(
            eventId = eventId,
            requestId = requestId,
            title = title,
            detail = detail,
            readableSummary = readable,
            options = options,
            timeoutSeconds = timeout.coerceAtLeast(1L),
            receivedAtMs = nowMs,
            isDangerous = isDangerous,
            dangerKinds = dangerKinds,
            requiresStepUp = requiresStepUp,
            clampToAllowOnce = clampToAllowOnce,
            commandPrefix = commandPrefix,
            dangerReason = dangerReason,
        )
    }

    private fun parseOptions(el: JsonElement?): List<ApprovalOption> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> {
                    val s = item.contentOrNull ?: return@mapNotNull null
                    ApprovalOption(optionId = s, kind = s, name = s)
                }
                is JsonObject -> {
                    val id = item.str("optionId").ifBlank { item.str("kind") }
                    val kind = item.str("kind").ifBlank { id }
                    val name = item.str("name").ifBlank { kind }
                    ApprovalOption(optionId = id, kind = kind, name = name)
                }
                else -> null
            }
        }
    }

    private fun extractReadableApprovalSummary(detail: String, fallbackTitle: String): String {
        if (detail.isBlank()) return fallbackTitle
        val parsed = runCatching { json.parseToJsonElement(detail).jsonObject }.getOrNull()
            ?: return detail.trim()
        val toolCall = parsed["toolCall"] as? JsonObject
        val rawInput = toolCall?.get("rawInput") ?: parsed["rawInput"]
        val cmd = (rawInput as? JsonObject)?.let { ri ->
            ri.str("CommandLine")
                .ifBlank { ri.str("command") }
                .ifBlank { ri.str("Path") }
                .ifBlank { ri.str("path") }
                .ifBlank { ri.str("TargetFile") }
        }.orEmpty()
        if (cmd.isNotBlank()) return cmd
        val title = toolCall?.str("title").orEmpty()
        return title.ifBlank { detail.trim() }
    }

    private fun formatJsonElement(el: JsonElement?): String {
        if (el == null || el.toString() == "null") return ""
        val raw = runCatching { json.encodeToString(JsonElement.serializer(), el) }
            .getOrDefault(el.toString())
        return if (raw.length > 4096) raw.take(4096) + "\n... [truncated]" else raw
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
