package com.dlawregiets.baassh.core.security

enum class SecretKind { PRIVATE_KEY, KEY_PASSPHRASE, PASSWORD }

data class SecretContext(
    val hostId: String? = null,
    val keyId: String? = null,
    val description: String = "",
)

data class SecretRef(val id: String, val version: Int = 1)

interface SecretStore {
    suspend fun put(
        kind: SecretKind,
        plaintext: ByteArray,
        requireBiometric: Boolean,
        context: SecretContext,
        prompt: String = "Unlock saved credential",
    ): SecretRef

    suspend fun get(ref: SecretRef, prompt: String = "Unlock saved credential"): SecretBytes
    fun delete(ref: SecretRef)
    fun databasePassphrase(): ByteArray
    fun clearSessionCache()
    fun rotateDatabaseKey()
}
