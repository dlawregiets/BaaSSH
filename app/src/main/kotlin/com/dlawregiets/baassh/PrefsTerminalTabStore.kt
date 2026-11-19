package com.dlawregiets.baassh

import android.content.Context
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.feature.terminal.SavedTerminalTab
import com.dlawregiets.baassh.feature.terminal.TerminalTabStore
import org.json.JSONArray

class PrefsTerminalTabStore(context: Context) : TerminalTabStore {
    private val prefs = context.getSharedPreferences("baassh.tabs", Context.MODE_PRIVATE)

    override fun load(): List<SavedTerminalTab> {
        val raw = prefs.getString(KEY_TABS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val host = HostProfile(
                    id = HostId(item.getString("hostId")),
                    name = item.getString("name"),
                    host = item.getString("host"),
                    port = item.optInt("port", 22),
                    username = item.getString("username"),
                    authMode = runCatching { AuthMode.valueOf(item.getString("authMode")) }
                        .getOrDefault(AuthMode.ASK),
                    keyId = item.optString("keyId").takeIf { it.isNotEmpty() },
                    startupCommand = item.optString("startupCommand").takeIf { it.isNotEmpty() },
                )
                SavedTerminalTab(
                    id = item.getString("id"),
                    title = item.getString("title"),
                    host = host,
                )
            }
        }.getOrDefault(emptyList())
    }

    override fun save(tabs: List<SavedTerminalTab>) {
        val array = JSONArray()
        tabs.forEach { tab ->
            array.put(
                org.json.JSONObject()
                    .put("id", tab.id)
                    .put("title", tab.title)
                    .put("hostId", tab.host.id.value)
                    .put("name", tab.host.name)
                    .put("host", tab.host.host)
                    .put("port", tab.host.port)
                    .put("username", tab.host.username)
                    .put("authMode", tab.host.authMode.name)
                    .put("keyId", tab.host.keyId ?: "")
                    .put("startupCommand", tab.host.startupCommand ?: ""),
            )
        }
        prefs.edit().putString(KEY_TABS, array.toString()).apply()
    }

    private companion object {
        const val KEY_TABS = "open"
    }
}
