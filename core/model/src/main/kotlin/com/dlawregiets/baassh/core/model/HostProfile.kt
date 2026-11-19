package com.dlawregiets.baassh.core.model

import java.time.Instant

@JvmInline
value class HostId(val value: String)

data class HostProfile(
    val id: HostId,
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val authMode: AuthMode,
    val keyId: String? = null,
    val passwordSecretId: String? = null,
    val startupCommand: String? = null,
    val keepAliveSeconds: Int = 30,
    val colorTag: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now(),
    val lastConnectedAt: Instant? = null,
)

enum class AuthMode { KEY, PASSWORD, ASK }
