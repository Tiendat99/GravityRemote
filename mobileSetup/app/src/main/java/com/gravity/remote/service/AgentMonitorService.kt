package com.gravity.remote.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.gravity.remote.GravityRemoteApp
import com.gravity.remote.ui.i18n.AppStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class AgentMonitorService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val isScreenInteractive = MutableStateFlow(true)
    private val screenOffElapsedReached = MutableStateFlow(false)
    private var screenOffTimerJob: Job? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var lastPowerMode: PowerMode = PowerMode.LIVE_WS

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
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val initiallyInteractive = pm?.isInteractive ?: true
        isScreenInteractive.value = initiallyInteractive
        if (!initiallyInteractive) {
            scheduleScreenOffSleepTimer()
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isScreenInteractive.value = false
                        scheduleScreenOffSleepTimer()
                    }
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                        screenOffTimerJob?.cancel()
                        screenOffTimerJob = null
                        screenOffElapsedReached.value = false
                        isScreenInteractive.value = true
                    }
                }
            }
        }
        screenReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching { registerReceiver(receiver, filter) }

        serviceScope.launch {
            combine(
                app.coordinator.sessionStates,
                app.coordinator.pcStates,
                app.coordinator.pendingApprovals,
                app.coordinator.settings,
                isScreenInteractive,
                screenOffElapsedReached,
            ) { values ->
                @Suppress("UNCHECKED_CAST")
                val sessions = values[0] as Map<*, com.gravity.remote.data.remote.SessionLiveState>
                @Suppress("UNCHECKED_CAST")
                val pcs = values[1] as Map<*, com.gravity.remote.data.remote.PcRuntimeState>
                @Suppress("UNCHECKED_CAST")
                val alerts = values[2] as List<com.gravity.remote.data.model.CrossPcAlert>
                val settings = values[3] as com.gravity.remote.data.model.AppSettings
                val interactive = values[4] as Boolean
                val offElapsedReached = values[5] as Boolean

                val hasRunningSessions = sessions.values.any { it.isRunning } ||
                    pcs.values.any { it.runningSessionsCount > 0 }
                val pushConfigured = settings.pushEnabled && settings.pushEndpoint.isNotBlank()
                val powerMode = AdaptivePowerPolicy.evaluate(
                    pushChannelConfigured = pushConfigured,
                    adaptiveBatteryEnabled = settings.adaptiveBatteryEnabled,
                    isScreenInteractive = interactive,
                    screenOffElapsedMs = if (offElapsedReached) AdaptivePowerPolicy.IDLE_SCREEN_OFF_THRESHOLD_MS else 0L,
                    hasRunningSessions = hasRunningSessions,
                    hasPendingApprovals = alerts.isNotEmpty(),
                )
                val activeCount = sessions.values.count {
                    it.wsState == com.gravity.remote.data.remote.WsConnectionState.ONLINE
                } + pcs.values.count { it.isOnline && it.profile.hasValidToken }
                MonitorSnapshot(
                    activeCount = activeCount.coerceAtLeast(0),
                    pendingCount = alerts.size,
                    language = settings.language,
                    singleAlert = alerts.singleOrNull(),
                    powerMode = powerMode,
                )
            }
                .distinctUntilChanged()
                .collect { snap ->
                    if (snap.powerMode != lastPowerMode) {
                        lastPowerMode = snap.powerMode
                        if (snap.powerMode == PowerMode.PUSH_SLEEP) {
                            app.coordinator.pauseBackgroundSocketsForPowerSave()
                        } else {
                            app.coordinator.resumeBackgroundSocketsAfterPowerSave()
                        }
                    }
                    val notif = ApprovalNotifier.buildMonitorNotification(
                        this@AgentMonitorService,
                        snap.activeCount,
                        snap.pendingCount,
                        AppStrings.resolve(snap.language),
                        singleAlert = snap.singleAlert,
                        isPowerSaveSleeping = snap.powerMode == PowerMode.PUSH_SLEEP,
                    )
                    nm?.notify(ApprovalNotifier.MONITOR_NOTIFICATION_ID, notif)
                }
        }
    }

    private fun scheduleScreenOffSleepTimer() {
        screenOffTimerJob?.cancel()
        screenOffElapsedReached.value = false
        screenOffTimerJob = serviceScope.launch {
            delay(AdaptivePowerPolicy.IDLE_SCREEN_OFF_THRESHOLD_MS)
            if (!isScreenInteractive.value) {
                screenOffElapsedReached.value = true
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
        screenOffTimerJob?.cancel()
        screenReceiver?.let { r -> runCatching { unregisterReceiver(r) } }
        screenReceiver = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private data class MonitorSnapshot(
            val activeCount: Int,
            val pendingCount: Int,
            val language: com.gravity.remote.data.model.AppLanguage,
            val singleAlert: com.gravity.remote.data.model.CrossPcAlert?,
            val powerMode: PowerMode,
        )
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
