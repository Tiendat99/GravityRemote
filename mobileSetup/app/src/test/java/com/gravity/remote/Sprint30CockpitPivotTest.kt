package com.gravity.remote

import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.remote.SmartStartupDecision
import com.gravity.remote.data.remote.SmartStartupResolver
import com.gravity.remote.data.remote.StartupPcCandidate
import com.gravity.remote.ui.i18n.EnStrings
import com.gravity.remote.ui.i18n.ViStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sprint 30 (Phase 13 · v3.0.0 pivot) unit tests:
 * - EC-125: Vendor-neutral effectiveDefaultProvider selection in SmartStartupResolver.
 * - EC-126: Neutralized hero/composer/notification copy across VI & EN strings.
 */
class Sprint30CockpitPivotTest {

    @Test
    fun ec125_smartStartupPrefersEffectiveDefaultWhenNoPriorInteraction() {
        val chosen = SmartStartupResolver.pickBestProviderForPc(
            pcId = "pc-work",
            preferredProviderId = null,
            availableProviders = listOf(
                AiProvider.ANTIGRAVITY.id,
                AiProvider.CLAUDE_CODE.id,
                AiProvider.CODEX.id,
            ),
            lastInteractionBySubAccount = emptyMap(),
            effectiveDefaultProvider = AiProvider.CLAUDE_CODE.id,
        )
        assertEquals(AiProvider.CLAUDE_CODE.id, chosen)

        val decision = SmartStartupResolver.resolve(
            preferredPcId = "pc-work",
            preferredProviderId = null,
            candidates = listOf(
                StartupPcCandidate(
                    pcId = "pc-work",
                    pcName = "Work Rig",
                    isOnline = true,
                    availableProviders = listOf(AiProvider.ANTIGRAVITY.id, AiProvider.CODEX.id),
                    effectiveDefaultProvider = AiProvider.CODEX.id,
                ),
            ),
            autoSwitchEnabled = true,
            hasPendingDeepLink = false,
            lastInteractionBySubAccount = emptyMap(),
        )
        assertTrue(decision is SmartStartupDecision.KeepPreferred)
        assertEquals(
            AiProvider.CODEX.id,
            (decision as SmartStartupDecision.KeepPreferred).providerId,
        )
    }

    @Test
    fun ec125_explicitInteractionStillOverridesEffectiveDefault() {
        val chosen = SmartStartupResolver.pickBestProviderForPc(
            pcId = "pc-work",
            preferredProviderId = null,
            availableProviders = listOf(
                AiProvider.CLAUDE_CODE.id,
                AiProvider.CODEX.id,
            ),
            lastInteractionBySubAccount = mapOf(
                "pc-work:${AiProvider.CODEX.id}" to 5_000L,
            ),
            effectiveDefaultProvider = AiProvider.CLAUDE_CODE.id,
        )
        assertEquals(AiProvider.CODEX.id, chosen)
    }

    @Test
    fun ec126_neutralCockpitCopyDoesNotHardcodeSingleVendorInCoreUi() {
        for (strings in listOf(ViStrings, EnStrings)) {
            assertFalse(strings.viewChat.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.heroWelcomeNoPc.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.composerPlaceholder.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.voicePromptTitle.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.notifMonitorDesc.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.notifApprovalDesc.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.notifEventsDesc.contains("Antigravity", ignoreCase = true))
            assertFalse(strings.notifMonitoringSessions(3).contains("Antigravity", ignoreCase = true))
        }
    }
}
