package com.dlawregiets.baassh.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RedirectPolicyTest {
    @Test
    fun resolvesRelativeLocationOnGithub() {
        assertEquals(
            "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/other.apk",
            RedirectPolicy.next(
                "https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk",
                "other.apk",
            ),
        )
    }

    @Test
    fun allowsGithubAssetHosts() {
        assertEquals(
            "https://objects.githubusercontent.com/asset",
            RedirectPolicy.next("https://github.com/x", "https://objects.githubusercontent.com/asset"),
        )
        assertEquals(
            "https://release-assets.githubusercontent.com/asset",
            RedirectPolicy.next(
                "https://github.com/x",
                "https://release-assets.githubusercontent.com/asset",
            ),
        )
    }

    @Test
    fun rejectsDisallowedTargets() {
        assertNull(RedirectPolicy.next("https://github.com/x", "http://github.com/x"))
        assertNull(RedirectPolicy.next("https://github.com/x", "https://evil.example/x"))
        assertNull(RedirectPolicy.next("https://github.com/x", null))
        assertNull(RedirectPolicy.next("https://github.com/x", "https://github.com@evil.example/x"))
    }

    @Test
    fun hopLimitIsFive() {
        assertEquals(5, RedirectPolicy.MAX_HOPS)
    }
}
