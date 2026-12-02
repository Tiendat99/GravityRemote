package com.gravity.remote.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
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
    ) : WsEvent()

    data class PcEventEnvelope(
        override val eventId: Long = 0L,
        val sessionId: String,
        val projectId: String,
        val projectName: String,
        val title: String,
        val inner: WsEvent,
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
            "user_message" -> WsEvent.UserMessageEvent(
                eventId = eventId,
                text = obj.str("text"),
                hasImages = obj["has_images"]?.jsonPrimitive?.booleanOrNull == true,
                clientMsgId = obj.str("client_msg_id").ifBlank { null },
            )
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
                WsEvent.ToolCall(
                    eventId = eventId,
                    callId = obj.str("call_id"),
                    name = obj.str("name").ifBlank { "tool" },
                    argsPretty = argsPretty,
                    status = obj.str("status").ifBlank { "running" },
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
            "projects_updated" -> WsEvent.ProjectsUpdated(eventId = eventId)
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
            else -> null
        }
    }

    fun parseApprovalObject(
        obj: JsonObject,
        nowMs: Long = System.currentTimeMillis(),
    ): WsEvent.ApprovalRequired {
        val eventId = obj["event_id"]?.jsonPrimitive?.longOrNull ?: 0L
        val requestId = obj.str("request_id")
        val title = obj.str("title").ifBlank { "Phê duyệt thao tác" }
        val detail = obj.str("detail")
        val timeout = obj["timeout_seconds"]?.jsonPrimitive?.longOrNull ?: 300L
        val options = parseOptions(obj["options"])
        val readable = extractReadableApprovalSummary(detail, title)
        return WsEvent.ApprovalRequired(
            eventId = eventId,
            requestId = requestId,
            title = title,
            detail = detail,
            readableSummary = readable,
            options = options,
            timeoutSeconds = timeout.coerceAtLeast(1L),
            receivedAtMs = nowMs,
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
