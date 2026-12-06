package com.gravity.remote

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gravity.remote.data.local.CryptoTokenVault
import com.gravity.remote.data.local.VaultEncryptionException
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.ApprovalOption
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.remote.WsSessionClient
import com.gravity.remote.ui.components.ApprovalBannerCard
import com.gravity.remote.ui.components.ListItemKind
import com.gravity.remote.ui.components.MarkdownBlock
import com.gravity.remote.ui.components.MarkdownCodeView
import com.gravity.remote.ui.components.parseMarkdownBlocks
import com.gravity.remote.ui.components.splitTableRow
import com.gravity.remote.ui.components.tableToCsv
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.ui.i18n.LocalAppStrings
import com.gravity.remote.ui.theme.GravityRemoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.GeneralSecurityException
import java.util.Locale
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = GravityRemoteApp::class, qualifiers = "w411dp-h915dp")
class Sprint10FixesTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ec28_tableRowSplittingPreservesCodePipesEscapesBrAndExportsCsv() {
        val row = """| Type | `"a" | "b"` | Line 1<br/>Line 2 | a \| b |"""
        val cells = splitTableRow(row)
        assertEquals(4, cells.size)
        assertEquals("Type", cells[0])
        assertEquals("""`"a" | "b"`""", cells[1])
        assertEquals("Line 1\nLine 2", cells[2])
        assertEquals("a | b", cells[3])

        val md = """
            | Col A | Col B |
            | :--- | ---: |
            | Hello, "world" | `"x" | "y"` |
        """.trimIndent()
        val table = parseMarkdownBlocks(md).filterIsInstance<MarkdownBlock.TableBlock>().single()
        assertEquals(listOf("Col A", "Col B"), table.headers)
        assertEquals(listOf("Hello, \"world\"", """`"x" | "y"`"""), table.rows.single())

        val csv = tableToCsv(table)
        assertTrue(csv.contains("\"Hello, \"\"world\"\"\""))
    }

    @Test
    fun ec29_nestedListsPreserveMultiLevelIndentationAndMixedKinds() {
        val bulletMd = """
            - Mục chính 1
              - Mục con 1.1
              - Mục con 1.2
                - Mục cháu 1.2.1
            - Mục chính 2
        """.trimIndent()
        val bulletBlock = parseMarkdownBlocks(bulletMd).filterIsInstance<MarkdownBlock.BulletListBlock>().single()
        assertEquals(listOf(0, 1, 1, 2, 0), bulletBlock.indentLevels)
        assertEquals(5, bulletBlock.items.size)

        val mixedMd = """
            1. Bước 1
              - Chi tiết bullet
                - [x] Sub-task xong
        """.trimIndent()
        val mixedBlock = parseMarkdownBlocks(mixedMd).filterIsInstance<MarkdownBlock.MixedListBlock>().single()
        assertEquals(3, mixedBlock.items.size)
        assertEquals(0, mixedBlock.items[0].indentLevel)
        assertTrue(mixedBlock.items[0].kind is ListItemKind.Ordered)
        assertEquals(1, mixedBlock.items[1].indentLevel)
        assertEquals(ListItemKind.Bullet, mixedBlock.items[1].kind)
        assertEquals(2, mixedBlock.items[2].indentLevel)
        assertEquals(ListItemKind.Task(true), mixedBlock.items[2].kind)
    }

    @Test
    fun bug04_headingsH1ThroughH6AreParsedWithExactLevels() {
        val md = """
            # H1
            ## H2
            ### H3
            #### H4
            ##### H5
            ###### H6
        """.trimIndent()
        val headings = parseMarkdownBlocks(md).filterIsInstance<MarkdownBlock.Heading>()
        assertEquals(listOf(1, 2, 3, 4, 5, 6), headings.map { it.level })
        assertEquals(listOf("H1", "H2", "H3", "H4", "H5", "H6"), headings.map { it.text })
    }

    @Test
    fun ec42c_cryptoTokenVaultIsFailClosedOnKeystoreFailureAndRoundTripsWithValidKey() {
        try {
            // 1. Keystore failure must NEVER fall back to returning plaintext
            CryptoTokenVault.keyProvider = { throw GeneralSecurityException("Simulated Keystore failure") }
            try {
                CryptoTokenVault.encrypt("super-secret-token")
                fail("Expected VaultEncryptionException when Keystore fails")
            } catch (ex: VaultEncryptionException) {
                assertTrue(ex.message.orEmpty().contains("Fail-closed"))
            }

            // 2. Valid AES-256 key encrypts with prefix and decrypts back identically
            val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
            val testKey = keyGen.generateKey()
            CryptoTokenVault.keyProvider = { testKey }

            val sealed = CryptoTokenVault.encrypt("super-secret-token")
            assertTrue(sealed.startsWith("enc:v1:"))
            assertFalse(sealed.contains("super-secret-token"))
            assertEquals("super-secret-token", CryptoTokenVault.decrypt(sealed))
        } finally {
            CryptoTokenVault.resetKeyProvider()
        }
    }

    @Test
    fun ec42b_wsBackoffScalesUpTo30sWithBoundedJitter() {
        val expectedBase = listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 30_000L)
        expectedBase.forEachIndexed { idx, base ->
            assertEquals(base, WsSessionClient.computeBackoffDelayMs(idx, jitterUnit = 0.0))
            val low = WsSessionClient.computeBackoffDelayMs(idx, jitterUnit = -1.0)
            val high = WsSessionClient.computeBackoffDelayMs(idx, jitterUnit = 1.0)
            assertEquals((base * 0.8).toLong(), low)
            assertEquals((base * 1.2).toLong(), high)
        }
    }

    @Test
    fun ec37_approvalBannerUnlocksForRetryWhenSubmissionFails() {
        val strings = AppStrings.resolve(AppLanguage.VI, Locale("vi"))
        val approval = WsEvent.ApprovalRequired(
            eventId = 10L,
            requestId = "req-retry-1",
            title = "Run command",
            detail = "cargo test",
            readableSummary = "cargo test",
            options = listOf(
                ApprovalOption("allow_once", "allow_once", "Cho phép"),
                ApprovalOption("deny", "reject_once", "Từ chối"),
            ),
            timeoutSeconds = 60L,
        )
        var submitting by mutableStateOf(false)
        var decisionsSent = 0

        composeRule.setContent {
            GravityRemoteTheme(themePreference = ThemePreference.DARK, language = AppLanguage.VI) {
                CompositionLocalProvider(LocalAppStrings provides strings) {
                    ApprovalBannerCard(
                        approval = approval,
                        isSubmitting = submitting,
                        onDecision = {
                            decisionsSent++
                            submitting = true
                        },
                    )
                }
            }
        }

        // First tap -> submits
        composeRule.onNodeWithText("Cho phép").performClick()
        composeRule.waitForIdle()
        assertEquals(1, decisionsSent)

        // Simulate network failure: isSubmitting turns false while approval banner remains
        submitting = false
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Gửi thất bại — chạm để thử lại").assertIsDisplayed()
        composeRule.onNodeWithText("Cho phép").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(2, decisionsSent)
    }

    @Test
    fun ec28_markdownTableFullscreenOpensRenderedTableWithCopyCsvAndMd() {
        val strings = AppStrings.resolve(AppLanguage.VI, Locale("vi"))
        val md = """
            #### Chi tiết Bảng

            > [!WARNING] Kiểm tra bảng

            > Trích dẫn kiểm thử

            | Thành phần | Trạng thái | Giá trị |
            | :--- | :---: | ---: |
            | Engine | `"a" | "b"` | 999,999 |
        """.trimIndent()

        composeRule.setContent {
            GravityRemoteTheme(themePreference = ThemePreference.LIGHT, language = AppLanguage.VI) {
                CompositionLocalProvider(LocalAppStrings provides strings) {
                    MarkdownCodeView(markdown = md)
                }
            }
        }

        composeRule.onNodeWithText("Chi tiết Bảng").assertIsDisplayed()
        composeRule.onNodeWithText("WARNING").assertIsDisplayed()
        composeRule.onNodeWithText("Thành phần").assertIsDisplayed()
        composeRule.onNodeWithText("999,999").assertIsDisplayed()

        // Expand table -> opens rendered FullscreenTableDialog (NOT raw markdown)
        composeRule.onNodeWithContentDescription("Fullscreen").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Chép MD").assertIsDisplayed()
        composeRule.onNodeWithText("Chép CSV").assertIsDisplayed()
    }
}
