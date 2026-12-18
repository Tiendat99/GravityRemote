package com.gravity.remote.data.remote

import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.InteractiveQuestionItem
import com.gravity.remote.data.model.WsEvent
import java.util.UUID

/**
 * Modular domain store for pure session event reduction, streaming coalescing,
 * history replay reconstruction, and Markdown export (extracted from MultiPcCoordinator in Sprint 12).
 */
object SessionStreamStore {
    const val MIN_LIVE_MS: Long = 1200L

    /**
     * Splits pending streaming text at a clean word/whitespace boundary so UI renders
     * whole words cleanly without mid-word flicker; returns (emitNow, holdBack).
     */
    fun smoothWordBoundarySplit(pendingText: String, flushAll: Boolean = false): Pair<String, String> {
        if (pendingText.isEmpty() || flushAll) return pendingText to ""
        val lastIdx = pendingText.lastIndexOfAny(charArrayOf(' ', '\n', '\t', '.', ',', ';', '!', '?'))
        if (lastIdx < 0) return "" to pendingText
        val cut = lastIdx + 1
        return pendingText.substring(0, cut) to pendingText.substring(cut)
    }

    fun projectEffectiveStatus(
        baseActivity: String,
        hasPermissionGate: Boolean,
        hasInputGate: Boolean,
    ): String = when {
        hasPermissionGate -> "awaiting_permission"
        hasInputGate -> "awaiting_input"
        else -> baseActivity.ifBlank { "idle" }
    }

    /**
     * Dual echo-suppression (UUID + text multiset with 60s TTL) preventing duplicate user bubbles
     * on WS reconnect or optimistic send.
     */
    class PromptMirror(private val ttlMs: Long = 60_000L) {
        private val seenUuids = linkedMapOf<String, Long>()
        private val seenTexts = linkedMapOf<String, Pair<Int, Long>>()

        private fun prune(nowMs: Long) {
            seenUuids.entries.removeIf { nowMs - it.value > ttlMs }
            seenTexts.entries.removeIf { nowMs - it.value.second > ttlMs }
        }

        @Synchronized
        fun recordOutbound(clientMsgId: String?, text: String, nowMs: Long = System.currentTimeMillis()) {
            prune(nowMs)
            clientMsgId?.trim()?.takeIf { it.isNotEmpty() }?.let { seenUuids[it] = nowMs }
            val norm = text.trim()
            if (norm.isNotEmpty()) {
                val prev = seenTexts[norm]?.first ?: 0
                seenTexts[norm] = (prev + 1) to nowMs
            }
        }

        @Synchronized
        fun consumeIfEcho(clientMsgId: String?, text: String, nowMs: Long = System.currentTimeMillis()): Boolean {
            prune(nowMs)
            val cid = clientMsgId?.trim()?.takeIf { it.isNotEmpty() }
            if (cid != null && seenUuids.remove(cid) != null) {
                val norm = text.trim()
                val cur = seenTexts[norm]
                if (cur != null) {
                    if (cur.first > 1) seenTexts[norm] = (cur.first - 1) to cur.second
                    else seenTexts.remove(norm)
                }
                return true
            }
            val norm = text.trim()
            if (norm.isNotEmpty()) {
                val cur = seenTexts[norm]
                if (cur != null && cur.first > 0) {
                    if (cur.first > 1) seenTexts[norm] = (cur.first - 1) to cur.second
                    else seenTexts.remove(norm)
                    return true
                }
            }
            return false
        }
    }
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
                    val cleanQs = sanitizeChoiceQuestions(ev.questions)
                    if (cleanQs.isNotEmpty()) {
                        items = finalizeStreamingItems(items)
                        val mut = items.toMutableList()
                        val fp = choicePromptFingerprint(ev.callId, cleanQs)
                        val existingIdx = mut.indexOfLast {
                            it is ChatItem.ChoicePrompt &&
                                choicePromptFingerprint(it.callId, it.questions) == fp
                        }
                        if (existingIdx >= 0) {
                            val existing = mut[existingIdx] as ChatItem.ChoicePrompt
                            mut[existingIdx] = existing.copy(
                                callId = ev.callId.ifBlank { existing.callId },
                                questions = cleanQs,
                            )
                        } else {
                            mut += ChatItem.ChoicePrompt(
                                id = "hist_choice_${ev.eventId}_${mut.size}",
                                callId = ev.callId,
                                questions = cleanQs,
                            )
                        }
                        items = mut
                    }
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

    fun sanitizeChoiceQuestions(questions: List<InteractiveQuestionItem>): List<InteractiveQuestionItem> {
        return questions.mapNotNull { q ->
            val cleanQ = q.question.trim()
            if (cleanQ.isBlank()) return@mapNotNull null
            val seen = linkedSetOf<String>()
            val cleanOpts = q.options.mapNotNull { raw ->
                val t = raw.trim()
                if (t.isNotEmpty() && seen.add(t.lowercase())) t else null
            }
            q.copy(question = cleanQ, options = cleanOpts)
        }
    }

    fun choicePromptFingerprint(callId: String, questions: List<InteractiveQuestionItem>): String {
        val trimmedId = callId.trim()
        if (trimmedId.isNotEmpty()) return "id:$trimmedId"
        return "fp:" + questions.joinToString("|") { q ->
            q.question.trim().lowercase() + "::" + q.options.joinToString(",") { it.trim().lowercase() }
        }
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
