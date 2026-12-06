package com.gravity.remote.data.remote

import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.WsEvent
import java.util.UUID

/**
 * Modular domain store for pure session event reduction, streaming coalescing,
 * history replay reconstruction, and Markdown export (extracted from MultiPcCoordinator in Sprint 12).
 */
object SessionStreamStore {
    fun finalizeStreamingItems(
        items: List<ChatItem>,
        nowMs: Long = System.currentTimeMillis(),
        computeDuration: Boolean = true,
    ): List<ChatItem> {
        val hasStreaming = items.any {
            (it is ChatItem.ThoughtBlock && it.isStreaming) ||
                (it is ChatItem.AssistantMessage && it.isStreaming)
        }
        if (!hasStreaming) return items
        return items.map { item ->
            when (item) {
                is ChatItem.ThoughtBlock -> if (item.isStreaming) item.copy(isStreaming = false) else item
                is ChatItem.AssistantMessage -> if (item.isStreaming) {
                    val start = item.startedAtMs ?: item.timestampMs
                    val dur = if (computeDuration) (nowMs - start).coerceAtLeast(1L) else item.durationMs
                    item.copy(
                        isStreaming = false,
                        completedAtMs = if (computeDuration) nowMs else item.completedAtMs,
                        durationMs = dur,
                    )
                } else item
                else -> item
            }
        }
    }

    fun applyCoalescedDeltas(
        existing: List<ChatItem>,
        thoughtChunk: String,
        textChunk: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ChatItem> {
        val items = existing.toMutableList()
        if (thoughtChunk.isNotEmpty()) {
            val last = items.lastOrNull()
            if (last is ChatItem.ThoughtBlock && last.isStreaming) {
                items[items.lastIndex] = last.copy(text = last.text + thoughtChunk)
            } else {
                items += ChatItem.ThoughtBlock(id = "th_${UUID.randomUUID()}", text = thoughtChunk, timestampMs = nowMs)
            }
        }
        if (textChunk.isNotEmpty()) {
            val last = items.lastOrNull()
            if (last is ChatItem.ThoughtBlock && last.isStreaming) {
                items[items.lastIndex] = last.copy(isStreaming = false)
            }
            val lastAfter = items.lastOrNull()
            if (lastAfter is ChatItem.AssistantMessage && lastAfter.isStreaming) {
                items[items.lastIndex] = lastAfter.copy(text = lastAfter.text + textChunk)
            } else {
                items += ChatItem.AssistantMessage(
                    id = "as_${UUID.randomUUID()}",
                    text = textChunk,
                    timestampMs = nowMs,
                    startedAtMs = nowMs,
                )
            }
        }
        return items
    }

    fun buildChatItemsFromEvents(
        events: List<WsEvent>,
        imageAttachedLabel: String = "[Image]",
    ): List<ChatItem> {
        var items = emptyList<ChatItem>()
        for (ev in events) {
            when (ev) {
                is WsEvent.UserMessageEvent -> {
                    items = finalizeStreamingItems(items) + ChatItem.UserMessage(
                        id = "hist_usr_${ev.eventId}_${items.size}",
                        text = ev.text.ifBlank { if (ev.hasImages) imageAttachedLabel else "" },
                        clientMsgId = ev.clientMsgId,
                        isPending = false,
                        hasImages = ev.hasImages,
                        attachments = ev.attachments,
                    )
                }
                is WsEvent.ThoughtDelta -> {
                    items = applyCoalescedDeltas(items, ev.text, "")
                }
                is WsEvent.TextDelta -> {
                    items = applyCoalescedDeltas(items, "", ev.text)
                }
                is WsEvent.ToolCall -> {
                    items = finalizeStreamingItems(items)
                    val mut = items.toMutableList()
                    val idx = if (ev.callId.isNotBlank()) {
                        mut.indexOfLast { it is ChatItem.ToolCallItem && it.callId == ev.callId }
                    } else -1
                    val tc = ChatItem.ToolCallItem(
                        id = if (idx >= 0) mut[idx].id else "hist_tc_${ev.eventId}_${mut.size}",
                        callId = ev.callId,
                        name = ev.name,
                        argsPretty = ev.argsPretty,
                        status = ev.status,
                        kind = ev.kind,
                        locations = ev.locations,
                        diffOld = ev.diffOld,
                        diffNew = ev.diffNew,
                        outputPreview = ev.outputPreview,
                    )
                    if (idx >= 0) mut[idx] = tc else mut += tc
                    items = mut
                }
                is WsEvent.MediaBlockEvent -> {
                    items = finalizeStreamingItems(items) + ChatItem.MediaBlock(
                        id = "hist_med_${ev.eventId}_${items.size}",
                        url = ev.url,
                        mimeType = ev.mimeType,
                        alt = ev.alt,
                        role = ev.role,
                    )
                }
                is WsEvent.ResourceCardEvent -> {
                    items = finalizeStreamingItems(items) + ChatItem.ResourceCard(
                        id = "hist_res_${ev.eventId}_${items.size}",
                        uri = ev.uri,
                        name = ev.name,
                        mimeType = ev.mimeType,
                        previewText = ev.previewText,
                    )
                }
                is WsEvent.ChoicePromptEvent -> {
                    items = finalizeStreamingItems(items) + ChatItem.ChoicePrompt(
                        id = "hist_choice_${ev.eventId}_${items.size}",
                        callId = ev.callId,
                        questions = ev.questions,
                    )
                }
                is WsEvent.ErrorEvent -> {
                    items = finalizeStreamingItems(items) + ChatItem.SystemNotice(
                        id = "hist_err_${ev.eventId}_${items.size}",
                        text = ev.message,
                        isError = true,
                    )
                }
                else -> Unit
            }
        }
        return finalizeStreamingItems(items, computeDuration = false)
    }

    fun exportSessionMarkdown(state: SessionLiveState): String = buildString {
        appendLine("# ${state.title.ifBlank { state.projectName }}")
        appendLine()
        appendLine("- **PC:** ${state.pcName}")
        appendLine("- **Project:** ${state.projectName}")
        if (state.model.isNotBlank()) appendLine("- **Model:** ${state.model}")
        appendLine()
        for (item in state.chatItems) {
            when (item) {
                is ChatItem.UserMessage -> {
                    appendLine("## User")
                    appendLine(item.text)
                    appendLine()
                }
                is ChatItem.AssistantMessage -> {
                    appendLine("## Assistant")
                    appendLine(item.text)
                    appendLine()
                }
                is ChatItem.ToolCallItem -> {
                    appendLine("> Tool `${item.name}` (${item.status})")
                    appendLine()
                }
                else -> Unit
            }
        }
    }
}
