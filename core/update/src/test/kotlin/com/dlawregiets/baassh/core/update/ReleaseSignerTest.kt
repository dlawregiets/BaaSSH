package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class ReleaseSignerTest {
    @Test
    fun matchesKnownDigest() {
        val der = "test certificate bytes".toByteArray()
        val sha =
            MessageDigest
                .getInstance("SHA-256")
                .digest(der)
                .joinToString("") { "%02x".format(it) }
        assertTrue(ReleaseSigner.matches(der, sha))
    }

    @Test
    fun rejectsWrongDigest() {
        assertFalse(ReleaseSigner.matches(byteArrayOf(1), "00".repeat(32)))
    }

    @Test
    fun rejectsMalformedExpectedDigest() {
        assertFalse(ReleaseSigner.matches(byteArrayOf(1), "abc"))
        assertFalse(ReleaseSigner.matches(byteArrayOf(1), "A".repeat(64)))
    }
}
