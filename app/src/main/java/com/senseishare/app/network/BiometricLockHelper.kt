package com.senseishare.app.network

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

/**
 * Zero-dependency App Lock helper using Android's native BiometricPrompt (API 28+)
 * supporting Fingerprint, Face, and Device PIN/Pattern/Password.
 * Requires `android.permission.USE_BIOMETRIC` in AndroidManifest.xml.
 */
object BiometricLockHelper {

    fun hasBiometricPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.USE_BIOMETRIC
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isDeviceLockAvailable(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return try {
                val bm = context.getSystemService(BiometricManager::class.java)
                val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
                bm?.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
            } catch (_: Exception) {
                km?.isDeviceSecure == true
            }
        }
        return km?.isDeviceSecure == true
    }

    /**
     * Shows the native system biometric / PIN unlock prompt.
     * Calls [onResult] with `(success, errorMessage)`.
     */
    @Suppress("DEPRECATION")
    fun authenticate(
        context: Context,
        title: String = "Unlock Sensei Share",
        subtitle: String = "Verify with fingerprint, face, or device PIN",
        onResult: (Boolean, String?) -> Unit
    ) {
        if (!isDeviceLockAvailable(context)) {
            onResult(false, "Set a screen lock (PIN, pattern, or fingerprint) in Android Settings first")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !hasBiometricPermission(context)) {
            onResult(false, "Biometric permission missing — please install the latest Sensei Share APK")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val cancelSignal = CancellationSignal()
                val executor = ContextCompat.getMainExecutor(context)
                val builder = BiometricPrompt.Builder(context)
                    .setTitle(title)
                    .setSubtitle(subtitle)

                when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                        builder.setAllowedAuthenticators(
                            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                                BiometricManager.Authenticators.DEVICE_CREDENTIAL
                        )
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                        builder.setDeviceCredentialAllowed(true)
                    }
                    else -> {
                        // API 28 does not have setDeviceCredentialAllowed; must supply a negative button
                        builder.setNegativeButton("Cancel", executor) { _, _ ->
                            onResult(false, "Unlock cancelled")
                        }
                    }
                }

                val prompt = builder.build()
                prompt.authenticate(
                    cancelSignal,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                            onResult(true, null)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            onResult(false, errString?.toString()?.takeIf { it.isNotBlank() })
                        }

                        override fun onAuthenticationFailed() {
                            // System handles retry hint; keep prompt open
                        }
                    }
                )
            } catch (se: SecurityException) {
                onResult(false, se.message ?: "Biometric permission denied")
            } catch (e: Exception) {
                onResult(false, e.message ?: "Biometric unlock unavailable")
            }
        } else {
            onResult(false, "BiometricPrompt requires Android 9+")
        }
    }
}
