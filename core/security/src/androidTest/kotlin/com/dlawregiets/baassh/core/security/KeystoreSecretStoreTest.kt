package com.dlawregiets.baassh.core.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import javax.crypto.Cipher

@RunWith(AndroidJUnit4::class)
class KeystoreSecretStoreTest {
    private val gate = object : BiometricGate {
        override suspend fun authenticate(request: BiometricRequest, cipher: Cipher?): BiometricResult =
            BiometricResult.Unavailable("test")
    }

    @Test
    fun vaultEnvelopeRoundTripsWithoutBiometricPrompt() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = KeystoreSecretStore(context, gate)
        val passphrase = store.databasePassphrase()
        assertEquals(32, passphrase.size)
        assertArrayEquals(passphrase, store.databasePassphrase())

        val plaintext = "test-secret-value".toByteArray()
        val ref = store.put(
            kind = SecretKind.PASSWORD,
            plaintext = plaintext,
            requireBiometric = false,
            context = SecretContext(description = "unit"),
        )
        val secret = store.get(ref)
        val decrypted = secret.copy()
        secret.close()
        assertArrayEquals(plaintext, decrypted)
        assertTrue(decrypted.isNotEmpty())
        store.delete(ref)
    }

    @Test
    fun deviceCredentialProtectionRoutesThroughPromptBeforeEncrypt() = runBlocking {
        // Exercises the DEVICE_CREDENTIAL branch (alias selection + initDeviceCipher):
        // the key can be generated without auth, but encrypting must reach the gate.
        // The fake gate reports Unavailable, so put() must fail with an
        // "Authentication unavailable" SecretException, not write anything.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = KeystoreSecretStore(context, gate)
        val plaintext = "device-guarded-secret".toByteArray()
        val error = try {
            store.put(
                kind = SecretKind.PASSWORD,
                plaintext = plaintext,
                requireBiometric = true,
                context = SecretContext(description = "unit"),
                protectionOverride = SecretProtection.DEVICE_CREDENTIAL,
            )
            null
        } catch (e: SecretException) {
            e
        }
        assertNotNull(error)
        assertEquals("Authentication unavailable: test", error?.message)
    }
}
