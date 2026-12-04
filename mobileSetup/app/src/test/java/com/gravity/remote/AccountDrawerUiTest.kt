package com.gravity.remote

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.remote.PcRuntimeState
import com.gravity.remote.ui.components.HistoryDrawerContent
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.ui.i18n.LocalAppStrings
import com.gravity.remote.ui.theme.GravityRemoteTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = GravityRemoteApp::class, qualifiers = "w411dp-h915dp")
class AccountDrawerUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun drawerIsolatesConversationsPerPcAccount_removesAntigravityHeader_andSwitchesAccounts() {
        val pcA = PcRuntimeState(
            profile = PcProfile(
                id = "pc-alpha",
                displayName = "PC Alpha",
                hostName = "ALPHA",
                lanUrl = "http://192.168.1.10:8765",
                accessToken = "tok-a",
                iconKey = "desktop",
            ),
            isOnline = true,
            latencyMs = 42L,
        )
        val pcB = PcRuntimeState(
            profile = PcProfile(
                id = "pc-beta",
                displayName = "PC Beta",
                hostName = "BETA",
                lanUrl = "http://192.168.1.20:8765",
                accessToken = "tok-b",
                iconKey = "laptop",
            ),
            isOnline = true,
            latencyMs = 18L,
        )
        val states = linkedMapOf(
            pcA.profile.id to pcA,
            pcB.profile.id to pcB,
        )
        val conversations = listOf(
            ConversationRecord(
                id = "conv-a1",
                pcId = "pc-alpha",
                pcName = "PC Alpha",
                title = "Alpha Chat",
                projectId = "proj-a",
                projectName = "alpha-app",
                updatedAt = "2026-12-04T11:00:00Z",
            ),
            ConversationRecord(
                id = "conv-b1",
                pcId = "pc-beta",
                pcName = "PC Beta",
                title = "Beta Chat",
                projectId = "proj-b",
                projectName = "beta-app",
                updatedAt = "2026-12-04T11:30:00Z",
            ),
        )

        var activePcId by mutableStateOf("pc-alpha")
        val strings = AppStrings.resolve(AppLanguage.VI, Locale("vi"))

        composeRule.setContent {
            GravityRemoteTheme(themePreference = ThemePreference.DARK, language = AppLanguage.VI) {
                CompositionLocalProvider(LocalAppStrings provides strings) {
                    HistoryDrawerContent(
                        conversations = conversations,
                        activeConversationId = null,
                        activePc = states[activePcId],
                        pcStates = states,
                        onSelectPc = { activePcId = it },
                        themePreference = ThemePreference.DARK,
                        dirtyFilesCount = 0,
                        onNewChat = {},
                        onSelectConversation = {},
                        onDeleteConversation = {},
                        onRefreshSync = {},
                        onCycleTheme = {},
                        onOpenPcs = {},
                        onOpenDiff = {},
                        onOpenUsage = {},
                        onOpenSettings = {},
                    )
                }
            }
        }

        // Antigravity generic header must not be shown in left bar
        composeRule.onNodeWithText("Antigravity").assertDoesNotExist()
        // Active PC account header + only its project & conversation are shown
        composeRule.onNodeWithText("PC Alpha").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha Chat").assertIsDisplayed()
        composeRule.onNodeWithText("alpha-app").assertIsDisplayed()
        composeRule.onNodeWithText("Beta Chat").assertDoesNotExist()

        // Expand account switcher and switch to PC Beta
        composeRule.onNodeWithText("PC Alpha").performClick()
        composeRule.onNodeWithText("PC Beta").performClick()
        composeRule.waitForIdle()

        assertEquals("pc-beta", activePcId)
        composeRule.onNodeWithText("Beta Chat").assertIsDisplayed()
        composeRule.onNodeWithText("beta-app").assertIsDisplayed()
        composeRule.onNodeWithText("Alpha Chat").assertDoesNotExist()
    }
}
