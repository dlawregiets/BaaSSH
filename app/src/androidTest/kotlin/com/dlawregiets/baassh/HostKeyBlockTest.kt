package com.dlawregiets.baassh

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.data.KnownHost
import com.dlawregiets.baassh.core.data.KnownHostRepository
import com.dlawregiets.baassh.core.data.UnlockedKey
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.feature.terminal.TerminalController
import com.dlawregiets.baassh.feature.terminal.TerminalTabUi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL

@RunWith(AndroidJUnit4::class)
class HostKeyBlockTest {
    private val host = "10.0.2.2"
    private val port = 2222
    private val control = "http://10.0.2.2:2223"

    private fun controlCall(
        path: String,
        method: String,
    ): JSONObject {
        val connection = URL("$control$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            val body = connection.inputStream.bufferedReader().readText()
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun reset() {
        controlCall("/reset", "POST")
    }

    private fun authAttempts(): Long = controlCall("/auth-attempts", "GET").getLong("count")

    private class FakeKeys : KeyRepository {
        override fun observeAll(): Flow<List<SshKeySummary>> = flowOf(emptyList())

        override suspend fun generate(name: String): SshKeySummary = error("unused")

        override suspend fun importPem(
            name: String,
            pem: ByteArray,
            passphrase: CharArray?,
        ): SshKeySummary = error("unused")

        override suspend fun delete(id: String) = Unit

        override suspend fun rename(
            id: String,
            name: String,
        ) = Unit

        override suspend fun get(id: String): SshKeySummary? = null

        override suspend fun privateKey(
            id: String,
            prompt: String,
        ): UnlockedKey? = null
    }

    private class FakeKnownHosts(
        initial: List<KnownHost>,
    ) : KnownHostRepository {
        private val rows = initial.toMutableList()

        override fun observeAll(): Flow<List<KnownHost>> = flowOf(rows.toList())

        override suspend fun find(
            host: String,
            port: Int,
            keyType: String,
        ): KnownHost? = rows.firstOrNull { it.host == host && it.port == port && it.keyType == keyType }

        override suspend fun findAll(
            host: String,
            port: Int,
        ): List<KnownHost> = rows.filter { it.host == host && it.port == port }

        override suspend fun trust(
            host: String,
            port: Int,
            keyType: String,
            fingerprintSha256: String,
        ) {
            rows.removeAll { it.host == host && it.port == port && it.keyType == keyType }
            rows.add(KnownHost("$host:$port:$keyType", host, port, keyType, fingerprintSha256, 0, 0))
        }

        override suspend fun delete(id: String) {
            rows.removeAll { it.id == id }
        }
    }

    private fun hostProfile(): HostProfile =
        HostProfile(
            id = HostId("hostkey-test"),
            name = "hostkey-test",
            host = host,
            port = port,
            username = "tester",
            authMode = AuthMode.PASSWORD,
        )

    private fun awaitTab(
        controller: TerminalController,
        state: String,
    ): TerminalTabUi =
        runBlocking {
            withTimeout(30_000) {
                controller.tabs
                    .map { tabs -> tabs.firstOrNull { it.host?.id?.value == "hostkey-test" } }
                    .filter { it?.state == state }
                    .first()!!
            }
        }

    @Test
    fun mismatchBlocksBeforeAuth() {
        reset()
        val known =
            FakeKnownHosts(
                listOf(KnownHost("h", host, port, "ssh-ed25519", "SHA256:wrong", 0, 0)),
            )
        val controller =
            TerminalController(
                InstrumentationRegistry.getInstrumentation().targetContext as Context,
                FakeKeys(),
                known,
            )
        try {
            controller.connect(hostProfile())
            awaitTab(controller, "blocked")
            assertEquals(0L, authAttempts())
        } finally {
            controller.disposeAll()
        }
    }

    @Test
    fun typeChangedPromptsWithWarningAndTrustsNewType() {
        reset()
        val known =
            FakeKnownHosts(
                listOf(KnownHost("h", host, port, "ssh-rsa", "SHA256:other", 0, 0)),
            )
        val controller =
            TerminalController(
                InstrumentationRegistry.getInstrumentation().targetContext as Context,
                FakeKeys(),
                known,
            )
        try {
            controller.connect(hostProfile())
            val trustPrompt =
                runBlocking {
                    withTimeout(30_000) { controller.hostKeyPrompt.filterNotNull().first() }
                }
            assertTrue(trustPrompt.keyTypeChanged)
            assertEquals(0L, authAttempts())
            controller.trustHostKey(trustPrompt.tabId, true)
            val passwordPrompt =
                runBlocking {
                    withTimeout(30_000) { controller.passwordPrompt.filterNotNull().first() }
                }
            controller.submitPassword(passwordPrompt.tabId, "baassh-test-password".toByteArray())
            val tab = awaitTab(controller, "connected")
            assertTrue(tab.state == "connected")
            assertEquals(1L, authAttempts())
        } finally {
            controller.disposeAll()
        }
    }

    @Test
    fun acceptedUnknownHostAuthenticatesOnce() {
        reset()
        val controller =
            TerminalController(
                InstrumentationRegistry.getInstrumentation().targetContext as Context,
                FakeKeys(),
                FakeKnownHosts(emptyList()),
            )
        try {
            controller.connect(hostProfile())
            val trustPrompt =
                runBlocking {
                    withTimeout(30_000) { controller.hostKeyPrompt.filterNotNull().first() }
                }
            controller.trustHostKey(trustPrompt.tabId, true)
            val passwordPrompt =
                runBlocking {
                    withTimeout(30_000) { controller.passwordPrompt.filterNotNull().first() }
                }
            controller.submitPassword(passwordPrompt.tabId, "baassh-test-password".toByteArray())
            val tab = awaitTab(controller, "connected")
            assertTrue(tab.state == "connected")
            assertEquals(1L, authAttempts())
        } finally {
            controller.disposeAll()
        }
    }
}
