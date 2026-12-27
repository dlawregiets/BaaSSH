package com.dlawregiets.baassh

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.update.DownloadedApkVerifier
import com.dlawregiets.baassh.core.update.Update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class ApkSignerTest {
    @Test
    fun installedApkMatchesItsOwnSignerAndVersion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val archive =
            context.packageManager.getPackageArchiveInfo(
                context.applicationInfo.sourceDir,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )!!
        val certDer =
            archive.signingInfo!!
                .apkContentsSigners
                .single()
                .toByteArray()
        val actual =
            MessageDigest
                .getInstance("SHA-256")
                .digest(certDer)
                .joinToString("") { "%02x".format(it) }
        val update =
            Update(
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                downloadUrl = "https://github.com/dlawregiets/BaaSSH/releases/download/v${BuildConfig.VERSION_NAME}/baassh.apk",
                sizeBytes = 1,
                sha256 = "0".repeat(64),
            )
        assertNull(
            DownloadedApkVerifier.verify(update, archive.longVersionCode, certDer, actual),
        )
        assertEquals(
            "Downloaded APK is not signed by the release key",
            DownloadedApkVerifier.verify(update, archive.longVersionCode, certDer, "00".repeat(32)),
        )
        assertEquals(
            "Downloaded APK version does not match the release",
            DownloadedApkVerifier.verify(update, archive.longVersionCode + 1, certDer, actual),
        )
    }
}
