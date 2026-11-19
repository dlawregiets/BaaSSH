package com.dlawregiets.baassh

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dlawregiets.baassh.core.terminal.DefaultTerminalTheme
import com.dlawregiets.baassh.core.terminal.TerminalFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppearanceRepositoryTest {
    @Test
    fun appearancePersistsAndThemesLoad() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = PrefsAppearanceRepository(context)
        try {
            repository.setFontSize(17f)
            repository.setFontFamily(TerminalFont.JETBRAINS_MONO)
            repository.setTheme("Aardvark Blue")

            val appearance = repository.appearance.value
            assertEquals(17f, appearance.fontSizeSp)
            assertEquals(TerminalFont.JETBRAINS_MONO, appearance.font)
            assertEquals("Aardvark Blue", appearance.themeName)
            assertTrue(repository.listThemes().size > 500)
            assertNotNull(repository.loadTheme("Aardvark Blue"))
            assertNotNull(repository.loadTheme(DefaultTerminalTheme.name))
        } finally {
            repository.setFontSize(13f)
            repository.setFontFamily(TerminalFont.MONOSPACE)
            repository.setTheme(DefaultTerminalTheme.name)
        }
    }
}
