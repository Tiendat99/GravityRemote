package com.gravity.remote.discovery

import com.gravity.remote.data.model.HealthResponse
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.TransportPathMode
import com.gravity.remote.tunnel.NativePeerStatus
import com.gravity.remote.tunnel.NativeProxyEndpoint
import java.util.concurrent.ConcurrentHashMap

data class TransportRouteDecision(
    val mode: TransportPathMode,
    val activeUrl: String,
    val latencyMs: Long,
    val health: HealthResponse,
    val isRemote: Boolean,
    val rttMs: Long? = null,
    val hysteresisHeld: Boolean = false,
)

/**
 * Smart failover policy with 10-second hysteresis (PLAN Sprint 17b / EC-70):
 * 1. On `WIFI_OR_LAN` (when `allowLan = true` & not held by hysteresis): probe `lanUrl` (`600ms`) -> Direct LAN.
 * 2. On `CELLULAR_OR_VPN` or LAN failure or `allowLan = false`: switch immediately to Embedded Iroh (`P2P` / `Relay`).
 * 3. While on Embedded Iroh, hold Remote Tunnel for at least `10s` (`HYSTERESIS_MS`) before probing/returning to LAN
 *    when Wi-Fi flaps, unless Remote Tunnel itself fails.
 * 4. Fall back to `tailscaleUrl` if Iroh is unavailable (e.g. `-SkipNativeBuild` or legacy PC without `pcNodeId`).
 */
class TransportFailoverPolicy(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val LAN_PROBE_TIMEOUT_MS = 600L
        const val TAILSCALE_PROBE_TIMEOUT_MS = 1500L
        const val REMOTE_PROBE_TIMEOUT_MS = 3500L
        const val HYSTERESIS_MS = 10_000L
    }

    private data class PcTransportTrack(
        val mode: TransportPathMode = TransportPathMode.OFFLINE,
        val remoteEnteredAtMs: Long? = null,
    )

    private val tracks = ConcurrentHashMap<String, PcTransportTrack>()

    fun currentMode(pcId: String): TransportPathMode =
        tracks[pcId]?.mode ?: TransportPathMode.OFFLINE

    fun isHysteresisActive(pcId: String, nowMs: Long = clockMs()): Boolean {
        val tr = tracks[pcId] ?: return false
        val entered = tr.remoteEnteredAtMs ?: return false
        return tr.mode.isIrohTunnel && (nowMs - entered) < HYSTERESIS_MS
    }

    fun reset(pcId: String? = null) {
        if (pcId == null) tracks.clear() else tracks.remove(pcId)
    }

    suspend fun resolveForPc(
        profile: PcProfile,
        networkKind: NetworkTransportKind,
        probeHealth: suspend (url: String, timeoutMs: Long) -> Pair<HealthResponse, Long>?,
        openIrohProxy: suspend (PcProfile) -> NativeProxyEndpoint?,
        getPeerStatus: (String) -> NativePeerStatus?,
    ): TransportRouteDecision? {
        val nowMs = clockMs()
        if (networkKind == NetworkTransportKind.OFFLINE) {
            tracks[profile.id] = PcTransportTrack(
                mode = TransportPathMode.OFFLINE,
                remoteEnteredAtMs = null,
            )
            return null
        }
        val prev = tracks[profile.id]
        val heldByHysteresis = isHysteresisActive(profile.id, nowMs)

        // 1. Prefer Direct LAN on Wi-Fi/Ethernet when allowLan=true and NOT inside 10s Remote hysteresis
        if (!heldByHysteresis &&
            networkKind == NetworkTransportKind.WIFI_OR_LAN &&
            profile.allowLan &&
            profile.lanUrl.isNotBlank()
        ) {
            val lanRes = probeHealth(profile.lanUrl, LAN_PROBE_TIMEOUT_MS)
            if (lanRes != null) {
                tracks[profile.id] = PcTransportTrack(
                    mode = TransportPathMode.DIRECT_LAN,
                    remoteEnteredAtMs = null,
                )
                return TransportRouteDecision(
                    mode = TransportPathMode.DIRECT_LAN,
                    activeUrl = profile.lanUrl.trimEnd('/'),
                    latencyMs = lanRes.second,
                    health = lanRes.first,
                    isRemote = false,
                    rttMs = lanRes.second,
                )
            }
        }

        // 2. Embedded Iroh (P2P hole-punching + Blind Relay fallback)
        if (profile.hasRemoteTunnelConfig) {
            val proxy = openIrohProxy(profile)
            if (proxy != null) {
                val remoteHealth = probeHealth(proxy.baseUrl, REMOTE_PROBE_TIMEOUT_MS)
                if (remoteHealth != null) {
                    val peer = getPeerStatus(profile.pcNodeId.orEmpty())
                    val irohMode = classifyIrohTransport(peer)
                    val enteredAt = if (prev?.mode?.isIrohTunnel == true && prev.remoteEnteredAtMs != null) {
                        prev.remoteEnteredAtMs
                    } else {
                        nowMs
                    }
                    tracks[profile.id] = PcTransportTrack(
                        mode = irohMode,
                        remoteEnteredAtMs = enteredAt,
                    )
                    return TransportRouteDecision(
                        mode = irohMode,
                        activeUrl = proxy.baseUrl,
                        latencyMs = remoteHealth.second,
                        health = remoteHealth.first,
                        isRemote = true,
                        rttMs = peer?.rttMs ?: remoteHealth.second,
                        hysteresisHeld = heldByHysteresis,
                    )
                }
            }
        }

        // 2b. If held by hysteresis on Wi-Fi, but Remote Tunnel just failed, allow immediate LAN rescue
        if (heldByHysteresis &&
            networkKind == NetworkTransportKind.WIFI_OR_LAN &&
            profile.allowLan &&
            profile.lanUrl.isNotBlank()
        ) {
            val lanRes = probeHealth(profile.lanUrl, LAN_PROBE_TIMEOUT_MS)
            if (lanRes != null) {
                tracks[profile.id] = PcTransportTrack(
                    mode = TransportPathMode.DIRECT_LAN,
                    remoteEnteredAtMs = null,
                )
                return TransportRouteDecision(
                    mode = TransportPathMode.DIRECT_LAN,
                    activeUrl = profile.lanUrl.trimEnd('/'),
                    latencyMs = lanRes.second,
                    health = lanRes.first,
                    isRemote = false,
                    rttMs = lanRes.second,
                )
            }
        }

        // 3. Fallback to legacy Tailscale URL if configured (or when running without native .so)
        val tsUrl = profile.tailscaleUrl?.takeIf { it.isNotBlank() }
        if (tsUrl != null) {
            val tsRes = probeHealth(tsUrl, TAILSCALE_PROBE_TIMEOUT_MS)
            if (tsRes != null) {
                tracks[profile.id] = PcTransportTrack(
                    mode = TransportPathMode.TAILSCALE,
                    remoteEnteredAtMs = null,
                )
                return TransportRouteDecision(
                    mode = TransportPathMode.TAILSCALE,
                    activeUrl = tsUrl.trimEnd('/'),
                    latencyMs = tsRes.second,
                    health = tsRes.first,
                    isRemote = true,
                    rttMs = tsRes.second,
                )
            }
        }

        tracks[profile.id] = PcTransportTrack(
            mode = TransportPathMode.OFFLINE,
            remoteEnteredAtMs = null,
        )
        return null
    }

    internal fun classifyIrohTransport(peer: NativePeerStatus?): TransportPathMode {
        val kind = peer?.transportKind?.trim()?.lowercase().orEmpty()
        return when {
            kind.contains("p2p") || kind.contains("direct") -> TransportPathMode.IROH_P2P
            kind.contains("relay") -> TransportPathMode.IROH_RELAY
            else -> TransportPathMode.IROH_RELAY
        }
    }
}
