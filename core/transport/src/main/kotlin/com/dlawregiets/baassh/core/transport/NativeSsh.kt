package com.dlawregiets.baassh.core.transport

import java.nio.charset.StandardCharsets

/**
 * Signs SSH userauth data on behalf of a key the process never holds (the Android Keystore).
 * Returns the SSH signature blob, or null if signing failed. Called from native code on the
 * thread that runs [SshSession.authPublicKeySigner], so it may block briefly but must not
 * wait for UI: authorize the operation before authenticating.
 */
fun interface SshSigner {
    fun sign(data: ByteArray): ByteArray?
}

internal object NativeSsh {
    fun interface AgentChannelCallback {
        fun onAgentChannel(channel: Long)
    }

    init {
        System.loadLibrary("baassh-core")
    }

    external fun create(): Long
    external fun connect(handle: Long, host: String, port: Int, keepAliveSeconds: Int): Int
    external fun hostKey(handle: Long): String?
    external fun negotiatedMethods(handle: Long): String?
    external fun supportedKex(handle: Long): String?
    external fun algorithmPrefs(): String?
    external fun authPassword(handle: Long, user: String, password: ByteArray): Int
    external fun authPublicKey(handle: Long, user: String, privateKey: ByteArray, passphrase: String?): Int
    external fun authPublicKeySigner(handle: Long, user: String, publicKey: ByteArray, signer: SshSigner): Int
    external fun openShell(
        handle: Long,
        cols: Int,
        rows: Int,
        pxWidth: Int,
        pxHeight: Int,
        forwardAgent: Boolean,
    ): Int
    external fun read(handle: Long, out: ByteArray, timeoutMs: Int): Int
    external fun write(handle: Long, data: ByteArray): Int
    external fun isEof(handle: Long): Boolean
    external fun keepalive(handle: Long): Int
    external fun setAgentCallback(handle: Long, callback: AgentChannelCallback?): Int
    external fun agentRead(handle: Long, channel: Long, out: ByteArray, timeoutMs: Int): Int
    external fun agentEof(handle: Long, channel: Long): Boolean
    external fun agentWrite(handle: Long, channel: Long, data: ByteArray): Int
    external fun agentClose(handle: Long, channel: Long)
    external fun resize(handle: Long, cols: Int, rows: Int, pxWidth: Int, pxHeight: Int): Int
    external fun close(handle: Long)
}

/**
 * Minimal blocking P1 SSH session used by the native smoke test.
 * The production event-loop transport arrives in P3.
 */
class SshSession : AutoCloseable {
    private var handle: Long = NativeSsh.create()
    var hostKey: String? = null
        private set

    var onAgentChannel: ((Long) -> Unit)? = null

    private val agentCallback = NativeSsh.AgentChannelCallback { channel ->
        onAgentChannel?.invoke(channel)
    }

    val isValid: Boolean get() = handle != 0L

    /** Latched once the transport reports a read error: the session is dead. */
    @Volatile
    var readFailed: Boolean = false
        private set

    fun connect(host: String, port: Int = 22, keepAliveSeconds: Int = 30): Boolean {
        if (handle == 0L) return false
        if (NativeSsh.connect(handle, host, port, keepAliveSeconds) < 0) return false
        hostKey = NativeSsh.hostKey(handle)
        return true
    }

    fun authPassword(user: String, password: String): Boolean =
        authPassword(user, password.toByteArray(StandardCharsets.UTF_8))

    fun authPassword(user: String, password: ByteArray): Boolean {
        if (handle == 0L) return false
        return NativeSsh.authPassword(handle, user, password) == 0
    }

    fun authPublicKey(user: String, privateKey: ByteArray, passphrase: String? = null): Boolean {
        if (handle == 0L) return false
        return NativeSsh.authPublicKey(handle, user, privateKey, passphrase) == 0
    }

    /**
     * Public-key auth without a private key in this process: [publicKeyBlob] is the SSH
     * wire-format public key and [signer] produces the signature when the server asks.
     */
    fun authPublicKeySigner(user: String, publicKeyBlob: ByteArray, signer: SshSigner): Boolean {
        if (handle == 0L) return false
        return NativeSsh.authPublicKeySigner(handle, user, publicKeyBlob, signer) == 0
    }

    fun openShell(
        cols: Int = 80,
        rows: Int = 24,
        pxWidth: Int = 0,
        pxHeight: Int = 0,
        forwardAgent: Boolean = false,
    ): Boolean {
        if (handle == 0L) return false
        if (forwardAgent) {
            NativeSsh.setAgentCallback(handle, agentCallback)
        }
        return NativeSsh.openShell(handle, cols, rows, pxWidth, pxHeight, forwardAgent) == 0
    }

    fun read(timeoutMs: Int = 1000, capacity: Int = 8192): ByteArray {
        if (handle == 0L) return ByteArray(0)
        val buffer = ByteArray(capacity)
        val n = NativeSsh.read(handle, buffer, timeoutMs)
        if (n < 0) readFailed = true
        return if (n > 0) buffer.copyOf(n) else ByteArray(0)
    }

    /** Sends one SSH keepalive; false means the transport is gone. */
    fun keepalive(): Boolean = handle != 0L && NativeSsh.keepalive(handle) == 0

    fun agentRead(channel: Long, out: ByteArray, timeoutMs: Int): Int {
        if (handle == 0L) return -1
        return NativeSsh.agentRead(handle, channel, out, timeoutMs)
    }

    fun agentEof(channel: Long): Boolean {
        if (handle == 0L) return true
        return NativeSsh.agentEof(handle, channel)
    }

    fun agentWrite(channel: Long, data: ByteArray): Int {
        if (handle == 0L) return -1
        return NativeSsh.agentWrite(handle, channel, data)
    }

    fun agentClose(channel: Long) {
        if (handle != 0L) NativeSsh.agentClose(handle, channel)
    }

    fun isEof(): Boolean {
        if (handle == 0L) return true
        return NativeSsh.isEof(handle)
    }

    fun write(text: String): Int = writeBytes(text.toByteArray(StandardCharsets.UTF_8))

    fun writeBytes(bytes: ByteArray): Int {
        if (handle == 0L) return -1
        return NativeSsh.write(handle, bytes)
    }

    fun resize(cols: Int, rows: Int, pxWidth: Int = 0, pxHeight: Int = 0): Boolean {
        if (handle == 0L) return false
        return NativeSsh.resize(handle, cols, rows, pxWidth, pxHeight) == 0
    }

    fun negotiatedMethods(): String? = if (handle == 0L) null else NativeSsh.negotiatedMethods(handle)

    fun supportedKex(): String? = if (handle == 0L) null else NativeSsh.supportedKex(handle)

    override fun close() {
        if (handle != 0L) {
            NativeSsh.close(handle)
            handle = 0L
        }
    }

    companion object {
        fun algorithmPrefs(): String? = NativeSsh.algorithmPrefs()
    }
}
