package com.dlawregiets.baassh

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.data.KnownHostRepository
import com.dlawregiets.baassh.core.data.UnlockedKey
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.data.KnownHost
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.core.security.KeyService
import com.dlawregiets.baassh.core.security.SecretBytes
import com.dlawregiets.baassh.feature.terminal.TerminalController
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives the production controller against `testing/ssh-server/agent` on
 * 10.0.2.2:2224. The fixture opens an agent channel, requests identities, and
 * closes the session once answered; a missing answer leaves the tab connected
 * until the timeout.
 */
@RunWith(AndroidJUnit4::class)
class TerminalAgentForwardingTest {
    @Test
    fun forwardedAgentChannelIsAnswered() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val keyBytes = context.assets.open("test_client_ed25519").use { it.readBytes() }
        val material = KeyService().importPem(keyBytes)
        val summary = SshKeySummary(
            id = "fixture",
            name = "fixture",
            algorithm = material.algorithm,
            publicKeyOpenSsh = material.publicKeyOpenSsh,
            fingerprintSha256 = material.fingerprintSha256,
            requiresBiometric = false,
            usedByHostCount = 1,
            createdAt = Instant.EPOCH,
        )
        val keys = object : KeyRepository {
            override fun observeAll(): Flow<List<SshKeySummary>> = flowOf(listOf(summary))
            override suspend fun generate(name: String, algorithm: KeyAlgorithm, passphrase: CharArray?) = summary
            override suspend fun importPem(name: String, pem: ByteArray, passphrase: CharArray?) = summary
            override suspend fun delete(id: String) = Unit
            override suspend fun rename(id: String, name: String) = Unit
            override suspend fun get(id: String): SshKeySummary? = summary
            override suspend fun privateKey(id: String, prompt: String): UnlockedKey? =
                UnlockedKey(SecretBytes(material.privateKeyPem.copyOf()), null)
        }
        val knownHosts = object : KnownHostRepository {
            override fun observeAll(): Flow<List<KnownHost>> = flowOf(emptyList())
            override suspend fun find(host: String, port: Int, keyType: String): KnownHost? = null
            override suspend fun findAll(host: String, port: Int): List<KnownHost> = emptyList()
            override suspend fun trust(host: String, port: Int, keyType: String, fingerprintSha256: String) = Unit
            override suspend fun delete(id: String) = Unit
        }

        val probe = java.net.Socket()
        val fixtureUp = runCatching {
            probe.connect(java.net.InetSocketAddress("10.0.2.2", 2224), 2000)
        }.isSuccess
        probe.close()
        assumeTrue("agent fixture not running", fixtureUp)

        val controller = TerminalController(context, keys, knownHosts)
        controller.setAgentForwarding(true)
        controller.connect(
            HostProfile(
                id = HostId("agent-fixture"),
                name = "agent fixture",
                host = "10.0.2.2",
                port = 2224,
                username = "ds",
                authMode = AuthMode.KEY,
                keyId = "fixture",
            ),
        )
        try {
            val prompt = withTimeout(15_000) { controller.hostKeyPrompt.filterNotNull().first() }
            controller.trustHostKey(prompt.tabId, true)
            val closed = withTimeout(30_000) {
                controller.tabs
                    .map { tabs -> tabs.firstOrNull { it.host?.id?.value == "agent-fixture" } }
                    .filter { it?.state == "closed" }
                    .first()
            }
            assertTrue("agent forwarding did not finish: ${closed?.state} ${closed?.error}", closed != null)
        } finally {
            controller.disposeAll()
        }
    }
}
