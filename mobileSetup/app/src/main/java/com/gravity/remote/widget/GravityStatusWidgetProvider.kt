package com.gravity.remote.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.gravity.remote.MainActivity
import com.gravity.remote.R
import com.gravity.remote.service.ApprovalNotifier

data class WidgetSnapshot(
    val pcName: String = "Gravity Remote",
    val isOnline: Boolean = false,
    val pendingApprovals: Int = 0,
    val quotaPercent: Int? = null,
    val isVietnamese: Boolean = true,
    val alertPcId: String? = null,
    val alertSessionId: String? = null,
)

/**
 * Android Home Screen Widget displaying active PC status, pending approvals,
 * primary quota %, and 1-tap Workspace & Voice Prompt launchers.
 */
class GravityStatusWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val snapshot = loadSnapshot(context)
        for (widgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(widgetId, buildRemoteViews(context, snapshot))
        }
    }

    companion object {
        private const val PREFS_NAME = "gravity_widget_state"
        private const val KEY_PC_NAME = "pc_name"
        private const val KEY_ONLINE = "is_online"
        private const val KEY_PENDING = "pending_approvals"
        private const val KEY_QUOTA = "quota_pct"
        private const val KEY_IS_VI = "is_vi"
        private const val KEY_ALERT_PC_ID = "alert_pc_id"
        private const val KEY_ALERT_SESSION_ID = "alert_session_id"

        fun formatStatusLine(snapshot: WidgetSnapshot): String {
            val vi = snapshot.isVietnamese
            val conn = if (snapshot.isOnline) {
                if (vi) "Trực tuyến" else "Online"
            } else {
                if (vi) "Ngoại tuyến" else "Offline"
            }
            return if (snapshot.pendingApprovals > 0) {
                val appr = if (vi) "${snapshot.pendingApprovals} lệnh chờ duyệt" else "${snapshot.pendingApprovals} pending approvals"
                "$conn · $appr"
            } else {
                val ready = if (vi) "Sẵn sàng" else "Ready"
                "$conn · $ready"
            }
        }

        fun formatQuotaLabel(quotaPercent: Int?): String =
            if (quotaPercent != null && quotaPercent in 0..100) "$quotaPercent%" else "--%"

        fun updateSnapshot(context: Context, snapshot: WidgetSnapshot) {
            runCatching {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PC_NAME, snapshot.pcName)
                    .putBoolean(KEY_ONLINE, snapshot.isOnline)
                    .putInt(KEY_PENDING, snapshot.pendingApprovals)
                    .putInt(KEY_QUOTA, snapshot.quotaPercent ?: -1)
                    .putBoolean(KEY_IS_VI, snapshot.isVietnamese)
                    .putString(KEY_ALERT_PC_ID, snapshot.alertPcId.orEmpty())
                    .putString(KEY_ALERT_SESSION_ID, snapshot.alertSessionId.orEmpty())
                    .apply()

                val mgr = AppWidgetManager.getInstance(context) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(context, GravityStatusWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    val views = buildRemoteViews(context, snapshot)
                    for (id in ids) {
                        mgr.updateAppWidget(id, views)
                    }
                }
            }
        }

        fun loadSnapshot(context: Context): WidgetSnapshot {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val quotaRaw = prefs.getInt(KEY_QUOTA, -1)
            return WidgetSnapshot(
                pcName = prefs.getString(KEY_PC_NAME, null)?.takeIf { it.isNotBlank() } ?: "Gravity Remote",
                isOnline = prefs.getBoolean(KEY_ONLINE, false),
                pendingApprovals = prefs.getInt(KEY_PENDING, 0),
                quotaPercent = quotaRaw.takeIf { it in 0..100 },
                isVietnamese = prefs.getBoolean(KEY_IS_VI, true),
                alertPcId = prefs.getString(KEY_ALERT_PC_ID, null)?.takeIf { it.isNotBlank() },
                alertSessionId = prefs.getString(KEY_ALERT_SESSION_ID, null)?.takeIf { it.isNotBlank() },
            )
        }

        private fun buildRemoteViews(context: Context, snapshot: WidgetSnapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_gravity_status)
            views.setTextViewText(R.id.tv_widget_pc_name, snapshot.pcName)
            views.setTextViewText(R.id.tv_widget_status, formatStatusLine(snapshot))
            views.setTextViewText(R.id.tv_widget_quota, formatQuotaLabel(snapshot.quotaPercent))

            val dotColor = when {
                snapshot.pendingApprovals > 0 -> Color.parseColor("#FBBF24")
                snapshot.isOnline -> Color.parseColor("#4ADE80")
                else -> Color.parseColor("#94A3B8")
            }
            views.setTextColor(R.id.tv_widget_status_dot, dotColor)

            val openLabel = if (snapshot.pendingApprovals > 0) {
                if (snapshot.isVietnamese) "Duyệt ngay" else "Review now"
            } else {
                if (snapshot.isVietnamese) "Mở Workspace" else "Workspace"
            }
            views.setTextViewText(R.id.btn_widget_open_chat, openLabel)
            views.setTextViewText(R.id.btn_widget_voice, if (snapshot.isVietnamese) "Giọng nói" else "Voice")

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!snapshot.alertPcId.isNullOrBlank() && !snapshot.alertSessionId.isNullOrBlank()) {
                    putExtra(ApprovalNotifier.EXTRA_PC_ID, snapshot.alertPcId)
                    putExtra(ApprovalNotifier.EXTRA_SESSION_ID, snapshot.alertSessionId)
                    putExtra(ApprovalNotifier.EXTRA_CONVERSATION_ID, snapshot.alertSessionId)
                    putExtra(ApprovalNotifier.EXTRA_NAV_NONCE, "widget_${snapshot.alertPcId}_${snapshot.alertSessionId}")
                }
            }
            val openPi = PendingIntent.getActivity(
                context,
                7101,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPi)
            views.setOnClickPendingIntent(R.id.btn_widget_open_chat, openPi)

            val voiceIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_LAUNCH_VOICE, true)
            }
            val voicePi = PendingIntent.getActivity(
                context,
                7102,
                voiceIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.btn_widget_voice, voicePi)

            return views
        }
    }
}
