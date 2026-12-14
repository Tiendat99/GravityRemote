package com.gravity.remote.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gravity.remote.GravityRemoteApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class UnifiedPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? GravityRemoteApp ?: return
        val action = intent.action.orEmpty()
        when (action) {
            ACTION_MESSAGE -> {
                val rawBytes = intent.getByteArrayExtra(EXTRA_BYTES_MESSAGE)
                val raw = rawBytes?.toString(Charsets.UTF_8)
                    ?: intent.getStringExtra(EXTRA_MESSAGE)
                    ?: return
                val envelope = PushWakeupManager.parseEnvelope(raw) ?: return
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        withTimeoutOrNull(8_000L) {
                            app.coordinator.handlePushWakeup(envelope)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
            ACTION_NEW_ENDPOINT -> {
                val endpoint = intent.getStringExtra(EXTRA_ENDPOINT).orEmpty().trim()
                if (PushWakeupManager.isValidPushEndpoint(endpoint)) {
                    val pending = goAsync()
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        try {
                            withTimeoutOrNull(8_000L) {
                                app.coordinator.onUnifiedPushEndpointReceived(endpoint)
                            }
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
            ACTION_UNREGISTERED -> {
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        withTimeoutOrNull(5_000L) {
                            app.coordinator.onUnifiedPushUnregistered()
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE"
        const val ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT"
        const val ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED"
        const val ACTION_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED"

        private const val EXTRA_MESSAGE = "message"
        private const val EXTRA_BYTES_MESSAGE = "bytesMessage"
        private const val EXTRA_ENDPOINT = "endpoint"
    }
}
