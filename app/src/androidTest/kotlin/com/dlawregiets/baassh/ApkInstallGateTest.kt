package com.dlawregiets.baassh

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dlawregiets.baassh.core.update.ApkInstaller
import com.dlawregiets.baassh.core.update.Update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

private class ApkHttpStub(
    private val response: () -> Response,
) : AutoCloseable {
    data class Response(
        val code: Int,
        val body: ByteArray,
        val headers: Map<String, String> = emptyMap(),
    )

    private val socket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}/baassh.apk"

    init {
        thread(isDaemon = true) {
            runCatching {
                socket.accept().use { connection ->
                    val reader = connection.getInputStream().bufferedReader()
                    reader.readLine()
                    while (true) {
                        val line = reader.readLine()
                        if (line.isNullOrEmpty()) break
                    }
                    val reply = response()
                    val reason =
                        when (reply.code) {
                            200 -> "OK"
                            302 -> "Found"
                            else -> "Error"
                        }
                    val extra = reply.headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
                    connection.getOutputStream().apply {
                        write(
                            (
                                "HTTP/1.1 ${reply.code} $reason\r\n" +
                                    "Content-Length: ${reply.body.size}\r\n" +
                                    "$extra" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(),
                        )
                        write(reply.body)
                        flush()
                    }
                }
            }
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }
}

@RunWith(AndroidJUnit4::class)
class ApkInstallGateTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val apkBytes = File(context.applicationInfo.sourceDir).readBytes()
    private val sha256 =
        MessageDigest
            .getInstance("SHA-256")
            .digest(apkBytes)
            .joinToString("") { "%02x".format(it) }
    private val certDer =
        context.packageManager
            .getPackageArchiveInfo(
                context.applicationInfo.sourceDir,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )!!
            .signingInfo!!
            .apkContentsSigners
            .single()
            .toByteArray()
    private val certHash =
        MessageDigest
            .getInstance("SHA-256")
            .digest(certDer)
            .joinToString("") { "%02x".format(it) }

    private fun update(
        url: String,
        versionCode: Int = BuildConfig.VERSION_CODE,
    ) = Update(
        versionName = BuildConfig.VERSION_NAME,
        versionCode = versionCode,
        downloadUrl = url,
        sizeBytes = apkBytes.size.toLong(),
        sha256 = sha256,
    )

    private fun failure(block: suspend () -> Unit): IOException? =
        runBlocking {
            try {
                block()
                null
            } catch (e: IOException) {
                e
            }
        }

    @Test
    fun untrustedSignerIsRejected() {
        ApkHttpStub { ApkHttpStub.Response(200, apkBytes) }.use { server ->
            val installer = ApkInstaller(context, expectedSignerSha256 = "00".repeat(32))
            val error = failure { installer.downloadAndVerify(update(server.url), {}) }
            assertEquals("Downloaded APK is not signed by the release key", error?.message)
        }
    }

    @Test
    fun wrongVersionIsRejected() {
        ApkHttpStub { ApkHttpStub.Response(200, apkBytes) }.use { server ->
            val installer = ApkInstaller(context, expectedSignerSha256 = certHash)
            val error =
                failure {
                    installer.downloadAndVerify(update(server.url, BuildConfig.VERSION_CODE + 1), {})
                }
            assertEquals("Downloaded APK version does not match the release", error?.message)
        }
    }

    @Test
    fun disallowedRedirectIsRejected() {
        ApkHttpStub {
            ApkHttpStub.Response(302, ByteArray(0), mapOf("Location" to "https://evil.example/baassh.apk"))
        }.use { server ->
            val installer = ApkInstaller(context, expectedSignerSha256 = certHash)
            val error = failure { installer.downloadAndVerify(update(server.url), {}) }
            assertEquals("Redirect to a disallowed host", error?.message)
        }
    }

    @Test
    fun verifiedApkIsReturnedAndCanBeDeleted() {
        ApkHttpStub { ApkHttpStub.Response(200, apkBytes) }.use { server ->
            val installer = ApkInstaller(context, expectedSignerSha256 = certHash)
            val file = runBlocking { installer.downloadAndVerify(update(server.url), {}) }
            try {
                assertTrue(file.exists())
                assertEquals(apkBytes.size.toLong(), file.length())
            } finally {
                file.delete()
            }
        }
    }
}
