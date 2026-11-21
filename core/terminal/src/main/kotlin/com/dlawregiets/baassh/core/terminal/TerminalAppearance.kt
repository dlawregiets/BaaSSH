package com.dlawregiets.baassh.core.terminal

import kotlinx.coroutines.flow.StateFlow

enum class TerminalFont(val label: String, val assetName: String?) {
    MONOSPACE("Monospace", null),
    JETBRAINS_MONO("JetBrains Mono NF", "JetBrainsMonoNerdFontMono"),
    SANS_SERIF("Sans Serif", null),
    SERIF("Serif", null),
}

data class TerminalTheme(
    val name: String,
    val background: Int,
    val foreground: Int,
    val cursor: Int,
    val palette: IntArray,
) {
    override fun equals(other: Any?): Boolean =
        other is TerminalTheme && name == other.name && background == other.background &&
            foreground == other.foreground && cursor == other.cursor && palette.contentEquals(other.palette)

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + background
        result = 31 * result + foreground
        result = 31 * result + cursor
        result = 31 * result + palette.contentHashCode()
        return result
    }
}

val DefaultTerminalTheme = TerminalTheme(
    name = "BaaSSH",
    background = 0xFF04060Au.toInt(),
    foreground = 0xFFD9E5F5u.toInt(),
    cursor = 0xFF25E6FFu.toInt(),
    palette = intArrayOf(
        0xFF0B0F16u.toInt(), 0xFFFF5C7Au.toInt(), 0xFF7CFF9Du.toInt(), 0xFFFFD166u.toInt(),
        0xFF6BB8FFu.toInt(), 0xFFFF6BE0u.toInt(), 0xFF25E6FFu.toInt(), 0xFFD9E5F5u.toInt(),
        0xFF1A2331u.toInt(), 0xFFFF8AA0u.toInt(), 0xFFA6FFBDu.toInt(), 0xFFFFE09Cu.toInt(),
        0xFF9CCFFFu.toInt(), 0xFFFF9BEAu.toInt(), 0xFF7AF4FFu.toInt(), 0xFFFFFFFFu.toInt(),
    ),
)

data class TerminalAppearance(
    val fontSizeSp: Float = 13f,
    val font: TerminalFont = TerminalFont.MONOSPACE,
    val themeName: String = DefaultTerminalTheme.name,
    val theme: TerminalTheme = DefaultTerminalTheme,
    val shortcutKeyHeightDp: Float = 30f,
    val shortcutFontSizeSp: Float = 11f,
)

interface AppearanceRepository {
    val appearance: StateFlow<TerminalAppearance>
    fun listThemes(): List<String>
    fun loadTheme(name: String): TerminalTheme?
    fun setFontSize(sp: Float)
    fun setFontFamily(font: TerminalFont)
    fun setTheme(name: String)
    fun setShortcutKeyHeight(dp: Float)
    fun setShortcutFontSize(sp: Float)
}

/** Parses the Ghostty/iTerm2 theme file format used by the bundled theme set. */
object GhosttyThemeParser {
    fun parse(name: String, text: String): TerminalTheme? {
        var background: Int? = null
        var foreground: Int? = null
        var cursor: Int? = null
        val palette = IntArray(16) { DefaultTerminalTheme.palette[it] }
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val key = line.substringBefore('=').trim()
            val value = line.substringAfter('=', "").trim()
            when (key) {
                "background" -> parseColor(value)?.let { background = it }
                "foreground" -> parseColor(value)?.let { foreground = it }
                "cursor-color" -> parseColor(value)?.let { cursor = it }
                "palette" -> {
                    val index = value.substringBefore('=').trim().toIntOrNull() ?: continue
                    val color = parseColor(value.substringAfter('=', "").trim()) ?: continue
                    if (index in 0..15) palette[index] = color
                }
            }
        }
        val bg = background ?: return null
        val fg = foreground ?: return null
        return TerminalTheme(
            name = name,
            background = bg,
            foreground = fg,
            cursor = cursor ?: fg,
            palette = palette,
        )
    }

    private fun parseColor(value: String): Int? {
        val hex = value.removePrefix("#")
        if (hex.length != 6) return null
        val rgb = hex.toLongOrNull(16)?.toInt() ?: return null
        return (0xFF000000.toInt()) or rgb
    }
}
