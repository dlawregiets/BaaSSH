package com.dlawregiets.baassh.core.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import com.dlawregiets.baassh.core.update.InstallResultReceiver.Companion.PRIVATE_ACTION
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CHUNK_BYTES = 64 * 1024

internal class Sha256Accumulator {
    private val digest = MessageDigest.getInstance("SHA-256")

    fun update(bytes: ByteArray, offset: Int, length: Int) = digest.update(bytes, offset, length)

    fun hex(): String = digest.digest().joinToString("") { "%02x".format(it) }
}

/** The install must never start unless both the size and the digest match the API report. */
internal fun matchesAsset(update: Update, sha256Hex: String, byteCount: Long): Boolean =
    byteCount == update.sizeBytes && sha256Hex == update.sha256

class ApkInstaller(
    private val context: Context,
    private val expectedSignerSha256: String = ReleaseSigner.EXPECTED_SHA256,
) {
    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * Downloads the APK to a private cache file, checks its size, digest, signer and
     * version, then streams the verified file into an installer session. The file is
     * deleted on every path.
     */
    suspend fun install(update: Update, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        if (!canInstallPackages()) throw IOException("Install permission is not granted")
        val apkFile = downloadAndVerify(update, onProgress)
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(update.sizeBytes)
            }
            val session = installer.openSession(installer.createSession(params))
            try {
                apkFile.inputStream().use { input ->
                    session.openWrite("base.apk", 0, update.sizeBytes).use { out ->
                        input.copyTo(out, CHUNK_BYTES)
                        session.fsync(out)
                    }
                }
                session.commit(
                    PendingIntent.getBroadcast(
                        context,
                        0,
                        Intent(context, InstallResultReceiver::class.java).setAction(PRIVATE_ACTION),
                        // Mutable: the system fills in the status extras.
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ).intentSender,
                )
            } catch (t: Throwable) {
                runCatching { session.abandon() }
                throw t
            } finally {
                session.close()
            }
        } finally {
            apkFile.delete()
        }
    }

    /**
     * Downloads and verifies an update, returning the private cache file. Callers must
     * delete the file. Throws [IOException] before anything is handed to the installer.
     */
    suspend fun downloadAndVerify(update: Update, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val apkFile = File(context.cacheDir, "update-${UUID.randomUUID()}.apk")
        try {
            val accumulator = Sha256Accumulator()
            val written = apkFile.outputStream().use { out ->
                download(update, accumulator, out, onProgress)
            }
            if (!matchesAsset(update, accumulator.hex(), written)) {
                throw IOException("Downloaded APK does not match its digest")
            }
            val archive = context.packageManager.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
            val signers = archive?.signingInfo?.apkContentsSigners
            val certDer = if (signers?.size == 1) signers.single().toByteArray() else null
            val rejection = DownloadedApkVerifier.verify(
                update,
                archive?.longVersionCode ?: -1,
                certDer,
                expectedSignerSha256,
            )
            if (rejection != null) throw IOException(rejection)
            apkFile
        } catch (t: Throwable) {
            apkFile.delete()
            throw t
        }
    }

    private fun download(
        update: Update,
        accumulator: Sha256Accumulator,
        out: OutputStream,
        onProgress: (Int) -> Unit,
    ): Long {
        var url = update.downloadUrl
        var hops = 0
        while (true) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "BaaSSH")
                val code = connection.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    val next = RedirectPolicy.next(url, connection.getHeaderField("Location"))
                    if (next == null) throw IOException("Redirect to a disallowed host")
                    hops += 1
                    if (hops > RedirectPolicy.MAX_HOPS) throw IOException("Too many redirects")
                    url = next
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    connection.errorStream?.close()
                    throw IOException("Download failed with HTTP $code")
                }
                val buffer = ByteArray(CHUNK_BYTES)
                var total = 0L
                connection.inputStream.use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (total + read > update.sizeBytes) throw IOException("Download is longer than expected")
                        accumulator.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        total += read
                        onProgress((total * 100 / update.sizeBytes).toInt())
                    }
                }
                return total
            } finally {
                connection.disconnect()
            }
        }
    }
}
