package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertEquals
import org.junit.Test

class Sha256AccumulatorTest {
    @Test
    fun hashesAcrossChunks() {
        val accumulator = Sha256Accumulator()
        accumulator.update("a".toByteArray(), 0, 1)
        accumulator.update("bc".toByteArray(), 0, 2)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", accumulator.hex())
    }

    @Test
    fun respectsOffsetAndLength() {
        val accumulator = Sha256Accumulator()
        val bytes = "xabcx".toByteArray()
        accumulator.update(bytes, 1, 3)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", accumulator.hex())
    }
}
