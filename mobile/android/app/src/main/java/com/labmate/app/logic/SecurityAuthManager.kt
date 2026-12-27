package com.labmate.app.logic

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.util.concurrent.Executor

/**
 * Manages biometric and device authentication for critical actions.
 * Compliant with 21 CFR Part 11 requirements for electronic signatures.
 */
class SecurityAuthManager(private val activity: FragmentActivity) {

    private val executor: Executor = ContextCompat.getMainExecutor(activity)

    /**
     * Authenticates the user before performing a critical action.
     * Uses BiometricPrompt which falls back to device credentials (PIN/Pattern/Password).
     */
    fun authenticate(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit,
        onFallback: () -> Unit = {}
    ) {
        val biometricManager = BiometricManager.from(activity)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val canAuthenticate = biometricManager.canAuthenticate(authenticators)

        // [HIGH-01 FIX] BIOMETRIC_SUCCESS dışındaki durumlarda parola/kurtarma mekanizmasına (Fallback) yönlendir.
        if (canAuthenticate == BiometricManager.BIOMETRIC_SUCCESS) {
            
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(authenticators)
                .build()

            val biometricPrompt = BiometricPrompt(activity, executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        super.onAuthenticationError(errorCode, errString)
                        onFallback() // Use fallback on error or cancellation
                    }

                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        super.onAuthenticationSucceeded(result)
                        onSuccess()
                    }

                    override fun onAuthenticationFailed() {
                        super.onAuthenticationFailed()
                        // This is called when fingerprint is read but not recognized.
                        // We don't necessarily call onFailure here to allow retries by the system prompt.
                    }
                })

            biometricPrompt.authenticate(promptInfo)
        } else {
            // Not enrolled or unavailable -> redirect to password
            onFallback()
        }
    }
}
