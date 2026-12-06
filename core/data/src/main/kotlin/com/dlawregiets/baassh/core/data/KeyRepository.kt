package com.dlawregiets.baassh.core.data

import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.core.security.KeyService
import com.dlawregiets.baassh.core.security.KeystoreEcKeys
import com.dlawregiets.baassh.core.security.KeystoreSigner
import com.dlawregiets.baassh.core.security.SecretBytes
import com.dlawregiets.baassh.core.security.SecretContext
import com.dlawregiets.baassh.core.security.SecretException
import com.dlawregiets.baassh.core.security.SecretKind
import com.dlawregiets.baassh.core.security.SecretProtection
import com.dlawregiets.baassh.core.security.NEEDS_DEVICE_LOCK_MESSAGE
import com.dlawregiets.baassh.core.security.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID

data class UnlockedKey(
    val privateKey: SecretBytes,
    val passphrase: CharArray?,
)

/** An authorized signer for a key that lives in the Android Keystore. */
class HardwareSigner(
    /** SSH wire-format public key, as libssh2 and the agent protocol want it. */
    val publicKeyBlob: ByteArray,
    val signer: KeystoreSigner,
)

interface KeyRepository {
    fun observeAll(): Flow<List<SshKeySummary>>
    suspend fun generate(name: String): SshKeySummary
    suspend fun importPem(name: String, pem: ByteArray, passphrase: CharArray? = null): SshKeySummary
    suspend fun delete(id: String)
    suspend fun rename(id: String, name: String)
    suspend fun get(id: String): SshKeySummary?
    suspend fun privateKey(id: String, prompt: String = "Unlock SSH key"): UnlockedKey?

    /**
     * Prompts for authentication and returns a signer when the key lives in the Keystore.
     * Returns null for keys whose material the app holds (imported keys and older generated
     * keys); those go through [privateKey].
     */
    suspend fun hardwareSigner(id: String, prompt: String = "Unlock SSH key"): HardwareSigner? = null
}

class RoomKeyRepository(
    private val dao: KeyDao,
    private val secretStore: SecretStore,
    private val keyService: KeyService = KeyService(),
    /** When null, generated keys are created in app memory and wrapped, as before. */
    private val hardwareKeys: KeystoreEcKeys? = null,
) : KeyRepository {

    override fun observeAll(): Flow<List<SshKeySummary>> = dao.observeAll().map { keys ->
        keys.map { it.toSummary(dao.countHostsUsing(it.id)) }
    }

    override suspend fun generate(name: String): SshKeySummary {
        requireKeyProtection()
        hardwareKeys?.let { return generateInKeystore(it, name) }
        val material = keyService.generate()
        return persist(
            name,
            material.algorithm,
            material.publicKeyOpenSsh,
            material.fingerprintSha256,
            material.privateKeyPem,
        )
    }

    /**
     * The private key is created inside the Keystore, so there is nothing to wrap or wipe.
     * The row records that with a prefix in [KeyEntity.privateKeySecretId], which avoids a
     * Room schema migration for what is a property of how the key is held.
     */
    private suspend fun generateInKeystore(hardware: KeystoreEcKeys, name: String): SshKeySummary {
        val protection = secretStore.preferredProtection()
        if (protection == SecretProtection.NONE) throw SecretException(NEEDS_DEVICE_LOCK_MESSAGE)
        val id = UUID.randomUUID().toString()
        val alias = KeystoreEcKeys.aliasFor(id)
        val key = hardware.generate(alias, protection)
        val requiresBiometric = protection == SecretProtection.BIOMETRIC
        val createdAt = System.currentTimeMillis()
        try {
            dao.upsert(
                KeyEntity(
                    id = id,
                    name = name,
                    algorithm = KeyAlgorithm.ECDSA_P384.name,
                    publicKeyOpenSsh = key.publicKeyOpenSsh,
                    fingerprintSha256 = key.fingerprintSha256,
                    privateKeySecretId = KeystoreEcKeys.RESIDENT_PREFIX + alias,
                    passphraseSecretId = null,
                    requiresBiometric = requiresBiometric,
                    createdAt = createdAt,
                ),
            )
        } catch (e: Exception) {
            hardware.delete(alias)
            throw e
        }
        return SshKeySummary(
            id = id,
            name = name,
            algorithm = KeyAlgorithm.ECDSA_P384,
            publicKeyOpenSsh = key.publicKeyOpenSsh,
            fingerprintSha256 = key.fingerprintSha256,
            requiresBiometric = requiresBiometric,
            usedByHostCount = 0,
            createdAt = Instant.ofEpochMilli(createdAt),
        )
    }

    override suspend fun importPem(name: String, pem: ByteArray, passphrase: CharArray?): SshKeySummary {
        requireKeyProtection()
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
        if (key.isKeystoreResident()) {
            hardwareKeys?.delete(key.keystoreAlias())
        } else {
            secretStore.delete(com.dlawregiets.baassh.core.security.SecretRef(key.privateKeySecretId))
        }
        key.passphraseSecretId?.let {
            secretStore.delete(com.dlawregiets.baassh.core.security.SecretRef(it))
        }
    }

    override suspend fun get(id: String): SshKeySummary? =
        dao.get(id)?.toSummary(dao.countHostsUsing(id))

    override suspend fun hardwareSigner(id: String, prompt: String): HardwareSigner? {
        val key = dao.get(id) ?: return null
        if (!key.isKeystoreResident()) return null
        val hardware = hardwareKeys ?: throw SecretException("Keystore keys are not available")
        val signer = hardware.openSigner(
            alias = key.keystoreAlias(),
            requiresBiometric = key.requiresBiometric,
            prompt = prompt,
            description = key.name,
        )
        val blob = java.util.Base64.getDecoder().decode(key.publicKeyOpenSsh.split(' ')[1])
        return HardwareSigner(blob, signer)
    }

    override suspend fun privateKey(id: String, prompt: String): UnlockedKey? {
        val key = dao.get(id) ?: return null
        if (key.isKeystoreResident()) {
            throw SecretException("This key lives in the Android Keystore and cannot be read out")
        }
        val privateKey = secretStore.get(
            com.dlawregiets.baassh.core.security.SecretRef(key.privateKeySecretId),
            prompt,
        )
        // Only keys generated before passphrases were dropped still have a second
        // secret; nothing writes one now. Reading it keeps those keys usable.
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

    private fun requireKeyProtection() {
        if (secretStore.preferredProtection() == SecretProtection.NONE) {
            throw SecretException(NEEDS_DEVICE_LOCK_MESSAGE)
        }
    }

    private suspend fun persist(
        name: String,
        algorithm: KeyAlgorithm,
        publicKey: String,
        fingerprint: String,
        privatePem: ByteArray,
    ): SshKeySummary {
        // Decide protection once and hand it to put() so the stored alias always matches
        // the flag we persist. A (preferredProtection == BIOMETRIC) just guarantees we can
        // save; put() throws if the device actually has no lock.
        val protection = secretStore.preferredProtection()
        if (protection == SecretProtection.NONE) {
            throw SecretException(NEEDS_DEVICE_LOCK_MESSAGE)
        }
        val requiresBiometric = protection == SecretProtection.BIOMETRIC
        val id = UUID.randomUUID().toString()
        val secret = try {
            secretStore.put(
                kind = SecretKind.PRIVATE_KEY,
                plaintext = privatePem,
                requireBiometric = true,
                context = SecretContext(keyId = id, description = name),
                prompt = "Protect SSH key $name",
                protectionOverride = protection,
            )
        } finally {
            privatePem.fill(0)
        }
        dao.upsert(
            KeyEntity(
                id = id,
                name = name,
                algorithm = algorithm.name,
                publicKeyOpenSsh = publicKey,
                fingerprintSha256 = fingerprint,
                privateKeySecretId = secret.id,
                passphraseSecretId = null,
                requiresBiometric = requiresBiometric,
                createdAt = System.currentTimeMillis(),
            ),
        )
        return SshKeySummary(
            id = id,
            name = name,
            algorithm = algorithm,
            publicKeyOpenSsh = publicKey,
            fingerprintSha256 = fingerprint,
            requiresBiometric = requiresBiometric,
            usedByHostCount = 0,
            createdAt = Instant.now(),
        )
    }
}

private fun KeyEntity.isKeystoreResident(): Boolean =
    privateKeySecretId.startsWith(KeystoreEcKeys.RESIDENT_PREFIX)

private fun KeyEntity.keystoreAlias(): String =
    privateKeySecretId.removePrefix(KeystoreEcKeys.RESIDENT_PREFIX)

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
