package com.dlawregiets.baassh.core.data

import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID

interface HostRepository {
    fun observeAll(): Flow<List<HostProfile>>
    fun observe(id: String): Flow<HostProfile?>
    suspend fun upsert(host: HostProfile)
    suspend fun delete(id: String)
    suspend fun hostsUsingKey(keyId: String): Int
}

class RoomHostRepository(
    private val dao: HostDao,
) : HostRepository {
    override fun observeAll(): Flow<List<HostProfile>> =
        dao.observeAll().map { hosts -> hosts.map { it.toModel() } }

    override fun observe(id: String): Flow<HostProfile?> =
        dao.observe(id).map { it?.toModel() }

    override suspend fun upsert(host: HostProfile) {
        val existing = dao.get(host.id.value)
        dao.upsert(host.toEntity(existing?.createdAt ?: host.createdAt.toEpochMilli()))
    }

    override suspend fun delete(id: String) = dao.delete(id)
    override suspend fun hostsUsingKey(keyId: String): Int = dao.countForKey(keyId)

    fun newHost(name: String, host: String, port: Int, username: String): HostProfile =
        HostProfile(
            id = HostId(UUID.randomUUID().toString()),
            name = name,
            host = host,
            port = port,
            username = username,
            authMode = AuthMode.KEY,
            keyId = null,
        )
}

fun HostEntity.toModel(): HostProfile = HostProfile(
    id = HostId(id),
    name = name,
    host = host,
    port = port,
    username = username,
    authMode = runCatching { AuthMode.valueOf(authMode) }.getOrDefault(AuthMode.KEY),
    keyId = keyId,
    passwordSecretId = passwordSecretId,
    startupCommand = startupCommand,
    keepAliveSeconds = keepAliveSeconds,
    colorTag = colorTag,
    sortOrder = sortOrder,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    lastConnectedAt = lastConnectedAt?.let(Instant::ofEpochMilli),
)

fun HostProfile.toEntity(existingCreatedAt: Long): HostEntity = HostEntity(
    id = id.value,
    name = name,
    host = host,
    port = port,
    username = username,
    authMode = authMode.name,
    keyId = keyId,
    passwordSecretId = passwordSecretId,
    startupCommand = startupCommand,
    keepAliveSeconds = keepAliveSeconds,
    colorTag = colorTag,
    sortOrder = sortOrder,
    createdAt = existingCreatedAt,
    updatedAt = System.currentTimeMillis(),
    lastConnectedAt = lastConnectedAt?.toEpochMilli(),
)
