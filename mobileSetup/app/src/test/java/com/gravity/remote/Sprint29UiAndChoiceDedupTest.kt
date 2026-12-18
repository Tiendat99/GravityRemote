package com.gravity.remote

import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.InteractiveQuestionItem
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import com.gravity.remote.data.remote.SessionStreamStore
import com.gravity.remote.ui.components.extractBracketedChoices
import com.gravity.remote.ui.components.parseChoiceOption
import com.gravity.remote.ui.components.splitBracketedChoices
import com.gravity.remote.ui.screens.collapseChatDisplayItems
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint29UiAndChoiceDedupTest {
    @Test
    fun parseWsEvent_choicePrompt_supportsStringAndObjectOptionsAndDeduplicates() {
        val raw = """
            {
              "type": "choice_prompt",
              "event_id": 12,
              "call_id": "call_abc",
              "questions": [
                {
                  "question": "Choose update strategy?",
                  "multiSelect": true,
                  "options": [
                    "Option 1",
                    "option 1",
                    { "label": "Fast lane", "description": "Zero downtime" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val obj = Json.parseToJsonElement(raw).jsonObject
        val parsed = WsProtocol.parseObject(obj) as WsEvent.ChoicePromptEvent
        assertEquals("call_abc", parsed.callId)
        assertEquals(1, parsed.questions.size)
        assertTrue(parsed.questions[0].isMultiSelect)
        assertEquals(
            listOf("Option 1", "Fast lane — Zero downtime"),
            parsed.questions[0].options,
        )
    }

    @Test
    fun buildChatItemsFromEvents_dedupsChoicePromptByCallIdAndBlankCallIdFingerprint() {
        val q1 = InteractiveQuestionItem(
            question = "Pick architecture",
            options = listOf("Alpha", "Alpha", "Beta"),
        )
        val events = listOf(
            WsEvent.ChoicePromptEvent(eventId = 1, callId = "call_1", questions = listOf(q1)),
            WsEvent.ChoicePromptEvent(eventId = 2, callId = "call_1", questions = listOf(q1)),
            WsEvent.ChoicePromptEvent(eventId = 3, callId = "", questions = listOf(q1.copy(question = "Second question"))),
            WsEvent.ChoicePromptEvent(eventId = 4, callId = "", questions = listOf(q1.copy(question = "  second question "))),
        )
        val built = SessionStreamStore.buildChatItemsFromEvents(events)
        val prompts = built.filterIsInstance<ChatItem.ChoicePrompt>()
        assertEquals(2, prompts.size)
        assertEquals(listOf("Alpha", "Beta"), prompts[0].questions[0].options)
    }

    @Test
    fun collapseChatDisplayItems_dedupsDuplicateChoicePrompts() {
        val q = listOf(InteractiveQuestionItem("Proceed?", listOf("Yes", "No")))
        val rows = collapseChatDisplayItems(
            listOf(
                ChatItem.AssistantMessage(id = "a1", text = "Please choose:", isStreaming = false),
                ChatItem.ChoicePrompt(id = "c1", callId = "dup_id", questions = q),
                ChatItem.ChoicePrompt(id = "c2", callId = "dup_id", questions = q),
            ),
        )
        assertEquals(2, rows.size)
    }

    @Test
    fun parseChoiceOption_extractsIndexAndRecommendedTagCleanly() {
        val p1 = parseChoiceOption("[1] (Recommended) Luôn hiển thị đầy đủ lịch sử cũ", 1)
        assertEquals(1, p1.index)
        assertTrue(p1.isRecommended)
        assertEquals("Luôn hiển thị đầy đủ lịch sử cũ", p1.text)

        val p2 = parseChoiceOption("2. Hiển thị lỗi chi tiết", 2)
        assertEquals(2, p2.index)
        assertFalse(p2.isRecommended)
        assertEquals("Hiển thị lỗi chi tiết", p2.text)
    }

    @Test
    fun extractBracketedChoices_parsesNumberedMarkdownBulletsAndSkipsCodeBlocks() {
        val screenshotMsg = """
            Nếu một cuộc trò chuyện rất cũ không thể resume trực tiếp bằng lệnh gốc của CLI, hệ thống nên xử lý thế nào?

            - [1] (Recommended) Luôn hiển thị đầy đủ nội dung lịch sử cũ đọc từ PC trước; hiện nút 1 chạm nối ngữ cảnh
            - [2] Hiển thị đầy đủ nội dung lịch sử cũ ở chế độ Chỉ đọc
            - [3] Tự động tạo phiên nối ngữ cảnh ngầm
        """.trimIndent()
        val options = extractBracketedChoices(screenshotMsg)
        assertEquals(3, options.size)
        assertTrue(options[0].isRecommended)
        assertEquals(1, options[0].index)
        assertFalse(options[1].isRecommended)
        assertEquals(3, options[2].index)

        val split = splitBracketedChoices(screenshotMsg)
        assertTrue(split.bodyMarkdown.contains("hệ thống nên xử lý thế nào?"))
        assertFalse(split.bodyMarkdown.contains("[1]"))
        assertFalse(split.bodyMarkdown.contains("[2]"))
        assertFalse(split.bodyMarkdown.contains("[3]"))
        assertEquals(3, split.options.size)

        val codeSample = """
            ```
            [1] Not an option
            [2] Still inside code fence
            ```
        """.trimIndent()
        assertTrue(extractBracketedChoices(codeSample).isEmpty())
    }
}
