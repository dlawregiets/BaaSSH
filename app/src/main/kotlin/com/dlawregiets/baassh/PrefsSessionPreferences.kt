package com.dlawregiets.baassh

import android.content.Context
import com.dlawregiets.baassh.core.terminal.SessionPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PrefsSessionPreferences(context: Context) : SessionPreferences {
    private val prefs = context.getSharedPreferences("baassh.sessions", Context.MODE_PRIVATE)
    private val _agentForwarding = MutableStateFlow(prefs.getBoolean(KEY_AGENT, false))
    override val agentForwarding: StateFlow<Boolean> = _agentForwarding.asStateFlow()

    override fun setAgentForwarding(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AGENT, enabled).apply()
        _agentForwarding.value = enabled
    }

    private companion object {
        const val KEY_AGENT = "agentForwarding"
    }
}
