package com.gravity.remote

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import coil3.network.httpHeaders
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.remote.PcFleetStore
import com.gravity.remote.data.remote.SessionKey
import com.gravity.remote.data.remote.SessionLiveState
import com.gravity.remote.data.remote.SessionStreamStore
import com.gravity.remote.ui.components.FilePreviewBottomSheet
import com.gravity.remote.ui.components.GravityMediaLoader
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.ui.i18n.LocalAppStrings
import com.gravity.remote.ui.screens.DisplayChatRow
import com.gravity.remote.ui.screens.findMatchingDisplayRowIndices
import com.gravity.remote.ui.screens.findPrecedingUserMessage
import com.gravity.remote.ui.theme.GravityRemoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = GravityRemoteApp::class, qualifiers = "w411dp-h915dp")
class Sprint12MediaUxStoresTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ec38_findPrecedingUserMessageReturnsExactPairedTurnNotLastMessage() {
        val items = listOf(
            ChatItem.UserMessage(id = "u1", text = "First question"),
            ChatItem.AssistantMessage(id = "a1", text = "First answer", isStreaming = false),
            ChatItem.UserMessage(id = "u2", text = "Second question with context"),
            ChatItem.ToolCallItem(id = "t2", callId = "c1", name = "read_file", argsPretty = "{}", status = "done"),
            ChatItem.AssistantMessage(id = "a2", text = "Second answer", isStreaming = false),
            ChatItem.UserMessage(id = "u3", text = "Third unrelated question"),
            ChatItem.AssistantMessage(id = "a3", text = "Third answer", isStreaming = false),
        )
        val matched = findPrecedingUserMessage(items, "a2")
        assertNotNull(matched)
        assertEquals("u2", matched!!.id)
        assertEquals("Second question with context", matched.text)
    }

    @Test
    fun ec40_inChatSearchReturnsExactMatchIndicesWhilePreservingFullConversation() {
        val rows = listOf(
            DisplayChatRow.SingleItem(ChatItem.UserMessage(id = "u1", text = "Check Cargo.toml")),
            DisplayChatRow.SingleItem(ChatItem.AssistantMessage(id = "a1", text = "Everything looks clean", isStreaming = false)),
            DisplayChatRow.SingleItem(ChatItem.UserMessage(id = "u2", text = "Now inspect build.gradle.kts")),
            DisplayChatRow.SingleItem(ChatItem.AssistantMessage(id = "a2", text = "Updated Cargo.toml and gradle", isStreaming = false)),
        )
        val matches = findMatchingDisplayRowIndices(rows, "cargo.toml")
        assertEquals(listOf(0, 3), matches)
        assertEquals(4, rows.size)
    }

    @Test
    fun ec39_coilAuthRequestAttachesBearerOnlyForPairedPcHost() {
        val ctx = ApplicationProvider.getApplicationContext<GravityRemoteApp>()
        val pcBase = "http://192.168.1.50:8765"

        val pcReq = GravityMediaLoader.buildAuthRequest(
            context = ctx,
            resolvedUrl = "$pcBase/api/media?path=shot.png",
            baseUrl = pcBase,
            accessToken = "secret_tok_123",
        )
        assertEquals("Bearer secret_tok_123", pcReq.httpHeaders["Authorization"])

        val externalReq = GravityMediaLoader.buildAuthRequest(
            context = ctx,
            resolvedUrl = "https://example.com/public.png",
            baseUrl = pcBase,
            accessToken = "secret_tok_123",
        )
        assertNull(externalReq.httpHeaders["Authorization"])
    }

    @Test
    fun ec41_filePreviewBottomSheetAutoScrollsToHighlightedLineRange() {
        val longFile = (1..60).joinToString("\n") { lineNo ->
            if (lineNo == 50) "val targetLine50 = true // highlight target"
            else "val line$lineNo = $lineNo"
        }
        val strings = AppStrings.resolve(AppLanguage.VI, Locale("vi"))

        composeRule.setContent {
            GravityRemoteTheme(themePreference = ThemePreference.DARK, language = AppLanguage.VI) {
                CompositionLocalProvider(LocalAppStrings provides strings) {
                    FilePreviewBottomSheet(
                        filePath = "D:/remote-antigravity/Sample.kt",
                        content = longFile,
                        highlightStartLine = 50,
                        highlightEndLine = 52,
                        isLoading = false,
                        error = null,
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("val targetLine50 = true // highlight target").assertIsDisplayed()
    }

    @Test
    fun modularStores_sessionStreamStoreAndPcFleetStoreWorkIndependently() {
        assertEquals("http://192.168.1.15:8765", PcFleetStore.normalizeBaseUrl("192.168.1.15"))
        assertEquals("https://pc.tailnet.ts.net:8765", PcFleetStore.normalizeBaseUrl("https://pc.tailnet.ts.net"))
        assertNull(PcFleetStore.normalizeBaseUrl("   "))

        val events = listOf(
            WsEvent.UserMessageEvent(eventId = 1, text = "Refactor store"),
            WsEvent.ToolCall(
                eventId = 2,
                callId = "tc1",
                name = "edit_file",
                argsPretty = """{"path":"Store.kt"}""",
                status = "done",
                locations = listOf("Store.kt"),
                diffOld = "old()",
                diffNew = "new()",
            ),
            WsEvent.TextDelta(eventId = 3, text = "Done refactoring."),
        )
        val items = SessionStreamStore.buildChatItemsFromEvents(events)
        assertEquals(3, items.size)
        val tc = items[1] as ChatItem.ToolCallItem
        assertEquals(listOf("Store.kt"), tc.locations)
        assertEquals("old()", tc.diffOld)

        val md = SessionStreamStore.exportSessionMarkdown(
            SessionLiveState(
                key = SessionKey("pc1", "s1"),
                pcName = "WorkPC",
                projectId = "p1",
                projectName = "GravityRemote",
                title = "Sprint 12",
                model = "gemini",
                mode = "default",
                chatItems = items,
            )
        )
        assertTrue(md.contains("# Sprint 12"))
        assertTrue(md.contains("Done refactoring."))
    }
}
