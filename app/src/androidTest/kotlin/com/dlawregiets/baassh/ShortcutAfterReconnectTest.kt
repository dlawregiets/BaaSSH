package com.dlawregiets.baassh

import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import android.Manifest
import com.dlawregiets.baassh.core.data.Shortcut
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * The shortcut bar's repeat-while-held keys capture the terminal view when the
 * first press starts their pointer gesture. After a reconnect the tab has a new
 * view, but the gesture kept the old one, so those keys silently went nowhere
 * until the activity (and with it the gesture) was recreated.
 *
 * The relay counts what the app really sends, so this measures delivery, not
 * rendering: a non-repeatable key (TAB) is the control.
 */
class ShortcutAfterReconnectTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val relay = Relay()

    private val PASSWORD = "baassh-test-password"

    private val container get() = (composeRule.activity.application as BaasshApplication).container

    @Before
    fun setUp() {
        // The terminal asks for POST_NOTIFICATIONS once a session is live; that dialog
        // stops the activity and tears down the Compose hierarchy mid-test.
        runCatching {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                "com.dlawregiets.baassh",
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        relay.start()
        PrefsTerminalTabStore(composeRule.activity).save(emptyList())
        container.appLock.disable()
        runBlocking {
            container.onboarding.complete()
            container.shortcutRepository.ensureDefaults()
            // The keys the user holds down are the repeatable ones.
            container.shortcutRepository.upsert(
                Shortcut(
                    id = "up",
                    label = "↑",
                    payload = "\u001b[A",
                    order = 3,
                    enabled = true,
                    repeatable = true,
                ),
            )
            container.hostRepository.upsert(
                HostProfile(
                    id = HostId("fixture"),
                    name = "fixture",
                    host = "127.0.0.1",
                    port = relay.port,
                    username = "tester",
                    authMode = AuthMode.PASSWORD,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        relay.close()
    }

    @Test
    fun repeatableShortcutKeyStillReachesTheShellAfterReconnect() {
        composeRule.waitForText("fixture", 90_000)
        composeRule.onNodeWithText("fixture").performClick()

        completeAuthDialogs()
        awaitTabState("connected", 90_000)

        // Press the key once while this session is live: the gesture captures its view.
        relay.resetCount()
        composeRule.onNodeWithText("↑").performClick()
        composeRule.waitForIdle()
        Thread.sleep(1500)
        val liveBytes = relay.count
        assertTrue("arrow key did not reach the live shell ($liveBytes bytes)", liveBytes > 0)

        // Lose the link, then reconnect: the tab gets a brand new terminal view.
        relay.killConnection()
        awaitTabState("offline", 90_000)
        composeRule.waitForText("Reconnect", 30_000)
        composeRule.onNodeWithText("Reconnect").performClick()
        completeAuthDialogs()
        awaitTabState("connected", 90_000)
        Thread.sleep(2000)

        relay.resetCount()
        composeRule.onNodeWithText("TAB").performClick()
        composeRule.waitForIdle()
        Thread.sleep(1500)
        val tabBytes = relay.count
        assertTrue("control: TAB did not reach the reconnected shell ($tabBytes bytes)", tabBytes > 0)

        relay.resetCount()
        composeRule.onNodeWithText("↑").performClick()
        composeRule.waitForIdle()
        Thread.sleep(1500)
        val arrowBytes = relay.count
        assertTrue(
            "repeatable arrow key ${if (arrowBytes == 0L) "did not" else "did"} reach the reconnected shell " +
                "($arrowBytes bytes, control TAB=$tabBytes)",
            arrowBytes > 0,
        )
    }

    /** Answers whichever dialogs the connection raises: host key, then password. */
    private fun completeAuthDialogs() {
        repeat(4) {
            when (awaitAnyText(listOf("Trust and connect", "Connect"), 60_000)) {
                "Trust and connect" -> composeRule.onNodeWithText("Trust and connect").performClick()
                "Connect" -> {
                    composeRule.onNode(hasSetTextAction()).performTextInput(PASSWORD)
                    composeRule.onNodeWithText("Connect").performClick()
                }
                else -> return
            }
        }
    }

    private fun awaitAnyText(candidates: List<String>, timeoutMs: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            candidates.firstOrNull { text ->
                composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }?.let { return it }
            Thread.sleep(200)
        }
        return null
    }

    private fun awaitTabState(state: String, timeoutMs: Long) {
        composeRule.waitUntil(timeoutMs) {
            container.terminalController.tabs.value.any { it.state == state }
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.waitForText(text: String, timeoutMs: Long) {
        waitUntil(timeoutMs) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Relays 127.0.0.1:port to the fixture, counts app->fixture bytes, can drop a connection. */
    private class Relay : Closeable {
        private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val sockets = CopyOnWriteArrayList<Socket>()

        @Volatile
        private var forwarded = 0L

        val count: Long get() = forwarded

        val port: Int get() = server.localPort

        fun resetCount() {
            forwarded = 0
        }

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
                    pump(from = client, to = upstream, countBytes = true)
                    pump(from = upstream, to = client, countBytes = false)
                }
            }
        }

        private fun pump(from: Socket, to: Socket, countBytes: Boolean) = thread(isDaemon = true) {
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
                try {
                    output.write(buffer, 0, read)
                    output.flush()
                } catch (e: IOException) {
                    break
                }
                if (countBytes) forwarded += read
            }
        }

        fun killConnection() {
            sockets.forEach {
                runCatching { it.setSoLinger(true, 0) }
                runCatching { it.close() }
            }
            sockets.clear()
        }

        override fun close() {
            runCatching { server.close() }
            killConnection()
        }
    }
}
