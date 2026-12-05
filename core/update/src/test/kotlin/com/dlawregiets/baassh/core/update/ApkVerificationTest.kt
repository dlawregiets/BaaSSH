package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkVerificationTest {
    private val update = Update(
        versionName = "0.6.45",
        versionCode = 6045,
        downloadUrl = "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk",
        sizeBytes = 19_785_607L,
        sha256 = "0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef",
    )

    @Test
    fun acceptsMatchingSizeAndDigest() {
        assertTrue(matchesAsset(update, update.sha256, update.sizeBytes))
    }

    @Test
    fun rejectsShortOrLongDownload() {
        assertFalse(matchesAsset(update, update.sha256, update.sizeBytes - 1))
        assertFalse(matchesAsset(update, update.sha256, 19_785_608L))
    }

    @Test
    fun rejectsDifferentDigest() {
        assertFalse(matchesAsset(update, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", update.sizeBytes))
    }
}
