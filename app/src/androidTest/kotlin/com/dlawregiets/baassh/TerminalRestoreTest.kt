package com.dlawregiets.baassh

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.data.UnlockedKey
import com.dlawregiets.baassh.core.data.KnownHost
import com.dlawregiets.baassh.core.data.KnownHostRepository
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.core.security.SecretBytes
import com.dlawregiets.baassh.feature.terminal.SavedTerminalTab
import com.dlawregiets.baassh.feature.terminal.TerminalController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TerminalRestoreTest {
    @Test
    fun savedTabsRestoreDisconnected() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = PrefsTerminalTabStore(context)
        store.save(
            listOf(
                SavedTerminalTab(
                    id = "tab-1",
                    title = "prod-web",
                    host = HostProfile(
                        id = HostId("host-1"),
                        name = "prod-web",
                        host = "10.0.2.2",
                        port = 2222,
                        username = "tester",
                        authMode = AuthMode.PASSWORD,
                    ),
                ),
            ),
        )

        val controller = TerminalController(context, FakeKeys(), FakeKnownHosts(), store, debugMode = false)
        try {
            controller.ensureInitialTabs()
            val tabs = controller.tabs.value
            assertEquals(1, tabs.size)
            assertEquals("saved", tabs[0].state)
            assertEquals("prod-web", tabs[0].title)
            assertEquals("10.0.2.2", tabs[0].host?.host)
            assertEquals(tabs[0].id, controller.activeId.value)
        } finally {
            controller.disposeAll()
            store.save(emptyList())
        }
    }

    @Test
    fun disconnectAllClosesTabsAndClearsSavedOnes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = PrefsTerminalTabStore(context)
        store.save(
            listOf(
                SavedTerminalTab(
                    id = "tab-2",
                    title = "prod",
                    host = HostProfile(
                        id = HostId("host-2"),
                        name = "prod",
                        host = "10.0.2.2",
                        port = 2222,
                        username = "tester",
                        authMode = AuthMode.PASSWORD,
                    ),
                ),
            ),
        )

        val controller = TerminalController(context, FakeKeys(), FakeKnownHosts(), store, debugMode = false)
        try {
            controller.ensureInitialTabs()
            assertEquals(1, controller.tabs.value.size)
            controller.disconnectAll()
            assertEquals(0, controller.tabs.value.size)
            assertNull(controller.activeId.value)
            val deadline = System.currentTimeMillis() + 2_000
            while (store.load().isNotEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertTrue("saved tabs were not cleared", store.load().isEmpty())
        } finally {
            controller.disposeAll()
            store.save(emptyList())
        }
    }

    private class FakeKeys : KeyRepository {
        override fun observeAll(): Flow<List<SshKeySummary>> = emptyFlow()
        override suspend fun generate(name: String, algorithm: KeyAlgorithm, passphrase: CharArray?): SshKeySummary = error("unused")
        override suspend fun importPem(name: String, pem: ByteArray, passphrase: CharArray?): SshKeySummary =
            error("unused")
        override suspend fun delete(id: String) = Unit
        override suspend fun rename(id: String, name: String) = Unit
        override suspend fun get(id: String): SshKeySummary? = null
        override suspend fun privateKey(id: String, prompt: String): UnlockedKey? = null
    }

    private class FakeKnownHosts : KnownHostRepository {
        override fun observeAll(): Flow<List<KnownHost>> = emptyFlow()
        override suspend fun find(host: String, port: Int, keyType: String): KnownHost? = null
        override suspend fun findAll(host: String, port: Int): List<KnownHost> = emptyList()
        override suspend fun trust(host: String, port: Int, keyType: String, fingerprintSha256: String) = Unit
        override suspend fun delete(id: String) = Unit
    }
}
