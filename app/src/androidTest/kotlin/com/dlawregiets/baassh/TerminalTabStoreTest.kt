package com.dlawregiets.baassh

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.feature.terminal.SavedTerminalTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TerminalTabStoreTest {
    @Test
    fun savedTabsRoundTripWithoutSecrets() {
        val store = PrefsTerminalTabStore(ApplicationProvider.getApplicationContext())
        store.save(
            listOf(
                SavedTerminalTab(
                    id = "tab-1",
                    title = "prod-web",
                    host = HostProfile(
                        id = HostId("host-1"),
                        name = "prod-web",
                        host = "10.0.2.2",
                        port = 2222,
                        username = "tester",
                        authMode = AuthMode.PASSWORD,
                    ),
                ),
            ),
        )

        val loaded = store.load()
        assertEquals(1, loaded.size)
        assertEquals("tab-1", loaded[0].id)
        assertEquals("prod-web", loaded[0].title)
        assertEquals("10.0.2.2", loaded[0].host.host)
        assertEquals(2222, loaded[0].host.port)
        assertEquals(AuthMode.PASSWORD, loaded[0].host.authMode)
        assertTrue(loaded[0].host.keyId == null)
        store.save(emptyList())
        assertEquals(0, store.load().size)
    }
}
