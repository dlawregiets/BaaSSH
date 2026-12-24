package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.MessageDigest

class DownloadedApkVerifierTest {
    private val update =
        Update(
            versionName = "0.6.45",
            versionCode = 6045,
            downloadUrl = "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk",
            sizeBytes = 19_785_607L,
            sha256 = "0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef",
        )
    private val der = "test certificate bytes".toByteArray()
    private val hash = MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it) }

    @Test
    fun acceptsTrustedSignerAndMatchingVersion() {
        assertNull(DownloadedApkVerifier.verify(update, 6045, der, hash))
    }

    @Test
    fun rejectsMissingSigner() {
        assertEquals(
            "Downloaded APK has no signer certificate",
            DownloadedApkVerifier.verify(update, 6045, null, hash),
        )
    }

    @Test
    fun rejectsUntrustedSigner() {
        assertEquals(
            "Downloaded APK is not signed by the release key",
            DownloadedApkVerifier.verify(update, 6045, der, "00".repeat(32)),
        )
    }

    @Test
    fun rejectsWrongVersion() {
        assertEquals(
            "Downloaded APK version does not match the release",
            DownloadedApkVerifier.verify(update, 6046, der, hash),
        )
    }
}
