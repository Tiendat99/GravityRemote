package com.gravity.remote.tunnel

import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe registry mapping active local proxy loopback ports (`127.0.0.1:<port>`)
 * to their ephemeral 256-bit `X-Gravity-Local-Secret` hex values (Sprint 17b / EC-66).
 *
 * Strictly gated to loopback hosts so local secrets can NEVER leak to LAN, Tailscale,
 * or external servers.
 */
object LocalProxySecretRegistry {
    private val secretsByPort = ConcurrentHashMap<Int, String>()

    fun register(port: Int, localSecretHex: String) {
        if (port in 1..65535 && localSecretHex.isNotBlank()) {
            secretsByPort[port] = localSecretHex.trim()
        }
    }

    fun unregister(port: Int) {
        secretsByPort.remove(port)
    }

    fun unregisterAll() {
        secretsByPort.clear()
    }

    fun isRegisteredPort(port: Int): Boolean = secretsByPort.containsKey(port)

    fun secretForRequest(host: String?, port: Int): String? {
        if (!isLoopbackHost(host)) return null
        return secretsByPort[port]
    }

    internal fun isLoopbackHost(host: String?): Boolean {
        val h = host?.trim()?.lowercase().orEmpty()
        return h == "127.0.0.1" || h == "localhost" || h == "::1" || h == "[::1]"
    }
}

/**
 * Shared OkHttp [Interceptor] used across `GravityApiClient`, `WsSessionClient`, and
 * Coil 3 `GravityMediaLoader` (PLAN Sprint 17b / EC-66).
 *
 * Attaches `X-Gravity-Local-Secret` exclusively when routing to an active `mobile-bridge`
 * loopback proxy (`127.0.0.1:<port>`) and strips the header for all other hosts.
 */
class LocalProxySecretInterceptor(
    private val secretLookup: (host: String?, port: Int) -> String? = LocalProxySecretRegistry::secretForRequest,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val url = req.url
        val secret = secretLookup(url.host, url.port)
        val updated = if (!secret.isNullOrBlank()) {
            req.newBuilder()
                .header(NativeTunnelBridge.LOCAL_SECRET_HEADER, secret)
                .build()
        } else if (req.header(NativeTunnelBridge.LOCAL_SECRET_HEADER) != null) {
            req.newBuilder()
                .removeHeader(NativeTunnelBridge.LOCAL_SECRET_HEADER)
                .build()
        } else {
            req
        }
        return chain.proceed(updated)
    }
}
