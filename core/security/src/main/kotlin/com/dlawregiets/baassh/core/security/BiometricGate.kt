package com.dlawregiets.baassh.core.security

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
}
