package com.dlawregiets.baassh.core.model

enum class ConnectionState {
    IDLE,
    CONNECTING,
    HANDSHAKING,
    HOST_KEY_CHECK,
    AUTHENTICATING,
    OPENING_SHELL,
    CONNECTED,
    RECONNECTING,
    CLOSING,
    FAILED,
}

@JvmInline
value class SessionId(val value: String)
