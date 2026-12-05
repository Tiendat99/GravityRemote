package com.gravity.remote.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.gravity.remote.GravityRemoteApp
import com.gravity.remote.ui.i18n.AppStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class AgentMonitorService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        val app = application as? GravityRemoteApp
        val initialStrings = AppStrings.resolve(
            app?.coordinator?.settings?.value?.language ?: com.gravity.remote.data.model.AppLanguage.SYSTEM
        )
        val initial = ApprovalNotifier.buildMonitorNotification(this, 0, 0, initialStrings)
        val promoted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    ApprovalNotifier.MONITOR_NOTIFICATION_ID,
                    initial,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(ApprovalNotifier.MONITOR_NOTIFICATION_ID, initial)
            }
        }.isSuccess
        if (!promoted) {
            stopSelf()
            return
        }

        if (app == null) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager

        serviceScope.launch {
            combine(
                app.coordinator.sessionStates,
                app.coordinator.pcStates,
                app.coordinator.pendingApprovals,
                app.coordinator.settings,
            ) { sessions, pcs, alerts, settings ->
                val activeCount = sessions.values.count {
                    it.wsState == com.gravity.remote.data.remote.WsConnectionState.ONLINE
                } + pcs.values.count { it.isOnline && it.profile.hasValidToken }
                Quad(activeCount.coerceAtLeast(0), alerts.size, settings.language, alerts.singleOrNull())
            }
                .distinctUntilChanged()
                .collect { (activeCount, pendingCount, lang, singleAlert) ->
                val notif = ApprovalNotifier.buildMonitorNotification(
                    this@AgentMonitorService,
                    activeCount,
                    pendingCount,
                    AppStrings.resolve(lang),
                    singleAlert = singleAlert,
                )
                nm?.notify(ApprovalNotifier.MONITOR_NOTIFICATION_ID, notif)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
        private const val ACTION_STOP = "com.gravity.remote.STOP_MONITOR"

        fun syncRunningState(context: Context, shouldRun: Boolean) {
            val intent = Intent(context, AgentMonitorService::class.java)
            if (shouldRun) {
                runCatching { context.startForegroundService(intent) }
            } else {
                intent.action = ACTION_STOP
                runCatching { context.startService(intent) }
            }
        }
    }
}
