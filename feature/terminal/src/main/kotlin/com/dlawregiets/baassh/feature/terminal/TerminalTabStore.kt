package com.dlawregiets.baassh.feature.terminal

import com.dlawregiets.baassh.core.model.HostProfile

data class SavedTerminalTab(
    val id: String,
    val title: String,
    val host: HostProfile,
)

interface TerminalTabStore {
    fun load(): List<SavedTerminalTab>
    fun save(tabs: List<SavedTerminalTab>)
}
