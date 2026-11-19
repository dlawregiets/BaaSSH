package com.dlawregiets.baassh.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GhosttyThemeParserTest {
    private val sample = """
        palette = 0=#101010
        palette = 1=#aa0000
        palette = 15=#ffffff
        background = #102040
        foreground = #dddddd
        cursor-color = #007acc
        selection-background = #bfdbfe
    """.trimIndent()

    @Test
    fun parsesColorsAndPalette() {
        val theme = GhosttyThemeParser.parse("Sample", sample)!!
        assertEquals(0xFF102040.toInt(), theme.background)
        assertEquals(0xFFDDDDDD.toInt(), theme.foreground)
        assertEquals(0xFF007ACC.toInt(), theme.cursor)
        assertEquals(0xFF101010.toInt(), theme.palette[0])
        assertEquals(0xFFAA0000.toInt(), theme.palette[1])
        assertEquals(0xFFFFFFFF.toInt(), theme.palette[15])
    }

    @Test
    fun cursorFallsBackToForeground() {
        val theme = GhosttyThemeParser.parse("No cursor", "background=#000000\nforeground=#abcdef")!!
        assertEquals(0xFFABCDEF.toInt(), theme.cursor)
    }

    @Test
    fun rejectsThemesWithoutBackgroundOrForeground() {
        assertNull(GhosttyThemeParser.parse("Broken", "foreground=#ffffff"))
    }
}
