package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val LATEST_RELEASE = """
{"tag_name":"v0.6.45","draft":false,"prerelease":false,"assets":[
 {"name":"baassh-0.6.45-45.apk","size":19785607,
  "digest":"sha256:0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef",
  "browser_download_url":"https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh-0.6.45-45.apk"}]}
"""

class ReleaseTest {
    @Test
    fun parsesNewerRelease() {
        val update = parseRelease(LATEST_RELEASE, currentVersionCode = 6044)!!
        assertEquals("0.6.45", update.versionName)
        assertEquals(6045, update.versionCode)
        assertEquals(19_785_607L, update.sizeBytes)
        assertEquals("0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef", update.sha256)
        assertEquals(
            "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh-0.6.45-45.apk",
            update.downloadUrl,
        )
    }

    @Test
    fun returnsNullForSameOrOlderVersion() {
        assertNull(parseRelease(LATEST_RELEASE, currentVersionCode = 6045))
        assertNull(parseRelease(LATEST_RELEASE, currentVersionCode = 6046))
    }

    @Test
    fun returnsNullForNonReleaseTags() {
        assertNull(parseRelease(LATEST_RELEASE.replace("v0.6.45", "0.6.45"), 6044))
        assertNull(parseRelease(LATEST_RELEASE.replace("v0.6.45", "v0.7.0-beta1"), 6044))
        assertNull(parseRelease(LATEST_RELEASE.replace("v0.6.45", "v0.7"), 6044))
    }

    @Test
    fun returnsNullUnlessExactlyOneApkAsset() {
        assertNull(parseRelease(LATEST_RELEASE.replace(".apk", ".apk.sig"), 6044))
        // Two APKs are ambiguous: never guess which one to install.
        val two = LATEST_RELEASE.replace(
            """]}""",
            """,{"name":"other.apk","size":1,"digest":"sha256:${"0".repeat(64)}",
                 "browser_download_url":"https://github.com/x/other.apk"}]}""",
        )
        assertNull(parseRelease(two, 6044))
    }

    @Test
    fun returnsNullWithoutUsableDigest() {
        assertNull(parseRelease(LATEST_RELEASE.replace("sha256:0fa8", "sha512:0fa8"), 6044))
        assertNull(
            parseRelease(
                LATEST_RELEASE.replace(
                    "\"sha256:0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef\"",
                    "null",
                ),
                6044,
            ),
        )
        assertNull(parseRelease(LATEST_RELEASE.replace("0fa8dc07", "0fa8dc0g"), 6044))
    }

    @Test
    fun returnsNullForOversizedOrEmptyAsset() {
        assertNull(parseRelease(LATEST_RELEASE.replace("19785607", "104857601"), 6044))
        assertNull(parseRelease(LATEST_RELEASE.replace("19785607", "0"), 6044))
    }

    @Test
    fun returnsNullForMalformedJson() {
        assertNull(parseRelease("not json", 6044))
        assertNull(parseRelease("""{"assets":[]}""", 6044))
    }

    @Test
    fun versionCodeMatchesTheBuildFormula() {
        assertEquals(6045, versionCodeOf("v0.6.45"))
        assertEquals(7_000_000, versionCodeOf("v7.0.0"))
        assertNull(versionCodeOf("v0.6"))
    }
    @Test
    fun acceptsDownloadUrlForItsReleaseTag() {
        assertTrue(
            allowedDownloadUrl(
                "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh-0.6.45-45.apk",
                "v0.6.45",
            ),
        )
    }

    @Test
    fun rejectsDownloadUrlsOutsideTheRelease() {
        val prefix = "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/"
        val bad = listOf(
            "http://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk",
            "https://evil.example/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk",
            "https://github.com/other/BaaSSH/releases/download/v0.6.45/baassh.apk",
            "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.46/baassh.apk",
            "${prefix}baassh.apk?download=1",
            "${prefix}baassh.apk#frag",
            "${prefix}../v0.6.46/baassh.apk",
            "https://github.com@evil.example/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk",
        )
        bad.forEach { url -> assertFalse(url, allowedDownloadUrl(url, "v0.6.45")) }
    }

    @Test
    fun parseReleaseRejectsDisallowedDownloadUrl() {
        val bad = LATEST_RELEASE.replace(
            "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh-0.6.45-45.apk",
            "https://evil.example/baassh.apk",
        )
        assertNull(parseRelease(bad, 6044))
    }

}
