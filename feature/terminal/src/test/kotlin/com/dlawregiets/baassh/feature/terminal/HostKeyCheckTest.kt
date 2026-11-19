package com.dlawregiets.baassh.feature.terminal

import com.dlawregiets.baassh.core.data.KnownHost
import org.junit.Assert.assertEquals
import org.junit.Test

class HostKeyCheckTest {
    private fun known(type: String, fp: String) = KnownHost("h:22:$type", "h", 22, type, fp, 0, 0)

    @Test
    fun firstContactIsUnknown() =
        assertEquals(HostKeyVerdict.Unknown, HostKeyCheck.evaluate(emptyList(), "ssh-ed25519", "SHA256:a"))

    @Test
    fun matchingKeyIsTrusted() =
        assertEquals(HostKeyVerdict.Trusted, HostKeyCheck.evaluate(listOf(known("ssh-ed25519", "SHA256:a")), "ssh-ed25519", "SHA256:a"))

    @Test
    fun sameTypeDifferentFingerprintIsMismatch() =
        assertEquals(HostKeyVerdict.Mismatch, HostKeyCheck.evaluate(listOf(known("ssh-ed25519", "SHA256:a")), "ssh-ed25519", "SHA256:b"))

    @Test
    fun knownHostPresentingAnotherKeyTypeIsNotFirstUse() =
        assertEquals(HostKeyVerdict.TypeChanged, HostKeyCheck.evaluate(listOf(known("ssh-ed25519", "SHA256:a")), "ssh-rsa", "SHA256:x"))

    @Test
    fun anyTrustedTypeMatchingIsTrusted() =
        assertEquals(
            HostKeyVerdict.Trusted,
            HostKeyCheck.evaluate(listOf(known("ssh-ed25519", "SHA256:a"), known("ssh-rsa", "SHA256:r")), "ssh-rsa", "SHA256:r"),
        )

    @Test
    fun missingOrUnknownKeyIsBlocked() {
        assertEquals(HostKeyVerdict.Missing, HostKeyCheck.evaluate(emptyList(), "", ""))
        assertEquals(HostKeyVerdict.Missing, HostKeyCheck.evaluate(emptyList(), "unknown", ""))
        assertEquals(HostKeyVerdict.Missing, HostKeyCheck.evaluate(emptyList(), "ssh-ed25519", ""))
    }
}
