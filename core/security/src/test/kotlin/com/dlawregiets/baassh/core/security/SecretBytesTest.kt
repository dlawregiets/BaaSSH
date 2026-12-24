package com.dlawregiets.baassh.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SecretBytesTest {
    @Test
    fun copyAndUseSeeTheBytes() {
        val raw = "secret-value".toByteArray()
        val secret = SecretBytes(raw)
        assertArrayEquals(raw, secret.copy())
        var seen = ByteArray(0)
        secret.use { seen = it.copyOf() }
        assertArrayEquals(raw, seen)
    }

    @Test
    fun closeZeroesTheBackingArray() {
        val raw = "secret-value".toByteArray()
        val secret = SecretBytes(raw)
        secret.close()
        assertArrayEquals(ByteArray(raw.size), secret.copy())
        assertEquals(0, raw.count { it != 0.toByte() })
    }
}
