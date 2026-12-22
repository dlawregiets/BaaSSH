package com.dlawregiets.baassh

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dlawregiets.baassh.core.transport.SshSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SshAlgorithmTest {
    private val allowedKex =
        setOf(
            "mlkem768x25519-sha256",
            "curve25519-sha256",
            "curve25519-sha256@libssh.org",
            "ecdh-sha2-nistp256",
            "ecdh-sha2-nistp384",
            "ecdh-sha2-nistp521",
            "diffie-hellman-group16-sha512",
            "diffie-hellman-group14-sha256",
        )

    private fun methods(session: SshSession): Map<String, String> {
        val raw = assertNotNullString(session.negotiatedMethods())
        return raw.split(';').associate { part ->
            val (key, value) = part.split('=', limit = 2)
            key to value
        }
    }

    private fun assertNotNullString(value: String?): String {
        assertNotNull(value)
        return value!!
    }

    @Test
    fun negotiatedMethodsAreModern() {
        SshSession().use { session ->
            assertTrue("connect failed", session.connect("10.0.2.2", 2222))
            val methods = methods(session)
            assertEquals(setOf("kex", "hostkey", "crypt", "mac"), methods.keys)
            methods.values.forEach { assertTrue("empty method", it.isNotEmpty()) }
            assertTrue("unexpected kex ${methods["kex"]}", methods["kex"] in allowedKex)
            assertNotEquals("ssh-rsa", methods["hostkey"])
            methods.values.forEach { value ->
                assertFalse("sha1 negotiated: $value", value.contains("sha1"))
                assertFalse("ssh-dss negotiated: $value", value.contains("ssh-dss"))
                assertFalse("3des negotiated: $value", value.contains("3des"))
                assertFalse("arcfour negotiated: $value", value.contains("arcfour"))
                assertFalse("md5 negotiated: $value", value.contains("md5"))
            }
        }
    }

    @Test
    fun pqStatusIsRecorded() {
        SshSession().use { session ->
            assertTrue("connect failed", session.connect("10.0.2.2", 2222))
            val supported =
                session
                    .supportedKex()
                    .orEmpty()
                    .split(',')
                    .filter { it.isNotEmpty() }
            if ("mlkem768x25519-sha256" in supported) {
                SshSession().use { gitHub ->
                    assertTrue("github connect failed", gitHub.connect("github.com", 22))
                    assertEquals(
                        "mlkem768x25519-sha256",
                        methods(gitHub)["kex"],
                    )
                }
            } else {
                assertFalse("mlkem reported as negotiated without support", methods(session)["kex"] == "mlkem768x25519-sha256")
                println("pq=unsupported")
            }
        }
    }
}
