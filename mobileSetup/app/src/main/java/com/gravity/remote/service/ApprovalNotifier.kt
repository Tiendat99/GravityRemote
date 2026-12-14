package com.gravity.remote.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.gravity.remote.MainActivity
import com.gravity.remote.R
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.CrossPcAlert
import com.gravity.remote.ui.i18n.AppStrings
import java.util.UUID

object ApprovalNotifier {
    const val CHANNEL_MONITOR = "gravity_monitor_channel"
    const val CHANNEL_APPROVAL = "gravity_approval_channel"
    const val CHANNEL_EVENTS = "gravity_events_channel"
    const val GROUP_EVENTS = "gravity_events_group"
    const val MONITOR_NOTIFICATION_ID = 1001

    const val EXTRA_PC_ID = "extra_pc_id"
    const val EXTRA_PROVIDER_ID = "extra_provider_id"
    const val EXTRA_SESSION_ID = "extra_session_id"
    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
    const val EXTRA_PROJECT_ID = "extra_project_id"
    const val EXTRA_NAV_NONCE = "extra_nav_nonce"
    const val EXTRA_REQUEST_ID = "extra_request_id"
    const val EXTRA_DECISION = "extra_decision"
    const val EXTRA_NOTIF_ID = "extra_notif_id"

    fun ensureChannels(
        context: Context,
        strings: AppStrings = AppStrings.resolve(AppLanguage.SYSTEM),
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val monitor = NotificationChannel(
            CHANNEL_MONITOR,
            strings.notifMonitorTitle,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = strings.notifMonitorDesc
        }

        val approval = NotificationChannel(
            CHANNEL_APPROVAL,
            strings.notifApprovalTitle,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = strings.notifApprovalDesc
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 220, 110, 220)
        }

        val events = NotificationChannel(
            CHANNEL_EVENTS,
            strings.notifEventsTitle,
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = strings.notifEventsDesc
        }

        nm.createNotificationChannel(monitor)
        nm.createNotificationChannel(approval)
        nm.createNotificationChannel(events)
    }

    fun buildMonitorNotification(
        context: Context,
        connectedCount: Int,
        pendingApprovals: Int,
        strings: AppStrings = AppStrings.resolve(AppLanguage.SYSTEM),
        singleAlert: CrossPcAlert? = null,
        isPowerSaveSleeping: Boolean = false,
    ): Notification {
        ensureChannels(context, strings)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (singleAlert != null) {
                putExtra(EXTRA_PC_ID, singleAlert.pcId)
                putExtra(EXTRA_SESSION_ID, singleAlert.sessionId)
                putExtra(EXTRA_CONVERSATION_ID, singleAlert.sessionId)
                putExtra(EXTRA_NAV_NONCE, "mon_${singleAlert.pcId}_${singleAlert.sessionId}_${singleAlert.approval.requestId}")
            }
        }
        val pi = PendingIntent.getActivity(
            context,
            if (singleAlert != null) 1 else 0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when {
            pendingApprovals > 0 -> strings.notifPendingAndOnline(pendingApprovals, connectedCount)
            isPowerSaveSleeping -> strings.notifPowerSaveSleep
            connectedCount > 0 -> strings.notifMonitoringSessions(connectedCount)
            else -> strings.notifWaitingPc
        }
        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_gravity)
            .setContentTitle(strings.appName)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }

    fun showApprovalNotification(
        context: Context,
        alert: CrossPcAlert,
        withSound: Boolean,
        withVibration: Boolean,
        strings: AppStrings = AppStrings.resolve(AppLanguage.SYSTEM),
        providerId: String = "",
    ) {
        ensureChannels(context, strings)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = alertNotificationId(alert.pcId, alert.sessionId, alert.approval.requestId)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PC_ID, alert.pcId)
            if (providerId.isNotBlank()) putExtra(EXTRA_PROVIDER_ID, providerId)
            putExtra(EXTRA_SESSION_ID, alert.sessionId)
            putExtra(EXTRA_CONVERSATION_ID, alert.sessionId)
            putExtra(EXTRA_NAV_NONCE, UUID.randomUUID().toString())
        }
        val openPi = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_APPROVAL)
            .setSmallIcon(R.drawable.ic_stat_gravity)
            .setContentTitle("[${alert.pcName}] ${alert.approval.title.ifBlank { strings.approvalDefaultTitle }}")
            .setContentText("${alert.projectName}: ${alert.approval.readableSummary}")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("${alert.projectName} · ${alert.approval.readableSummary}\n(${alert.approval.timeoutSeconds}s)")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setGroup(GROUP_EVENTS)
            .setAutoCancel(true)
            .setContentIntent(openPi)

        val dynOpts = alert.approval.options.take(3)
        if (dynOpts.isNotEmpty()) {
            dynOpts.forEachIndexed { idx, opt ->
                val label = when {
                    opt.name.isNotBlank() && opt.name != opt.optionId -> opt.name
                    opt.kind == "allow_once" -> strings.allowOnce
                    opt.kind == "allow_always" -> strings.allowAlways
                    opt.kind.contains("reject") || opt.kind == "deny" -> strings.deny
                    else -> opt.name.ifBlank { opt.optionId }
                }
                val pi = decisionPendingIntent(context, notifId + idx + 1, alert, opt.optionId, notifId)
                builder.addAction(0, label, pi)
            }
        } else {
            val allowOncePi = decisionPendingIntent(context, notifId + 1, alert, "allow_once", notifId)
            val allowAlwaysPi = decisionPendingIntent(context, notifId + 2, alert, "allow_always", notifId)
            val denyPi = decisionPendingIntent(context, notifId + 3, alert, "deny", notifId)
            builder
                .addAction(0, strings.allowOnce, allowOncePi)
                .addAction(0, strings.allowAlways, allowAlwaysPi)
                .addAction(0, strings.deny, denyPi)
        }

        if (!withSound) {
            builder.setSilent(true)
        }

        nm.notify(notifId, builder.build())
        if (withVibration) {
            vibratePattern(context, longArrayOf(0, 180, 90, 200))
        }
    }

    fun cancelApprovalNotification(context: Context, pcId: String, sessionId: String, requestId: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(alertNotificationId(pcId, sessionId, requestId))
    }

    fun notifyTurnComplete(
        context: Context,
        pcName: String,
        projectName: String,
        vibrate: Boolean,
        strings: AppStrings = AppStrings.resolve(AppLanguage.SYSTEM),
        pcId: String = "",
        sessionId: String = "",
        conversationId: String = sessionId,
        projectId: String = "",
        title: String = "",
        providerId: String = "antigravity",
    ) {
        ensureChannels(context, strings)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifKey = if (pcId.isNotBlank() && sessionId.isNotBlank()) "$pcId:$sessionId" else "$pcName:$projectName"
        val notifId = 40000 + (notifKey.hashCode() and 0x0FFFFFFF)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (pcId.isNotBlank()) putExtra(EXTRA_PC_ID, pcId)
            if (providerId.isNotBlank()) putExtra(EXTRA_PROVIDER_ID, providerId)
            if (sessionId.isNotBlank()) putExtra(EXTRA_SESSION_ID, sessionId)
            if (conversationId.isNotBlank()) putExtra(EXTRA_CONVERSATION_ID, conversationId)
            if (projectId.isNotBlank()) putExtra(EXTRA_PROJECT_ID, projectId)
            putExtra(EXTRA_NAV_NONCE, UUID.randomUUID().toString())
        }
        val openPi = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val bodyText = if (title.isNotBlank() && title != projectName) {
            "$projectName · $title"
        } else {
            strings.notifTurnCompleteBody(projectName)
        }
        val notif = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_gravity)
            .setContentTitle(strings.notifTurnCompleteTitle(pcName))
            .setContentText(bodyText)
            .setGroup(GROUP_EVENTS)
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(openPi)
            .build()
        nm.notify(notifId, notif)
        if (vibrate) {
            vibratePattern(context, longArrayOf(0, 70))
        }
    }

    fun notifyPushAttention(
        context: Context,
        pcName: String,
        title: String,
        body: String,
        pcId: String = "",
        sessionId: String = "",
        providerId: String = "antigravity",
        highPriority: Boolean = false,
        vibrate: Boolean = false,
        strings: AppStrings = AppStrings.resolve(AppLanguage.SYSTEM),
    ) {
        ensureChannels(context, strings)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val key = "${pcId}:${sessionId}:${title}"
        val notifId = 50000 + (key.hashCode() and 0x0FFFFFFF)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (pcId.isNotBlank()) putExtra(EXTRA_PC_ID, pcId)
            if (providerId.isNotBlank()) putExtra(EXTRA_PROVIDER_ID, providerId)
            if (sessionId.isNotBlank()) {
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_CONVERSATION_ID, sessionId)
            }
            putExtra(EXTRA_NAV_NONCE, UUID.randomUUID().toString())
        }
        val openPi = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val channel = if (highPriority) CHANNEL_APPROVAL else CHANNEL_EVENTS
        val notif = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_gravity)
            .setContentTitle("[$pcName] $title")
            .setContentText(body)
            .setGroup(GROUP_EVENTS)
            .setAutoCancel(true)
            .setSilent(!highPriority)
            .setContentIntent(openPi)
            .build()
        nm.notify(notifId, notif)
        if (vibrate) {
            vibratePattern(context, longArrayOf(0, 90))
        }
    }

    fun vibratePattern(context: Context, pattern: LongArray) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }

    private fun decisionPendingIntent(
        context: Context,
        reqCode: Int,
        alert: CrossPcAlert,
        decision: String,
        notifId: Int,
    ): PendingIntent {
        val intent = Intent(context, ApprovalActionReceiver::class.java).apply {
            action = "com.gravity.remote.ACTION_APPROVAL_DECISION"
            putExtra(EXTRA_PC_ID, alert.pcId)
            putExtra(EXTRA_SESSION_ID, alert.sessionId)
            putExtra(EXTRA_REQUEST_ID, alert.approval.requestId)
            putExtra(EXTRA_DECISION, decision)
            putExtra(EXTRA_NOTIF_ID, notifId)
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun alertNotificationId(pcId: String, sessionId: String, requestId: String): Int =
        20000 + ((pcId + ":" + sessionId + ":" + requestId).hashCode() and 0x0FFFFFFF)
}
