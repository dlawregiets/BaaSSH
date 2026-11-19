package com.dlawregiets.baassh.core.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
}
