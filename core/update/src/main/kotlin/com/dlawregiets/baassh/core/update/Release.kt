package com.dlawregiets.baassh.core.update

import java.net.URI
import org.json.JSONObject

/** A published release whose APK is newer than the running one. */
data class Update(
    val versionName: String,
    val versionCode: Int,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
)

private val RELEASE_TAG = Regex("""^v(\d+)\.(\d+)\.(\d+)$""")
private val SHA256_DIGEST = Regex("""^sha256:([0-9a-f]{64})$""")
private const val MAX_APK_BYTES = 100L * 1024 * 1024
private const val DOWNLOAD_PREFIX = "https://github.com/dlawregiets/BaaSSH/releases/download/"

/**
 * The same formula as `versionCode` in `app/build.gradle.kts`. Keep the two in
 * step: a divergence here offers or hides the wrong update.
 */
fun versionCodeOf(tag: String): Int? {
    val groups = RELEASE_TAG.matchEntire(tag)?.groupValues ?: return null
    val major = groups[1].toIntOrNull() ?: return null
    val minor = groups[2].toIntOrNull() ?: return null
    val patch = groups[3].toIntOrNull() ?: return null
    val code = major * 1_000_000L + minor * 1_000L + patch
    return if (code > Int.MAX_VALUE) null else code.toInt()
}

internal fun allowedDownloadUrl(url: String, tag: String): Boolean {
    if (!RELEASE_TAG.matches(tag)) return false
    return try {
        val uri = URI(url)
        val prefix = "/dlawregiets/BaaSSH/releases/download/$tag/"
        val rawPath = uri.rawPath ?: return false
        if (!rawPath.startsWith(prefix)) return false
        val name = rawPath.removePrefix(prefix)
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("github.com", ignoreCase = true) &&
            uri.port == -1 &&
            uri.userInfo == null &&
            uri.query == null &&
            uri.fragment == null &&
            name.isNotEmpty() &&
            !name.contains('/') &&
            !name.contains('%') &&
            name.endsWith(".apk")
    } catch (e: Exception) {
        false
    }
}

/** Returns `null` for "no newer usable release", never throws. */
fun parseRelease(json: String, currentVersionCode: Int): Update? =
    runCatching { readRelease(json, currentVersionCode) }.getOrNull()

private fun readRelease(json: String, currentVersionCode: Int): Update? {
    val root = JSONObject(json)
    if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
    val tag = root.optString("tag_name")
    val versionCode = versionCodeOf(tag) ?: return null
    if (versionCode <= currentVersionCode) return null

    val assets = root.optJSONArray("assets") ?: return null
    val apks = (0 until assets.length())
        .mapNotNull { assets.optJSONObject(it) }
        .filter { it.optString("name").endsWith(".apk") }
    // More than one APK is ambiguous; install neither rather than guess.
    if (apks.size != 1) return null

    val asset = apks.single()
    val size = asset.optLong("size", 0)
    if (size <= 0 || size > MAX_APK_BYTES) return null
    val sha256 = SHA256_DIGEST.matchEntire(asset.optString("digest"))?.groupValues?.get(1) ?: return null
    val downloadUrl = asset.optString("browser_download_url")
    if (!downloadUrl.startsWith(DOWNLOAD_PREFIX) || !allowedDownloadUrl(downloadUrl, tag)) return null

    return Update(
        versionName = tag.removePrefix("v"),
        versionCode = versionCode,
        downloadUrl = downloadUrl,
        sizeBytes = size,
        sha256 = sha256,
    )
}
