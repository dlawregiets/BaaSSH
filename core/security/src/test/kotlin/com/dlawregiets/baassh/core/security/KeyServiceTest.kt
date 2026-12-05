package com.dlawregiets.baassh.core.security

import com.dlawregiets.baassh.core.model.KeyAlgorithm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyServiceTest {
    private val service = KeyService()

    @Test
    fun importsUnencryptedOpenSshKey() {
        val pem = checkNotNull(javaClass.classLoader?.getResourceAsStream("test_client_ed25519"))
            .use { it.readBytes() }
        val imported = service.importPem(pem)
        assertTrue(imported.publicKeyOpenSsh.startsWith("ssh-ed25519 "))
        assertTrue(imported.fingerprintSha256.startsWith("SHA256:"))
    }

    @Test
    fun importsPassphraseProtectedOpenSshKey() {
        val pem = checkNotNull(javaClass.classLoader?.getResourceAsStream("test_client_passphrase_ed25519"))
            .use { it.readBytes() }
        val imported = service.importPem(pem, "testpass".toCharArray())
        assertTrue(imported.publicKeyOpenSsh.startsWith("ssh-ed25519 "))
    }



    @Test
    fun signsAgentDataWithEd25519AndRsaAlgorithms() {
        val ed = service.importPem(fixture("test_client_ed25519"))
        val edSig = service.sign(ed.privateKeyPem, null, "payload".toByteArray(), 0)!!
        assertEquals("ssh-ed25519", readSshString(edSig, 0))

        val rsa = service.importPem(fixture("test_client_rsa"))
        val rsaSig = service.sign(rsa.privateKeyPem, null, "payload".toByteArray(), 2)!!
        assertEquals("rsa-sha2-256", readSshString(rsaSig, 0))
        assertTrue(rsaSig.size > 100)
    }

    @Test
    fun stillImportsRsaKeys() {
        val imported = service.importPem(fixture("test_client_rsa"))
        assertEquals(KeyAlgorithm.RSA_4096, imported.algorithm)
        assertTrue(imported.publicKeyOpenSsh.startsWith("ssh-rsa "))
    }

    private fun fixture(name: String): ByteArray =
        checkNotNull(javaClass.classLoader?.getResourceAsStream(name)).use { it.readBytes() }

    @Test
    fun generatesP384KeyWithNistp384WireFormat() {
        val generated = service.generate()
        assertTrue(generated.publicKeyOpenSsh.startsWith("ecdsa-sha2-nistp384 "))
        assertTrue(generated.fingerprintSha256.startsWith("SHA256:"))
        assertTrue(generated.privateKeyPem.toString(Charsets.US_ASCII).contains("BEGIN PRIVATE KEY"))

        val wire = java.util.Base64.getDecoder().decode(generated.publicKeyOpenSsh.split(' ')[1])
        assertEquals("ecdsa-sha2-nistp384", readSshString(wire, 0))
        val curveOffset = 4 + "ecdsa-sha2-nistp384".length
        assertEquals("nistp384", readSshString(wire, curveOffset))
        val pointOffset = curveOffset + 4 + "nistp384".length
        val pointLength = ((wire[pointOffset].toInt() and 0xff) shl 24) or
            ((wire[pointOffset + 1].toInt() and 0xff) shl 16) or
            ((wire[pointOffset + 2].toInt() and 0xff) shl 8) or
            (wire[pointOffset + 3].toInt() and 0xff)
        assertEquals(97, pointLength)
        assertEquals(4.toByte(), wire[pointOffset + 4])
        assertEquals(pointOffset + 4 + 97, wire.size)
    }

    @Test
    fun importsOpenSshP384Key() {
        val pem = checkNotNull(javaClass.classLoader?.getResourceAsStream("test_client_ecdsa384"))
            .use { it.readBytes() }
        val imported = service.importPem(pem)
        assertEquals(KeyAlgorithm.ECDSA_P384, imported.algorithm)
        assertTrue(imported.publicKeyOpenSsh.startsWith("ecdsa-sha2-nistp384 "))
    }

    @Test
    fun importsSec1P384KeyWithEmbeddedPublicKey() {
        val imported = service.importPem(fixture("test_client_ecdsa384_sec1"))
        assertEquals(KeyAlgorithm.ECDSA_P384, imported.algorithm)
        assertTrue(imported.publicKeyOpenSsh.startsWith("ecdsa-sha2-nistp384 "))
    }

    @Test
    fun importsSec1P384KeyWithoutPublicKey() {
        val imported = service.importPem(fixture("test_client_ecdsa384_sec1_nopub"))
        assertEquals(KeyAlgorithm.ECDSA_P384, imported.algorithm)
        assertTrue(imported.publicKeyOpenSsh.startsWith("ecdsa-sha2-nistp384 "))
    }

    @Test
    fun importsOwnGeneratedP384Pem() {
        val generated = service.generate()
        val imported = service.importPem(generated.privateKeyPem)
        assertEquals(KeyAlgorithm.ECDSA_P384, imported.algorithm)
        assertEquals(generated.fingerprintSha256, imported.fingerprintSha256)
    }

    @Test
    fun rejectsNonP384Curves() {
        val pem = checkNotNull(javaClass.classLoader?.getResourceAsStream("test_client_ecdsa256"))
            .use { it.readBytes() }
        val thrown = assertThrows(SecretException::class.java) { service.importPem(pem) }
        assertEquals("Only secp384r1 EC keys are supported", thrown.message)
    }

    @Test
    fun generatedKeysNeedNoPassphrase() {
        // A generated key holds one secret: the Keystore unlock. A second secret
        // would mean a second biometric prompt for every connection.
        val generated = service.generate()
        assertFalse(
            generated.privateKeyPem.toString(Charsets.US_ASCII).contains("ENCRYPTED"),
        )
        assertEquals(
            generated.fingerprintSha256,
            service.importPem(generated.privateKeyPem).fingerprintSha256,
        )
    }

    @Test
    fun signsAgentDataWithP384AndNestsTheCurveName() {
        val key = service.generate()
        val blob = service.sign(key.privateKeyPem, null, "payload".toByteArray(), 0)!!
        assertEquals("ecdsa-sha2-nistp384", readSshString(blob, 0))

        val inner = readSshBytes(blob, 4 + "ecdsa-sha2-nistp384".length)
        assertEquals("ecdsa-sha2-nistp384", readSshString(inner, 0))
        assertTrue("blob too short: ${blob.size}", blob.size > 90)

        // The r/s inside the blob must verify over SHA-384(payload) with the key's own public point.
        val curveOffset = 4 + "ecdsa-sha2-nistp384".length
        val (r, afterR) = readSshInteger(inner, curveOffset)
        val (s, _) = readSshInteger(inner, afterR)
        val wire = java.util.Base64.getDecoder().decode(key.publicKeyOpenSsh.split(' ')[1])
        val pointOffset = 4 + 19 + 4 + 8 + 4
        val point = wire.copyOfRange(pointOffset, wire.size)
        val x9 = org.bouncycastle.asn1.x9.ECNamedCurveTable.getByName("secp384r1")
        val domain = org.bouncycastle.crypto.params.ECDomainParameters(x9.curve, x9.g, x9.n, x9.h)
        val verifier = org.bouncycastle.crypto.signers.ECDSASigner()
        verifier.init(false, org.bouncycastle.crypto.params.ECPublicKeyParameters(x9.curve.decodePoint(point), domain))
        val hash = org.bouncycastle.crypto.digests.SHA384Digest().let { d ->
            d.update("payload".toByteArray(), 0, 7)
            ByteArray(d.digestSize).also { d.doFinal(it, 0) }
        }
        assertTrue("signature does not verify", verifier.verifySignature(hash, r, s))
    }

    private fun readSshInteger(data: ByteArray, offset: Int): Pair<java.math.BigInteger, Int> {
        val length = ((data[offset].toInt() and 0xff) shl 24) or
            ((data[offset + 1].toInt() and 0xff) shl 16) or
            ((data[offset + 2].toInt() and 0xff) shl 8) or
            (data[offset + 3].toInt() and 0xff)
        return java.math.BigInteger(data.copyOfRange(offset + 4, offset + 4 + length)) to
            (offset + 4 + length)
    }

    private fun readSshBytes(data: ByteArray, offset: Int): ByteArray {
        val length = ((data[offset].toInt() and 0xff) shl 24) or
            ((data[offset + 1].toInt() and 0xff) shl 16) or
            ((data[offset + 2].toInt() and 0xff) shl 8) or
            (data[offset + 3].toInt() and 0xff)
        return data.copyOfRange(offset + 4, offset + 4 + length)
    }

    private fun readSshString(data: ByteArray, offset: Int): String {
        val length = ((data[offset].toInt() and 0xff) shl 24) or
            ((data[offset + 1].toInt() and 0xff) shl 16) or
            ((data[offset + 2].toInt() and 0xff) shl 8) or
            (data[offset + 3].toInt() and 0xff)
        return String(data, offset + 4, length, Charsets.US_ASCII)
    }

}
