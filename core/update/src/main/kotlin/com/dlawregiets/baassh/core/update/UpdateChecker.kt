package com.dlawregiets.baassh.core.update

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_BODY_BYTES = 1024 * 1024

class UpdateChecker(
    private val releasesUrl: String = "https://api.github.com/repos/dlawregiets/BaaSSH/releases/latest",
) {
    /** Returns `null` for "no newer release"; throws [IOException] for any failed check. */
    suspend fun checkForUpdate(currentVersionCode: Int): Update? = withContext(Dispatchers.IO) {
        parseRelease(fetch(), currentVersionCode)
    }

    private fun fetch(): String {
        val connection = URL(releasesUrl).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "BaaSSH")
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                connection.errorStream?.close()
                throw IOException("GitHub returned HTTP $code")
            }
            val bytes = connection.inputStream.use { readBounded(it) }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    // Not InputStream.readNBytes: that is API 33, and minSdk is 28.
    private fun readBounded(input: java.io.InputStream): ByteArray {
        val buffer = ByteArray(MAX_BODY_BYTES + 1)
        var length = 0
        while (length < buffer.size) {
            val read = input.read(buffer, length, buffer.size - length)
            if (read < 0) break
            length += read
        }
        if (length > MAX_BODY_BYTES) throw IOException("GitHub response is too large")
        return buffer.copyOf(length)
    }
}
