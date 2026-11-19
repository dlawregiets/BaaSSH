package com.dlawregiets.baassh.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalKeyMappingTest {
    @Test
    fun lettersMapToControlBytes() {
        assertEquals(0x03.toByte(), controlByteFor('c'))
        assertEquals(0x03.toByte(), controlByteFor('C'))
        assertEquals(0x01.toByte(), controlByteFor('a'))
        assertEquals(0x1a.toByte(), controlByteFor('z'))
    }

    @Test
    fun imeNewlinesBecomeCarriageReturns() {
        assertEquals("cmd\r", normalizeCommittedText("cmd\n"))
        assertEquals("a\rb", normalizeCommittedText("a\r\nb"))
        assertEquals("a\rb", normalizeCommittedText("a\nb"))
    }

    @Test
    fun punctuationAndSpaceMap() {
        assertEquals(0x00.toByte(), controlByteFor(' '))
        assertEquals(0x1b.toByte(), controlByteFor('['))
        assertEquals(0x1c.toByte(), controlByteFor('\\'))
        assertEquals(0x1d.toByte(), controlByteFor(']'))
        assertEquals(0x1e.toByte(), controlByteFor('^'))
        assertEquals(0x1f.toByte(), controlByteFor('_'))
        assertEquals(0x7f.toByte(), controlByteFor('?'))
        assertNull(controlByteFor('1'))
    }
}
