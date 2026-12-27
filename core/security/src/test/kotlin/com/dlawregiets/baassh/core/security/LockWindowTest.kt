package com.dlawregiets.baassh.core.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockWindowTest {
    private var clock = 0L
    private val window = LockWindow(timeoutMs = 300_000, now = { clock })

    @Test
    fun activeUntilDeadline() {
        window.begin()
        assertTrue(window.isActive())
        clock = 299_999
        assertTrue(window.isActive())
        clock = 300_001
        assertTrue(window.relock())
        assertFalse(window.isActive())
    }

    @Test
    fun endClearsWindow() {
        window.begin()
        window.end()
        assertFalse(window.isActive())
        assertFalse(window.relock())
    }

    @Test
    fun relockWithoutBeginIsFalse() {
        assertFalse(window.relock())
    }
}
