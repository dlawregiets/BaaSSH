package com.dlawregiets.baassh

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.dlawregiets.baassh.core.security.BiometricGate
import com.dlawregiets.baassh.core.security.BiometricRequest
import com.dlawregiets.baassh.core.security.BiometricResult
import com.dlawregiets.baassh.core.security.deviceCredentialAuthenticators
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.Signature
import javax.crypto.Cipher
import kotlin.coroutines.resume

class AndroidBiometricGate : BiometricGate {
    /** Set by the foreground MainActivity; cleared when it is destroyed. */
    @Volatile
    var activity: FragmentActivity? = null

    override suspend fun authenticate(request: BiometricRequest, cipher: Cipher?): BiometricResult =
        prompt(request, cipher?.let { BiometricPrompt.CryptoObject(it) })

    override suspend fun authenticateSignature(request: BiometricRequest, signature: Signature): BiometricResult =
        prompt(request, BiometricPrompt.CryptoObject(signature))

    private suspend fun prompt(request: BiometricRequest, crypto: BiometricPrompt.CryptoObject?): BiometricResult {
        val host = activity ?: return BiometricResult.Unavailable("Open BaaSSH to authenticate")
        val manager = BiometricManager.from(host)
        val allowed = if (request.allowDeviceCredential) {
            deviceCredentialAuthenticators()
        } else {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        }
        val status = manager.canAuthenticate(allowed)
        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            return BiometricResult.Unavailable(reasonFor(status))
        }
        return suspendCancellableCoroutine { continuation ->
            val biometricPrompt = BiometricPrompt(
                host,
                ContextCompat.getMainExecutor(host),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (continuation.isActive) continuation.resume(BiometricResult.Success)
                    }

                    override fun onAuthenticationFailed() {
                        // Keep the prompt open; the system handles retry.
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (!continuation.isActive) return
                        val result = when (errorCode) {
                            BiometricPrompt.ERROR_USER_CANCELED,
                            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                            BiometricPrompt.ERROR_CANCELED -> BiometricResult.Cancelled
                            BiometricPrompt.ERROR_LOCKOUT,
                            BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> BiometricResult.Lockout
                            BiometricPrompt.ERROR_NO_BIOMETRICS,
                            BiometricPrompt.ERROR_HW_NOT_PRESENT,
                            BiometricPrompt.ERROR_HW_UNAVAILABLE -> BiometricResult.Unavailable(errString.toString())
                            BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED -> BiometricResult.KeyInvalidated(errString.toString())
                            else -> BiometricResult.Error(errString.toString())
                        }
                        continuation.resume(result)
                    }
                },
            )
            val infoBuilder = BiometricPrompt.PromptInfo.Builder()
                .setTitle(request.title)
                .setSubtitle(request.subtitle)
                .setAllowedAuthenticators(allowed)
                .setConfirmationRequired(false)
            if (!request.allowDeviceCredential) {
                infoBuilder.setNegativeButtonText(request.negativeButton)
            }
            val info = infoBuilder.build()
            if (crypto != null) {
                biometricPrompt.authenticate(info, crypto)
            } else {
                biometricPrompt.authenticate(info)
            }
            continuation.invokeOnCancellation { biometricPrompt.cancelAuthentication() }
        }
    }

    private fun reasonFor(status: Int): String = when (status) {
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "No biometric hardware"
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "Biometric hardware unavailable"
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "No fingerprint enrolled"
        BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> "A security update is required"
        BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED -> "Biometric authentication unsupported"
        else -> "Biometric authentication unavailable"
    }
}
