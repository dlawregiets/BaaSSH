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
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.KeyStoreSpi
import java.util.Collections
import java.util.Date
import java.util.Enumeration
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
    @Test
    fun deletedSecretThrowsSecretException() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = KeystoreSecretStore(context, gate)
        val ref = store.put(
            kind = SecretKind.PASSWORD,
            plaintext = "deleted-secret".toByteArray(),
            requireBiometric = false,
            context = SecretContext(description = "unit"),
        )
        store.delete(ref)
        val error = try {
            store.get(ref)
            null
        } catch (e: Exception) {
            e
        }
        assertNotNull(error)
        assertTrue("expected SecretException, got ${error?.javaClass}", error is SecretException)
        assertTrue(error!!.message!!.contains("missing"))
    }

    @Test
    fun missingKeyAliasThrowsSecretException() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefsName = "baassh.secrets.test.${System.nanoTime()}"
        try {
            val writer = KeystoreSecretStore(context, gate, prefsName = prefsName)
            val ref = writer.put(
                kind = SecretKind.PASSWORD,
                plaintext = "vault-secret".toByteArray(),
                requireBiometric = false,
                context = SecretContext(description = "unit"),
            )
            val nullStore = KeystoreSecretStore(
                context,
                gate,
                keyStore = TestKeyStore { null },
                prefsName = prefsName,
            )
            val error = try {
                nullStore.get(ref)
                null
            } catch (e: Exception) {
                e
            }
            assertNotNull(error)
            assertTrue("expected SecretException, got ${error?.javaClass}", error is SecretException)
            assertTrue(error!!.message!!.contains("missing"))
        } finally {
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test
    fun throwingKeyStoreBecomesSecretException() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefsName = "baassh.secrets.test.${System.nanoTime()}"
        try {
            val writer = KeystoreSecretStore(context, gate, prefsName = prefsName)
            val ref = writer.put(
                kind = SecretKind.PASSWORD,
                plaintext = "vault-secret".toByteArray(),
                requireBiometric = false,
                context = SecretContext(description = "unit"),
            )
            val throwingStore = KeystoreSecretStore(
                context,
                gate,
                keyStore = TestKeyStore { throw KeyStoreException("boom") },
                prefsName = prefsName,
            )
            val error = try {
                throwingStore.get(ref)
                null
            } catch (e: Exception) {
                e
            }
            assertNotNull(error)
            assertTrue("expected SecretException, got ${error?.javaClass}", error is SecretException)
            assertTrue(error!!.message!!.contains("could not be loaded"))
            assertTrue("expected KeyStoreException cause, got ${error.cause?.javaClass}", error.cause is KeyStoreException)
            assertEquals("boom", error.cause!!.message)
        } finally {
            context.deleteSharedPreferences(prefsName)
        }
    }

}


private class TestKeyStore(onGetKey: () -> java.security.Key?) :
    KeyStore(TestKeyStoreSpi(onGetKey), null, "test") {
    init {
        load(null)
    }
}

private class TestKeyStoreSpi(private val onGetKey: () -> java.security.Key?) : KeyStoreSpi() {
    override fun engineGetKey(alias: String?, password: CharArray?): java.security.Key? = onGetKey()

    override fun engineGetCertificateChain(alias: String?): Array<java.security.cert.Certificate>? = null

    override fun engineGetCertificate(alias: String?): java.security.cert.Certificate? = null

    override fun engineGetCreationDate(alias: String?): Date? = null

    override fun engineSetKeyEntry(alias: String?, key: java.security.Key?, password: CharArray?, chain: Array<java.security.cert.Certificate>?) = Unit

    override fun engineSetKeyEntry(alias: String?, key: ByteArray?, chain: Array<java.security.cert.Certificate>?) = Unit

    override fun engineSetCertificateEntry(alias: String?, cert: java.security.cert.Certificate?) = Unit

    override fun engineDeleteEntry(alias: String?) = Unit

    override fun engineAliases(): Enumeration<String> = Collections.emptyEnumeration()

    override fun engineContainsAlias(alias: String?): Boolean = false

    override fun engineSize(): Int = 0

    override fun engineIsKeyEntry(alias: String?): Boolean = false

    override fun engineIsCertificateEntry(alias: String?): Boolean = false

    override fun engineGetCertificateAlias(cert: java.security.cert.Certificate?): String? = null

    override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit

    override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
}
