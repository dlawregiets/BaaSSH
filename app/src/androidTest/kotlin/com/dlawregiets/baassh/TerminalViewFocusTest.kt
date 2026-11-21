package com.dlawregiets.baassh

import android.widget.FrameLayout
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dlawregiets.baassh.core.terminal.TerminalView
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TerminalViewFocusTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun terminalReclaimsFocusAfterTabSwitch() {
        lateinit var view: TerminalView
        lateinit var root: FrameLayout
        composeRule.runOnUiThread {
            root = FrameLayout(composeRule.activity)
            view = TerminalView(composeRule.activity).apply { showDemoOnAttach = false }
            composeRule.activity.setContentView(root)
            root.addView(
                view,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        composeRule.waitForIdle()
        assertTrue("terminal should focus when attached", hasFocus(view))

        // Leaving and returning to the terminal tab detaches and reattaches the
        // AndroidView. The IME must still have a focused editor afterwards.
        composeRule.runOnUiThread {
            root.removeView(view)
            root.addView(
                view,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        composeRule.waitForIdle()
        assertTrue("terminal should refocus after reattaching", hasFocus(view))
    }

    private fun hasFocus(view: TerminalView): Boolean {
        var focused = false
        composeRule.runOnUiThread { focused = view.hasFocus() }
        return focused
    }
}
