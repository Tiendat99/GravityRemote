package com.gravity.remote.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

enum class NetworkTransportKind {
    WIFI_OR_LAN,
    CELLULAR_OR_VPN,
    OFFLINE,
}

class NetworkMonitor(private val context: Context) {
    fun observeTransportChanges(): Flow<NetworkTransportKind> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(NetworkTransportKind.WIFI_OR_LAN)
            close()
            return@callbackFlow
        }

        fun currentKind(): NetworkTransportKind {
            val net = cm.activeNetwork ?: return NetworkTransportKind.OFFLINE
            val caps = cm.getNetworkCapabilities(net) ?: return NetworkTransportKind.OFFLINE
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransportKind.WIFI_OR_LAN
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> NetworkTransportKind.CELLULAR_OR_VPN
                else -> NetworkTransportKind.OFFLINE
            }
        }

        trySend(currentKind())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(currentKind())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(currentKind())
            }

            override fun onLost(network: Network) {
                trySend(currentKind())
            }
        }

        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(req, callback) }

        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()
}
