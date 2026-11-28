package com.dlawregiets.baassh

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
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
import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.model.KeyMaterial
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.core.security.KeyService
import com.dlawregiets.baassh.core.security.SecretBytes
import com.dlawregiets.baassh.core.terminal.TerminalView
import com.dlawregiets.baassh.feature.terminal.TerminalController
import com.dlawregiets.baassh.feature.terminal.TerminalTabUi
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * After a disconnect the tab keeps showing the dead session. The view used to
 * keep its input sink pointing at the closed write queue, so shortcut keys (and
 * typing) were swallowed instead of reaching the local terminal - the arrow keys
 * simply did nothing. They must fall back to the local terminal, like a tab that
 * was never connected.
 */
@RunWith(AndroidJUnit4::class)
class DisconnectedInputTest {

    @Test
    fun shortcutKeysWorkAgainAfterExitingTheShell() {
        withSession(relay = false) { _, controller, tab ->
            send(tab.view, "exit\r")
            awaitDisconnect(controller, tab)
            assertLocalTerminalTakesKeys(tab)
        }
    }

    @Test
    fun shortcutKeysWorkAgainAfterAConnectionLoss() {
        withSession(relay = true) { relay, controller, tab ->
            relay!!.kill()
            awaitDisconnect(controller, tab)
            assertLocalTerminalTakesKeys(tab)
        }
    }

    private fun assertLocalTerminalTakesKeys(tab: TerminalTabUi) {
        val view = tab.view
        assertNull("the dead queue must not stay wired to the view", view.inputSink)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { view.feed("LOCAL_MARKER\r\n") }
        val before = snapshot(view)
        // ESC[2J clears the local screen: only works if the key reaches the engine.
        send(view, "\u001b[2J\u001b[H")
        val after = snapshot(view)
        val changed = before.indices.count { before[it] != after[it] }
        assertTrue("shortcut keys did not reach the local terminal (changed=$changed px)", changed > 3000)
    }

    private fun awaitDisconnect(controller: TerminalController, tab: TerminalTabUi) {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            val state = controller.tabs.value.firstOrNull { it.id == tab.id }?.state
            if (state != null && state != "connected") return
            Thread.sleep(500)
        }
        val state = controller.tabs.value.firstOrNull { it.id == tab.id }?.state
        throw AssertionError("tab stayed $state")
    }

    private fun withSession(relay: Boolean, body: (Relay?, TerminalController, TerminalTabUi) -> Unit) {
        val store = PrefsTerminalTabStore(ApplicationProvider.getApplicationContext())
        store.save(emptyList())
        val controller = TerminalController(
            ApplicationProvider.getApplicationContext<Context>(),
            FixtureKeys(),
            NoKnownHosts(),
        )
        val bridge = if (relay) Relay().also { it.start() } else null
        try {
            val port = bridge?.port ?: 2222
            val address = if (bridge != null) "127.0.0.1" else "10.0.2.2"
            controller.connect(host(address, port))
            val prompt = runBlocking { withTimeout(90_000) { controller.hostKeyPrompt.filterNotNull().first() } }
            controller.trustHostKey(prompt.tabId, true)
            val tab = runBlocking {
                withTimeout(90_000) {
                    controller.tabs.map { tabs -> tabs.firstOrNull { it.host?.id?.value == "fixture-$port" } }
                        .filterNotNull()
                        .first { it.state == "connected" }
                }
            }
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                tab.view.measure(
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                )
                tab.view.layout(0, 0, 800, 480)
            }
            body(bridge, controller, tab)
        } finally {
            bridge?.close()
            controller.disposeAll()
        }
    }

    private fun send(view: TerminalView, bytes: String) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view.sendShortcut(bytes.toByteArray())
        }
    }

    private fun snapshot(view: TerminalView): IntArray {
        var pixels = IntArray(0)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val bitmap = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            pixels = IntArray(800 * 480)
            bitmap.getPixels(pixels, 0, 800, 0, 0, 800, 480)
            bitmap.recycle()
        }
        return pixels
    }

    private fun host(address: String, port: Int): HostProfile = HostProfile(
        id = HostId("fixture-$port"),
        name = "fixture-$port",
        host = address,
        port = port,
        username = "tester",
        authMode = AuthMode.KEY,
        keyId = "fixture",
    )

    /** Relays 127.0.0.1:port to the fixture so the link can be killed outright. */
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

        private fun pump(from: Socket, to: Socket) = thread(isDaemon = true) {
            val buffer = ByteArray(8192)
            val input = from.getInputStream()
            val output = to.getOutputStream()
            while (true) {
                val read = try {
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

        fun kill() {
            forwarding = false
            runCatching { server.close() }
            sockets.forEach {
                runCatching { it.setSoLinger(true, 0) }
                runCatching { it.close() }
            }
        }

        override fun close() {
            runCatching { server.close() }
            sockets.forEach { runCatching { it.close() } }
        }
    }

    private class FixtureKeys : KeyRepository {
        private val summary: SshKeySummary
        private val material: KeyMaterial

        init {
            val bytes = InstrumentationRegistry.getInstrumentation().context.assets
                .open("test_client_ed25519").use { it.readBytes() }
            material = KeyService().importPem(bytes)
            summary = SshKeySummary(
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
        override suspend fun generate(name: String, algorithm: KeyAlgorithm, passphrase: CharArray?) = summary
        override suspend fun importPem(name: String, pem: ByteArray, passphrase: CharArray?) = summary
        override suspend fun delete(id: String) = Unit
        override suspend fun rename(id: String, name: String) = Unit
        override suspend fun get(id: String): SshKeySummary? = summary
        override suspend fun privateKey(id: String, prompt: String): UnlockedKey? =
            UnlockedKey(SecretBytes(material.privateKeyPem.copyOf()), null)
    }

    private class NoKnownHosts : KnownHostRepository {
        override fun observeAll(): Flow<List<KnownHost>> = flowOf(emptyList())
        override suspend fun find(host: String, port: Int, keyType: String): KnownHost? = null
        override suspend fun findAll(host: String, port: Int): List<KnownHost> = emptyList()
        override suspend fun trust(host: String, port: Int, keyType: String, fingerprintSha256: String) = Unit
        override suspend fun delete(id: String) = Unit
    }
}
