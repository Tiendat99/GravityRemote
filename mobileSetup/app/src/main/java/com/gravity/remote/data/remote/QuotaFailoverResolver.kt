package com.gravity.remote.data.remote

import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.ProviderStatusDto

data class FailoverSuggestion(
    val fromProvider: AiProvider,
    val targetProvider: AiProvider,
    val reasonCode: String,
)

/**
 * Quota-Aware Smart Failover Resolver (Sprint 31 · EC-128).
 *
 * Detects rate-limit / weekly-limit / quota / auth-verification errors and picks the best
 * alternate ready CLI provider so the user can hand off context in 1 tap instead of stalling.
 */
object QuotaFailoverResolver {

    fun classifyLimitReason(text: String): String? {
        if (text.isBlank()) return null
        val lower = text.lowercase()
        return when {
            lower.contains("verification required") || lower.contains("auth_verification") ->
                "auth_verification"
            lower.contains("weekly limit") || lower.contains("weekly_limit") ->
                "weekly_limit"
            lower.contains("quota exceeded") ||
                lower.contains("quota_exhausted") ||
                lower.contains("insufficient_quota") ||
                lower.contains("resource_exhausted") ||
                lower.contains("usage limit") ->
                "quota_exhausted"
            lower.contains("rate limit") ||
                lower.contains("rate_limit") ||
                lower.contains("too many requests") ||
                Regex("""\b429\b""").containsMatchIn(lower) ->
                "rate_limit"
            else -> null
        }
    }

    fun pickTargetProvider(
        currentProviderId: String,
        availableProviders: List<ProviderStatusDto>,
        blockedProviders: Set<String> = emptySet(),
    ): AiProvider? {
        val current = AiProvider.fromId(currentProviderId)
        val blockedNorm = blockedProviders.map { AiProvider.fromId(it).id }.toSet()

        val candidates = availableProviders.filter { dto ->
            val pid = AiProvider.fromId(dto.id)
            pid != current && dto.enabled && dto.installed
        }
        if (candidates.isEmpty()) return null

        val healthyAuth = candidates.firstOrNull { dto ->
            dto.auth_state.equals("authenticated", ignoreCase = true) &&
                AiProvider.fromId(dto.id).id !in blockedNorm
        }
        val anyAuth = candidates.firstOrNull { dto ->
            dto.auth_state.equals("authenticated", ignoreCase = true)
        }
        val healthyInstalled = candidates.firstOrNull { dto ->
            AiProvider.fromId(dto.id).id !in blockedNorm
        }
        val chosen = healthyAuth ?: anyAuth ?: healthyInstalled ?: return null
        return AiProvider.fromId(chosen.id)
    }

    fun buildSuggestion(
        currentProviderId: String,
        errorText: String,
        availableProviders: List<ProviderStatusDto>,
        blockedProviders: Set<String> = emptySet(),
    ): FailoverSuggestion? {
        val reason = classifyLimitReason(errorText) ?: return null
        val target = pickTargetProvider(
            currentProviderId = currentProviderId,
            availableProviders = availableProviders,
            blockedProviders = blockedProviders + AiProvider.fromId(currentProviderId).id,
        ) ?: return null
        return FailoverSuggestion(
            fromProvider = AiProvider.fromId(currentProviderId),
            targetProvider = target,
            reasonCode = reason,
        )
    }
}
