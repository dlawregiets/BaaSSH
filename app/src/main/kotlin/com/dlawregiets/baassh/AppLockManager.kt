package com.dlawregiets.baassh

import android.content.Context
import android.os.SystemClock
import com.dlawregiets.baassh.core.security.AppLockController
import com.dlawregiets.baassh.core.security.BiometricGate
import com.dlawregiets.baassh.core.security.BiometricRequest
import com.dlawregiets.baassh.core.security.BiometricResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppLockManager(
    context: Context,
    private val biometricGate: BiometricGate,
) : AppLockController {
    private val prefs = context.getSharedPreferences("baassh.applock", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    override val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private val _locked = MutableStateFlow(_enabled.value)
    override val locked: StateFlow<Boolean> = _locked.asStateFlow()
    private var externalFlowDeadline = 0L

    override suspend fun enable(): BiometricResult {
        val result = biometricGate.authenticate(
            BiometricRequest(
                title = "Enable app lock",
                subtitle = "Confirm your fingerprint to protect BaaSSH",
            ),
        )
        if (result == BiometricResult.Success) {
            prefs.edit().putBoolean(KEY_ENABLED, true).apply()
            _enabled.value = true
            _locked.value = false
        }
        return result
    }

    override fun disable() {
        prefs.edit().putBoolean(KEY_ENABLED, false).apply()
        _enabled.value = false
        _locked.value = false
    }

    override fun lock() {
        if (!_enabled.value) return
        if (externalFlowDeadline > 0 && SystemClock.elapsedRealtime() <= externalFlowDeadline) return
        externalFlowDeadline = 0
        _locked.value = true
    }

    /** Called before launching a trusted system activity such as the document picker. */
    fun beginExternalFlow(timeoutMs: Long = EXTERNAL_FLOW_TIMEOUT_MS) {
        if (_enabled.value) externalFlowDeadline = SystemClock.elapsedRealtime() + timeoutMs
    }

    fun endExternalFlow() {
        externalFlowDeadline = 0
    }

    /** Lock if an external flow exceeded its grace period while the app was away. */
    fun onForeground() {
        if (externalFlowDeadline > 0 && SystemClock.elapsedRealtime() > externalFlowDeadline) {
            externalFlowDeadline = 0
            if (_enabled.value) _locked.value = true
        }
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val EXTERNAL_FLOW_TIMEOUT_MS = 5 * 60 * 1000L
    }

    override suspend fun unlock(): BiometricResult {
        if (!_enabled.value) {
            _locked.value = false
            return BiometricResult.Success
        }
        val result = biometricGate.authenticate(
            BiometricRequest(
                title = "Unlock BaaSSH",
                subtitle = "Your keys are waiting",
            ),
        )
        if (result == BiometricResult.Success) _locked.value = false
        return result
    }
}
