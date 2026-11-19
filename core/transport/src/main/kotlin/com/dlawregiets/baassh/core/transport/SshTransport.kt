package com.dlawregiets.baassh.core.transport

import com.dlawregiets.baassh.core.model.HostProfile

data class SshTransportConfig(
    val host: String,
    val port: Int,
    val username: String,
    val startupCommand: String? = null,
    val keepAliveSeconds: Int = 30,
)

interface SshTransport {
    suspend fun connect(profile: HostProfile)
    suspend fun disconnect()
}
