package com.gravity.remote.data.remote

import com.gravity.remote.data.model.AiProvider

data class StartupPcCandidate(
    val pcId: String,
    val pcName: String,
    val isOnline: Boolean,
    val hasPendingApproval: Boolean = false,
    val runningSessionsCount: Int = 0,
    val lastInteractionAtMs: Long = 0L,
    val lastServerActivityMs: Long = 0L,
    val availableProviders: List<String> = listOf(AiProvider.ANTIGRAVITY.id),
    val effectiveDefaultProvider: String? = null,
)

sealed class SmartStartupDecision {
    data class KeepPreferred(
        val pcId: String,
        val providerId: String,
        val isOnline: Boolean,
    ) : SmartStartupDecision()

    data class SoftAutoSwitch(
        val previousPcId: String,
        val previousPcName: String,
        val targetPcId: String,
        val targetPcName: String,
        val targetProviderId: String,
    ) : SmartStartupDecision()

    data object DeferredToDeepLink : SmartStartupDecision()
}

/**
 * Deterministic Smart Startup Resolver (Sprint 15 · EC-51, EC-52, EC-58..EC-61).
 *
 * Rules:
 * 1. Notification Deep-Link always holds Priority #0 (never overridden by auto-switch).
 * 2. Waits up to `GRACE_WINDOW_MS` (1500ms) for `preferredPcId` before switching so a slower
 *    Tailscale link (e.g. 700ms) is never preempted by a fast LAN PC (10ms).
 * 3. If `preferredPcId` is offline and `autoSwitchEnabled == true`, picks the best online PC
 *    (pending approvals > running sessions > most recent interaction/activity) WITHOUT mutating
 *    `preferredLastPcId` until the user explicitly interacts.
 * 4. Anti-Surprise Rule: if `preferredPcId` comes online later after a soft auto-switch,
 *    never yank the user's screen — offer a non-intrusive return chip instead.
 */
object SmartStartupResolver {
    const val GRACE_WINDOW_MS: Long = 1_500L

    fun pickBestProviderForPc(
        pcId: String,
        preferredProviderId: String?,
        availableProviders: List<String>,
        lastInteractionBySubAccount: Map<String, Long>,
        effectiveDefaultProvider: String? = null,
    ): String {
        val normalizedAvail = availableProviders
            .map { AiProvider.fromId(it).id }
            .distinct()
            .ifEmpty { listOf(AiProvider.ANTIGRAVITY.id) }

        val pref = preferredProviderId?.let { AiProvider.fromId(it).id }
        if (pref != null && pref in normalizedAvail) {
            return pref
        }
        val withInteraction = normalizedAvail.filter { pid ->
            (lastInteractionBySubAccount["$pcId:$pid"] ?: 0L) > 0L
        }
        if (withInteraction.isNotEmpty()) {
            return withInteraction.maxByOrNull { pid ->
                lastInteractionBySubAccount["$pcId:$pid"] ?: 0L
            } ?: normalizedAvail.first()
        }
        val effective = effectiveDefaultProvider?.takeIf { it.isNotBlank() }?.let { AiProvider.fromId(it).id }
        if (effective != null && effective in normalizedAvail) {
            return effective
        }
        return normalizedAvail.first()
    }

    fun resolve(
        preferredPcId: String?,
        preferredProviderId: String?,
        candidates: List<StartupPcCandidate>,
        autoSwitchEnabled: Boolean,
        hasPendingDeepLink: Boolean,
        lastInteractionBySubAccount: Map<String, Long> = emptyMap(),
    ): SmartStartupDecision {
        if (hasPendingDeepLink) {
            return SmartStartupDecision.DeferredToDeepLink
        }
        if (candidates.isEmpty()) {
            return SmartStartupDecision.KeepPreferred(
                pcId = preferredPcId.orEmpty(),
                providerId = AiProvider.fromId(preferredProviderId).id,
                isOnline = false,
            )
        }

        val preferred = preferredPcId?.let { id -> candidates.firstOrNull { it.pcId == id } }
            ?: candidates.first()

        // Preferred PC responded within the 1.5s grace window -> stay on it (EC-51, EC-59)
        if (preferred.isOnline) {
            val prov = pickBestProviderForPc(
                pcId = preferred.pcId,
                preferredProviderId = preferredProviderId,
                availableProviders = preferred.availableProviders,
                lastInteractionBySubAccount = lastInteractionBySubAccount,
                effectiveDefaultProvider = preferred.effectiveDefaultProvider,
            )
            return SmartStartupDecision.KeepPreferred(
                pcId = preferred.pcId,
                providerId = prov,
                isOnline = true,
            )
        }

        // Preferred PC is offline: check if soft auto-switch is enabled and another PC is online (EC-58)
        val onlineOthers = candidates.filter { it.isOnline && it.pcId != preferred.pcId }
        if (autoSwitchEnabled && onlineOthers.isNotEmpty()) {
            val best = onlineOthers.maxWith(
                compareBy<StartupPcCandidate>(
                    { if (it.hasPendingApproval) 1 else 0 },
                    { if (it.runningSessionsCount > 0) 1 else 0 },
                    { maxOf(it.lastInteractionAtMs, it.lastServerActivityMs) },
                )
            )
            val bestProv = pickBestProviderForPc(
                pcId = best.pcId,
                preferredProviderId = null,
                availableProviders = best.availableProviders,
                lastInteractionBySubAccount = lastInteractionBySubAccount,
                effectiveDefaultProvider = best.effectiveDefaultProvider,
            )
            return SmartStartupDecision.SoftAutoSwitch(
                previousPcId = preferred.pcId,
                previousPcName = preferred.pcName,
                targetPcId = best.pcId,
                targetPcName = best.pcName,
                targetProviderId = bestProv,
            )
        }

        // All PCs offline or auto-switch disabled -> keep preferred PC in offline cache mode (EC-60)
        return SmartStartupDecision.KeepPreferred(
            pcId = preferred.pcId,
            providerId = AiProvider.fromId(preferredProviderId).id,
            isOnline = false,
        )
    }

    /** Anti-Surprise Rule (EC-61): returns true if we should show a gentle return chip instead of yanking UI. */
    fun shouldOfferLateOnlineChip(
        softSwitchedFromPcId: String?,
        activePcId: String?,
        newlyOnlinePcId: String,
    ): Boolean =
        !softSwitchedFromPcId.isNullOrBlank() &&
            softSwitchedFromPcId == newlyOnlinePcId &&
            activePcId != newlyOnlinePcId
}
