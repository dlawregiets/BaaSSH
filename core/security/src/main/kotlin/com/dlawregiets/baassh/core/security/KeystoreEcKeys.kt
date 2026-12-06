package com.dlawregiets.baassh.core.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * ECDSA P-384 SSH keys that are generated inside the Android Keystore and never leave it.
 *
 * There is no private key material to store, wrap, or wipe: the app asks the Keystore to
 * sign and gets a signature back. Each key is bound to user authentication using the same
 * two modes as [KeystoreSecretStore]: per-use strong biometric, or a short device-credential
 * window.
 */
class KeystoreEcKeys(
    private val biometricGate: BiometricGate,
) {
    private val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    class GeneratedKey(
        val publicKeyBlob: ByteArray,
        val publicKeyOpenSsh: String,
        val fingerprintSha256: String,
        /** False when the Keystore had to keep the key in software (no TEE/StrongBox for P-384). */
        val hardwareBacked: Boolean,
    )

    fun contains(alias: String): Boolean = try {
        keyStore.containsAlias(alias)
    } catch (e: Exception) {
        false
    }

    fun generate(alias: String, protection: SecretProtection, comment: String = "baassh"): GeneratedKey {
        if (protection == SecretProtection.NONE) throw SecretException(NEEDS_DEVICE_LOCK_MESSAGE)
        try {
            val builder = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp384r1"))
                .setDigests(KeyProperties.DIGEST_SHA384)
                .setUserAuthenticationRequired(true)
            when (protection) {
                SecretProtection.BIOMETRIC -> {
                    builder.setInvalidatedByBiometricEnrollment(true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    } else {
                        @Suppress("DEPRECATION")
                        builder.setUserAuthenticationValidityDurationSeconds(-1)
                    }
                }

                SecretProtection.DEVICE_CREDENTIAL -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        builder.setUserAuthenticationParameters(
                            DEVICE_AUTH_TIMEOUT_SECONDS,
                            KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG,
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        builder.setUserAuthenticationValidityDurationSeconds(DEVICE_AUTH_TIMEOUT_SECONDS)
                    }
                }

                SecretProtection.NONE -> Unit
            }
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE)
            generator.initialize(builder.build())
            val pair = generator.generateKeyPair()
            val blob = SshEcdsaP384.publicKeyBlob(pair.public as ECPublicKey)
            return GeneratedKey(
                publicKeyBlob = blob,
                publicKeyOpenSsh = SshEcdsaP384.publicKeyOpenSsh(blob, comment),
                fingerprintSha256 = SshEcdsaP384.fingerprintSha256(blob),
                hardwareBacked = isHardwareBacked(pair.private),
            )
        } catch (e: SecretException) {
            throw e
        } catch (e: Exception) {
            // Do not leave a half-created alias behind.
            delete(alias)
            throw SecretException("The Android Keystore could not create a P-384 key", e)
        }
    }

    /**
     * Prepares one signing operation, prompting the user as the key requires. Call this
     * before the data to sign is known; the returned [KeystoreSigner] is already authorized.
     *
     * [requiresBiometric] is the flag persisted with the key: true for per-use strong
     * biometric, false for the device-credential window.
     */
    suspend fun openSigner(
        alias: String,
        requiresBiometric: Boolean,
        prompt: String,
        description: String,
    ): KeystoreSigner {
        val key = try {
            keyStore.getKey(alias, null) as? PrivateKey
        } catch (e: Exception) {
            throw SecretException("The Android Keystore key could not be loaded", e)
        } ?: throw SecretException("This key is missing from the Android Keystore; generate a new key")
        val signature = Signature.getInstance(SIGNATURE_ALGORITHM)
        val request = BiometricRequest(
            title = prompt,
            subtitle = if (requiresBiometric) {
                description.ifBlank { "BaaSSH SSH key" }
            } else {
                "Use your device PIN, pattern, or password"
            },
            allowDeviceCredential = !requiresBiometric,
        )
        try {
            if (requiresBiometric) {
                signature.initSign(key)
                requireAuthentication(request, signature)
            } else {
                initSignInsideWindow(signature, key, request)
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw SecretException(
                "Device lock or biometric enrollment changed, so this key can no longer sign. " +
                    "Generate a new key and install its public key on your servers.",
                e,
            )
        }
        return KeystoreSigner(signature)
    }

    fun delete(alias: String) {
        try {
            if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
        } catch (e: Exception) {
            // Deleting a key that is already gone is not an error.
        }
    }

    private suspend fun initSignInsideWindow(signature: Signature, key: PrivateKey, request: BiometricRequest) {
        try {
            signature.initSign(key)
        } catch (e: UserNotAuthenticatedException) {
            requireAuthentication(request, null)
            try {
                signature.initSign(key)
            } catch (e2: UserNotAuthenticatedException) {
                throw SecretException(
                    "Authentication did not satisfy this key; use your device PIN, pattern, or password",
                    e2,
                )
            }
        }
    }

    private suspend fun requireAuthentication(request: BiometricRequest, signature: Signature?) {
        val result = if (signature != null) {
            biometricGate.authenticateSignature(request, signature)
        } else {
            biometricGate.authenticate(request)
        }
        when (result) {
            BiometricResult.Success -> Unit
            BiometricResult.Cancelled -> throw SecretCancelledException()
            BiometricResult.Lockout -> throw SecretException("Authentication is locked out")
            is BiometricResult.Unavailable -> throw SecretException("Authentication unavailable: ${result.reason}")
            is BiometricResult.KeyInvalidated -> throw SecretException("Key invalidated: ${result.reason}")
            is BiometricResult.Error -> throw SecretException(result.message)
        }
    }

    private fun isHardwareBacked(key: PrivateKey): Boolean = try {
        val info = KeyFactory.getInstance(key.algorithm, KEYSTORE).getKeySpec(key, KeyInfo::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            info.securityLevel != KeyProperties.SECURITY_LEVEL_SOFTWARE
        } else {
            @Suppress("DEPRECATION")
            info.isInsideSecureHardware
        }
    } catch (e: Exception) {
        false
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val SIGNATURE_ALGORITHM = "SHA384withECDSA"
        private const val DEVICE_AUTH_TIMEOUT_SECONDS = 30

        /** Prefix stored in `privateKeySecretId` for keys that live in the Keystore. */
        const val RESIDENT_PREFIX = "keystore:"

        fun aliasFor(keyId: String): String = "baassh.ssh.$keyId"
    }
}

/**
 * One authorized signing operation on a Keystore-resident key. The Keystore hashes with
 * SHA-384 and returns DER; this converts to the SSH signature blob.
 */
class KeystoreSigner internal constructor(private val signature: Signature) {
    /**
     * Signs [data] and returns the SSH `ecdsa_signature_blob` (`mpint r || mpint s`), which
     * is what libssh2's sign callback expects. May throw if the authorization has lapsed.
     */
    @Synchronized
    fun signSsh(data: ByteArray): ByteArray {
        signature.update(data)
        return SshEcdsaP384.signatureBlobFromDer(signature.sign())
    }

    /** Signs [data] and returns what an SSH agent sends: `string name || string blob`. */
    fun signForAgent(data: ByteArray): ByteArray = SshEcdsaP384.agentSignature(signSsh(data))
}
