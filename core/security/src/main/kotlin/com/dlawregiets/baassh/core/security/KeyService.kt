package com.dlawregiets.baassh.core.security

import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.model.KeyMaterial
import org.bouncycastle.crypto.params.AsymmetricKeyParameter
import org.bouncycastle.crypto.digests.SHA1Digest
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.digests.SHA384Digest
import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.RSAPrivateCrtKeyParameters
import org.bouncycastle.crypto.signers.ECDSASigner
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.crypto.signers.HMacDSAKCalculator
import org.bouncycastle.crypto.signers.RSADigestSigner
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.crypto.util.PrivateKeyInfoFactory
import org.bouncycastle.crypto.util.SubjectPublicKeyInfoFactory
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.PEMEncryptedKeyPair
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8EncryptorBuilder
import org.bouncycastle.openssl.jcajce.JcePEMDecryptorProviderBuilder
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8DecryptorProviderBuilder
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfoBuilder
import java.io.StringReader
import java.io.StringWriter
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Security
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import java.util.Base64

class PassphraseRequiredException : SecretException("This key needs a passphrase")

private const val ECDSA_NAME = "ecdsa-sha2-nistp384"
private const val ECDSA_CURVE = "nistp384"
private const val UNSUPPORTED_CURVE = "Only secp384r1 EC keys are supported"

class KeyService {
    init {
        if (Security.getProvider("BC") == null) Security.addProvider(BouncyCastleProvider())
    }

    private val random = SecureRandom()

    fun generate(algorithm: KeyAlgorithm, passphrase: CharArray? = null): KeyMaterial = when (algorithm) {
        KeyAlgorithm.ED25519 -> generateEd25519(passphrase)
        KeyAlgorithm.RSA_4096 -> generateRsa(passphrase)
        KeyAlgorithm.ECDSA_P384 -> generateEcdsa(passphrase)
    }

    fun importPem(pem: ByteArray, passphrase: CharArray? = null): KeyMaterial {
        val text = pem.toString(Charsets.UTF_8)
        if (text.contains("BEGIN OPENSSH PRIVATE KEY")) return importOpenSsh(pem, passphrase)
        val keyPair = parseKeyPair(pem, passphrase)
        val algorithm = when (keyPair.public) {
            is java.security.interfaces.RSAPublicKey -> KeyAlgorithm.RSA_4096
            is ECPublicKey -> KeyAlgorithm.ECDSA_P384
            else -> KeyAlgorithm.ED25519
        }
        return material(algorithm, keyPair)
    }

    private fun parseKeyPair(pem: ByteArray, passphrase: CharArray?): KeyPair {
        val text = pem.toString(Charsets.UTF_8)
        val parser = PEMParser(StringReader(text))
        val converter = JcaPEMKeyConverter()
        val obj = parser.use { it.readObject() }
            ?: throw SecretException("No key found in file")
        return when (obj) {
            is PEMKeyPair -> if (obj.publicKeyInfo == null) {
                deriveKeyPair(obj.privateKeyInfo, converter.getPrivateKey(obj.privateKeyInfo))
            } else {
                converter.getKeyPair(obj)
            }
            is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> {
                val private = converter.getPrivateKey(obj)
                deriveKeyPair(obj, private)
            }
            is PKCS8EncryptedPrivateKeyInfo -> {
                val pass = passphrase ?: throw PassphraseRequiredException()
                val decryptor = JceOpenSSLPKCS8DecryptorProviderBuilder()
                    .setProvider("BC")
                    .build(pass)
                val info = obj.decryptPrivateKeyInfo(decryptor)
                deriveKeyPair(info, converter.getPrivateKey(info))
            }
            is PEMEncryptedKeyPair -> {
                val pass = passphrase ?: throw PassphraseRequiredException()
                val decryptor = JcePEMDecryptorProviderBuilder().setProvider("BC").build(pass)
                converter.getKeyPair(obj.decryptKeyPair(decryptor))
            }
            else -> throw SecretException("Unsupported PEM object: ${obj.javaClass.simpleName}")
        }
    }

    /** Signs agent-forwarding data; returns an SSH agent signature blob. */
    fun sign(pem: ByteArray, passphrase: CharArray?, data: ByteArray, rsaSha2Flags: Int): ByteArray? {
        val parameter = parsePrivateParameter(pem, passphrase)
        val (algorithm, signature) = when (parameter) {
            is Ed25519PrivateKeyParameters -> {
                val signer = Ed25519Signer()
                signer.init(true, parameter)
                signer.update(data, 0, data.size)
                "ssh-ed25519" to signer.generateSignature()
            }
            is RSAPrivateCrtKeyParameters -> {
                val (name, digest) = when {
                    rsaSha2Flags and 2 != 0 -> "rsa-sha2-256" to SHA256Digest()
                    rsaSha2Flags and 4 != 0 -> "rsa-sha2-512" to SHA512Digest()
                    else -> "ssh-rsa" to SHA1Digest()
                }
                val signer = RSADigestSigner(digest)
                signer.init(true, parameter)
                signer.update(data, 0, data.size)
                name to signer.generateSignature()
            }
            is ECPrivateKeyParameters -> {
                // BC 1.8x takes the digest, not the message; SSH signs SHA-384 over the agent data.
                val digest = SHA384Digest()
                digest.update(data, 0, data.size)
                val hash = ByteArray(digest.digestSize)
                digest.doFinal(hash, 0)
                val signer = ECDSASigner(HMacDSAKCalculator(SHA384Digest()))
                signer.init(true, parameter)
                val signature = signer.generateSignature(hash)
                ECDSA_NAME to (
                    writeString(ECDSA_NAME) +
                        mpint(signature[0].toByteArray()) +
                        mpint(signature[1].toByteArray())
                    )
            }
            else -> return null
        }
        return sshString(algorithm.toByteArray(Charsets.US_ASCII)) + sshString(signature)
    }

    private fun parsePrivateParameter(pem: ByteArray, passphrase: CharArray?): AsymmetricKeyParameter {
        val text = pem.toString(Charsets.UTF_8)
        if (text.contains("BEGIN OPENSSH PRIVATE KEY")) {
            val body = text.substringAfter("-----BEGIN OPENSSH PRIVATE KEY-----")
                .substringBefore("-----END OPENSSH PRIVATE KEY-----")
                .filterNot { it.isWhitespace() }
            val bytes = Base64.getDecoder().decode(body)
            if (passphrase == null && isEncryptedOpenSsh(bytes)) throw PassphraseRequiredException()
            return if (passphrase == null) {
                OpenSSHPrivateKeyUtil.parsePrivateKeyBlob(bytes)
            } else {
                OpenSSHPrivateKeyUtil.parsePrivateKeyBlob(bytes, passphrase.concatToString().toByteArray())
            }
        }
        val parser = PEMParser(StringReader(text))
        val info = parser.use {
            when (val obj = it.readObject()) {
                is PEMKeyPair -> obj.privateKeyInfo
                is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> obj
                is PKCS8EncryptedPrivateKeyInfo -> {
                    val pass = passphrase ?: throw PassphraseRequiredException()
                    obj.decryptPrivateKeyInfo(
                        JceOpenSSLPKCS8DecryptorProviderBuilder().setProvider("BC").build(pass),
                    )
                }
                is PEMEncryptedKeyPair -> {
                    val pass = passphrase ?: throw PassphraseRequiredException()
                    obj.decryptKeyPair(
                        JcePEMDecryptorProviderBuilder().setProvider("BC").build(pass),
                    ).privateKeyInfo
                }
                else -> throw SecretException("Unsupported PEM object: ${obj?.javaClass?.name}")
            }
        }
        return PrivateKeyFactory.createKey(info)
    }

    private fun deriveKeyPair(info: org.bouncycastle.asn1.pkcs.PrivateKeyInfo, private: java.security.PrivateKey): KeyPair {
        val parameter = PrivateKeyFactory.createKey(info)
        val public = when (parameter) {
            is Ed25519PrivateKeyParameters -> {
                val params = parameter.generatePublicKey()
                java.security.KeyFactory.getInstance("Ed25519", "BC")
                    .generatePublic(java.security.spec.X509EncodedKeySpec(
                        SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(params).getEncoded(),
                    ))
            }
            is RSAPrivateCrtKeyParameters -> {
                java.security.KeyFactory.getInstance("RSA", "BC").generatePublic(
                    java.security.spec.RSAPublicKeySpec(parameter.modulus, parameter.publicExponent),
                )
            }
            is ECPrivateKeyParameters -> {
                if (parameter.parameters.curve.fieldSize != 384) throw SecretException(UNSUPPORTED_CURVE)
                val q = parameter.parameters.g.multiply(parameter.d).normalize()
                val curve = java.security.AlgorithmParameters.getInstance("EC").apply {
                    init(java.security.spec.ECGenParameterSpec("secp384r1"))
                }.getParameterSpec(java.security.spec.ECParameterSpec::class.java)
                java.security.KeyFactory.getInstance("EC", "BC").generatePublic(
                    java.security.spec.ECPublicKeySpec(
                        java.security.spec.ECPoint(q.affineXCoord.toBigInteger(), q.affineYCoord.toBigInteger()),
                        curve,
                    ),
                )
            }
            else -> throw SecretException("Unsupported private key type")
        }
        return KeyPair(public, private)
    }

    private fun generateEd25519(passphrase: CharArray?): KeyMaterial {
        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(random))
        val pair = generator.generateKeyPair()
        val public = pair.public as Ed25519PublicKeyParameters
        val private = pair.private as Ed25519PrivateKeyParameters
        val wire = OpenSSHPublicKeyUtil.encodePublicKey(public)
        val publicKey = "ssh-ed25519 " + Base64.getEncoder().encodeToString(wire) + " baassh"
        val privateInfo = PrivateKeyInfoFactory.createPrivateKeyInfo(private)
        val pem = toPem(privateInfo, passphrase)
        return KeyMaterial(
            algorithm = KeyAlgorithm.ED25519,
            publicKeyOpenSsh = publicKey,
            fingerprintSha256 = fingerprint(wire),
            privateKeyPem = pem,
        )
    }

    private fun generateRsa(passphrase: CharArray?): KeyMaterial {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(RSAKeyGenParameterSpec(4096, RSAKeyGenParameterSpec.F4), random)
        val pair = generator.generateKeyPair()
        return material(KeyAlgorithm.RSA_4096, pair, passphrase)
    }

    private fun generateEcdsa(passphrase: CharArray?): KeyMaterial {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(java.security.spec.ECGenParameterSpec("secp384r1"), random)
        return material(KeyAlgorithm.ECDSA_P384, generator.generateKeyPair(), passphrase)
    }

    private fun material(algorithm: KeyAlgorithm, pair: KeyPair, passphrase: CharArray? = null): KeyMaterial {
        val public = pair.public
        if (public is ECPublicKey && public.params.order.bitLength() != 384) throw SecretException(UNSUPPORTED_CURVE)
        val wire = when (public) {
            is RSAPublicKey -> {
                writeString("ssh-rsa") +
                    mpint(public.publicExponent.toByteArray()) +
                    mpint(public.modulus.toByteArray())
            }
            is ECPublicKey -> {
                writeString(ECDSA_NAME) + writeString(ECDSA_CURVE) +
                    sshString(ecPointWire(public.w.affineX, public.w.affineY))
            }
            else -> {
                val params = org.bouncycastle.crypto.util.PublicKeyFactory.createKey(public.encoded)
                    as Ed25519PublicKeyParameters
                OpenSSHPublicKeyUtil.encodePublicKey(params)
            }
        }
        val publicKey = "${prefixFor(algorithm)} " + Base64.getEncoder().encodeToString(wire) + " baassh"
        val pem = toPem(
            org.bouncycastle.asn1.pkcs.PrivateKeyInfo.getInstance(pair.private.encoded),
            passphrase,
        )
        return KeyMaterial(
            algorithm = algorithm,
            publicKeyOpenSsh = publicKey,
            fingerprintSha256 = fingerprint(wire),
            privateKeyPem = pem,
        )
    }


    private fun importOpenSsh(pem: ByteArray, passphrase: CharArray?): KeyMaterial {
        val text = pem.toString(Charsets.US_ASCII)
        val body = text.substringAfter("-----BEGIN OPENSSH PRIVATE KEY-----")
            .substringBefore("-----END OPENSSH PRIVATE KEY-----")
            .filterNot { it.isWhitespace() }
        val bytes = Base64.getDecoder().decode(body)
        if (passphrase == null && isEncryptedOpenSsh(bytes)) throw PassphraseRequiredException()
        val parameter = if (passphrase == null) {
            OpenSSHPrivateKeyUtil.parsePrivateKeyBlob(bytes)
        } else {
            OpenSSHPrivateKeyUtil.parsePrivateKeyBlob(bytes, passphrase.concatToString().toByteArray())
        }
        val (algorithm, wire) = when (parameter) {
            is Ed25519PrivateKeyParameters ->
                KeyAlgorithm.ED25519 to OpenSSHPublicKeyUtil.encodePublicKey(parameter.generatePublicKey())
            is RSAPrivateCrtKeyParameters ->
                KeyAlgorithm.RSA_4096 to OpenSSHPublicKeyUtil.encodePublicKey(parameter)
            is ECPrivateKeyParameters -> {
                if (parameter.parameters.curve.fieldSize != 384) throw SecretException(UNSUPPORTED_CURVE)
                val q = parameter.parameters.g.multiply(parameter.d).normalize()
                KeyAlgorithm.ECDSA_P384 to (
                    writeString(ECDSA_NAME) + writeString(ECDSA_CURVE) +
                        sshString(ecPointWire(q.affineXCoord.toBigInteger(), q.affineYCoord.toBigInteger()))
                    )
            }
            else -> throw SecretException("Unsupported OpenSSH key type")
        }
        return KeyMaterial(
            algorithm = algorithm,
            publicKeyOpenSsh = "${prefixFor(algorithm)} " + Base64.getEncoder().encodeToString(wire) + " baassh",
            fingerprintSha256 = fingerprint(wire),
            privateKeyPem = toPem(PrivateKeyInfoFactory.createPrivateKeyInfo(parameter)),
        )
    }

    private fun isEncryptedOpenSsh(bytes: ByteArray): Boolean {
        val magic = "openssh-key-v1".toByteArray(Charsets.US_ASCII)
        if (bytes.size < magic.size + 4) return false
        for (i in magic.indices) if (bytes[i] != magic[i]) return false
        var offset = magic.size + 1
        if (offset + 4 > bytes.size) return false
        val length = ((bytes[offset].toInt() and 0xff) shl 24) or
            ((bytes[offset + 1].toInt() and 0xff) shl 16) or
            ((bytes[offset + 2].toInt() and 0xff) shl 8) or
            (bytes[offset + 3].toInt() and 0xff)
        offset += 4
        if (length <= 0 || offset + length > bytes.size) return false
        return String(bytes, offset, length, Charsets.US_ASCII) != "none"
    }

    private fun toPem(info: org.bouncycastle.asn1.pkcs.PrivateKeyInfo, passphrase: CharArray? = null): ByteArray {
        val writer = StringWriter()
        JcaPEMWriter(writer).use { pem ->
            if (passphrase != null && passphrase.isNotEmpty()) {
                val encryptor = JceOpenSSLPKCS8EncryptorBuilder(PKCSObjectIdentifiers.pbeWithSHAAnd3_KeyTripleDES_CBC)
                    .setProvider("BC")
                    .setPassword(passphrase)
                    .build()
                val encrypted = PKCS8EncryptedPrivateKeyInfoBuilder(info).build(encryptor)
                val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(encrypted.encoded)
                return "-----BEGIN ENCRYPTED PRIVATE KEY-----\n$body\n-----END ENCRYPTED PRIVATE KEY-----\n"
                    .toByteArray(Charsets.US_ASCII)
            }
            pem.writeObject(org.bouncycastle.openssl.PKCS8Generator(info, null))
        }
        return writer.toString().toByteArray(Charsets.US_ASCII)
    }

    private fun prefixFor(algorithm: KeyAlgorithm): String = when (algorithm) {
        KeyAlgorithm.RSA_4096 -> "ssh-rsa"
        KeyAlgorithm.ED25519 -> "ssh-ed25519"
        KeyAlgorithm.ECDSA_P384 -> ECDSA_NAME
    }

    private fun ecPointWire(x: BigInteger, y: BigInteger): ByteArray =
        byteArrayOf(4) + fixedWidth(x, 48) + fixedWidth(y, 48)

    private fun fixedWidth(value: BigInteger, size: Int): ByteArray {
        val raw = value.toByteArray().takeLast(size)
        return ByteArray(size - raw.size) + raw
    }

    private fun fingerprint(wire: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(wire)
        return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
    }

    private fun sshString(value: ByteArray): ByteArray {
        return byteArrayOf(
            (value.size ushr 24).toByte(),
            (value.size ushr 16).toByte(),
            (value.size ushr 8).toByte(),
            value.size.toByte(),
        ) + value
    }

    private fun writeString(value: String): ByteArray {
        val bytes = value.toByteArray(Charsets.US_ASCII)
        return byteArrayOf(
            (bytes.size ushr 24).toByte(),
            (bytes.size ushr 16).toByte(),
            (bytes.size ushr 8).toByte(),
            bytes.size.toByte(),
        ) + bytes
    }

    private fun mpint(value: ByteArray): ByteArray {
        val stripped = value.dropWhile { it == 0.toByte() }.toByteArray()
        val body = if (stripped.isNotEmpty() && stripped[0].toInt() and 0x80 != 0) {
            byteArrayOf(0) + stripped
        } else {
            stripped
        }
        return byteArrayOf(
            (body.size ushr 24).toByte(),
            (body.size ushr 16).toByte(),
            (body.size ushr 8).toByte(),
            body.size.toByte(),
        ) + body
    }
}
