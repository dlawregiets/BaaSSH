package com.dlawregiets.baassh.core.security

import kotlinx.coroutines.flow.StateFlow

interface AppLockController {
    val enabled: StateFlow<Boolean>
    val locked: StateFlow<Boolean>
    suspend fun enable(): BiometricResult
    fun disable()
    fun lock()
    suspend fun unlock(): BiometricResult
}
