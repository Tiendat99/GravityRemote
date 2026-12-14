package com.gravity.remote.service

import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.CrossPcAlert
import java.time.Instant

enum class PowerMode {
    LIVE_WS,
    PUSH_SLEEP,
}

object AdaptivePowerPolicy {
    const val IDLE_SCREEN_OFF_THRESHOLD_MS = 5 * 60 * 1000L

    fun evaluate(
        pushChannelConfigured: Boolean,
        adaptiveBatteryEnabled: Boolean,
        isScreenInteractive: Boolean,
        screenOffElapsedMs: Long,
        hasRunningSessions: Boolean,
        hasPendingApprovals: Boolean,
    ): PowerMode {
        val canSleep = pushChannelConfigured &&
            adaptiveBatteryEnabled &&
            !isScreenInteractive &&
            !hasRunningSessions &&
            !hasPendingApprovals &&
            screenOffElapsedMs >= IDLE_SCREEN_OFF_THRESHOLD_MS
        return if (canSleep) PowerMode.PUSH_SLEEP else PowerMode.LIVE_WS
    }
}

object NeedsYouPriority {
    fun isNeedsYou(
        conv: ConversationRecord,
        pendingApprovals: List<CrossPcAlert>,
    ): Boolean {
        val status = conv.status.trim().lowercase()
        if (status == "awaiting_permission" || status == "awaiting_input") {
            return true
        }
        return pendingApprovals.any { alert ->
            alert.pcId == conv.pcId && (
                alert.sessionId == conv.id ||
                    (!conv.activeSessionId.isNullOrBlank() && alert.sessionId == conv.activeSessionId)
                )
        }
    }

    fun waitStartEpochMs(
        conv: ConversationRecord,
        pendingApprovals: List<CrossPcAlert>,
    ): Long? {
        val matchingAlert = pendingApprovals.firstOrNull { alert ->
            alert.pcId == conv.pcId && (
                alert.sessionId == conv.id ||
                    (!conv.activeSessionId.isNullOrBlank() && alert.sessionId == conv.activeSessionId)
                )
        }
        if (matchingAlert != null) {
            return matchingAlert.receivedAtMs
        }
        return runCatching {
            if (conv.updatedAt.isBlank()) null
            else Instant.parse(conv.updatedAt).toEpochMilli()
        }.getOrNull()
    }

    fun formatWaitLabel(
        sinceEpochMs: Long?,
        nowEpochMs: Long = System.currentTimeMillis(),
        isVietnamese: Boolean = true,
    ): String {
        if (sinceEpochMs == null || sinceEpochMs <= 0L) {
            return if (isVietnamese) "Cần bạn duyệt" else "Needs you"
        }
        val elapsedSec = ((nowEpochMs - sinceEpochMs) / 1000L).coerceAtLeast(0L)
        val suffix = when {
            elapsedSec < 60L -> if (isVietnamese) "vừa xong" else "just now"
            elapsedSec < 3600L -> {
                val mins = elapsedSec / 60L
                if (isVietnamese) "${mins}p" else "${mins}m"
            }
            else -> {
                val hours = elapsedSec / 3600L
                if (isVietnamese) "${hours}g" else "${hours}h"
            }
        }
        return if (isVietnamese) "Cần bạn duyệt · $suffix" else "Needs you · $suffix"
    }
}
