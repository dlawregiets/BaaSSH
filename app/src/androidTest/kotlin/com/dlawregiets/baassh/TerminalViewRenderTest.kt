package com.dlawregiets.baassh

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.terminal.TerminalView
import java.util.Base64
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TerminalViewRenderTest {

    @Test
    fun kittyPlaceholderImageDrawsAboveCellBackground() {
        val bytes = Base64.getDecoder().decode(
            "DRtfR2E9VCxxPTIsZj0xMDAsVT0xLHM9MSx2PTEsWD00LGM9MSxyPTEsaT0xMjIwNjAzNTIxO2lWQk9SdzBLR2dv" +
                "QUFBQU5TVWhFVWdBQUFBRUFBQUFCQ0FZQUFBQWZGY1NKQUFBQURVbEVRVlI0Mm1QNHo4RHdId0FGQUFIL1ZzY3ZE" +
                "UUFBQUFCSlJVNUVya0pnZ2cbXBtbMzg6MjoxOTI6MjM4OjEyOW0gICAgICAgICAgICAgICAgICAgICAgICAg" +
                "ICAgICAgICAgICAgICD0jruuzIXMhduZG1szOW0K",
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var view: TerminalView? = null
        var bitmap: Bitmap? = null
        instrumentation.runOnMainSync {
            val terminal = TerminalView(ApplicationProvider.getApplicationContext<Context>()).apply {
                showDemoOnAttach = false
            }
            terminal.measure(
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            )
            terminal.layout(0, 0, 800, 480)
            terminal.feed(bytes)
            val rendered = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888)
            terminal.draw(Canvas(rendered))
            view = terminal
            bitmap = rendered
        }

        try {
            val pixels = IntArray(800 * 480)
            bitmap!!.getPixels(pixels, 0, 800, 0, 0, 800, 480)
            val redPixels = pixels.count(::isRed)
            assertTrue("Kitty placeholder image was not drawn", redPixels > 0)
        } finally {
            instrumentation.runOnMainSync { view?.dispose() }
            bitmap?.recycle()
        }
    }

    @Test
    fun kittyPlaceholderImageSpanningRowsHasNoSeams() {
        // tmux forces Unicode placeholders, so an image is split into one placement per row.
        // Adjacent row strips must tile without gaps even when the cell height is fractional.
        val rgb = ByteArray(10 * 40 * 3).also { for (i in it.indices step 3) it[i] = 0xff.toByte() }
        val sequence = buildString {
            append("\u001b[2J\u001b[H")
            append("\u001b_Ga=T,t=d,f=24,i=42,s=10,v=40,U=1,c=1,r=8,q=2;")
            append(Base64.getEncoder().encodeToString(rgb))
            append("\u001b\\\u001b[38;5;42m")
            val rowMarks = listOf("̅", "̍", "̎", "̐", "̒", "̽", "̾", "̿")
            rowMarks.forEachIndexed { row, mark -> append("\u001b[${row + 1};1H􎻮").append(mark) }
            append("\u001b[m")
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var view: TerminalView? = null
        var bitmap: Bitmap? = null
        instrumentation.runOnMainSync {
            val terminal = TerminalView(ApplicationProvider.getApplicationContext<Context>()).apply {
                showDemoOnAttach = false
            }
            terminal.measure(
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            )
            terminal.layout(0, 0, 800, 800)
            terminal.feed(sequence)
            val rendered = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888)
            terminal.draw(Canvas(rendered))
            view = terminal
            bitmap = rendered
        }

        try {
            val pixels = IntArray(800 * 800)
            bitmap!!.getPixels(pixels, 0, 800, 0, 0, 800, 800)
            val redRows = (0 until 800).filter { y -> (0 until 800).any { x -> isRed(pixels[y * 800 + x]) } }
            assertTrue("Kitty placeholder image was not drawn", redRows.isNotEmpty())
            val centerX = (0 until 800).first { x -> isRed(pixels[redRows.first() * 800 + x]) } + 1
            val seams = (redRows.first()..redRows.last()).filterNot { y -> isRed(pixels[y * 800 + centerX]) }
            assertTrue("Seams between image row strips at y=$seams", seams.isEmpty())
        } finally {
            instrumentation.runOnMainSync { view?.dispose() }
            bitmap?.recycle()
        }
    }

    private fun isRed(color: Int): Boolean {
        val red = (color shr 16) and 0xff
        val green = (color shr 8) and 0xff
        val blue = color and 0xff
        return red > 200 && green < 80 && blue < 80
    }
}
