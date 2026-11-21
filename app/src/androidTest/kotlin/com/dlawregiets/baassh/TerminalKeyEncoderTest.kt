package com.dlawregiets.baassh

import android.view.KeyEvent
import com.dlawregiets.baassh.core.terminal.TerminalEngine
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalKeyEncoderTest {
    private fun bytes(engine: TerminalEngine, keyCode: Int, mods: Int, text: String? = null): ByteArray? =
        engine.encodeKey(keyCode, mods, ACTION_PRESS, text)

    @Test
    fun arrowKeysFollowApplicationCursorMode() {
        val engine = TerminalEngine(20, 5, 8, 16)
        assertTrue(engine.isValid)
        try {
            engine.feed("\u001b[?1h")
            assertEquals("\u001bOA", String(bytes(engine, KeyEvent.KEYCODE_DPAD_UP, 0)!!, StandardCharsets.UTF_8))

            engine.feed("\u001b[?1l")
            assertEquals("\u001b[A", String(bytes(engine, KeyEvent.KEYCODE_DPAD_UP, 0)!!, StandardCharsets.UTF_8))
        } finally {
            engine.close()
        }
    }

    @Test
    fun ctrlChordProducesControlByte() {
        val engine = TerminalEngine(20, 5, 8, 16)
        try {
            assertArrayEquals(byteArrayOf(0x03), bytes(engine, KeyEvent.KEYCODE_C, MOD_CTRL, "c"))
        } finally {
            engine.close()
        }
    }

    @Test
    fun wordSelectionProducesText() {
        val engine = TerminalEngine(20, 5, 8, 16)
        try {
            engine.feed("hello world\r\n")
            assertEquals(true, engine.selectWord(0, 1))
            assertEquals("hello", engine.selectionText())
            assertEquals(true, engine.extendSelection(0, 8))
            val extended = engine.selectionText()
            assertTrue("selection=$extended", extended!!.contains("world"))
            engine.clearSelection()
            assertEquals(null, engine.selectionText())
        } finally {
            engine.close()
        }
    }

    @Test
    fun scrollbackMovesViewport() {
        val engine = TerminalEngine(10, 10, 8, 16)
        try {
            engine.feed("line\r\n".repeat(60))
            val bottom = engine.scrollbarOffset()
            assertTrue(bottom > 0)
            assertEquals(true, engine.scrollViewport(-5))
            assertTrue(engine.scrollbarOffset() < bottom)
            assertEquals(true, engine.scrollToBottom())
            assertEquals(bottom, engine.scrollbarOffset())
            assertEquals(false, engine.scrollToBottom())
            assertEquals(true, engine.scrollViewport(100))
            assertEquals(bottom, engine.scrollbarOffset())
        } finally {
            engine.close()
        }
    }

    @Test
    fun osc8HyperlinkIsReportedAtCell() {
        val engine = TerminalEngine(20, 5, 8, 16)
        try {
            engine.feed("\u001b]8;;https://example.com\u001b\\link\u001b]8;;\u001b\\")
            assertEquals("https://example.com", engine.hyperlinkAt(0, 0))
            assertEquals("https://example.com", engine.hyperlinkAt(0, 3))
            assertEquals(null, engine.hyperlinkAt(0, 5))
        } finally {
            engine.close()
        }
    }

    @Test
    fun softWrappedRowsReportWrapFlags() {
        val engine = TerminalEngine(10, 5, 8, 16)
        try {
            engine.feed("https://example.com")
            assertEquals(true, engine.rowWrapped(0))
            assertEquals(true, engine.rowIsContinuation(1))
            assertEquals(false, engine.rowIsContinuation(0))
        } finally {
            engine.close()
        }
    }

    @Test
    fun nerdGlyphKeepsCellWidth() {
        val engine = TerminalEngine(20, 5, 8, 16)
        try {
            engine.feed("\ue0b0")
            val frame = engine.renderFrame()!!
            val cell = frame.cell(0, 0)!!
            assertEquals("\ue0b0", cell.text)
            assertTrue("nerd glyph width=${cell.width}", cell.width >= 1)
        } finally {
            engine.close()
        }
    }

    @Test
    fun focusReportsFollowMode1004() {
        val engine = TerminalEngine(20, 5, 8, 16)
        try {
            assertEquals(false, engine.modeEnabled(1004))
            engine.feed("\u001b[?1004h")
            assertEquals(true, engine.modeEnabled(1004))
            assertEquals("\u001b[I", String(engine.encodeFocus(true)!!, StandardCharsets.UTF_8))
            assertEquals("\u001b[O", String(engine.encodeFocus(false)!!, StandardCharsets.UTF_8))
        } finally {
            engine.close()
        }
    }

    @Test
    fun mouseEventsFollowTrackingAndSgrFormat() {
        val engine = TerminalEngine(10, 10, 8, 16)
        try {
            assertEquals(null, engine.encodeMouse(0, 1, 0, 10f, 20f, 80, 160, 8, 16))
            engine.feed("\u001b[?1000h\u001b[?1006h")
            assertEquals(
                "\u001b[<0;2;2M",
                String(engine.encodeMouse(0, 1, 0, 10f, 20f, 80, 160, 8, 16)!!, StandardCharsets.UTF_8),
            )
            assertEquals(
                "\u001b[<0;2;2m",
                String(engine.encodeMouse(1, 1, 0, 10f, 20f, 80, 160, 8, 16)!!, StandardCharsets.UTF_8),
            )
        } finally {
            engine.close()
        }
    }

    @Test
    fun bracketedPasteFramesText() {
        val engine = TerminalEngine(20, 5, 8, 16)
        try {
            engine.feed("\u001b[?2004h")
            assertEquals(TerminalEngine.PasteResult.PASTED, engine.paste("a\nb"))
            val out = String(engine.drainWrites()!!, StandardCharsets.UTF_8)
            assertEquals("\u001b[200~a\nb\u001b[201~", out)
        } finally {
            engine.close()
        }
    }

    @Test
    fun unsafePasteIsRejectedWithoutBracketedMode() {
        val engine = TerminalEngine(20, 5, 8, 16)
        try {
            assertEquals(TerminalEngine.PasteResult.REJECTED, engine.paste("a\nb"))
        } finally {
            engine.close()
        }
    }

    @Test
    fun sizeQueryProducesPtyResponse() {
        val engine = TerminalEngine(80, 24, 8, 16)
        try {
            engine.feed("\u001b[18t")
            val response = engine.drainWrites()
            assertArrayEquals("\u001b[8;24;80t".toByteArray(), response)
        } finally {
            engine.close()
        }
    }

    private companion object {
        const val ACTION_PRESS = 1
        const val MOD_CTRL = 2
    }
}
