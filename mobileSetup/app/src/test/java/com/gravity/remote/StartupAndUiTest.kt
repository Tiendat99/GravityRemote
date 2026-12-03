package com.gravity.remote

import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.core.content.ContextCompat
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.data.model.AppLanguage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = GravityRemoteApp::class)
class StartupAndUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunchesOnNewChatScreen_opensHistoryDrawer_switchesLanguage_andNavigatesCleanly() {
        val drawable = ContextCompat.getDrawable(composeRule.activity, R.drawable.ic_brand_logo)
        assertTrue(drawable is BitmapDrawable)

        val initialStrings = AppStrings.resolve(AppLanguage.SYSTEM, Locale.getDefault())

        // Main landing screen is the clean New Chat screen
        composeRule.onNodeWithContentDescription(initialStrings.appName).assertIsDisplayed()
        composeRule.onNodeWithText(initialStrings.heroWelcomeNoPc).assertIsDisplayed()
        composeRule.onNodeWithText(initialStrings.composerPlaceholderNoPc).assertIsDisplayed()

        // Navigate to PCs via Hero button
        composeRule.onNodeWithText(initialStrings.findPc).performClick()
        composeRule.onNode(hasTestTag("secondary_screen_title") and hasText(initialStrings.viewPcs)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(initialStrings.backToChat).performClick()
        composeRule.onNodeWithText(initialStrings.heroWelcomeNoPc).assertIsDisplayed()

        // Open slide-out History Drawer and verify navigation & theme controls
        composeRule.onNodeWithContentDescription(initialStrings.openHistoryCd).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_new_chat").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_nav_pcs").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_nav_settings").assertIsDisplayed()

        // Toggle theme from inside drawer and navigate to Settings
        composeRule.onNodeWithContentDescription(initialStrings.toggleThemeCd).performClick()
        composeRule.onNodeWithTag("drawer_nav_settings").performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasTestTag("secondary_screen_title") and hasText(initialStrings.viewSettings)).assertIsDisplayed()
        composeRule.onNodeWithText(initialStrings.settingsAppearance).assertIsDisplayed()
        composeRule.onNodeWithText(initialStrings.settingsLanguage).assertIsDisplayed()
        composeRule.onNodeWithText(initialStrings.settingsUpdates).assertIsDisplayed()
        composeRule.onNodeWithText(initialStrings.themeLight).performClick()
        composeRule.onNodeWithText(initialStrings.themeDark).performClick()

        // Switch language to Vietnamese then English and verify live update
        composeRule.onNodeWithText(initialStrings.langVi).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasTestTag("secondary_screen_title") and hasText("Cài đặt")).assertIsDisplayed()

        composeRule.onNodeWithText("English").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasTestTag("secondary_screen_title") and hasText("Settings")).assertIsDisplayed()

        // Scroll to the updates card and verify its action button in English
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("btn_check_app_update"))
        composeRule.onNodeWithTag("btn_check_app_update").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back to chat").performClick()
        composeRule.onNodeWithText("Hello, I'm Antigravity").assertIsDisplayed()

        // Test Diff navigation and bottom composer attach sheet in English
        composeRule.onNodeWithContentDescription("Open chat history").performClick()
        composeRule.onNodeWithTag("drawer_nav_diff").performClick()
        composeRule.onNode(hasTestTag("secondary_screen_title") and hasText("Changes & Files")).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back to chat").performClick()

        composeRule.onNodeWithContentDescription("Attach and tools").performClick()
        composeRule.onNodeWithText("Attachments & Tools").assertIsDisplayed()
    }
}
