package com.gravity.remote.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.security.SecureRandom

@Serializable
data class ZeroPayloadEnvelope(
    val v: Int = 1,
    val kind: String = "",
    val pc_fp: String = "",
    val session_id: String = "",
    val provider: String = "antigravity",
    val ts: Long = 0L,
)

object PushWakeupManager {
    private const val MAX_ENVELOPE_BYTES = 1024
    private const val UP_ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER"
    private const val UP_EXTRA_APPLICATION = "application"
    private const val UP_EXTRA_TOKEN = "token"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val ALLOWED_KINDS = setOf(
        "approval_required",
        "turn_complete",
        "session_error",
        "quota_near_limit",
        "schedule_attention",
        "test_wakeup",
    )

    fun parseEnvelope(raw: String): ZeroPayloadEnvelope? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_ENVELOPE_BYTES) return null
        val parsed = runCatching { json.decodeFromString<ZeroPayloadEnvelope>(trimmed) }.getOrNull()
            ?: return null
        if (parsed.v != 1) return null
        val normalizedKind = parsed.kind.trim().lowercase()
        if (normalizedKind !in ALLOWED_KINDS) return null
        return parsed.copy(kind = normalizedKind)
    }

    fun generateRandomNtfyTopicUrl(serverBase: String = "https://ntfy.sh"): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val token = Base64.encodeToString(
            bytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        val base = serverBase.trim().trimEnd('/').ifBlank { "https://ntfy.sh" }
        return "$base/gr_$token"
    }

    fun isValidPushEndpoint(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048 || trimmed.any { it.isWhitespace() }) {
            return false
        }
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }

    fun detectUnifiedPushDistributors(context: Context): List<String> {
        val pm = context.packageManager
        val queryIntent = Intent(UP_ACTION_REGISTER)
        val receivers = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryBroadcastReceivers(queryIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryBroadcastReceivers(queryIntent, 0)
            }
        }.getOrElse { emptyList() }
        return receivers.mapNotNull { it.activityInfo?.packageName }.distinct().sorted()
    }

    fun requestUnifiedPushRegistration(
        context: Context,
        distributorPackage: String,
        connectorToken: String = "gravity-remote-default",
    ) {
        if (distributorPackage.isBlank()) return
        val intent = Intent(UP_ACTION_REGISTER).apply {
            setPackage(distributorPackage)
            putExtra(UP_EXTRA_APPLICATION, context.packageName)
            putExtra(UP_EXTRA_TOKEN, connectorToken)
        }
        runCatching { context.sendBroadcast(intent) }
    }
}
