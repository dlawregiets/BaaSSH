package com.dlawregiets.baassh.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class KnownHost(
    val id: String,
    val host: String,
    val port: Int,
    val keyType: String,
    val fingerprintSha256: String,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
)

interface KnownHostRepository {
    fun observeAll(): Flow<List<KnownHost>>
    suspend fun find(host: String, port: Int, keyType: String): KnownHost?

    /** Every trusted key for host:port, of any key type. */
    suspend fun findAll(host: String, port: Int): List<KnownHost>
    suspend fun trust(host: String, port: Int, keyType: String, fingerprintSha256: String)
    suspend fun delete(id: String)
}

class RoomKnownHostRepository(private val dao: KnownHostDao) : KnownHostRepository {
    override fun observeAll(): Flow<List<KnownHost>> =
        dao.observeAll().map { list -> list.map { it.toModel() } }

    override suspend fun find(host: String, port: Int, keyType: String): KnownHost? =
        dao.find(host, port, keyType)?.toModel()

    override suspend fun findAll(host: String, port: Int): List<KnownHost> =
        dao.findAll(host, port).map { it.toModel() }

    override suspend fun trust(host: String, port: Int, keyType: String, fingerprintSha256: String) {
        val now = System.currentTimeMillis()
        val existing = dao.find(host, port, keyType)
        dao.upsert(
            KnownHostEntity(
                id = existing?.id ?: "$host:$port:$keyType",
                host = host,
                port = port,
                keyType = keyType,
                fingerprintSha256 = fingerprintSha256,
                firstSeenAt = existing?.firstSeenAt ?: now,
                lastSeenAt = now,
            ),
        )
    }

    override suspend fun delete(id: String) = dao.delete(id)
}

private fun KnownHostEntity.toModel() = KnownHost(
    id = id,
    host = host,
    port = port,
    keyType = keyType,
    fingerprintSha256 = fingerprintSha256,
    firstSeenAt = firstSeenAt,
    lastSeenAt = lastSeenAt,
)
