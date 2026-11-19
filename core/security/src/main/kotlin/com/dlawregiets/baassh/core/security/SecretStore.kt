package com.dlawregiets.baassh.core.security

import android.os.Build
import androidx.biometric.BiometricManager

enum class SecretKind { PRIVATE_KEY, KEY_PASSPHRASE, PASSWORD }
enum class SecretProtection { BIOMETRIC, DEVICE_CREDENTIAL, NONE }

const val NEEDS_DEVICE_LOCK_MESSAGE =
    "Set a screen lock (PIN, pattern, or password) to protect saved keys"

/** Authenticators that also allow the device screen lock (PIN, pattern, or password). */
fun deviceCredentialAuthenticators(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
        BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
    }

internal fun selectSecretProtection(
    biometricStrong: Boolean,
    deviceSecure: Boolean,
    deviceCredential: Boolean,
): SecretProtection = when {
    biometricStrong -> SecretProtection.BIOMETRIC
    deviceSecure && deviceCredential -> SecretProtection.DEVICE_CREDENTIAL
    else -> SecretProtection.NONE
}

data class SecretContext(
    val hostId: String? = null,
    val keyId: String? = null,
    val description: String = "",
)

data class SecretRef(val id: String, val version: Int = 1)

interface SecretStore {
    fun preferredProtection(): SecretProtection

    suspend fun put(
        kind: SecretKind,
        plaintext: ByteArray,
        requireBiometric: Boolean,
        context: SecretContext,
        prompt: String = "Unlock saved credential",
        protectionOverride: SecretProtection? = null,
    ): SecretRef

    suspend fun get(ref: SecretRef, prompt: String = "Unlock saved credential"): SecretBytes
    fun delete(ref: SecretRef)
    fun databasePassphrase(): ByteArray
    fun clearSessionCache()
    fun rotateDatabaseKey()
}
