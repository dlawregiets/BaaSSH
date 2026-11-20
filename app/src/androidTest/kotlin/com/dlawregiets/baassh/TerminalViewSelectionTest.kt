package com.dlawregiets.baassh

import android.content.Context
import android.app.Instrumentation
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.terminal.TerminalView
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TerminalViewSelectionTest {

    /** Feeds text so there are real words to select, laid out at a known size. */
    private fun newTerminal(
        instrumentation: Instrumentation,
    ): TerminalView {
        var view: TerminalView? = null
        instrumentation.runOnMainSync {
            view = TerminalView(ApplicationProvider.getApplicationContext<Context>()).apply {
                showDemoOnAttach = false
                measure(
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                layout(0, 0, 800, 800)
            }
            view!!.feed("hello world\nselect this word\ncopy me")
        }
        return view!!
    }

    private fun motion(action: Int, x: Float, y: Float): MotionEvent =
        MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), action, x, y, 0)

    private fun dispatch(instrumentation: Instrumentation, view: TerminalView, event: MotionEvent) {
        instrumentation.runOnMainSync { view.dispatchTouchEvent(event) }
    }

    @Test
    fun longPressSelectsText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val view = newTerminal(instrumentation)
        var selected: String? = null
        instrumentation.runOnMainSync { view.onSelectionChanged = { selected = it } }

        dispatch(instrumentation, view, motion(MotionEvent.ACTION_DOWN, 20f, 20f))
        SystemClock.sleep(600) // past the 500 ms long-press threshold
        dispatch(instrumentation, view, motion(MotionEvent.ACTION_MOVE, 120f, 20f))
        SystemClock.sleep(120)
        dispatch(instrumentation, view, motion(MotionEvent.ACTION_UP, 120f, 20f))
        instrumentation.waitForIdleSync()

        assertNotNull("long-press should produce a selection", selected)
        assertTrue("selected text should be non-empty", selected!!.isNotEmpty())
        instrumentation.runOnMainSync { view.dispose() }
    }

    @Test
    fun selectionSurvivesLayoutChangeDuringGesture() {
        // A terminal resize mid-selection (IME show/hide, selection-strip overlay)
        // must not clear or invalidate the selection. The engine resize is deferred
        // while a selection is live, then re-applied on clearSelection().
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val view = newTerminal(instrumentation)
        var selected: String? = null
        instrumentation.runOnMainSync { view.onSelectionChanged = { selected = it } }

        dispatch(instrumentation, view, motion(MotionEvent.ACTION_DOWN, 20f, 20f))
        SystemClock.sleep(600)
        dispatch(instrumentation, view, motion(MotionEvent.ACTION_MOVE, 120f, 20f))
        SystemClock.sleep(120)
        // Change the layout while the gesture is still in progress.
        instrumentation.runOnMainSync { view.layout(0, 0, 800, 600) }
        instrumentation.waitForIdleSync()
        dispatch(instrumentation, view, motion(MotionEvent.ACTION_UP, 120f, 20f))
        instrumentation.waitForIdleSync()

        assertNotNull("selection must survive a mid-gesture layout change", selected)
        instrumentation.runOnMainSync { view.clearSelection(); view.dispose() }
    }
}