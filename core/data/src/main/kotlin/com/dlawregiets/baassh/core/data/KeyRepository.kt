package com.dlawregiets.baassh.core.data

import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.core.security.KeyService
import com.dlawregiets.baassh.core.security.SecretBytes
import com.dlawregiets.baassh.core.security.SecretContext
import com.dlawregiets.baassh.core.security.SecretKind
import com.dlawregiets.baassh.core.security.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID

data class UnlockedKey(
    val privateKey: SecretBytes,
    val passphrase: CharArray?,
)

interface KeyRepository {
    fun observeAll(): Flow<List<SshKeySummary>>
    suspend fun generate(name: String, algorithm: KeyAlgorithm, passphrase: CharArray? = null): SshKeySummary
    suspend fun importPem(name: String, pem: ByteArray, passphrase: CharArray? = null): SshKeySummary
    suspend fun delete(id: String)
    suspend fun rename(id: String, name: String)
    suspend fun get(id: String): SshKeySummary?
    suspend fun privateKey(id: String, prompt: String = "Unlock SSH key"): UnlockedKey?
}

class RoomKeyRepository(
    private val dao: KeyDao,
    private val secretStore: SecretStore,
    private val keyService: KeyService = KeyService(),
) : KeyRepository {

    override fun observeAll(): Flow<List<SshKeySummary>> = dao.observeAll().map { keys ->
        keys.map { it.toSummary(dao.countHostsUsing(it.id)) }
    }

    override suspend fun generate(name: String, algorithm: KeyAlgorithm, passphrase: CharArray?): SshKeySummary {
        val material = keyService.generate(algorithm, passphrase)
        val summary = persist(
            name,
            material.algorithm,
            material.publicKeyOpenSsh,
            material.fingerprintSha256,
            material.privateKeyPem,
            passphrase,
        )
        passphrase?.fill('\u0000')
        return summary
    }

    override suspend fun importPem(name: String, pem: ByteArray, passphrase: CharArray?): SshKeySummary {
        val material = keyService.importPem(pem, passphrase)
        return persist(name, material.algorithm, material.publicKeyOpenSsh, material.fingerprintSha256, material.privateKeyPem)
    }

    override suspend fun rename(id: String, name: String) {
        val key = dao.get(id) ?: return
        dao.upsert(key.copy(name = name))
    }

    override suspend fun delete(id: String) {
        val key = dao.get(id) ?: return
        dao.delete(id)
        secretStore.delete(com.dlawregiets.baassh.core.security.SecretRef(key.privateKeySecretId))
        key.passphraseSecretId?.let {
            secretStore.delete(com.dlawregiets.baassh.core.security.SecretRef(it))
        }
    }

    override suspend fun get(id: String): SshKeySummary? =
        dao.get(id)?.toSummary(dao.countHostsUsing(id))

    override suspend fun privateKey(id: String, prompt: String): UnlockedKey? {
        val key = dao.get(id) ?: return null
        val privateKey = secretStore.get(
            com.dlawregiets.baassh.core.security.SecretRef(key.privateKeySecretId),
            prompt,
        )
        val passphrase = key.passphraseSecretId?.let { secretId ->
            val bytes = secretStore.get(com.dlawregiets.baassh.core.security.SecretRef(secretId), prompt)
            val raw = bytes.copy()
            val chars = raw.toString(Charsets.UTF_8).toCharArray()
            raw.fill(0)
            bytes.close()
            chars
        }
        return UnlockedKey(privateKey, passphrase)
    }

    private suspend fun persist(
        name: String,
        algorithm: KeyAlgorithm,
        publicKey: String,
        fingerprint: String,
        privatePem: ByteArray,
        passphrase: CharArray? = null,
    ): SshKeySummary {
        val id = UUID.randomUUID().toString()
        val secret = secretStore.put(
            kind = SecretKind.PRIVATE_KEY,
            plaintext = privatePem,
            requireBiometric = true,
            context = SecretContext(keyId = id, description = name),
            prompt = "Protect SSH key $name",
        )
        privatePem.fill(0)
        val passphraseSecret = if (passphrase != null && passphrase.isNotEmpty()) {
            val bytes = passphrase.concatToString().toByteArray(Charsets.UTF_8)
            val ref = secretStore.put(
                kind = SecretKind.KEY_PASSPHRASE,
                plaintext = bytes,
                requireBiometric = true,
                context = SecretContext(keyId = id, description = name),
                prompt = "Protect SSH key passphrase",
            )
            bytes.fill(0)
            ref.id
        } else {
            null
        }
        dao.upsert(
            KeyEntity(
                id = id,
                name = name,
                algorithm = algorithm.name,
                publicKeyOpenSsh = publicKey,
                fingerprintSha256 = fingerprint,
                privateKeySecretId = secret.id,
                passphraseSecretId = passphraseSecret,
                requiresBiometric = true,
                createdAt = System.currentTimeMillis(),
            ),
        )
        return SshKeySummary(
            id = id,
            name = name,
            algorithm = algorithm,
            publicKeyOpenSsh = publicKey,
            fingerprintSha256 = fingerprint,
            requiresBiometric = true,
            usedByHostCount = 0,
            createdAt = Instant.now(),
        )
    }
}

private fun KeyEntity.toSummary(used: Int): SshKeySummary = SshKeySummary(
    id = id,
    name = name,
    algorithm = runCatching { KeyAlgorithm.valueOf(algorithm) }.getOrDefault(KeyAlgorithm.ED25519),
    publicKeyOpenSsh = publicKeyOpenSsh,
    fingerprintSha256 = fingerprintSha256,
    requiresBiometric = requiresBiometric,
    usedByHostCount = used,
    createdAt = Instant.ofEpochMilli(createdAt),
)
