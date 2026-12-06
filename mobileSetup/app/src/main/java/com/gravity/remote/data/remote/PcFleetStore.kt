package com.gravity.remote.data.remote

import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.discovery.LanScanSnapshot
import java.net.URI

/**
 * Modular domain store for PC Fleet endpoint normalization & reachable URL resolution
 * (extracted from MultiPcCoordinator in Sprint 12; prepared for 3-tier LAN / Iroh / Tailscale failover).
 */
object PcFleetStore {
    fun resolveReachableBaseUrl(
        profile: PcProfile,
        pcStates: Map<String, PcRuntimeState>,
        scanSnapshot: LanScanSnapshot,
    ): String {
        val runtime = pcStates[profile.id]
        val runtimeActive = runtime?.activeUrl
        if (!runtimeActive.isNullOrBlank() && runtime.isOnline) {
            return runtimeActive.trimEnd('/')
        }
        val scanned = scanSnapshot.devices.firstOrNull {
            it.isOnline && (it.savedProfile?.id == profile.id ||
                (it.hostName.equals(profile.hostName, true) && it.port == profile.port))
        }
        return scanned?.baseUrl ?: profile.activeBaseUrl
    }

    fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (uri.host.isNullOrBlank()) return null
        val port = if (uri.port in 1..65535) ":${uri.port}" else ":8765"
        return "${uri.scheme?.lowercase()}://${uri.host}$port"
    }
}
