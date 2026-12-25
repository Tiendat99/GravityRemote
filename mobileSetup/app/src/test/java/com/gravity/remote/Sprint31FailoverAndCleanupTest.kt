package com.gravity.remote

import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.ProviderStatusDto
import com.gravity.remote.data.remote.QuotaFailoverResolver
import com.gravity.remote.ui.i18n.EnStrings
import com.gravity.remote.ui.i18n.ViStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Sprint 31 unit tests:
 * - EC-126: Remaining workspace sync UI copy cleanup across VI & EN strings.
 * - EC-128: Quota-Aware Smart Failover classification and target selection.
 */
class Sprint31FailoverAndCleanupTest {

    @Test
    fun ec128_classifiesLimitErrorsAndIgnoresNormalErrors() {
        assertEquals("weekly_limit", QuotaFailoverResolver.classifyLimitReason("Hit weekly limit"))
        assertEquals("rate_limit", QuotaFailoverResolver.classifyLimitReason("HTTP 429 Too Many Requests"))
        assertEquals("quota_exhausted", QuotaFailoverResolver.classifyLimitReason("RESOURCE_EXHAUSTED"))
        assertEquals("auth_verification", QuotaFailoverResolver.classifyLimitReason("Verification required"))
        assertNull(QuotaFailoverResolver.classifyLimitReason("NullPointerException in adapter"))
        assertNull(QuotaFailoverResolver.classifyLimitReason(""))
    }

    @Test
    fun ec128_picksHealthyAlternateReadyProvider() {
        val providers = listOf(
            ProviderStatusDto(id = "antigravity", enabled = true, installed = true, auth_state = "authenticated"),
            ProviderStatusDto(id = "claude_code", enabled = true, installed = true, auth_state = "authenticated"),
            ProviderStatusDto(id = "codex", enabled = true, installed = true, auth_state = "authenticated"),
        )
        val suggestion = QuotaFailoverResolver.buildSuggestion(
            currentProviderId = "antigravity",
            errorText = "Weekly limit reached for current plan",
            availableProviders = providers,
            blockedProviders = setOf("claude_code"),
        )
        assertNotNull(suggestion)
        assertEquals(AiProvider.ANTIGRAVITY, suggestion!!.fromProvider)
        assertEquals(AiProvider.CODEX, suggestion.targetProvider)
        assertEquals("weekly_limit", suggestion.reasonCode)
    }

    @Test
    fun ec128_returnsNullWhenNoAlternateInstalled() {
        val onlyOne = listOf(
            ProviderStatusDto(id = "claude_code", enabled = true, installed = true, auth_state = "authenticated"),
            ProviderStatusDto(id = "codex", enabled = true, installed = false, auth_state = "unknown"),
        )
        assertNull(
            QuotaFailoverResolver.buildSuggestion(
                currentProviderId = "claude_code",
                errorText = "HTTP 429 rate limit",
                availableProviders = onlyOne,
            )
        )
    }

    @Test
    fun ec126_workspaceSyncCopyIsVendorNeutral() {
        for (strings in listOf(ViStrings, EnStrings)) {
            assertFalse(strings.projectManagerSub.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.desktopWorkspacesTitle.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.allDesktopWorkspacesSynced(4).contains("Antigravity", ignoreCase = true))
        }
    }
}
