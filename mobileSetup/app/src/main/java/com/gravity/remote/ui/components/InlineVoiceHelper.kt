package com.gravity.remote.ui.components

import kotlin.math.abs
import kotlin.math.sin

/**
 * Pure Kotlin helpers for inline SpeechRecognizer streaming into the composer draft (EC-79)
 * without ever discarding partial results on disconnect.
 */
object VoiceDraftMerger {

    fun defaultLocaleTag(isVietnamese: Boolean): String = if (isVietnamese) "vi-VN" else "en-US"

    fun toggleLocaleTag(current: String): String =
        if (current.startsWith("vi", ignoreCase = true)) "en-US" else "vi-VN"

    fun mergePartial(baseDraft: String, partialTranscript: String): String {
        val cleanPartial = partialTranscript.trim()
        val cleanBase = baseDraft.trimEnd()
        if (cleanPartial.isEmpty()) return baseDraft
        return if (cleanBase.isEmpty()) cleanPartial else "$cleanBase $cleanPartial"
    }

    fun commitFinal(baseDraft: String, finalTranscript: String): String =
        mergePartial(baseDraft, finalTranscript)

    fun normalizeRmsToBars(rmsDb: Float, barCount: Int = 12, phase: Int = 0): List<Float> {
        val count = barCount.coerceAtLeast(4)
        // Android SpeechRecognizer typically delivers rmsDb in roughly -2f..10f dB
        val norm = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
        return List(count) { idx ->
            val center = (count - 1) / 2f
            val distFactor = 1f - (abs(idx - center) / (center + 1f)) * 0.45f
            val wave = 0.72f + 0.28f * sin((idx * 0.85 + phase * 0.55)).toFloat()
            (0.18f + norm * 0.82f * distFactor * wave).coerceIn(0.18f, 1f)
        }
    }
}
