package com.dlawregiets.baassh.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalModelsTest {
    @Test
    fun cellStyleFlagsAreDecoded() {
        val cell = TerminalCell(
            text = "x",
            width = 1,
            foreground = 0xff00ff00.toInt(),
            background = 0xff000000.toInt(),
            style = TerminalCell.STYLE_BOLD or TerminalCell.STYLE_UNDERLINE or TerminalCell.STYLE_ITALIC,
        )
        assertTrue(cell.bold)
        assertTrue(cell.italic)
        assertTrue(cell.underline)
        assertEquals(false, cell.strikethrough)
    }

    @Test
    fun kittyPlaceholderCellIsDetected() {
        val placeholder = TerminalCell(
            text = TerminalCell.KITTY_PLACEHOLDER + "\u0305\u0305",
            width = 1,
            foreground = 0,
            background = 0,
            style = 0,
        )
        assertEquals(0x10EEEE, TerminalCell.KITTY_PLACEHOLDER.codePointAt(0))
        assertTrue(placeholder.isKittyPlaceholder)
        assertEquals(false, TerminalCell("x", 1, 0, 0, 0).isKittyPlaceholder)
    }

    @Test
    fun frameCellUsesRowMajorOrder() {
        val cells = (0 until 6).map { TerminalCell("$it", 1, 0, 0, 0) }
        val frame = TerminalFrame(
            cols = 3,
            rows = 2,
            cursorRow = 0,
            cursorCol = 0,
            cursorVisible = true,
            cursorBlinking = false,
            cursorShape = 0,
            cells = cells,
            images = emptyList(),
        )
        assertEquals("4", frame.cell(1, 1)?.text)
        assertEquals(null, frame.cell(2, 0))
    }
}
