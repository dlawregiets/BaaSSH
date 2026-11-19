package com.dlawregiets.baassh

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.terminal.TerminalEngine
import com.dlawregiets.baassh.core.transport.SshSession
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SshTerminalPipelineTest {
    @Test
    fun sshOutputFeedsTheTerminalEngine() {
        val key = InstrumentationRegistry.getInstrumentation().context.assets
            .open("test_client_ed25519").use { it.readBytes() }
        SshSession().use { session ->
            assertTrue(session.connect("10.0.2.2", 2222))
            assertTrue(session.authPublicKey("tester", key))
            assertTrue(session.openShell(80, 24))
            session.write("printf 'BAASSH_TERM_OK\\n'\n")

            val engine = TerminalEngine(80, 24, 10, 20)
            val deadline = System.currentTimeMillis() + 5000
            while (System.currentTimeMillis() < deadline) {
                val chunk = session.read(300)
                if (chunk.isNotEmpty()) engine.feed(chunk)
                val text = engine.renderFrame()?.cells?.joinToString("") { it.text } ?: ""
                if (text.contains("BAASSH_TERM_OK")) break
            }
            val frame = engine.renderFrame()
            val screen = frame?.cells?.joinToString("") { it.text } ?: ""
            assertTrue("marker not found on terminal grid", screen.contains("BAASSH_TERM_OK"))
            engine.close()
        }
    }
}
