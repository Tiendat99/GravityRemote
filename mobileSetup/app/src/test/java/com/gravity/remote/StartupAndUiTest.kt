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
import androidx.core.content.ContextCompat
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = GravityRemoteApp::class)
class StartupAndUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunchesOnNewChatScreen_opensHistoryDrawer_andNavigatesCleanly() {
        val drawable = ContextCompat.getDrawable(composeRule.activity, R.drawable.ic_brand_logo)
        assertTrue(drawable is BitmapDrawable)

        // Main landing screen is the clean New Chat screen
        composeRule.onNodeWithContentDescription("Gravity Remote").assertIsDisplayed()
        composeRule.onNodeWithText("Trò chuyện với Antigravity").assertIsDisplayed()
        composeRule.onNodeWithText("Kết nối PC để nhắn tin...").assertIsDisplayed()

        // Navigate to PCs via Hero button first
        composeRule.onNodeWithText("Tìm PC").performClick()
        composeRule.onNode(hasTestTag("secondary_screen_title") and hasText("Máy tính & Kết nối")).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Quay lại Chat").performClick()
        composeRule.onNodeWithText("Trò chuyện với Antigravity").assertIsDisplayed()

        // Open slide-out History Drawer and verify navigation & theme controls
        composeRule.onNodeWithContentDescription("Mở lịch sử trò chuyện").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_new_chat").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_nav_pcs").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_nav_settings").assertIsDisplayed()

        // Toggle theme from inside drawer and navigate to Settings
        composeRule.onNodeWithContentDescription("Đổi chế độ Sáng/Tối").performClick()
        composeRule.onNodeWithTag("drawer_nav_settings").performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasTestTag("secondary_screen_title") and hasText("Cài đặt")).assertIsDisplayed()
        composeRule.onNodeWithText("Giao diện (Light / Dark Mode)").assertIsDisplayed()
        composeRule.onNodeWithText("Cập nhật ứng dụng (GitHub Releases)").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_check_app_update").assertIsDisplayed()
        composeRule.onNodeWithText("Sáng").performClick()
        composeRule.onNodeWithText("Tối").performClick()

        composeRule.onNodeWithContentDescription("Quay lại Chat").performClick()
        composeRule.onNodeWithText("Trò chuyện với Antigravity").assertIsDisplayed()

        // Also test Diff navigation from drawer and bottom composer attach sheet
        composeRule.onNodeWithContentDescription("Mở lịch sử trò chuyện").performClick()
        composeRule.onNodeWithTag("drawer_nav_diff").performClick()
        composeRule.onNode(hasTestTag("secondary_screen_title") and hasText("Git Diff & Tệp")).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Quay lại Chat").performClick()

        composeRule.onNodeWithContentDescription("Đính kèm & Công cụ").performClick()
        composeRule.onNodeWithText("Đính kèm & Công cụ nhanh").assertIsDisplayed()
    }
}
