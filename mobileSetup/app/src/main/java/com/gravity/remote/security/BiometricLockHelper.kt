package com.gravity.remote.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

/**
 * Zero-dependency Android Biometric / Device Credential lock helper using platform APIs.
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
            // API 26-27 fallback: never trap user on unsupported platform prompt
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
                // System prompt remains open and displays shake/retry message automatically.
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
