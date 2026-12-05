package com.gravity.remote.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gravity.remote.GravityRemoteApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ApprovalActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pcId = intent.getStringExtra(ApprovalNotifier.EXTRA_PC_ID) ?: return
        val sessionId = intent.getStringExtra(ApprovalNotifier.EXTRA_SESSION_ID) ?: return
        val requestId = intent.getStringExtra(ApprovalNotifier.EXTRA_REQUEST_ID) ?: return
        val decision = intent.getStringExtra(ApprovalNotifier.EXTRA_DECISION) ?: "deny"
        val notifId = intent.getIntExtra(ApprovalNotifier.EXTRA_NOTIF_ID, -1)

        val app = context.applicationContext as? GravityRemoteApp
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app?.coordinator?.resolveApprovalWithRestFallback(pcId, sessionId, requestId, decision)
                if (notifId >= 0) {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel(notifId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
