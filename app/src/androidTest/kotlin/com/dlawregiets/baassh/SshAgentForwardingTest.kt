package com.dlawregiets.baassh

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.security.KeyService
import com.dlawregiets.baassh.core.transport.SshSession
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Requires `testing/ssh-server/agent` on 10.0.2.2:2224 authorizing the
 * fixture key. That server opens an auth-agent@openssh.com channel, asks for
 * identities, and reports the answer on the shell channel. Skipped when the
 * server is absent.
 */
@RunWith(AndroidJUnit4::class)
class SshAgentForwardingTest {
    @Test
    fun forwardedAgentAnswersIdentityRequests() {
        val keyBytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("test_client_ed25519")
            .use { it.readBytes() }
        val publicKey = KeyService().importPem(keyBytes).publicKeyOpenSsh
        val blob = Base64.getDecoder().decode(publicKey.split(' ')[1])

        SshSession().use { session ->
            assumeTrue("agent fixture not running", session.connect("10.0.2.2", 2224))
            assertTrue(session.authPublicKey("ds", keyBytes))
            val agentChannel = AtomicLong(0)
            session.onAgentChannel = { agentChannel.set(it) }
            assertTrue(session.openShell(80, 24, 0, 0, forwardAgent = true))

            val shell = ByteArrayOutputStream()
            val agent = ByteArrayOutputStream()
            val deadline = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < deadline) {
                val out = session.read(0)
                if (out.isNotEmpty()) shell.write(out)
                if (shell.toString(Charsets.UTF_8).contains("AGENT_IDENTITIES=")) break

                val channel = agentChannel.get()
                if (channel != 0L) {
                    val chunk = ByteArray(4096)
                    val n = session.agentRead(channel, chunk, 20)
                    if (n > 0) {
                        agent.write(chunk, 0, n)
                        answer(session, channel, agent, blob)
                    } else if (n < 0) {
                        break
                    }
                }
                Thread.sleep(10)
            }
            val output = shell.toString(Charsets.UTF_8)
            assertTrue("agent channel never opened", agentChannel.get() != 0L)
            assertTrue("server never received identities: $output", output.contains("AGENT_IDENTITIES=1"))
        }
    }

    private fun answer(session: SshSession, channel: Long, buffer: ByteArrayOutputStream, blob: ByteArray) {
        while (true) {
            val bytes = buffer.toByteArray()
            if (bytes.size < 4) return
            val length = ByteBuffer.wrap(bytes, 0, 4).int
            if (length <= 0 || length > 64 * 1024 || bytes.size < 4 + length) return
            val payload = bytes.copyOfRange(4, 4 + length)
            buffer.reset()
            buffer.write(bytes, 4 + length, bytes.size - 4 - length)
            if (payload[0].toInt() == 11) {
                val reply = identityReply(blob)
                val frame = ByteBuffer.allocate(4 + reply.size).putInt(reply.size).put(reply).array()
                if (session.agentWrite(channel, frame) != frame.size) return
            }
        }
    }

    private fun identityReply(blob: ByteArray): ByteArray {
        val comment = "fixture".toByteArray()
        return ByteBuffer.allocate(1 + 4 + 4 + blob.size + 4 + comment.size)
            .put(12.toByte())
            .putInt(1)
            .putInt(blob.size).put(blob)
            .putInt(comment.size).put(comment)
            .array()
    }
}
