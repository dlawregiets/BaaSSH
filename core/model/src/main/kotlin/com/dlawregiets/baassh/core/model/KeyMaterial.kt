package com.dlawregiets.baassh.core.model

import java.time.Instant

enum class KeyAlgorithm { ED25519, RSA_4096, ECDSA_P384 }

data class KeyMaterial(
    val algorithm: KeyAlgorithm,
    val publicKeyOpenSsh: String,
    val fingerprintSha256: String,
    val privateKeyPem: ByteArray,
)

data class SshKeySummary(
    val id: String,
    val name: String,
    val algorithm: KeyAlgorithm,
    val publicKeyOpenSsh: String,
    val fingerprintSha256: String,
    val requiresBiometric: Boolean,
    val usedByHostCount: Int,
    val createdAt: Instant,
)
