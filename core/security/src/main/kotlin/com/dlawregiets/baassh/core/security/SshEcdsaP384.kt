package com.dlawregiets.baassh.core.security

import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.util.Base64

/**
 * SSH wire encodings for `ecdsa-sha2-nistp384` (RFC 5656).
 *
 * Pure JVM on purpose: the Keystore path hands us JCA objects and DER signatures, and
 * everything that turns them into SSH bytes lives here so it can be unit tested without a
 * device.
 */
object SshEcdsaP384 {
    const val NAME = "ecdsa-sha2-nistp384"
    const val CURVE = "nistp384"
    private const val COORDINATE_BYTES = 48

    /** `string name || string curve || string Q` (uncompressed point). */
    fun publicKeyBlob(key: ECPublicKey): ByteArray {
        require(key.params.order.bitLength() == 384) { "Only secp384r1 EC keys are supported" }
        val point = byteArrayOf(4) +
            fixedWidth(key.w.affineX.toByteArray()) +
            fixedWidth(key.w.affineY.toByteArray())
        return string(NAME.toByteArray(Charsets.US_ASCII)) +
            string(CURVE.toByteArray(Charsets.US_ASCII)) +
            string(point)
    }

    fun publicKeyOpenSsh(blob: ByteArray, comment: String = "baassh"): String =
        "$NAME ${Base64.getEncoder().encodeToString(blob)} $comment"

    fun fingerprintSha256(blob: ByteArray): String =
        "SHA256:" + Base64.getEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))

    /**
     * Converts the DER `SEQUENCE { INTEGER r, INTEGER s }` that JCA produces into the SSH
     * `ecdsa_signature_blob`: `mpint r || mpint s`. This is what libssh2's sign callback
     * returns; libssh2 wraps it as `string name || string blob` itself.
     */
    fun signatureBlobFromDer(der: ByteArray): ByteArray {
        var pos = 0
        fun byte(): Int {
            require(pos < der.size) { "Truncated ECDSA signature" }
            return der[pos++].toInt() and 0xff
        }
        fun length(): Int {
            val first = byte()
            if (first < 0x80) return first
            val count = first and 0x7f
            require(count in 1..2) { "Unsupported DER length" }
            var value = 0
            repeat(count) { value = (value shl 8) or byte() }
            return value
        }
        fun integer(): ByteArray {
            require(byte() == 0x02) { "Expected a DER integer" }
            val length = length()
            require(length > 0 && length <= der.size - pos) { "Bad DER integer length" }
            val value = der.copyOfRange(pos, pos + length)
            pos += length
            require(value[0].toInt() and 0x80 == 0) { "Negative ECDSA signature component" }
            return value
        }

        require(byte() == 0x30) { "ECDSA signature is not a DER sequence" }
        val sequenceLength = length()
        require(sequenceLength == der.size - pos) { "Bad DER sequence length" }
        val r = integer()
        val s = integer()
        require(pos == der.size) { "Trailing data after ECDSA signature" }
        return mpint(r) + mpint(s)
    }

    /** What an SSH agent returns for a sign request: `string name || string blob`. */
    fun agentSignature(signatureBlob: ByteArray): ByteArray =
        string(NAME.toByteArray(Charsets.US_ASCII)) + string(signatureBlob)

    /** SSH `mpint` of a non-negative big-endian magnitude. */
    internal fun mpint(magnitude: ByteArray): ByteArray {
        val stripped = magnitude.dropWhile { it == 0.toByte() }.toByteArray()
        val body = if (stripped.isNotEmpty() && stripped[0].toInt() and 0x80 != 0) {
            byteArrayOf(0) + stripped
        } else {
            stripped
        }
        return string(body)
    }

    private fun fixedWidth(value: ByteArray): ByteArray {
        val stripped = value.dropWhile { it == 0.toByte() }.toByteArray()
        require(stripped.size <= COORDINATE_BYTES) { "EC coordinate too large for P-384" }
        return ByteArray(COORDINATE_BYTES - stripped.size) + stripped
    }

    internal fun string(value: ByteArray): ByteArray = byteArrayOf(
        (value.size ushr 24).toByte(),
        (value.size ushr 16).toByte(),
        (value.size ushr 8).toByte(),
        value.size.toByte(),
    ) + value
}
