package dev.sk2andy.materialbrowser.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

class FocusUpdateFileProvider : FileProvider()

/** Download only fork release assets into private cache, then verify digest, package and signer. */
internal object FocusUpdateInstaller {
    private val allowedHosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")
    private const val MAX_BYTES = 350L * 1024 * 1024

    suspend fun download(context: Context, update: AvailableAppUpdate): File = withContext(Dispatchers.IO) {
        check(update.sha256.matches(Regex("[0-9a-fA-F]{64}"))) { "Missing update checksum" }
        val dir = File(context.cacheDir, "focus_updates").apply { mkdirs() }
        val temp = File(dir, "pending.apk")
        temp.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        var success = false
        try {
            var url = URL(update.downloadUrl)
            check(url.host.equals("github.com", true) && url.path.startsWith("/AyoubSabounji/candy-browser/releases/download/"))
            var received = false
            for (attempt in 0..5) {
                ensureActive()
                check(url.protocol == "https" && url.host.lowercase(java.util.Locale.ROOT) in allowedHosts && url.userInfo == null)
                val connection = url.openConnection() as HttpsURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 15000
                    connection.readTimeout = 30000
                    val status = connection.responseCode
                    if (status in 300..399) {
                        val location = requireNotNull(connection.getHeaderField("Location"))
                        url = URL(url, location)
                        continue
                    }
                    check(status == 200) { "Update server returned $status" }
                    check(connection.contentLengthLong <= MAX_BYTES)
                    var total = 0L
                    connection.inputStream.use { input ->
                        temp.outputStream().buffered().use { output ->
                            val bytes = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val count = input.read(bytes)
                                if (count < 0) break
                                total += count
                                check(total <= MAX_BYTES)
                                digest.update(bytes, 0, count)
                                output.write(bytes, 0, count)
                            }
                        }
                    }
                    check(total > 0)
                    received = true
                    break
                } finally { connection.disconnect() }
            }
            check(received)
            val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            check(actual.equals(update.sha256, true)) { "Update checksum mismatch" }
            verifyPackage(context, temp)
            success = true
            temp
        } finally { if (!success) temp.delete() }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(context: Context, file: File) {
        val manager = context.packageManager
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = manager.getPackageInfo(context.packageName, flag)
        val candidate = requireNotNull(manager.getPackageArchiveInfo(file.absolutePath, flag))
        check(candidate.packageName == context.packageName) { "Update package mismatch" }
        fun code(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        fun signers(info: PackageInfo): Set<String> {
            val certs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
            return certs.orEmpty().map { signature -> MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) } }.toSet()
        }
        check(code(candidate) > code(installed)) { "Update is not newer" }
        val currentSigners = signers(installed)
        check(currentSigners.isNotEmpty() && currentSigners == signers(candidate)) { "Update signing key mismatch" }
    }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".focusupdates", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, AvailableAppUpdate.APK_MIME_TYPE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
