package com.dlawregiets.baassh.core.update

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `com.sun.net.httpserver` is not on the Android unit-test compile classpath, so
 * this answers exactly one request from a plain socket.
 */
private class StubServer(
    private val status: Int,
    private val body: String,
    private val responseHeaders: Map<String, String> = emptyMap(),
) : AutoCloseable {
    val headers = mutableMapOf<String, String>()
    private val socket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}/releases/latest"

    init {
        thread(isDaemon = true) {
            socket.accept().use { connection ->
                val reader = connection.getInputStream().bufferedReader()
                var line = reader.readLine()
                while (!line.isNullOrEmpty()) {
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).trim()] = line.substring(colon + 1).trim()
                    line = reader.readLine()
                }
                val bytes = body.toByteArray()
                val reason = when (status) {
                    200 -> "OK"
                    302 -> "Found"
                    else -> "Error"
                }
                val extra = responseHeaders.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
                connection.getOutputStream().apply {
                    write("HTTP/1.1 $status $reason\r\nContent-Length: ${bytes.size}\r\n${extra}Connection: close\r\n\r\n".toByteArray())
                    write(bytes)
                    flush()
                }
            }
        }
    }

    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    override fun close() = socket.close()
}

class UpdateCheckerTest {
    private val release = """
        {"tag_name":"v0.6.45","assets":[{"name":"baassh-0.6.45-45.apk","size":19785607,
         "digest":"sha256:0fa8dc0766d9d2754ac46164853da549efe55250ed636e37eadfdc3b2d6577ef",
         "browser_download_url":"https://github.com/dlawregiets/BaaSSH/releases/download/v0.6.45/baassh.apk"}]}
    """

    @Test
    fun returnsUpdateForNewerRelease() {
        StubServer(200, release).use { server ->
            val update = runBlocking { UpdateChecker(server.url).checkForUpdate(6044) }
            assertEquals(6045, update?.versionCode)
        }
    }

    @Test
    fun returnsNullWhenUpToDate() {
        StubServer(200, release).use { server ->
            assertNull(runBlocking { UpdateChecker(server.url).checkForUpdate(6045) })
        }
    }

    @Test
    fun sendsGitHubHeaders() {
        StubServer(200, release).use { server ->
            runBlocking { UpdateChecker(server.url).checkForUpdate(6044) }
            assertEquals("application/vnd.github+json", server.header("Accept"))
            assertTrue(server.header("User-Agent")!!.isNotEmpty())
        }
    }

    @Test
    fun throwsOnServerError() {
        StubServer(500, "boom").use { server ->
            val failure = runCatching { runBlocking { UpdateChecker(server.url).checkForUpdate(6044) } }
                .exceptionOrNull()
            assertTrue(failure is IOException)
            assertTrue(failure!!.message!!.contains("500"))
        }
    }

    @Test
    fun throwsOnRateLimit() {
        StubServer(403, """{"message":"API rate limit exceeded"}""").use { server ->
            val failure = runCatching { runBlocking { UpdateChecker(server.url).checkForUpdate(6044) } }
                .exceptionOrNull()
            assertTrue(failure is IOException)
        }
    }

    @Test
    fun throwsWhenBodyIsTooLarge() {
        StubServer(200, "x".repeat(1024 * 1024 + 1)).use { server ->
            val failure = runCatching { runBlocking { UpdateChecker(server.url).checkForUpdate(6044) } }
                .exceptionOrNull()
            assertTrue(failure is IOException)
        }
    }
    @Test
    fun throwsOnRedirect() {
        StubServer(200, release).use { target ->
            StubServer(302, "", mapOf("Location" to target.url)).use { redirect ->
                val failure = runCatching { runBlocking { UpdateChecker(redirect.url).checkForUpdate(6044) } }
                    .exceptionOrNull()
                assertTrue(failure is IOException)
                assertTrue(failure!!.message!!.contains("302"))
            }
        }
    }

}
