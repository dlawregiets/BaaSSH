package com.dlawregiets.baassh.feature.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShortcutKeysTest {
    @Test
    fun ctrlLetterProducesControlByte() {
        assertArrayEquals(byteArrayOf(0x01), ShortcutKeys.parse("ctrl-a"))
        assertArrayEquals(byteArrayOf(0x04), ShortcutKeys.parse("Ctrl-D"))
        assertArrayEquals(byteArrayOf(0x1a), ShortcutKeys.parse("c-z"))
    }

    @Test
    fun combosSendChordsInOrder() {
        assertArrayEquals(byteArrayOf(0x01, 'd'.code.toByte()), ShortcutKeys.parse("ctrl-a d"))
        assertArrayEquals(byteArrayOf(0x01, 0x04), ShortcutKeys.parse("ctrl-a ctrl-d"))
    }

    @Test
    fun altSendsEscapePrefix() {
        assertArrayEquals(byteArrayOf(0x1b, 'x'.code.toByte()), ShortcutKeys.parse("alt-x"))
    }

    @Test
    fun namedKeysProduceTerminalSequences() {
        assertArrayEquals(byteArrayOf(0x1b), ShortcutKeys.parse("esc"))
        assertArrayEquals(byteArrayOf(0x09), ShortcutKeys.parse("tab"))
        assertArrayEquals(byteArrayOf(0x0d), ShortcutKeys.parse("enter"))
        assertArrayEquals(byteArrayOf(0x1b, '['.code.toByte(), 'A'.code.toByte()), ShortcutKeys.parse("up"))
        assertArrayEquals(byteArrayOf(0x1b, '['.code.toByte(), 'H'.code.toByte()), ShortcutKeys.parse("home"))
    }

    @Test
    fun unknownOrBlankSpecsAreRejected() {
        assertNull(ShortcutKeys.parse(""))
        assertNull(ShortcutKeys.parse("   "))
        assertNull(ShortcutKeys.parse("ctrl-"))
        assertNull(ShortcutKeys.parse("ctrl-a frobnicate"))
        assertNull(ShortcutKeys.parse("frob"))
    }

    @Test
    fun payloadRoundTripsThroughDescribe() {
        val payload = ShortcutKeys.toPayload(ShortcutKeys.parse("ctrl-a d")!!)
        assertEquals("Ctrl-A d", ShortcutKeys.describePayload(payload).trim())
    }
}
