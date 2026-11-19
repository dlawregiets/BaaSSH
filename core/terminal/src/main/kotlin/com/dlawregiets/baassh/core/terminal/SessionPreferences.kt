package com.dlawregiets.baassh.core.terminal

import kotlinx.coroutines.flow.StateFlow

interface SessionPreferences {
    val agentForwarding: StateFlow<Boolean>
    fun setAgentForwarding(enabled: Boolean)
}
