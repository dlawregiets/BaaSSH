package com.dlawregiets.baassh.core.security

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SshEcdsaP384Test {
    private val random = SecureRandom()

    private fun p384() = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp384r1"), random)
    }.generateKeyPair()

    @Test
    fun convertedSignaturesVerifyAndCarryNoNestedAlgorithmName() {
        val pair = p384()
        // Many rounds so both short components and components with the high bit set occur.
        repeat(300) {
            val payload = ByteArray(1 + random.nextInt(200)).also(random::nextBytes)
            val der = Signature.getInstance("SHA384withECDSA").run {
                initSign(pair.private)
                update(payload)
                sign()
            }
            val blob = SshEcdsaP384.signatureBlobFromDer(der)

            val (r, afterR) = readMpint(blob, 0)
            val (s, afterS) = readMpint(blob, afterR)
            assertEquals("blob must be exactly mpint r || mpint s", blob.size, afterS)

            val rebuilt = derSequence(derInteger(r) + derInteger(s))
            val verified = Signature.getInstance("SHA384withECDSA").run {
                initVerify(pair.public)
                update(payload)
                verify(rebuilt)
            }
            assertTrue("signature does not verify after conversion", verified)
        }
    }

    @Test
    fun agentSignatureWrapsTheBlobExactlyOnce() {
        val pair = p384()
        val der = Signature.getInstance("SHA384withECDSA").run {
            initSign(pair.private)
            update("payload".toByteArray())
            sign()
        }
        val blob = SshEcdsaP384.signatureBlobFromDer(der)
        val agent = SshEcdsaP384.agentSignature(blob)

        val name = readString(agent, 0)
        assertEquals("ecdsa-sha2-nistp384", name)
        val inner = readBytes(agent, 4 + name.length)
        assertArrayEquals(blob, inner)
        assertEquals(4 + name.length + 4 + inner.size, agent.size)
        // The inner blob starts with r, not with a repeated algorithm name.
        val (_, afterR) = readMpint(inner, 0)
        val (_, afterS) = readMpint(inner, afterR)
        assertEquals(inner.size, afterS)
    }

    @Test
    fun publicKeyBlobIsWellFormed() {
        val key = p384().public as ECPublicKey
        val blob = SshEcdsaP384.publicKeyBlob(key)

        val name = readString(blob, 0)
        assertEquals("ecdsa-sha2-nistp384", name)
        val curveOffset = 4 + name.length
        val curve = readString(blob, curveOffset)
        assertEquals("nistp384", curve)
        val point = readBytes(blob, curveOffset + 4 + curve.length)
        assertEquals(97, point.size)
        assertEquals(4, point[0].toInt())
        assertEquals(key.w.affineX, BigInteger(1, point.copyOfRange(1, 49)))
        assertEquals(key.w.affineY, BigInteger(1, point.copyOfRange(49, 97)))

        assertTrue(SshEcdsaP384.publicKeyOpenSsh(blob).startsWith("ecdsa-sha2-nistp384 AAAA"))
        assertTrue(SshEcdsaP384.fingerprintSha256(blob).startsWith("SHA256:"))
    }

    @Test
    fun mpintEncodingFollowsRfc4251() {
        assertArrayEquals(byteArrayOf(0, 0, 0, 0), SshEcdsaP384.mpint(byteArrayOf()))
        assertArrayEquals(byteArrayOf(0, 0, 0, 0), SshEcdsaP384.mpint(byteArrayOf(0, 0)))
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x7f), SshEcdsaP384.mpint(byteArrayOf(0, 0x7f)))
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 2, 0, 0x80.toByte()),
            SshEcdsaP384.mpint(byteArrayOf(0x80.toByte())),
        )
        // A DER integer already carrying its sign-padding byte must not gain a second one.
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 2, 0, 0x80.toByte()),
            SshEcdsaP384.mpint(byteArrayOf(0, 0x80.toByte())),
        )
    }

    @Test
    fun rejectsMalformedDerSignatures() {
        val good = derSequence(derInteger(BigInteger.valueOf(5)) + derInteger(BigInteger.valueOf(7)))
        SshEcdsaP384.signatureBlobFromDer(good)

        assertThrows(IllegalArgumentException::class.java) {
            SshEcdsaP384.signatureBlobFromDer(good.copyOf(good.size - 1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SshEcdsaP384.signatureBlobFromDer(good + byteArrayOf(0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SshEcdsaP384.signatureBlobFromDer(byteArrayOf())
        }
        val wrongTag = good.copyOf().also { it[0] = 0x31 }
        assertThrows(IllegalArgumentException::class.java) {
            SshEcdsaP384.signatureBlobFromDer(wrongTag)
        }
        val negative = derSequence(byteArrayOf(0x02, 1, 0x80.toByte()) + derInteger(BigInteger.ONE))
        assertThrows(IllegalArgumentException::class.java) {
            SshEcdsaP384.signatureBlobFromDer(negative)
        }
        val trailingInside = derSequence(
            derInteger(BigInteger.ONE) + derInteger(BigInteger.TWO) + byteArrayOf(0x05, 0),
        )
        assertThrows(IllegalArgumentException::class.java) {
            SshEcdsaP384.signatureBlobFromDer(trailingInside)
        }
    }

    private fun derInteger(value: BigInteger): ByteArray {
        val body = value.toByteArray()
        return byteArrayOf(0x02, body.size.toByte()) + body
    }

    private fun derSequence(body: ByteArray): ByteArray {
        require(body.size < 128)
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    private fun readLength(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xff) shl 24) or
            ((data[offset + 1].toInt() and 0xff) shl 16) or
            ((data[offset + 2].toInt() and 0xff) shl 8) or
            (data[offset + 3].toInt() and 0xff)

    private fun readBytes(data: ByteArray, offset: Int): ByteArray {
        val length = readLength(data, offset)
        return data.copyOfRange(offset + 4, offset + 4 + length)
    }

    private fun readString(data: ByteArray, offset: Int): String =
        String(readBytes(data, offset), Charsets.US_ASCII)

    /** Reads an mpint and checks it is minimally encoded and non-negative. */
    private fun readMpint(data: ByteArray, offset: Int): Pair<BigInteger, Int> {
        val body = readBytes(data, offset)
        assertTrue("mpint must not be empty here", body.isNotEmpty())
        assertTrue("mpint must be non-negative", body[0].toInt() and 0x80 == 0)
        if (body.size > 1 && body[0].toInt() == 0) {
            assertTrue("mpint has a redundant leading zero", body[1].toInt() and 0x80 != 0)
        }
        return BigInteger(body) to (offset + 4 + body.size)
    }
}
