package com.dlawregiets.baassh.feature.terminal

import com.dlawregiets.baassh.core.model.SshKeySummary
import java.nio.ByteBuffer
import java.util.Base64

internal data class AgentSignRequest(
    val keyBlob: ByteArray,
    val data: ByteArray,
    val flags: Int,
)

internal object SshAgentProtocol {
    const val MAX_AGENT_MESSAGE = 256 * 1024
    const val MAX_SIGN_DATA = 32 * 1024
    private const val FAILURE: Byte = 5
    private const val REQUEST_IDENTITIES: Byte = 11
    private const val IDENTITIES_ANSWER: Byte = 12
    private const val SIGN_REQUEST: Byte = 13
    private const val SIGN_RESPONSE: Byte = 14

    fun messageType(payload: ByteArray): Byte = payload.firstOrNull() ?: FAILURE

    fun identitiesMessage(keys: List<SshKeySummary>): ByteArray {
        val entries = keys.mapNotNull { key -> blob(key)?.let { it to key.name.toByteArray(Charsets.UTF_8) } }
        val size = 5 + entries.sumOf { 8 + it.first.size + it.second.size }
        val body = ByteBuffer.allocate(size)
        body.put(IDENTITIES_ANSWER)
        body.putInt(entries.size)
        entries.forEach { (blob, name) ->
            body.putInt(blob.size)
            body.put(blob)
            body.putInt(name.size)
            body.put(name)
        }
        return body.array()
    }

    fun frameLength(prefix: ByteArray): Int? {
        if (prefix.size < 4) return null
        val length =
            ((prefix[0].toInt() and 0xff) shl 24) or
                ((prefix[1].toInt() and 0xff) shl 16) or
                ((prefix[2].toInt() and 0xff) shl 8) or
                (prefix[3].toInt() and 0xff)
        return if (length in 1..MAX_AGENT_MESSAGE) length else null
    }

    fun parseSignRequest(payload: ByteArray): AgentSignRequest? {
        if (payload.firstOrNull() != SIGN_REQUEST) return null
        val buffer = ByteBuffer.wrap(payload, 1, payload.size - 1)
        val key = buffer.string() ?: return null
        val data = buffer.string() ?: return null
        if (data.size > MAX_SIGN_DATA) return null
        if (buffer.remaining() < 4) return null
        return AgentSignRequest(key, data, buffer.int)
    }

    fun signatureMessage(signature: ByteArray): ByteArray =
        ByteBuffer.allocate(1 + 4 + signature.size).put(SIGN_RESPONSE).putInt(signature.size).put(signature).array()

    fun failureMessage(): ByteArray = byteArrayOf(FAILURE)

    fun frame(payload: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + payload.size).putInt(payload.size).put(payload).array()

    fun blob(key: SshKeySummary): ByteArray? = runCatching {
        val encoded = key.publicKeyOpenSsh.split(' ').getOrNull(1) ?: return null
        Base64.getDecoder().decode(encoded)
    }.getOrNull()

    private fun ByteBuffer.string(): ByteArray? {
        if (remaining() < 4) return null
        val length = int
        if (length < 0 || length > remaining()) return null
        val out = ByteArray(length)
        get(out)
        return out
    }

}
