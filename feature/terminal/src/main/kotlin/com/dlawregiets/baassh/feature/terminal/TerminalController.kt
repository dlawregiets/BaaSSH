package com.dlawregiets.baassh.feature.terminal

import android.content.Context
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.data.KnownHostRepository
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.core.security.KeyService
import com.dlawregiets.baassh.core.security.SecretCancelledException
import com.dlawregiets.baassh.core.terminal.TerminalAppearance
import com.dlawregiets.baassh.core.terminal.TerminalView
import com.dlawregiets.baassh.core.transport.SshSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class TerminalTabUi(
    val id: String,
    val title: String,
    val state: String,
    val hostKey: String?,
    val error: String?,
    val view: TerminalView,
    val host: HostProfile? = null,
)

data class HostKeyPrompt(
    val tabId: String,
    val fingerprint: String,
    val deferred: CompletableDeferred<Boolean>,
    val keyTypeChanged: Boolean,
)

data class PasswordPrompt(
    val tabId: String,
    val title: String,
    val deferred: CompletableDeferred<ByteArray?>,
)

class TerminalController(
    context: Context,
    private val keyRepository: KeyRepository,
    private val knownHosts: KnownHostRepository,
    private val tabStore: TerminalTabStore? = null,
    private val debugMode: Boolean = false,
) {
    private val appContext = context.applicationContext
    private val scope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Main.immediate +
                // Any error thrown by a background session/agent coroutine must not tear
                // down the app. Log it; connectInternal also maps failures to a visible
                // tab error via update.
                CoroutineExceptionHandler { _, e ->
                    android.util.Log.w(
                        "BaasshConnect",
                        "uncaught error in terminal controller: ${e.javaClass.simpleName}",
                    )
                },
        )
    private val _tabs = MutableStateFlow<List<TerminalTabUi>>(emptyList())
    val tabs: StateFlow<List<TerminalTabUi>> = _tabs.asStateFlow()
    private val _activeId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> = _activeId.asStateFlow()
    val activeTab: StateFlow<TerminalTabUi?> =
        combine(_tabs, _activeId) { tabs, id ->
            tabs.firstOrNull { it.id == id }
        }.stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)

    private val _hostKeyPrompt = MutableStateFlow<HostKeyPrompt?>(null)
    val hostKeyPrompt: StateFlow<HostKeyPrompt?> = _hostKeyPrompt.asStateFlow()
    private val _passwordPrompt = MutableStateFlow<PasswordPrompt?>(null)
    val passwordPrompt: StateFlow<PasswordPrompt?> = _passwordPrompt.asStateFlow()
    private val _glideTyping = MutableStateFlow(false)
    val glideTyping: StateFlow<Boolean> = _glideTyping.asStateFlow()

    init {
        scope.launch {
            _tabs.collect { tabs ->
                if (!tabsLoaded && tabs.isEmpty()) return@collect
                val saved =
                    tabs.mapNotNull { tab ->
                        val host = tab.host ?: return@mapNotNull null
                        if (host.id.value == "debug") return@mapNotNull null
                        SavedTerminalTab(tab.id, tab.title, host)
                    }
                tabStore?.save(saved)
            }
        }
    }

    private val sessions = mutableMapOf<String, SshSession>()
    private val readJobs = mutableMapOf<String, Job>()
    private val writerJobs = mutableMapOf<String, Job>()

    // Mutated from the native agent callback (IO threads), job completion, and Main.
    private val agentJobs = ConcurrentHashMap<String, MutableList<Job>>()
    private val lastUsed = mutableMapOf<String, Long>()
    private var usageClock = 0L
    private var tabsLoaded = false
    private val writeQueues = mutableMapOf<String, Channel<ByteArray>>()
    private val sessionLock = Mutex()

    // Each prompt is a single UI slot; serialize them so a second connecting tab
    // waits instead of overwriting (and orphaning) the first tab's deferred.
    private val hostKeyPromptLock = Mutex()
    private val passwordPromptLock = Mutex()
    private val keyService = KeyService()
    private var appearance = TerminalAppearance()
    private var agentForwarding = false

    fun setAgentForwarding(value: Boolean) {
        agentForwarding = value
    }

    /** Applies to every tab, including the ones opened later. */
    fun setGlideTyping(value: Boolean) {
        _glideTyping.value = value
        _tabs.value.forEach { it.view.glideTyping = value }
    }

    fun applyAppearance(value: TerminalAppearance) {
        appearance = value
        _tabs.value.forEach { it.view.applyAppearance(value) }
    }

    fun ensureInitialTabs() {
        tabsLoaded = true
        if (_tabs.value.isNotEmpty()) return
        val saved = tabStore?.load().orEmpty()
        if (saved.isNotEmpty()) {
            _tabs.value =
                saved.map { tab ->
                    TerminalTabUi(
                        id = tab.id,
                        title = tab.title,
                        state = "saved",
                        hostKey = null,
                        error = null,
                        view =
                            TerminalView(appContext).apply {
                                showDemoOnAttach = false
                                glideTyping = this@TerminalController.glideTyping.value
                                applyAppearance(appearance)
                            },
                        host = tab.host,
                    )
                }
            _activeId.value = saved.first().id
            return
        }
        if (!debugMode) return
        val id = UUID.randomUUID().toString()
        val view =
            TerminalView(appContext).apply {
                showDemoOnAttach = true
                glideTyping = this@TerminalController.glideTyping.value
                applyAppearance(appearance)
            }
        _tabs.value = listOf(TerminalTabUi(id, "demo", "native demo", null, null, view))
        _activeId.value = id
    }

    fun connect(host: HostProfile) {
        scope.launch {
            try {
                connectInternal(host)
            } catch (e: Throwable) {
                // A failure here (unreachable host, socket error, cancelled prompt,
                // auth/native error) must surface as a tab error, not crash the process.
                android.util.Log.w(
                    "BaasshConnect",
                    "connect failed: ${e.javaClass.simpleName}",
                )
                _tabs.value =
                    _tabs.value.map {
                        if (it.host?.id?.value == host.id.value && it.state == "connecting") {
                            it.copy(
                                state = "failed",
                                error = "Connection failed: ${e.message ?: e.javaClass.simpleName}",
                            )
                        } else {
                            it
                        }
                    }
            }
        }
    }

    fun reconnect(tab: TerminalTabUi) {
        val host = tab.host ?: return
        close(tab.id)
        connect(host)
    }

    fun activate(id: String) {
        if (_tabs.value.any { it.id == id }) {
            _activeId.value = id
            touch(id)
        }
    }

    fun mostRecentConnectionTab(hostId: String): String? =
        _tabs.value
            .filter {
                it.host?.id?.value == hostId &&
                    (it.state == "connected" || it.state == "connecting")
            }.maxByOrNull { lastUsed[it.id] ?: 0L }
            ?.id

    private fun touch(id: String) {
        usageClock += 1
        lastUsed[id] = usageClock
    }

    fun close(id: String) {
        _hostKeyPrompt.value
            ?.takeIf { it.tabId == id }
            ?.deferred
            ?.complete(false)
        _hostKeyPrompt.value = null
        _passwordPrompt.value
            ?.takeIf { it.tabId == id }
            ?.deferred
            ?.complete(null)
        _passwordPrompt.value = null
        lastUsed.remove(id)
        agentJobs.remove(id)?.forEach { it.cancel() }
        readJobs.remove(id)?.cancel()
        writerJobs.remove(id)?.cancel()
        writeQueues.remove(id)?.close()
        sessions.remove(id)?.let { session ->
            scope.launch(Dispatchers.IO) { sessionLock.withLock { session.close() } }
        }
        _tabs.value
            .firstOrNull { it.id == id }
            ?.view
            ?.dispose()
        _tabs.value = _tabs.value.filterNot { it.id == id }
        if (_activeId.value == id) _activeId.value = _tabs.value.lastOrNull()?.id
    }

    /** False once the tab was closed or disconnected while it waited for a prompt. */
    private fun awaitingPrompt(id: String): Boolean = _tabs.value.any { it.id == id && it.state == "connecting" }

    fun trustHostKey(
        tabId: String,
        accepted: Boolean,
    ) {
        _hostKeyPrompt.value
            ?.takeIf { it.tabId == tabId }
            ?.deferred
            ?.complete(accepted)
        _hostKeyPrompt.value = null
    }

    fun submitPassword(
        tabId: String,
        password: ByteArray?,
    ) {
        _passwordPrompt.value
            ?.takeIf { it.tabId == tabId }
            ?.deferred
            ?.complete(password)
        _passwordPrompt.value = null
    }

    fun disconnectAll() {
        _hostKeyPrompt.value?.deferred?.complete(false)
        _hostKeyPrompt.value = null
        _passwordPrompt.value?.deferred?.complete(null)
        _passwordPrompt.value = null
        agentJobs.values.flatten().forEach { it.cancel() }
        agentJobs.clear()
        readJobs.values.forEach { it.cancel() }
        readJobs.clear()
        writerJobs.values.forEach { it.cancel() }
        writerJobs.clear()
        writeQueues.values.forEach { it.close() }
        writeQueues.clear()
        val closing = sessions.values.toList()
        sessions.clear()
        if (closing.isNotEmpty()) {
            scope.launch(Dispatchers.IO) { sessionLock.withLock { closing.forEach { it.close() } } }
        }
        // Disconnect all closes every tab, not just the live sessions, so the
        // saved-tab store is cleared and no tab comes back on the next launch.
        _tabs.value.forEach { it.view.dispose() }
        _tabs.value = emptyList()
        _activeId.value = null
        lastUsed.clear()
    }

    fun disposeAll() {
        _hostKeyPrompt.value?.deferred?.complete(false)
        _hostKeyPrompt.value = null
        _passwordPrompt.value?.deferred?.complete(null)
        _passwordPrompt.value = null
        agentJobs.values.flatten().forEach { it.cancel() }
        agentJobs.clear()
        readJobs.values.forEach { it.cancel() }
        writerJobs.values.forEach { it.cancel() }
        writeQueues.values.forEach { it.close() }
        val closing = sessions.values.toList()
        sessions.clear()
        runBlocking(Dispatchers.IO) {
            sessionLock.withLock { closing.forEach { it.close() } }
        }
        _tabs.value.forEach { it.view.dispose() }
        _tabs.value = emptyList()
        scope.cancel()
    }

    private suspend fun serveAgentChannel(
        session: SshSession,
        channel: Long,
    ) {
        try {
            while (true) {
                val header = readAgentExact(session, channel, 4) ?: break
                val length = SshAgentProtocol.frameLength(header) ?: break
                val payload = readAgentExact(session, channel, length) ?: break
                val frame = SshAgentProtocol.frame(agentReply(payload))
                val written =
                    withContext(Dispatchers.IO) {
                        sessionLock.withLock { session.agentWrite(channel, frame) }
                    }
                if (written != frame.size) break
            }
        } finally {
            // Runs after disconnect cancels this job, so it must not be cancellable.
            withContext(NonCancellable + Dispatchers.IO) {
                sessionLock.withLock { session.agentClose(channel) }
            }
        }
    }

    private suspend fun readAgentExact(
        session: SshSession,
        channel: Long,
        size: Int,
    ): ByteArray? {
        val out = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val chunk = ByteArray(size - offset)
            val read =
                withContext(Dispatchers.IO) {
                    sessionLock.withLock { session.agentRead(channel, chunk, 25) }
                }
            if (read > 0) {
                chunk.copyInto(out, offset, 0, read)
                offset += read
                continue
            }
            if (read < 0) return null
            val eof =
                withContext(Dispatchers.IO) {
                    sessionLock.withLock { session.agentEof(channel) }
                }
            if (eof) return null
            delay(10)
        }
        return out
    }

    private suspend fun agentReply(payload: ByteArray): ByteArray {
        return try {
            when (SshAgentProtocol.messageType(payload)) {
                11.toByte() -> {
                    SshAgentProtocol.identitiesMessage(keyRepository.observeAll().first())
                }

                13.toByte() -> {
                    val request =
                        SshAgentProtocol.parseSignRequest(payload)
                            ?: return SshAgentProtocol.failureMessage()
                    val key =
                        keyRepository.observeAll().first().firstOrNull { summary ->
                            SshAgentProtocol.blob(summary)?.contentEquals(request.keyBlob) == true
                        } ?: run {
                            android.util.Log.w("BaasshAgent", "sign request for an unknown key")
                            return SshAgentProtocol.failureMessage()
                        }
                    val hardware =
                        withContext(Dispatchers.Main) {
                            keyRepository.hardwareSigner(key.id, "Agent sign with ${key.name}")
                        }
                    if (hardware != null) {
                        // Keystore key: the signature is made inside the Keystore. SSH signs
                        // SHA-384 over the request data for ecdsa-sha2-nistp384.
                        return SshAgentProtocol.signatureMessage(hardware.signer.signForAgent(request.data))
                    }
                    val unlocked =
                        withContext(Dispatchers.Main) {
                            keyRepository.privateKey(key.id, "Agent sign with ${key.name}")
                        } ?: run {
                            android.util.Log.w("BaasshAgent", "key was not unlocked")
                            return SshAgentProtocol.failureMessage()
                        }
                    try {
                        val pem = unlocked.privateKey.copy()
                        val signature = keyService.sign(pem, unlocked.passphrase, request.data, request.flags)
                        pem.fill(0)
                        if (signature != null) {
                            SshAgentProtocol.signatureMessage(signature)
                        } else {
                            android.util.Log.w("BaasshAgent", "unsupported key for signature")
                            SshAgentProtocol.failureMessage()
                        }
                    } finally {
                        unlocked.privateKey.close()
                        unlocked.passphrase?.fill('\u0000')
                    }
                }

                else -> {
                    SshAgentProtocol.failureMessage()
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("BaasshAgent", "agent request failed: ${e.javaClass.simpleName}")
            SshAgentProtocol.failureMessage()
        }
    }

    private suspend fun connectInternal(host: HostProfile) {
        val id = UUID.randomUUID().toString()
        val view =
            TerminalView(appContext).apply {
                showDemoOnAttach = false
                glideTyping = this@TerminalController.glideTyping.value
                applyAppearance(appearance)
            }
        _tabs.value = _tabs.value +
            TerminalTabUi(
                id = id,
                title = host.name.ifBlank { "session" },
                state = "connecting",
                hostKey = null,
                error = null,
                view = view,
                host = host,
            )
        _activeId.value = id
        touch(id)

        var session: SshSession? = null
        view.inputSink = { bytes -> writeQueues[id]?.trySend(bytes) }
        view.resizeSink = { cols, rows, pxWidth, pxHeight ->
            val current = session
            if (current != null) {
                scope.launch(Dispatchers.IO) {
                    sessionLock.withLock { current.resize(cols, rows, pxWidth, pxHeight) }
                }
            }
        }

        fun update(
            state: String,
            key: String? = null,
            error: String? = null,
        ) {
            if (state != "connected") {
                // No live session behind this view any more: stop routing keys and
                // resizes into a closed queue. Leaving the sink set is what made the
                // shortcut bar go dead after a disconnect - the bytes went to the
                // dead queue instead of the local terminal.
                view.inputSink = null
                view.resizeSink = null
            }
            _tabs.value =
                _tabs.value.map {
                    if (it.id == id) it.copy(state = state, hostKey = key ?: it.hostKey, error = error) else it
                }
        }

        // The transport died without an EOF (dropped network, NAT timeout). Stop
        // accepting input and surface an error so Reconnect appears and tapping
        // the host in the list no longer reopens this dead tab.
        fun connectionLost() {
            android.util.Log.w("BaasshConnect", "session $id lost")
            writeQueues.remove(id)?.close()
            update("offline", error = "Connection lost.")
        }

        val s = SshSession()
        if (!withContext(Dispatchers.IO) { s.connect(host.host, host.port, host.keepAliveSeconds) }) {
            s.close()
            update("offline", error = "Could not reach ${host.host}:${host.port}.")
            return
        }
        val presented = withContext(Dispatchers.IO) { s.hostKey }
        val keyType = presented?.substringBefore(' ').orEmpty()
        val fingerprint = presented?.substringAfter(' ', "").orEmpty()
        val verdict = HostKeyCheck.evaluate(knownHosts.findAll(host.host, host.port), keyType, fingerprint)
        when (verdict) {
            HostKeyVerdict.Trusted -> {
                Unit
            }

            HostKeyVerdict.Missing -> {
                s.close()
                update("blocked", error = "The server did not present a usable host key. Connection blocked.")
                return
            }

            HostKeyVerdict.Mismatch -> {
                s.close()
                update("blocked", error = "Host key mismatch. Connection blocked.")
                return
            }

            HostKeyVerdict.Unknown, HostKeyVerdict.TypeChanged -> {
                val accepted =
                    hostKeyPromptLock.withLock {
                        if (!awaitingPrompt(id)) return@withLock false
                        val deferred = CompletableDeferred<Boolean>()
                        _hostKeyPrompt.value =
                            HostKeyPrompt(
                                id,
                                presented!!,
                                deferred,
                                keyTypeChanged = verdict == HostKeyVerdict.TypeChanged,
                            )
                        deferred.await()
                    }
                if (!accepted) {
                    s.close()
                    if (awaitingPrompt(id)) update("offline")
                    return
                }
                knownHosts.trust(host.host, host.port, keyType, fingerprint)
            }
        }

        val authenticated =
            if (host.authMode == AuthMode.PASSWORD) {
                val password =
                    passwordPromptLock.withLock {
                        if (!awaitingPrompt(id)) return@withLock null
                        val deferred = CompletableDeferred<ByteArray?>()
                        _passwordPrompt.value = PasswordPrompt(id, "Password for ${host.name}", deferred)
                        deferred.await()
                    }
                if (password == null) {
                    s.close()
                    if (awaitingPrompt(id)) update("offline")
                    return
                }
                val result = withContext(Dispatchers.IO) { s.authPassword(host.username, password) }
                password.fill(0)
                result
            } else {
                val keyId = host.keyId
                if (keyId == null) {
                    s.close()
                    update("no key", error = "Choose an SSH key for this host.")
                    return
                }
                // Keys generated in the Android Keystore never leave it: authorize a signer
                // now (this shows the unlock prompt), and let libssh2 ask it to sign later.
                val hardware =
                    try {
                        keyRepository.hardwareSigner(keyId, "Unlock ${host.name}")
                    } catch (e: SecretCancelledException) {
                        s.close()
                        update("offline")
                        return
                    } catch (e: Exception) {
                        s.close()
                        update("key unavailable", error = "The selected key could not be unlocked.")
                        return
                    }
                if (hardware != null) {
                    android.util.Log.i("BaasshConnect", "authorized keystore key, authenticating")
                    val result =
                        withContext(Dispatchers.IO) {
                            s.authPublicKeySigner(host.username, hardware.publicKeyBlob) { data ->
                                try {
                                    hardware.signer.signSsh(data)
                                } catch (e: Exception) {
                                    android.util.Log.w(
                                        "BaasshConnect",
                                        "keystore signing failed: ${e.javaClass.simpleName}",
                                    )
                                    null
                                }
                            }
                        }
                    android.util.Log.i("BaasshConnect", "key auth result=$result")
                    result
                } else {
                    val unlocked =
                        try {
                            keyRepository.privateKey(keyId, "Unlock ${host.name}")
                        } catch (e: SecretCancelledException) {
                            // User dismissed the unlock prompt: stop the connection quietly,
                            // do not surface an error banner.
                            s.close()
                            update("offline")
                            return
                        } catch (e: Exception) {
                            null
                        }
                    if (unlocked == null) {
                        s.close()
                        update("key unavailable", error = "The selected key could not be unlocked.")
                        return
                    }
                    val privateKey = unlocked.privateKey.copy()
                    val passphrase = unlocked.passphrase
                    unlocked.privateKey.close()
                    android.util.Log.i("BaasshConnect", "unlocked key, authenticating")
                    val result =
                        withContext(Dispatchers.IO) {
                            s.authPublicKey(host.username, privateKey, passphrase?.concatToString())
                        }
                    android.util.Log.i("BaasshConnect", "key auth result=$result")
                    privateKey.fill(0)
                    passphrase?.fill('\u0000')
                    result
                }
            }
        if (!authenticated) {
            s.close()
            update("auth failed", error = "Authentication was rejected.")
            return
        }
        s.onAgentChannel = { channel ->
            val job = scope.launch(Dispatchers.IO) { serveAgentChannel(s, channel) }
            agentJobs.computeIfAbsent(id) { CopyOnWriteArrayList() }.add(job)
            job.invokeOnCompletion { agentJobs[id]?.remove(job) }
        }
        val pty = view.ptySize()
        if (!withContext(Dispatchers.IO) {
                sessionLock.withLock { s.openShell(pty[0], pty[1], pty[2], pty[3], agentForwarding) }
            }
        ) {
            s.close()
            update("shell failed", error = "PTY request failed.")
            return
        }
        session = s
        sessions[id] = s
        val writes = Channel<ByteArray>(Channel.UNLIMITED)
        writeQueues[id] = writes
        writerJobs[id] =
            scope.launch(Dispatchers.IO) {
                for (bytes in writes) {
                    val written = sessionLock.withLock { s.writeBytes(bytes) }
                    if (written != bytes.size) {
                        connectionLost()
                        break
                    }
                }
            }
        update("connected", key = presented)
        view.clear()
        val keepAliveMs = host.keepAliveSeconds.coerceAtLeast(10) * 1000L
        readJobs[id] =
            scope.launch(Dispatchers.IO) {
                var nextKeepAlive = System.currentTimeMillis() + keepAliveMs
                while (isActive) {
                    val data = sessionLock.withLock { s.read(0) }
                    if (data.isNotEmpty()) {
                        withContext(Dispatchers.Main) { view.feed(data) }
                    } else {
                        if (s.readFailed) {
                            connectionLost()
                            break
                        }
                        if (sessionLock.withLock { s.isEof() }) {
                            update("closed", error = "Remote session ended.")
                            writeQueues[id]?.close()
                            break
                        }
                        val now = System.currentTimeMillis()
                        if (now >= nextKeepAlive) {
                            nextKeepAlive = now + keepAliveMs
                            // Keeps unacknowledged traffic flowing so a silently dead
                            // link fails inside the socket timeout instead of idling.
                            if (!sessionLock.withLock { s.keepalive() }) {
                                connectionLost()
                                break
                            }
                        }
                        delay(12)
                    }
                }
            }
    }
}
