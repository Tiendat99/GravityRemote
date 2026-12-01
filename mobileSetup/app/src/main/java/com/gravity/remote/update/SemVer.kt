package com.gravity.remote.update

sealed interface PreReleaseId : Comparable<PreReleaseId> {
    data class Numeric(val value: Long) : PreReleaseId {
        override fun compareTo(other: PreReleaseId): Int = when (other) {
            is Numeric -> value.compareTo(other.value)
            is Alpha -> -1
        }
    }

    data class Alpha(val value: String) : PreReleaseId {
        override fun compareTo(other: PreReleaseId): Int = when (other) {
            is Numeric -> 1
            is Alpha -> value.compareTo(other.value)
        }
    }
}

data class SemVer(
    val major: Long,
    val minor: Long,
    val patch: Long,
    val preRelease: List<PreReleaseId> = emptyList(),
) : Comparable<SemVer> {

    override fun compareTo(other: SemVer): Int {
        val majorCmp = major.compareTo(other.major)
        if (majorCmp != 0) return majorCmp
        val minorCmp = minor.compareTo(other.minor)
        if (minorCmp != 0) return minorCmp
        val patchCmp = patch.compareTo(other.patch)
        if (patchCmp != 0) return patchCmp

        if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1

        val minLen = minOf(preRelease.size, other.preRelease.size)
        for (i in 0 until minLen) {
            val cmp = preRelease[i].compareTo(other.preRelease[i])
            if (cmp != 0) return cmp
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }

    companion object {
        fun normalize(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V")

        fun parse(raw: String): SemVer? {
            val cleaned = normalize(raw).substringBefore('+')
            if (cleaned.isEmpty()) return null

            val dashIdx = cleaned.indexOf('-')
            val corePart: String
            val prePart: String?
            if (dashIdx >= 0) {
                corePart = cleaned.substring(0, dashIdx)
                prePart = cleaned.substring(dashIdx + 1)
                if (prePart.isBlank()) return null
            } else {
                corePart = cleaned
                prePart = null
            }

            val segments = corePart.split('.')
            if (segments.isEmpty() || segments.size > 4) return null
            val major = segments[0].toLongOrNull() ?: return null
            val minor = segments.getOrNull(1)?.let { it.toLongOrNull() ?: return null } ?: 0L
            val patch = segments.getOrNull(2)?.let { it.toLongOrNull() ?: return null } ?: 0L
            if (segments.size == 4 && segments[3].toLongOrNull() == null) return null

            val preIds = if (prePart != null) {
                prePart.split('.').map { seg ->
                    if (seg.isEmpty()) return null
                    seg.toLongOrNull()?.let { PreReleaseId.Numeric(it) } ?: PreReleaseId.Alpha(seg)
                }
            } else {
                emptyList()
            }

            return SemVer(major, minor, patch, preIds)
        }

        fun isNewer(candidate: String, current: String): Boolean {
            val cand = parse(candidate) ?: return false
            val cur = parse(current) ?: return false
            return cand > cur
        }
    }
}
