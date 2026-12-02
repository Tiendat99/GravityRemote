package com.gravity.remote.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

data class NsdEndpoint(
    val serviceName: String,
    val host: String,
    val port: Int,
) {
    val baseUrl: String get() = "http://$host:$port"
}

class NsdHelper(private val context: Context) {
    companion object {
        const val SERVICE_TYPE = "_gravity-remote._tcp."
    }

    fun discoverServices(): Flow<NsdEndpoint> = callbackFlow {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsd == null) {
            close()
            return@callbackFlow
        }

        val pending = ConcurrentLinkedQueue<NsdServiceInfo>()
        val resolving = AtomicBoolean(false)

        fun resolveNext() {
            if (!resolving.compareAndSet(false, true)) return
            val next = pending.poll()
            if (next == null) {
                resolving.set(false)
                return
            }
            val ok = runCatching {
                @Suppress("DEPRECATION")
                nsd.resolveService(
                    next,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(si: NsdServiceInfo?, errorCode: Int) {
                            resolving.set(false)
                            resolveNext()
                        }

                        override fun onServiceResolved(si: NsdServiceInfo?) {
                            val resolved = si
                            if (resolved != null) {
                                @Suppress("DEPRECATION")
                                val host = resolved.host?.hostAddress
                                val port = resolved.port
                                if (host != null && port in 1..65535) {
                                    trySend(NsdEndpoint(resolved.serviceName, host, port))
                                }
                            }
                            resolving.set(false)
                            resolveNext()
                        }
                    },
                )
            }.isSuccess
            if (!ok) {
                resolving.set(false)
                resolveNext()
            }
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                val info = serviceInfo ?: return
                pending.add(info)
                resolveNext()
            }
        }

        runCatching {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }

        awaitClose {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }
}
