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
    fun nativeEngineRendersKittyUnicodePlaceholderImage() {
        val bytes = java.util.Base64.getDecoder().decode(
            "DRtfR2E9VCxxPTIsZj0xMDAsVT0xLHM9MSx2PTEsWD00LGM9MSxyPTEsaT0xMjIwNjAzNTIxO2lWQk9SdzBLR2dv" +
                "QUFBQU5TVWhFVWdBQUFBRUFBQUFCQ0FZQUFBQWZGY1NKQUFBQURVbEVRVlI0Mm1QNHo4RHdId0FGQUFIL1ZzY3ZE" +
                "UUFBQUFCSlJVNUVya0pnZ2cbXBtbMzg6MjoxOTI6MjM4OjEyOW0gICAgICAgICAgICAgICAgICAgICAgICAg" +
                "ICAgICAgICAgICAgICD0jruuzIXMhduZG1szOW0K",
        )
        val engine = TerminalEngine(initialCols = 80, initialRows = 24, cellWidth = 10, cellHeight = 20)
        assertTrue(engine.isValid)
        engine.feed(bytes)

        val frame = engine.renderFrame()
        assertNotNull(frame)
        val rendered = frame!!
        val image = rendered.images.firstOrNull { it.imageId == 1220603521 }
        assertNotNull(image)
        assertTrue(image!!.z < 0)
        assertTrue(rendered.cells.any { it.isKittyPlaceholder })
        engine.close()
    }

    @Test
    fun nativeEngineExpandsRgbKittyImageToRgba() {
        // kitty icat sends raw zlib'd RGB (f=24) instead of PNG when running inside tmux.
        // Two RGB pixels: red, blue.
        val engine = TerminalEngine(initialCols = 80, initialRows = 24, cellWidth = 10, cellHeight = 20)
        assertTrue(engine.isValid)
        engine.feed("\u001b_Ga=T,t=d,f=24,i=77,s=2,v=1,q=2;/wAAAAD/\u001b\\")

        assertEquals(2 to 1, engine.imageInfo(77))
        val pixels = engine.imagePixels(77)
        assertNotNull(pixels)
        assertEquals(
            listOf(255, 0, 0, 255, 0, 0, 255, 255),
            pixels!!.map { it.toInt() and 0xff },
        )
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
