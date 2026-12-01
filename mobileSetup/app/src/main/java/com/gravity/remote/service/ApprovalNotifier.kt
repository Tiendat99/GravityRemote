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
import com.gravity.remote.data.model.CrossPcAlert

object ApprovalNotifier {
    const val CHANNEL_MONITOR = "gravity_monitor_channel"
    const val CHANNEL_APPROVAL = "gravity_approval_channel"
    const val CHANNEL_EVENTS = "gravity_events_channel"
    const val MONITOR_NOTIFICATION_ID = 1001

    const val EXTRA_PC_ID = "extra_pc_id"
    const val EXTRA_SESSION_ID = "extra_session_id"
    const val EXTRA_REQUEST_ID = "extra_request_id"
    const val EXTRA_DECISION = "extra_decision"
    const val EXTRA_NOTIF_ID = "extra_notif_id"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val monitor = NotificationChannel(
            CHANNEL_MONITOR,
            "Gravity Remote Background Monitor",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Duy trì kết nối với các PC đang mở phiên Antigravity"
        }

        val approval = NotificationChannel(
            CHANNEL_APPROVAL,
            "Yêu cầu phê duyệt lệnh (Approve)",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Cảnh báo ngay lập tức khi Antigravity trên PC cần phê duyệt lệnh hoặc sửa file"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 220, 110, 220)
        }

        val events = NotificationChannel(
            CHANNEL_EVENTS,
            "Hoàn tất tác vụ Antigravity",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Thông báo khi agent hoàn thành turn"
        }

        nm.createNotificationChannel(monitor)
        nm.createNotificationChannel(approval)
        nm.createNotificationChannel(events)
    }

    fun buildMonitorNotification(
        context: Context,
        connectedCount: Int,
        pendingApprovals: Int,
    ): Notification {
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when {
            pendingApprovals > 0 -> "$pendingApprovals yêu cầu phê duyệt đang chờ · $connectedCount phiên online"
            connectedCount > 0 -> "Đang giám sát $connectedCount phiên Antigravity trên LAN"
            else -> "Đang chạy nền chờ kết nối PC"
        }
        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_gravity)
            .setContentTitle("Gravity Remote")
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
    ) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = alertNotificationId(alert.pcId, alert.sessionId, alert.approval.requestId)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PC_ID, alert.pcId)
            putExtra(EXTRA_SESSION_ID, alert.sessionId)
        }
        val openPi = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val allowOncePi = decisionPendingIntent(context, notifId + 1, alert, "allow_once", notifId)
        val allowAlwaysPi = decisionPendingIntent(context, notifId + 2, alert, "allow_always", notifId)
        val denyPi = decisionPendingIntent(context, notifId + 3, alert, "deny", notifId)

        val builder = NotificationCompat.Builder(context, CHANNEL_APPROVAL)
            .setSmallIcon(R.drawable.ic_stat_gravity)
            .setContentTitle("[${alert.pcName}] ${alert.approval.title}")
            .setContentText("${alert.projectName}: ${alert.approval.readableSummary}")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("${alert.projectName} · ${alert.approval.readableSummary}\n(Timeout ${alert.approval.timeoutSeconds}s)")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(0, "Allow Once", allowOncePi)
            .addAction(0, "Always", allowAlwaysPi)
            .addAction(0, "Deny", denyPi)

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

    fun notifyTurnComplete(context: Context, pcName: String, projectName: String, vibrate: Boolean) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notif = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_gravity)
            .setContentTitle("[$pcName] Đã hoàn tất")
            .setContentText("$projectName đã trả lời xong.")
            .setAutoCancel(true)
            .setSilent(true)
            .build()
        nm.notify((pcName + projectName).hashCode() and 0x7FFFFFFF, notif)
        if (vibrate) {
            vibratePattern(context, longArrayOf(0, 70))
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
