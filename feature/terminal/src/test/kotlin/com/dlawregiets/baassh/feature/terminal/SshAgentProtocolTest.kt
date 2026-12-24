package com.dlawregiets.baassh.feature.terminal

import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.model.SshKeySummary
import java.nio.ByteBuffer
import java.time.Instant
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SshAgentProtocolTest {
    private val keys = listOf(
        key("id-1", "one", "AAAAC3NzaC1lZDI1NTE5AAAAIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"),
        key("id-2", "two", "AAAAC3NzaC1lZDI1NTE5AAAAIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="),
    )

    @Test
    fun identitiesResponseListsEveryKey() {
        val message = SshAgentProtocol.identitiesMessage(keys)
        val buffer = ByteBuffer.wrap(message)
        assertEquals(12, buffer.get().toInt())
        assertEquals(2, buffer.int)
        repeat(2) { index ->
            val blob = ByteArray(buffer.int).also { buffer.get(it) }
            val name = ByteArray(buffer.int).also { buffer.get(it) }
            assertEquals(if (index == 0) "one" else "two", String(name))
        }
    }

    @Test
    fun signRequestRoundTripsAndFrames() {
        val blob = SshAgentProtocol.blob(keys[0])!!
        val data = "data".toByteArray()
        val request = ByteBuffer.allocate(1 + 4 + blob.size + 4 + data.size + 4)
            .put(13)
            .putInt(blob.size).put(blob)
            .putInt(data.size).put(data)
            .putInt(2)
            .array()
        val parsed = SshAgentProtocol.parseSignRequest(request)!!
        assertArrayEquals(blob, parsed.keyBlob)
        assertArrayEquals(data, parsed.data)
        assertEquals(2, parsed.flags)

        val signature = ByteArray(8) { 1 }
        val message = SshAgentProtocol.signatureMessage(signature)
        assertEquals(14, message[0].toInt())
        val frame = SshAgentProtocol.frame(message)
        assertEquals(message.size, ByteBuffer.wrap(frame).int)
    }

    private fun key(id: String, name: String, blob: String) = SshKeySummary(
        id = id,
        name = name,
        algorithm = KeyAlgorithm.ED25519,
        publicKeyOpenSsh = "ssh-ed25519 $blob",
        fingerprintSha256 = "SHA256:test",
        requiresBiometric = true,
        usedByHostCount = 0,
        createdAt = Instant.EPOCH,
    )
    @Test
    fun frameLengthBounds() {
        assertNull(SshAgentProtocol.frameLength(byteArrayOf(0, 0, 0, 0)))
        assertEquals(262144, SshAgentProtocol.frameLength(byteArrayOf(0, 4, 0, 0)))
        assertNull(SshAgentProtocol.frameLength(byteArrayOf(0, 4, 0, 1)))
        assertNull(SshAgentProtocol.frameLength(byteArrayOf(1)))
    }

    @Test
    fun signRequestRejectsOversizedData() {
        val blob = SshAgentProtocol.blob(keys[0])!!
        fun request(dataSize: Int): ByteArray =
            ByteBuffer.allocate(1 + 4 + blob.size + 4 + dataSize + 4)
                .put(13)
                .putInt(blob.size).put(blob)
                .putInt(dataSize).put(ByteArray(dataSize))
                .putInt(2)
                .array()

        assertNull(SshAgentProtocol.parseSignRequest(request(SshAgentProtocol.MAX_SIGN_DATA + 1)))
        assertEquals(
            SshAgentProtocol.MAX_SIGN_DATA,
            SshAgentProtocol.parseSignRequest(request(SshAgentProtocol.MAX_SIGN_DATA))!!.data.size,
        )
    }

    @Test
    fun unknownMessageTypeGetsFailure() {
        assertEquals(99.toByte(), SshAgentProtocol.messageType(byteArrayOf(99)))
        assertEquals(5.toByte(), SshAgentProtocol.failureMessage().single())
        assertNull(SshAgentProtocol.parseSignRequest(byteArrayOf(99)))
    }

}
