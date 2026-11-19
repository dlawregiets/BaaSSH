package com.dlawregiets.baassh.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OpenSourceLicensesTest {
    // Unit tests run with the module directory as the working directory. Assets from this
    // module and from :app are merged into the same APK asset tree.
    private val assetRoots = listOf(File("src/main/assets"), File("../../app/src/main/assets"))

    @Test
    fun everyLicenseFileIsBundled() {
        OpenSourceLicenses.entries.flatMap { it.assetPaths }.forEach { path ->
            val found = assetRoots.any { File(it, path).isFile }
            assertTrue("missing bundled license asset: $path", found)
        }
    }

    @Test
    fun everyDistributedComponentIsListed() {
        val expected = setOf(
            "libghostty-vt",
            "libssh2",
            "OpenSSL",
            "SQLCipher for Android",
            "Bouncy Castle",
            "stb_image",
            "JetBrains Mono Nerd Font",
            "iTerm2 Color Schemes",
            "AndroidX, Jetpack Compose, Kotlin",
        )
        assertEquals(expected, OpenSourceLicenses.entries.map { it.name }.toSet())
    }
}
