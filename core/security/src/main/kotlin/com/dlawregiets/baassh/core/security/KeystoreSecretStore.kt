package com.dlawregiets.baassh.core.security

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.util.Base64
import androidx.biometric.BiometricManager
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeystoreSecretStore(
    context: Context,
    private val biometricGate: BiometricGate,
    private val keyStore: KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) },
    prefsName: String = "baassh.secrets",
) : SecretStore {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val keyguard = appContext.getSystemService(KeyguardManager::class.java)
    private val random = SecureRandom()

    override fun preferredProtection(): SecretProtection {
        val manager = BiometricManager.from(appContext)
        val biometricStrong = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
        val deviceCredential = manager.canAuthenticate(deviceCredentialAuthenticators()) ==
            BiometricManager.BIOMETRIC_SUCCESS
        return selectSecretProtection(
            biometricStrong = biometricStrong,
            deviceSecure = keyguard.isDeviceSecure,
            deviceCredential = deviceCredential,
        )
    }

    override suspend fun put(
        kind: SecretKind,
        plaintext: ByteArray,
        requireBiometric: Boolean,
        context: SecretContext,
        prompt: String,
        protectionOverride: SecretProtection?,
    ): SecretRef {
        // A caller that already decided protection in the same request (and derived a
        // summary flag from it) can pass it in so the stored alias never disagrees with it.
        val protection = if (requireBiometric) {
            protectionOverride ?: preferredProtection()
        } else {
            SecretProtection.NONE
        }
        if (requireBiometric && protection == SecretProtection.NONE) {
            throw SecretException(NEEDS_DEVICE_LOCK_MESSAGE)
        }
        val id = UUID.randomUUID().toString()
        val version = 1
        val aad = buildAad(kind, context, version)
        val alias = when (protection) {
            SecretProtection.BIOMETRIC -> CREDENTIAL_ALIAS
            SecretProtection.DEVICE_CREDENTIAL -> DEVICE_CREDENTIAL_ALIAS
            SecretProtection.NONE -> VAULT_ALIAS
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val key = when (protection) {
            SecretProtection.BIOMETRIC -> credentialKey()
            SecretProtection.DEVICE_CREDENTIAL -> deviceCredentialKey()
            SecretProtection.NONE -> vaultKey()
        }
        val request = BiometricRequest(
            title = prompt,
            subtitle = if (protection == SecretProtection.DEVICE_CREDENTIAL) {
                "Use your device PIN, pattern, or password"
            } else {
                context.description.ifBlank { "BaaSSH credential" }
            },
            allowDeviceCredential = protection == SecretProtection.DEVICE_CREDENTIAL,
        )
        when (protection) {
            SecretProtection.BIOMETRIC -> {
                cipher.init(Cipher.ENCRYPT_MODE, key)
                requireAuthentication(request, cipher)
            }

            SecretProtection.DEVICE_CREDENTIAL -> {
                initDeviceCipher(cipher, Cipher.ENCRYPT_MODE, key, request)
            }

            SecretProtection.NONE -> cipher.init(Cipher.ENCRYPT_MODE, key)
        }
        cipher.updateAAD(aad)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        val encoded = listOf(
            "v$version",
            kind.name,
            alias,
            b64(iv),
            b64(aad),
            b64(ciphertext),
        ).joinToString("|")
        prefs.edit().putString(PREFIX + id, encoded).apply()
        return SecretRef(id, version)
    }

    override suspend fun get(ref: SecretRef, prompt: String): SecretBytes {
        val value = prefs.getString(PREFIX + ref.id, null)
            ?: throw SecretException("Credential is missing")
        val parts = value.split("|")
        if (parts.size != 6 || parts[0] != "v${ref.version}") {
            throw SecretException("Credential format is invalid")
        }
        val alias = parts[2]
        val iv = unb64(parts[3])
        val aad = unb64(parts[4])
        val ciphertext = unb64(parts[5])
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val key = try {
            keyStore.getKey(alias, null) as? SecretKey
        } catch (e: Exception) {
            throw SecretException("Credential key could not be loaded", e)
        } ?: throw SecretException("Credential key is missing")
        try {
            when (alias) {
                CREDENTIAL_ALIAS -> {
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    requireAuthentication(BiometricRequest(prompt, "BaaSSH credential"), cipher)
                }

                DEVICE_CREDENTIAL_ALIAS -> {
                    initDeviceCipher(
                        cipher,
                        Cipher.DECRYPT_MODE,
                        key,
                        BiometricRequest(
                            title = prompt,
                            subtitle = "Use your device PIN, pattern, or password",
                            allowDeviceCredential = true,
                        ),
                        GCMParameterSpec(128, iv),
                    )
                }

                else -> cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            }
            cipher.updateAAD(aad)
            return SecretBytes(cipher.doFinal(ciphertext))
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw SecretException("Device lock or biometric enrollment changed; re-import this credential", e)
        } catch (e: SecretCancelledException) {
            // Keep user cancellation distinct from a decryption failure so callers
            // can treat "dismissed the prompt" as a no-op, not an error.
            throw e
        } catch (e: Exception) {
            throw SecretException("Credential could not be unlocked", e)
        }
    }

    override fun delete(ref: SecretRef) {
        prefs.edit().remove(PREFIX + ref.id).apply()
    }

    override fun databasePassphrase(): ByteArray {
        val stored = prefs.getString(DB_PREF, null)
        if (stored != null) {
            return try {
                val parts = stored.split("|")
                if (parts.size != 2) throw SecretException("Database key is invalid")
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, vaultKey(), GCMParameterSpec(128, unb64(parts[0])))
                cipher.updateAAD(DB_AAD)
                cipher.doFinal(unb64(parts[1]))
            } catch (e: Exception) {
                throw SecretException("Database key could not be unlocked", e)
            }
        }
        val passphrase = ByteArray(32).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, vaultKey())
        cipher.updateAAD(DB_AAD)
        val ciphertext = cipher.doFinal(passphrase)
        prefs.edit().putString(DB_PREF, b64(cipher.iv) + "|" + b64(ciphertext)).apply()
        return passphrase
    }

    override fun clearSessionCache() = Unit
    override fun rotateDatabaseKey() = Unit

    private suspend fun initDeviceCipher(
        cipher: Cipher,
        mode: Int,
        key: SecretKey,
        request: BiometricRequest,
        params: GCMParameterSpec? = null,
    ) {
        fun initialize() {
            if (params == null) {
                cipher.init(mode, key)
            } else {
                cipher.init(mode, key, params)
            }
        }
        try {
            initialize()
        } catch (e: UserNotAuthenticatedException) {
            requireAuthentication(request, null)
            // A device-credential prompt grants a short auth window. If it already
            // lapsed, or the user authenticated with a weaker method than the key
            // requires (e.g. face unlock on API 28/29), the second init still fails.
            try {
                initialize()
            } catch (e2: UserNotAuthenticatedException) {
                throw SecretException(
                    "Authentication did not satisfy this credential; use your device PIN, pattern, or password",
                    e2,
                )
            }
        }
    }

    private suspend fun requireAuthentication(request: BiometricRequest, cipher: Cipher?) {
        when (val result = biometricGate.authenticate(request, cipher)) {
            BiometricResult.Success -> Unit
            BiometricResult.Cancelled -> throw SecretCancelledException()
            BiometricResult.Lockout -> throw SecretException("Authentication is locked out")
            is BiometricResult.Unavailable -> throw SecretException("Authentication unavailable: ${result.reason}")
            is BiometricResult.KeyInvalidated -> throw SecretException("Credential key invalidated: ${result.reason}")
            is BiometricResult.Error -> throw SecretException(result.message)
        }
    }

    private fun vaultKey(): SecretKey {
        val existing = keyStore.getKey(VAULT_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            VAULT_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setUnlockedDeviceRequired(true)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private fun credentialKey(): SecretKey {
        val existing = keyStore.getKey(CREDENTIAL_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            CREDENTIAL_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private fun deviceCredentialKey(): SecretKey {
        // Per-use keys (timeout 0) require an enrolled strong biometric. Without
        // one, fall back to a short device-credential authorization window.
        val existing = keyStore.getKey(DEVICE_CREDENTIAL_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            DEVICE_CREDENTIAL_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(
                DEVICE_AUTH_TIMEOUT_SECONDS,
                KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG,
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(DEVICE_AUTH_TIMEOUT_SECONDS)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private fun buildAad(kind: SecretKind, context: SecretContext, version: Int): ByteArray =
        "${kind.name}|${context.hostId.orEmpty()}|${context.keyId.orEmpty()}|${context.description}|$version"
            .toByteArray(Charsets.UTF_8)

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VAULT_ALIAS = "baassh.vault.v1"
        const val CREDENTIAL_ALIAS = "baassh.credential.v1"
        const val DEVICE_CREDENTIAL_ALIAS = "baassh.credential.device.v1"
        const val DEVICE_AUTH_TIMEOUT_SECONDS = 30
        const val PREFIX = "secret:"
        const val DB_PREF = "vault:db"
        val DB_AAD = "baassh.db.v1".toByteArray(Charsets.UTF_8)
    }
}

open class SecretException(message: String, cause: Throwable? = null) : Exception(message, cause)
class SecretCancelledException : SecretException("Cancelled")
