package com.dlawregiets.baassh

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.transport.SshSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Requires the in-sandbox Go SSH+PTY fixture:
 *   ./scripts/test-ssh-server.sh start
 * The emulator reaches it at 10.0.2.2:2222.
 */
@RunWith(AndroidJUnit4::class)
class SshSmokeTest {

    @Test
    fun passwordAuthPtyExecAndHostKeyWork() {
        SshSession().use { session ->
            assertTrue(session.isValid)
            assertTrue("connect failed", session.connect("10.0.2.2", 2222))
            assertNotNull(session.hostKey)
            assertTrue("host key missing", session.hostKey!!.startsWith("ssh-"))
            assertTrue("auth failed", session.authPassword("tester", "baassh-test-password"))
            assertTrue("shell failed", session.openShell(80, 24))
            session.write("printf 'BAASSH_SMOKE_OK\\n'\n")

            val output = StringBuilder()
            val deadline = System.currentTimeMillis() + 5000
            while (System.currentTimeMillis() < deadline && !output.contains("BAASSH_SMOKE_OK")) {
                val chunk = session.read(timeoutMs = 500)
                if (chunk.isNotEmpty()) {
                    output.append(String(chunk, Charsets.UTF_8))
                }
            }
            assertTrue("marker not found, output=$output", output.contains("BAASSH_SMOKE_OK"))

            assertFalse("channel closed too early", session.isEof())
            session.write("exit\n")
            val eofDeadline = System.currentTimeMillis() + 5000
            while (System.currentTimeMillis() < eofDeadline && !session.isEof()) {
                session.read(timeoutMs = 100)
            }
            assertTrue("EOF not detected after exit", session.isEof())
        }
    }

    @Test
    fun agentForwardingRequestDoesNotBreakTheShell() {
        SshSession().use { session ->
            assertTrue("connect failed", session.connect("10.0.2.2", 2222))
            assertTrue("auth failed", session.authPassword("tester", "baassh-test-password"))
            assertTrue("shell failed", session.openShell(80, 24, 0, 0, forwardAgent = true))
            session.write("printf 'BAASSH_AGENT_SHELL_OK\\n'\n")
            val output = StringBuilder()
            val deadline = System.currentTimeMillis() + 5000
            while (System.currentTimeMillis() < deadline && !output.contains("BAASSH_AGENT_SHELL_OK")) {
                val chunk = session.read(timeoutMs = 500)
                if (chunk.isNotEmpty()) output.append(String(chunk, Charsets.UTF_8))
            }
            assertTrue("marker not found, output=$output", output.contains("BAASSH_AGENT_SHELL_OK"))
        }
    }

    @Test
    fun p384PublicKeyAuthWorks() {
        val key = InstrumentationRegistry.getInstrumentation().context.assets
            .open("test_client_ecdsa384")
            .use { it.readBytes() }
        SshSession().use { session ->
            assertTrue("connect failed", session.connect("10.0.2.2", 2222))
            assertNotNull(session.hostKey)
            assertTrue("p384 key auth failed", session.authPublicKey("tester", key))
            assertTrue("shell failed", session.openShell(80, 24))
        }
    }

    @Test
    fun publicKeyAuthWorks() {
        val key = InstrumentationRegistry.getInstrumentation().context.assets
            .open("test_client_ed25519")
            .use { it.readBytes() }
        SshSession().use { session ->
            assertTrue("connect failed", session.connect("10.0.2.2", 2222))
            assertNotNull(session.hostKey)
            assertTrue("key auth failed", session.authPublicKey("tester", key))
            assertTrue("shell failed", session.openShell(80, 24))
            session.write("printf 'BAASSH_KEY_OK\\n'\n")

            val output = StringBuilder()
            val deadline = System.currentTimeMillis() + 5000
            while (System.currentTimeMillis() < deadline && !output.contains("BAASSH_KEY_OK")) {
                val chunk = session.read(timeoutMs = 500)
                if (chunk.isNotEmpty()) output.append(String(chunk, Charsets.UTF_8))
            }
            assertTrue("marker not found, output=$output", output.contains("BAASSH_KEY_OK"))
        }
    }
}
