package com.dlawregiets.baassh.core.common

sealed interface AppError {
    val message: String

    data class Network(override val message: String) : AppError
    data class HostKey(override val message: String) : AppError
    data class Authentication(override val message: String) : AppError
    data class Biometric(override val message: String) : AppError
    data class Protocol(override val message: String) : AppError
    data class Native(override val message: String) : AppError
    data class Storage(override val message: String) : AppError
    data class Cancelled(override val message: String = "Cancelled") : AppError
}
