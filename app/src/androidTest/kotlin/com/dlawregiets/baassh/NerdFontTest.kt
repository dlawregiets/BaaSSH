package com.dlawregiets.baassh

import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NerdFontTest {
    @Test
    fun bundledFontContainsNerdGlyphs() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val typeface = Typeface.createFromAsset(
            context.assets,
            "fonts/JetBrainsMonoNerdFontMono-Regular.ttf",
        )
        val paint = Paint().apply {
            this.typeface = typeface
            textSize = 32f
        }
        assertTrue("powerline glyph missing", paint.hasGlyph("\ue0b0"))
        assertTrue("nerd icon glyph missing", paint.hasGlyph("\uf07b"))
    }
}
