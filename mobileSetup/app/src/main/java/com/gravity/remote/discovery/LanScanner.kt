package com.gravity.remote.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.gravity.remote.data.model.DiscoveredPc
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.remote.GravityApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger

data class LanScanSnapshot(
    val isScanning: Boolean,
    val scannedCount: Int,
    val totalTargets: Int,
    val activeSubnets: List<String>,
    val devices: List<DiscoveredPc>,
)

class LanScanner(
    private val apiClient: GravityApiClient,
) {
    fun scanFlow(
        context: Context,
        savedProfiles: List<PcProfile>,
        ports: List<Int>,
        timeoutMs: Long = 350L,
    ): Flow<LanScanSnapshot> = channelFlow {
        val cleanPorts = ports.filter { it in 1..65535 }.ifEmpty { listOf(8765) }.distinct()
        val links = withContext(Dispatchers.IO) { getActiveIpv4Links(context) }
        val subnetLabels = links.map { "${it.first}/${it.second}" }.ifEmpty { listOf("Không có Wi-Fi LAN") }

        val targetUrls = linkedSetOf<String>()
        // Tier 0: saved PCs (LAN + Tailscale)
        for (p in savedProfiles) {
            if (p.lanUrl.isNotBlank()) targetUrls += p.lanUrl.trimEnd('/')
            if (!p.tailscaleUrl.isNullOrBlank()) targetUrls += p.tailscaleUrl.trimEnd('/')
        }
        // Tier 1: active Wi-Fi LAN subnets
        for ((ip, prefix) in links) {
            if (!QrPayloadParser.isTailscaleIp(ip)) {
                for (host in buildSubnetHostIps(ip, prefix)) {
                    for (port in cleanPorts) {
                        targetUrls += "http://$host:$port"
                    }
                }
            }
        }

        val total = targetUrls.size
        val resultsMap = linkedMapOf<String, DiscoveredPc>()
        for (p in savedProfiles) {
            val base = p.activeBaseUrl
            val uri = runCatching { URI(base) }.getOrNull()
            resultsMap["${p.hostName.lowercase()}:${p.port}"] = DiscoveredPc(
                key = p.id,
                hostName = p.hostName,
                baseUrl = base,
                ip = uri?.host.orEmpty(),
                port = p.port,
                agyVersion = p.lastAgyVersion,
                latencyMs = -1L,
                isTailscale = QrPayloadParser.isTailscaleIp(uri?.host.orEmpty()),
                isOnline = false,
                savedProfile = p,
            )
        }

        val mapMutex = Mutex()
        val counter = AtomicInteger(0)
        send(
            LanScanSnapshot(
                isScanning = total > 0,
                scannedCount = 0,
                totalTargets = total,
                activeSubnets = subnetLabels,
                devices = sortDevices(resultsMap.values),
            )
        )

        if (total == 0) {
            close()
            return@channelFlow
        }

        val sem = Semaphore(64)
        coroutineScope {
            targetUrls.map { url ->
                launch(Dispatchers.IO) {
                    sem.withPermit {
                        val hit = probeOne(url, timeoutMs, savedProfiles)
                        val done = counter.incrementAndGet()
                        mapMutex.withLock {
                            if (hit != null) {
                                val existing = resultsMap[hit.key]
                                // Prefer non-Tailscale LAN over Tailscale if both reach the same host
                                if (existing == null || !existing.isOnline || (existing.isTailscale && !hit.isTailscale)) {
                                    resultsMap[hit.key] = hit
                                }
                            }
                            if (hit != null || done % 20 == 0 || done == total) {
                                trySend(
                                    LanScanSnapshot(
                                        isScanning = done < total,
                                        scannedCount = done,
                                        totalTargets = total,
                                        activeSubnets = subnetLabels,
                                        devices = sortDevices(resultsMap.values),
                                    )
                                )
                            }
                        }
                    }
                }
            }.forEach { it.join() }
        }

        send(
            LanScanSnapshot(
                isScanning = false,
                scannedCount = total,
                totalTargets = total,
                activeSubnets = subnetLabels,
                devices = sortDevices(resultsMap.values),
            )
        )
        close()
    }

    private suspend fun probeOne(
        baseUrl: String,
        timeoutMs: Long,
        savedProfiles: List<PcProfile>,
    ): DiscoveredPc? {
        val (health, latency) = runCatching { apiClient.health(baseUrl, timeoutMs) }.getOrNull()
            ?: return null
        val uri = runCatching { URI(baseUrl) }.getOrNull()
        val hostIp = uri?.host.orEmpty()
        val port = if ((uri?.port ?: -1) in 1..65535) uri!!.port else health.port
        val key = "${health.host_name.lowercase()}:$port"
        val matched = savedProfiles.firstOrNull {
            (it.hostName.equals(health.host_name, ignoreCase = true) && it.port == port) ||
                it.lanUrl.trimEnd('/').equals(baseUrl.trimEnd('/'), ignoreCase = true) ||
                it.tailscaleUrl?.trimEnd('/')?.equals(baseUrl.trimEnd('/'), ignoreCase = true) == true
        }
        return DiscoveredPc(
            key = key,
            hostName = health.host_name,
            baseUrl = baseUrl.trimEnd('/'),
            ip = hostIp,
            port = port,
            agyVersion = health.agy_version,
            latencyMs = latency,
            isTailscale = QrPayloadParser.isTailscaleIp(hostIp),
            isOnline = true,
            macAddress = health.mac_addresses.firstOrNull(),
            savedProfile = matched,
        )
    }

    private fun sortDevices(items: Collection<DiscoveredPc>): List<DiscoveredPc> =
        items.sortedWith(
            compareByDescending<DiscoveredPc> { it.isOnline }
                .thenByDescending { it.savedProfile != null }
                .thenBy { it.isTailscale }
                .thenBy { it.hostName.lowercase() }
        )

    companion object {
        fun parsePortCsv(csv: String): List<Int> =
            csv.split(",", ";", " ")
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it in 1..65535 }
                .ifEmpty { listOf(8765) }
                .distinct()

        fun buildSubnetHostIps(localIp: String, prefixLength: Int, maxHosts: Int = 510): List<String> {
            val parts = localIp.split(".")
            if (parts.size != 4) return emptyList()
            val octets = parts.map { it.toIntOrNull() ?: return emptyList() }
            if (octets.any { it !in 0..255 }) return emptyList()

            val selfInt = (octets[0] shl 24) or (octets[1] shl 16) or (octets[2] shl 8) or octets[3]
            val clampedPrefix = prefixLength.coerceIn(16, 30)
            val effectivePrefix = if (clampedPrefix < 23) 24 else clampedPrefix
            val mask = if (effectivePrefix == 0) 0 else (-1 shl (32 - effectivePrefix))
            val network = selfInt and mask
            val broadcast = network or mask.inv()

            val hosts = ArrayList<String>()
            var cur = network + 1
            while (cur < broadcast && hosts.size < maxHosts) {
                if (cur != selfInt) {
                    hosts += "${(cur ushr 24) and 0xFF}.${(cur ushr 16) and 0xFF}.${(cur ushr 8) and 0xFF}.${cur and 0xFF}"
                }
                cur++
            }
            return hosts
        }

        fun getActiveIpv4Links(context: Context): List<Pair<String, Int>> {
            val found = linkedSetOf<Pair<String, Int>>()
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                if (cm != null) {
                    val networks = buildList {
                        cm.activeNetwork?.let { add(it) }
                        @Suppress("DEPRECATION")
                        cm.allNetworks.forEach { if (!contains(it)) add(it) }
                    }
                    for (net in networks) {
                        val caps = cm.getNetworkCapabilities(net) ?: continue
                        val isLanCapable = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                        if (!isLanCapable) continue
                        val lp = cm.getLinkProperties(net) ?: continue
                        for (la in lp.linkAddresses) {
                            val addr = la.address
                            if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                                found += (addr.hostAddress.orEmpty() to la.prefixLength)
                            }
                        }
                    }
                }
            }

            if (found.isEmpty()) {
                runCatching {
                    val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
                    for (iface in ifaces) {
                        if (!iface.isUp || iface.isLoopback) continue
                        for (ia in iface.interfaceAddresses) {
                            val addr = ia.address
                            if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                                found += (addr.hostAddress.orEmpty() to ia.networkPrefixLength.toInt())
                            }
                        }
                    }
                }
            }
            return found.filter { it.first.isNotBlank() }
        }
    }
}
