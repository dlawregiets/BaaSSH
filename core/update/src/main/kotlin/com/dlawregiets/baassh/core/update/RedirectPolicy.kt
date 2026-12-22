package com.dlawregiets.baassh.core.update

import java.net.URI

internal object RedirectPolicy {
    const val MAX_HOPS = 5

    private val ALLOWED_HOSTS =
        setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )

    fun next(
        currentUrl: String,
        location: String?,
    ): String? {
        if (location.isNullOrBlank()) return null
        return try {
            val target = URI(currentUrl).resolve(location)
            val host = target.host?.lowercase()
            val allowed =
                target.scheme.equals("https", ignoreCase = true) &&
                    host in ALLOWED_HOSTS &&
                    target.userInfo == null &&
                    (target.port == -1 || target.port == 443)
            if (allowed) target.toString() else null
        } catch (e: Exception) {
            null
        }
    }
}
