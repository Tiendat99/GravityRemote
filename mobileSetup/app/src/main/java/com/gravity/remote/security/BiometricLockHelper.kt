package com.gravity.remote.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.gravity.remote.data.model.WsEvent

enum class StepUpReason {
    DANGEROUS_APPROVAL,
    AUTO_MODE,
    UNTRUSTED_MCP,
    GIT_PUSH,
}

/**
 * Client-side mirror of the PC Agent's 14 `DangerKind` groups (defense-in-depth for Step-Up Biometric, EC-73).
 */
object StepUpDangerClassifier {
    private val DANGER_PATTERNS = listOf(
        "rm -rf", "rm -fr", "rm -r ", "del /s", "del /f", "rmdir /s", "rd /s", "remove-item", "format ",
        "git push --force", "git push -f", "git reset --hard", "git filter-branch", "git clean -fd",
        "sudo ", "runas ", "-verb runas", "gsudo ",
        "curl ", "wget ", "invoke-webrequest", "iwr ", "irm ", "nc ", "ncat ", "scp ", "ssh ",
        "../", "..\\", "c:\\windows\\", "/etc/", "%appdata%",
        "reg add", "reg delete", "sc config", "schtasks /create", "netsh advfirewall", "bcdedit",
        "-encodedcommand", " -enc ", "| iex", "| bash", "| sh", "invoke-expression",
        ".ssh/id_", ".ssh\\id_", ".aws/credentials", ".credentials.json", "tokens.dpapi", "pc_identity.dpapi",
        "drop table", "drop database", "truncate table", "flushall",
        "chmod 777", "icacls ", "takeown ", "set-executionpolicy bypass",
        "taskkill /f", "stop-process -force", "kill -9", "shutdown /s", "shutdown /r",
        "npm install -g", "npm i -g", "winget install", "choco install", "cargo install ",
        ".git/hooks/", ".git\\hooks\\", ".github/workflows/", ".github\\workflows\\",
        ".mcp.json",
    )

    fun requiresStepUpForApproval(approval: WsEvent.ApprovalRequired): Boolean {
        if (approval.isDangerous || approval.requiresStepUp || approval.dangerKinds.isNotEmpty()) {
            return true
        }
        return requiresStepUpForText("${approval.title}\n${approval.detail}\n${approval.readableSummary}")
    }

    fun requiresStepUpForText(text: String): Boolean {
        val low = text.lowercase()
        return DANGER_PATTERNS.any { low.contains(it) }
    }

    /**
     * Deterministic pure gate helper for tests and UI: if step-up is required and the authenticator
     * cancels or fails, [onApproved] is NEVER invoked (EC-73).
     */
    fun executeWithStepUpGate(
        requiresStepUp: Boolean,
        authenticator: (onSuccess: () -> Unit, onCancel: (String) -> Unit) -> Unit,
        onApproved: () -> Unit,
        onCancelled: (String) -> Unit = {},
    ) {
        if (!requiresStepUp) {
            onApproved()
            return
        }
        authenticator(onApproved, onCancelled)
    }
}

/**
 * Zero-dependency Android Biometric / Device Credential lock & Step-Up helper using platform APIs.
 */
object BiometricLockHelper {
    const val DEFAULT_RELOCK_GRACE_MS: Long = 30_000L

    fun shouldRelockAfterBackground(
        lockEnabled: Boolean,
        lastBackgroundMs: Long,
        nowMs: Long,
        gracePeriodMs: Long = DEFAULT_RELOCK_GRACE_MS,
    ): Boolean {
        if (!lockEnabled || lastBackgroundMs <= 0L) return false
        return (nowMs - lastBackgroundMs) >= gracePeriodMs
    }

    fun findActivity(context: Context): Activity? {
        var cur: Context? = context
        while (cur is ContextWrapper) {
            if (cur is Activity) return cur
            cur = cur.baseContext
        }
        return cur as? Activity
    }

    fun canUseBiometricOrDeviceCredential(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = context.getSystemService(BiometricManager::class.java)
            if (bm != null) {
                val res = bm.canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                )
                if (res == BiometricManager.BIOMETRIC_SUCCESS) return true
            }
        }
        return km?.isDeviceSecure == true
    }

    /**
     * Prompts Step-Up Biometric / Device Credential confirmation before high-risk actions
     * (dangerous approvals, switching to `auto` mode, approving `.mcp.json`, Git push — EC-73).
     * Cancelling or failing authentication NEVER invokes [onApproved].
     */
    fun authenticateStepUp(
        context: Context,
        reason: StepUpReason,
        isVietnamese: Boolean,
        detailHint: String = "",
        onApproved: () -> Unit,
        onCancelled: (String) -> Unit = {},
    ): CancellationSignal? {
        val activity = findActivity(context)
        if (activity == null || !canUseBiometricOrDeviceCredential(context)) {
            onApproved()
            return null
        }

        val (title, subtitle) = when (reason) {
            StepUpReason.DANGEROUS_APPROVAL -> if (isVietnamese) {
                "Xác thực lệnh rủi ro cao" to (detailHint.ifBlank { "Xác nhận sinh trắc học để cho phép 1 lần." })
            } else {
                "Confirm High-Risk Command" to (detailHint.ifBlank { "Authenticate to allow this command once." })
            }
            StepUpReason.AUTO_MODE -> if (isVietnamese) {
                "Xác thực chế độ Tự động (Auto)" to "AI có thể tự chạy lệnh & sửa tệp không cần hỏi."
            } else {
                "Confirm Auto Mode" to "AI will run commands and edit files without prompting."
            }
            StepUpReason.UNTRUSTED_MCP -> if (isVietnamese) {
                "Phê duyệt máy chủ .mcp.json" to (detailHint.ifBlank { "Xác nhận tin cậy cấu hình MCP của dự án này." })
            } else {
                "Approve Project .mcp.json" to (detailHint.ifBlank { "Authenticate to trust this project's MCP servers." })
            }
            StepUpReason.GIT_PUSH -> if (isVietnamese) {
                "Xác thực đẩy mã nguồn (Git Push)" to (detailHint.ifBlank { "Xác nhận sinh trắc học để đẩy commit lên remote." })
            } else {
                "Confirm Git Push" to (detailHint.ifBlank { "Authenticate to push commits to the remote repository." })
            }
        }
        val cancelLabel = if (isVietnamese) "Hủy" else "Cancel"
        return authenticate(
            activity = activity,
            title = title,
            subtitle = subtitle,
            cancelLabel = cancelLabel,
            onSuccess = onApproved,
            onError = onCancelled,
        )
    }

    fun authenticate(
        activity: Activity,
        title: String,
        subtitle: String,
        cancelLabel: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ): CancellationSignal? {
        if (!canUseBiometricOrDeviceCredential(activity)) {
            onSuccess()
            return null
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onSuccess()
            return null
        }

        val cancellation = CancellationSignal()
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                onError(errString?.toString().orEmpty())
            }

            override fun onAuthenticationFailed() {
                // System prompt remains open for retry.
            }
        }

        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        } else {
            builder.setNegativeButton(cancelLabel, executor) { _, _ ->
                onError(cancelLabel)
            }
        }

        runCatching {
            builder.build().authenticate(cancellation, executor, callback)
        }.onFailure { err ->
            onError(err.message ?: "Authentication unavailable")
        }
        return cancellation
    }
}
