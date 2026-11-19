package com.dlawregiets.baassh

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dlawregiets.baassh.core.terminal.TerminalDemo
import com.dlawregiets.baassh.core.terminal.TerminalEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeTerminalTest {

    @Test
    fun nativeEngineRendersTruecolorWideCharAndKittyImage() {
        val engine = TerminalEngine(initialCols = 80, initialRows = 24, cellWidth = 10, cellHeight = 20)
        assertTrue(engine.isValid)
        engine.feed("\u001b[2J\u001b[H\u001b[31mRed\u001b[0m")
        engine.feed("\u001b[2;1H界")
        engine.feed(TerminalDemo.onePixelImageSequence())

        val frame = engine.renderFrame()
        assertNotNull(frame)
        val rendered = frame!!
        assertEquals(80, rendered.cols)
        assertEquals(24, rendered.rows)

        val red = rendered.cell(0, 0)
        assertNotNull(red)
        assertTrue(red!!.foreground != 0xFFD9E5F5.toInt())

        val wide = rendered.cell(1, 0)
        assertNotNull(wide)
        assertEquals("界", wide!!.text)
        assertEquals(2, wide.width)

        val image = rendered.images.firstOrNull { it.imageId == 99 }
        assertNotNull(image)
        assertEquals(1, engine.imageInfo(99)?.first)
        val pixels = engine.imagePixels(99)
        assertNotNull(pixels)
        assertTrue(pixels!!.size >= 4)
        assertEquals(255, pixels[0].toInt() and 0xff)
        assertEquals(0, pixels[1].toInt() and 0xff)
        assertEquals(0, pixels[2].toInt() and 0xff)
        engine.close()
    }

    @Test
    fun nativeEngineResizeKeepsWorking() {
        val engine = TerminalEngine(initialCols = 80, initialRows = 24, cellWidth = 10, cellHeight = 20)
        engine.feed("hello")
        assertTrue(engine.resize(40, 12, 10, 20))
        val frame = engine.renderFrame()
        assertNotNull(frame)
        assertEquals(40, frame!!.cols)
        assertEquals(12, frame.rows)
        engine.close()
    }
}
