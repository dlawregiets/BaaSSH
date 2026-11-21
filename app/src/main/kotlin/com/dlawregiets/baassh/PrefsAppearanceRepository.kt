package com.dlawregiets.baassh

import android.content.Context
import com.dlawregiets.baassh.core.terminal.AppearanceRepository
import com.dlawregiets.baassh.core.terminal.DefaultTerminalTheme
import com.dlawregiets.baassh.core.terminal.GhosttyThemeParser
import com.dlawregiets.baassh.core.terminal.TerminalAppearance
import com.dlawregiets.baassh.core.terminal.TerminalFont
import com.dlawregiets.baassh.core.terminal.TerminalTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PrefsAppearanceRepository(private val context: Context) : AppearanceRepository {
    private val prefs = context.getSharedPreferences("baassh.appearance", Context.MODE_PRIVATE)
    private val themes by lazy {
        context.assets.list("themes").orEmpty()
            .filter { !it.startsWith("LICENSE") && !it.startsWith(".") }
            .sorted()
    }
    private val _appearance = MutableStateFlow(load())
    override val appearance: StateFlow<TerminalAppearance> = _appearance.asStateFlow()

    override fun listThemes(): List<String> = listOf(DefaultTerminalTheme.name) + themes

    override fun loadTheme(name: String): TerminalTheme? {
        if (name == DefaultTerminalTheme.name) return DefaultTerminalTheme
        return runCatching {
            context.assets.open("themes/$name").bufferedReader().use { reader ->
                GhosttyThemeParser.parse(name, reader.readText())
            }
        }.getOrNull()
    }

    override fun setFontSize(sp: Float) {
        val clamped = sp.coerceIn(9f, 28f)
        prefs.edit().putFloat(KEY_FONT_SIZE, clamped).apply()
        _appearance.value = _appearance.value.copy(fontSizeSp = clamped)
    }

    override fun setFontFamily(font: TerminalFont) {
        prefs.edit().putString(KEY_FONT, font.name).apply()
        _appearance.value = _appearance.value.copy(font = font)
    }

    override fun setTheme(name: String) {
        val theme = loadTheme(name) ?: DefaultTerminalTheme
        prefs.edit().putString(KEY_THEME, theme.name).apply()
        _appearance.value = _appearance.value.copy(themeName = theme.name, theme = theme)
    }

    override fun setShortcutKeyHeight(dp: Float) {
        val clamped = dp.coerceIn(24f, 56f)
        prefs.edit().putFloat(KEY_SHORTCUT_HEIGHT, clamped).apply()
        _appearance.value = _appearance.value.copy(shortcutKeyHeightDp = clamped)
    }

    override fun setShortcutFontSize(sp: Float) {
        val clamped = sp.coerceIn(8f, 20f)
        prefs.edit().putFloat(KEY_SHORTCUT_FONT_SIZE, clamped).apply()
        _appearance.value = _appearance.value.copy(shortcutFontSizeSp = clamped)
    }

    private fun load(): TerminalAppearance {
        val size = prefs.getFloat(KEY_FONT_SIZE, 13f).coerceIn(9f, 28f)
        val font = runCatching {
            TerminalFont.valueOf(prefs.getString(KEY_FONT, null) ?: TerminalFont.MONOSPACE.name)
        }.getOrDefault(TerminalFont.MONOSPACE)
        val name = prefs.getString(KEY_THEME, DefaultTerminalTheme.name) ?: DefaultTerminalTheme.name
        val theme = loadTheme(name) ?: DefaultTerminalTheme
        return TerminalAppearance(
            fontSizeSp = size,
            font = font,
            themeName = theme.name,
            theme = theme,
            shortcutKeyHeightDp = prefs.getFloat(KEY_SHORTCUT_HEIGHT, 30f).coerceIn(24f, 56f),
            shortcutFontSizeSp = prefs.getFloat(KEY_SHORTCUT_FONT_SIZE, 11f).coerceIn(8f, 20f),
        )
    }

    private companion object {
        const val KEY_FONT_SIZE = "fontSize"
        const val KEY_FONT = "font"
        const val KEY_THEME = "theme"
        const val KEY_SHORTCUT_HEIGHT = "shortcutKeyHeight"
        const val KEY_SHORTCUT_FONT_SIZE = "shortcutFontSize"
    }
}
