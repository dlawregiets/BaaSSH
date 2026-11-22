package com.dlawregiets.baassh.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "hosts")
data class HostEntity(
    @PrimaryKey val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val authMode: String,
    val keyId: String?,
    val passwordSecretId: String?,
    val startupCommand: String?,
    val keepAliveSeconds: Int,
    val colorTag: String?,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val lastConnectedAt: Long?,
)

@Entity(tableName = "ssh_keys")
data class KeyEntity(
    @PrimaryKey val id: String,
    val name: String,
    val algorithm: String,
    val publicKeyOpenSsh: String,
    val fingerprintSha256: String,
    val privateKeySecretId: String,
    val passphraseSecretId: String? = null,
    val requiresBiometric: Boolean,
    val createdAt: Long,
)

@Entity(tableName = "known_hosts")
data class KnownHostEntity(
    @PrimaryKey val id: String,
    val host: String,
    val port: Int,
    val keyType: String,
    val fingerprintSha256: String,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
)

@Entity(tableName = "shortcuts")
data class ShortcutEntity(
    @PrimaryKey val id: String,
    val label: String,
    val payload: String,
    val order: Int,
    val enabled: Boolean,
    val lineBreak: Boolean = false,
    val action: String = "TEXT",
    @ColumnInfo(defaultValue = "0") val repeatable: Boolean = false,
)
