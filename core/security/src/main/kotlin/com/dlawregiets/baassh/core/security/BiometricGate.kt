package com.dlawregiets.baassh.core.security

import java.security.Signature
import javax.crypto.Cipher

data class BiometricRequest(
    val title: String,
    val subtitle: String,
    val negativeButton: String = "Cancel",
    val allowDeviceCredential: Boolean = false,
)

sealed interface BiometricResult {
    data object Success : BiometricResult
    data object Cancelled : BiometricResult
    data object Lockout : BiometricResult
    data class Unavailable(val reason: String) : BiometricResult
    data class KeyInvalidated(val reason: String) : BiometricResult
    data class Error(val message: String) : BiometricResult
}

/** Activity-scoped in the app; fakeable in tests. */
interface BiometricGate {
    suspend fun authenticate(request: BiometricRequest, cipher: Cipher? = null): BiometricResult

    /**
     * Authorizes a per-use Keystore signing operation: [signature] must already be in sign
     * mode. Gates that cannot do this keep the default, so existing fakes still compile.
     */
    suspend fun authenticateSignature(request: BiometricRequest, signature: Signature): BiometricResult =
        BiometricResult.Unavailable("Signature authentication is not supported")
}
