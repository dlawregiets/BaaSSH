package com.dlawregiets.baassh

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.data.KnownHost
import com.dlawregiets.baassh.core.data.KnownHostRepository
import com.dlawregiets.baassh.core.data.UnlockedKey
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.core.model.KeyMaterial
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.core.security.KeyService
import com.dlawregiets.baassh.core.security.SecretBytes
import com.dlawregiets.baassh.core.terminal.TerminalView
import com.dlawregiets.baassh.core.transport.SshSession
import com.dlawregiets.baassh.feature.terminal.TerminalController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A link that dies without a FIN (network switch, NAT timeout) used to leave the
 * tab looking connected forever: shortcut keys and typing were swallowed, the
 * Reconnect button was hidden and tapping the host reopened the dead tab, so only
 * restarting the app helped. These tests pin the fix: transport death surfaces as
 * an offline tab with an error, and a shortcut keystroke consumes a latched
 * modifier.
 */
@RunWith(AndroidJUnit4::class)
class SilentSessionDeathTest {
    @Test
    fun lostTransportIsReportedOfflineAndNoLongerReused() {
        val store = PrefsTerminalTabStore(ApplicationProvider.getApplicationContext())
        store.save(emptyList())
        Relay().use { relay ->
            relay.start()
            // First SSH handshake in a cold process is slow enough under TCG to hit
            // the native 8s handshake deadline; burn a throwaway session first.
            repeat(3) { attempt ->
                val warm =
                    runCatching {
                        SshSession().use { session ->
                            session.connect("127.0.0.1", relay.port) &&
                                session.authPublicKey("tester", fixtureKey()) &&
                                session.openShell(40, 12)
                        }
                    }.getOrDefault(false)
                if (warm) return@repeat
                if (attempt == 2) throw AssertionError("relay never reached the fixture")
                Thread.sleep(1000)
            }
            val controller =
                TerminalController(
                    ApplicationProvider.getApplicationContext<Context>(),
                    FixtureKeys(),
                    NoKnownHosts(),
                )
            try {
                controller.connect(relay.host())
                val prompt =
                    runBlocking {
                        runCatching {
                            withTimeout(60_000) { controller.hostKeyPrompt.filterNotNull().first() }
                        }.getOrElse { cause ->
                            val failed = controller.tabs.value.firstOrNull { it.host?.id?.value == HOST_ID }
                            throw AssertionError("no host-key prompt; tab=${failed?.state} error=${failed?.error}", cause)
                        }
                    }
                controller.trustHostKey(prompt.tabId, true)
                val tab =
                    runBlocking {
                        withTimeout(60_000) {
                            controller.tabs
                                .map { tabs -> tabs.firstOrNull { it.host?.id?.value == HOST_ID } }
                                .filter { it?.state == "connected" }
                                .first()
                        }
                    }!!
                val view = tab.view
                assertTrue("connected tab should route shortcut keys to the session", view.inputSink != null)
                view.sendShortcut("printf BAASSH_BEFORE\r".toByteArray())
                Thread.sleep(1500)
                assertEquals(
                    "connected",
                    controller.tabs.value
                        .first { it.id == tab.id }
                        .state,
                )

                relay.kill()

                val lost =
                    runBlocking {
                        runCatching {
                            withTimeout(20_000) {
                                controller.tabs
                                    .map { tabs -> tabs.firstOrNull { it.id == tab.id } }
                                    .filterNotNull()
                                    .first { it.state != "connected" }
                            }
                        }.getOrNull()
                    }
                assertNotNull("a dead link must stop looking connected", lost)
                assertEquals("offline", lost!!.state)
                assertNotNull("the user needs to see why", lost.error)
                assertNull("tapping the host must open a new session", controller.mostRecentConnectionTab(HOST_ID))

                // Shortcut keys after the loss must not resurrect the session.
                view.sendShortcut("\u001b[A".toByteArray())
                assertEquals(
                    "offline",
                    controller.tabs.value
                        .first { it.id == tab.id }
                        .state,
                )
            } finally {
                controller.disposeAll()
            }
        }
    }

    @Test
    fun deadLinkSurfacesAsReadWriteAndKeepaliveFailure() {
        val fixtureUp =
            runCatching {
                Socket().use { it.connect(InetSocketAddress("10.0.2.2", 2222), 2000) }
            }.isSuccess
        org.junit.Assume.assumeTrue("ssh fixture not running", fixtureUp)

        Relay().use { relay ->
            relay.start()
            SshSession().use { session ->
                assertTrue(session.connect("127.0.0.1", relay.port))
                assertTrue(session.authPublicKey("tester", fixtureKey()))
                assertTrue(session.openShell(80, 24))
                session.write("printf BAASSH_ALIVE\r")
                assertTrue("session should echo before the link dies", readUntil(session, "BAASSH_ALIVE", 10_000))
                drain(session)
                assertFalse(session.readFailed)

                relay.kill()

                val deadline = System.currentTimeMillis() + 15_000
                while (System.currentTimeMillis() < deadline && !session.readFailed) {
                    session.read(200)
                }
                assertTrue("a reset link must fail the read instead of idling", session.readFailed)
                assertNotEquals("a write on a dead link must not claim success", 3, session.writeBytes("\u001b[A".toByteArray()))
                assertFalse("keepalive must report the dead transport", session.keepalive())
            }
        }
    }

    @Test
    fun failedHandshakeCanBeClosedSafely() {
        // The native handle used to be freed while SshSession still held it, so
        // close() after a failed handshake double-freed it (heap corruption).
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { garbage ->
            val junk =
                thread(isDaemon = true) {
                    runCatching {
                        garbage.accept().use { it.getOutputStream().write("not an ssh server\r\n".toByteArray()) }
                    }
                }
            SshSession().use { session ->
                assertFalse(session.connect("127.0.0.1", garbage.localPort))
            }
            junk.join(5000)
        }
    }

    @Test
    fun shortcutKeystrokeConsumesTheOneShotModifier() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val received = CopyOnWriteArrayList<ByteArray>()
        var latchedAfterShortcut = true
        instrumentation.runOnMainSync {
            val view =
                TerminalView(ApplicationProvider.getApplicationContext<Context>()).apply {
                    showDemoOnAttach = false
                }
            view.measure(
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, 800, 480)
            view.inputSink = { bytes -> received += bytes }
            view.ctrlLatched = true // user tapped CTRL in the shortcut bar

            view.sendShortcut("\u001b[A".toByteArray())
            latchedAfterShortcut = view.ctrlLatched

            // The next typed character must not inherit the one-shot CTRL.
            view.onCreateInputConnection(EditorInfo())?.commitText("c", 1)
        }
        assertFalse("a shortcut keystroke must consume the latched CTRL", latchedAfterShortcut)
        assertTrue("arrow payload reaches the session", received.first().contentEquals("\u001b[A".toByteArray()))
        assertTrue(
            "typing 'c' after CTRL+shortcut must send 'c', not Ctrl-C",
            received.last().contentEquals("c".toByteArray()),
        )
    }

    /** Glide typing needs a non-password field, and the toggle must reach the IME. */
    @Test
    fun glideTypingSwitchesTheInputType() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = TerminalView(ApplicationProvider.getApplicationContext<Context>())
            val variationMask = InputType.TYPE_MASK_VARIATION

            val password = EditorInfo()
            view.onCreateInputConnection(password)
            assertEquals(
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                password.inputType and variationMask,
            )

            view.glideTyping = true
            val glide = EditorInfo()
            view.onCreateInputConnection(glide)
            assertEquals(0, glide.inputType and variationMask)
        }
    }

    /** A gesture can end with finishComposingText and no commitText. */
    @Test
    fun composedWordIsSentOnce() {
        val received = CopyOnWriteArrayList<ByteArray>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = TerminalView(ApplicationProvider.getApplicationContext<Context>())
            view.inputSink = { bytes -> received += bytes }
            val connection = view.onCreateInputConnection(EditorInfo())

            connection.setComposingText("ls", 1)
            connection.finishComposingText()

            // The commit replaces the composed word, so it must not be sent twice.
            connection.setComposingText("cat", 1)
            connection.commitText("cat", 1)

            // A backspace inside the composition deletes text the shell never saw.
            connection.setComposingText("dog", 1)
            connection.deleteSurroundingText(1, 0)
            connection.commitText("do", 1)

            // With the cursor inside the composition, the character before the cursor
            // goes, not the one at the end of the buffer.
            connection.setComposingText("abc", 1)
            connection.setSelection(1, 1)
            connection.deleteSurroundingText(1, 0)
            connection.finishComposingText()

            // More backspaces than composed characters: the whole composition goes and
            // only the excess reaches the shell, as one DEL.
            connection.setComposingText("ab", 1)
            connection.deleteSurroundingText(3, 0)
            connection.finishComposingText()
        }
        assertEquals(5, received.size)
        assertTrue(received[0].contentEquals("ls".toByteArray()))
        assertTrue(received[1].contentEquals("cat".toByteArray()))
        assertTrue(received[2].contentEquals("do".toByteArray()))
        assertTrue(received[3].contentEquals("bc".toByteArray()))
        assertTrue(received[4].contentEquals(byteArrayOf(0x7f)))
    }

    /** With no composition left, a backspace is a real delete for the shell. */
    @Test
    fun backspaceWithoutCompositionReachesTheShell() {
        val received = CopyOnWriteArrayList<ByteArray>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = TerminalView(ApplicationProvider.getApplicationContext<Context>())
            view.inputSink = { bytes -> received += bytes }
            view.onCreateInputConnection(EditorInfo()).deleteSurroundingText(2, 0)
        }
        assertEquals(2, received.size)
        assertTrue(received.all { it.contentEquals(byteArrayOf(0x7f)) })
    }

    private fun fixtureKey(): ByteArray =
        InstrumentationRegistry
            .getInstrumentation()
            .context.assets
            .open("test_client_ed25519")
            .use { it.readBytes() }

    private fun readUntil(
        session: SshSession,
        marker: String,
        timeoutMs: Long,
    ): Boolean {
        val out = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !out.contains(marker)) {
            out.append(String(session.read(300), Charsets.UTF_8))
        }
        return out.contains(marker)
    }

    private fun drain(session: SshSession) {
        var quiet = 0
        while (quiet < 3) {
            if (session.read(200).isEmpty()) quiet++ else quiet = 0
        }
    }

    /** Forwards 127.0.0.1:port to the SSH fixture and can kill the link. */
    private class Relay : Closeable {
        private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        private val sockets = CopyOnWriteArrayList<Socket>()

        @Volatile
        private var forwarding = true

        val port: Int get() = server.localPort

        fun start() {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    val upstream = runCatching { Socket("10.0.2.2", 2222) }.getOrNull()
                    if (upstream == null) {
                        client.close()
                        continue
                    }
                    sockets += client
                    sockets += upstream
                    pump(client, upstream)
                    pump(upstream, client)
                }
            }
        }

        private fun pump(
            from: Socket,
            to: Socket,
        ) = thread(isDaemon = true) {
            val buffer = ByteArray(8192)
            val input = from.getInputStream()
            val output = to.getOutputStream()
            while (true) {
                val read =
                    try {
                        input.read(buffer)
                    } catch (e: IOException) {
                        break
                    }
                if (read < 0) break
                if (!forwarding) continue
                try {
                    output.write(buffer, 0, read)
                    output.flush()
                } catch (e: IOException) {
                    break
                }
            }
        }

        /** Resets both legs: the app sees a dead link with no graceful EOF. */
        fun kill() {
            forwarding = false
            runCatching { server.close() }
            sockets.forEach {
                runCatching { it.setSoLinger(true, 0) }
                runCatching { it.close() }
            }
        }

        fun host(): HostProfile =
            HostProfile(
                id = HostId(HOST_ID),
                name = "silent",
                host = "127.0.0.1",
                port = port,
                username = "tester",
                authMode = AuthMode.KEY,
                keyId = "fixture",
            )

        override fun close() {
            runCatching { server.close() }
            sockets.forEach { runCatching { it.close() } }
        }
    }

    private class FixtureKeys : KeyRepository {
        private val summary: SshKeySummary
        private val material: KeyMaterial

        init {
            val bytes =
                InstrumentationRegistry
                    .getInstrumentation()
                    .context.assets
                    .open("test_client_ed25519")
                    .use { it.readBytes() }
            material = KeyService().importPem(bytes)
            summary =
                SshKeySummary(
                    id = "fixture",
                    name = "fixture",
                    algorithm = material.algorithm,
                    publicKeyOpenSsh = material.publicKeyOpenSsh,
                    fingerprintSha256 = material.fingerprintSha256,
                    requiresBiometric = false,
                    usedByHostCount = 1,
                    createdAt = Instant.EPOCH,
                )
        }

        override fun observeAll(): Flow<List<SshKeySummary>> = flowOf(listOf(summary))

        override suspend fun generate(name: String) = summary

        override suspend fun importPem(
            name: String,
            pem: ByteArray,
            passphrase: CharArray?,
        ) = summary

        override suspend fun delete(id: String) = Unit

        override suspend fun rename(
            id: String,
            name: String,
        ) = Unit

        override suspend fun get(id: String): SshKeySummary? = summary

        override suspend fun privateKey(
            id: String,
            prompt: String,
        ): UnlockedKey? = UnlockedKey(SecretBytes(material.privateKeyPem.copyOf()), null)
    }

    private class NoKnownHosts : KnownHostRepository {
        override fun observeAll(): Flow<List<KnownHost>> = flowOf(emptyList())

        override suspend fun find(
            host: String,
            port: Int,
            keyType: String,
        ): KnownHost? = null

        override suspend fun findAll(
            host: String,
            port: Int,
        ): List<KnownHost> = emptyList()

        override suspend fun trust(
            host: String,
            port: Int,
            keyType: String,
            fingerprintSha256: String,
        ) = Unit

        override suspend fun delete(id: String) = Unit
    }

    private companion object {
        const val HOST_ID = "silent-link"
    }
}
