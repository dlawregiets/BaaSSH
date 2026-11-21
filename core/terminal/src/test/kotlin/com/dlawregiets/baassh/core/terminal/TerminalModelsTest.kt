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

    @Test
    fun linkAtFindsHttpUrlAndTrimsPunctuation() {
        val text = "see https://example.com/path."
        val cells = text.map { TerminalCell("$it", 1, 0, 0, 0) }
        val frame = TerminalFrame(
            cols = cells.size,
            rows = 1,
            cursorRow = 0,
            cursorCol = 0,
            cursorVisible = false,
            cursorBlinking = false,
            cursorShape = 0,
            cells = cells,
            images = emptyList(),
        )
        val start = text.indexOf("https")
        assertEquals("https://example.com/path", frame.linkAt(0, start))
        assertEquals("https://example.com/path", frame.linkAt(0, start + 10))
        assertEquals(null, frame.linkAt(0, 0))
        assertEquals(null, frame.linkAt(0, cells.size))
        assertEquals(null, frame.linkAt(1, start))
    }

    @Test
    fun linkAtMapsUrlsAfterWideCharacters() {
        val text = "\u4f60\u597d https://example.com"
        val cells = buildList {
            add(TerminalCell("\u4f60", 2, 0, 0, 0))
            add(TerminalCell("", 0, 0, 0, 0))
            add(TerminalCell("\u597d", 2, 0, 0, 0))
            add(TerminalCell("", 0, 0, 0, 0))
            add(TerminalCell(" ", 1, 0, 0, 0))
            "https://example.com".forEach { add(TerminalCell("$it", 1, 0, 0, 0)) }
        }
        val frame = TerminalFrame(
            cols = cells.size,
            rows = 1,
            cursorRow = 0,
            cursorCol = 0,
            cursorVisible = false,
            cursorBlinking = false,
            cursorShape = 0,
            cells = cells,
            images = emptyList(),
        )
        assertEquals("https://example.com", frame.linkAt(0, 6))
    }

    @Test
    fun linkAtJoinsSoftWrappedRows() {
        val cols = 10
        val rows = listOf("https://ex", "ample.com ")
        val cells = rows.flatMap { row ->
            row.map { TerminalCell("$it", 1, 0, 0, 0) } +
                List(cols - row.length) { TerminalCell("", 1, 0, 0, 0) }
        }
        val frame = TerminalFrame(
            cols = cols,
            rows = rows.size,
            cursorRow = 0,
            cursorCol = 0,
            cursorVisible = false,
            cursorBlinking = false,
            cursorShape = 0,
            cells = cells,
            images = emptyList(),
        )
        val isContinuation = { row: Int -> row == 1 }
        val isWrapped = { row: Int -> row == 0 }
        assertEquals(
            "https://example.com",
            frame.linkAt(1, 2, isContinuation, isWrapped),
        )
        assertEquals(
            "https://example.com",
            frame.linkAt(0, 8, isContinuation, isWrapped),
        )
        assertEquals(null, frame.linkAt(1, 9, isContinuation, isWrapped))
    }
}
