package com.muzrc.netpulseai.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.muzrc.netpulseai.BuildConfig
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val fileName: String,
    val apkUrl: String,
    val expectedSizeBytes: Long,
    val expectedSha256: String,
    val releaseNotes: String,
    val updatedAt: String
) {
    val isUpdateAvailable: Boolean
        get() = versionCode > BuildConfig.VERSION_CODE
}

sealed class UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val currentCode: Int) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Pengurus Kemaskini Aplikasi (In-App Updater) selaras dengan version.json GitHub Actions:
 * - Memadam fail APK lama sebelum muat turun baharu (elak saiz berganda / append)
 * - Memaksa header 'Accept-Encoding: identity' sepanjang redirect GitHub Releases
 * - Mengesahkan saiz bait sebenar DAN cincangan SHA-256 sebelum membenarkan pemasangan
 */
class AppUpdateManager(private val context: Context) {

    companion object {
        private const val MAX_REDIRECTS = 6
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_SIZE = 16 * 1024
    }

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val urlWithBust = "${BuildConfig.VERSION_JSON_URL}?t=${System.currentTimeMillis()}"
            val conn = openFollowedConnection(urlWithBust)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val msg = "Gagal semak kemaskini (HTTP $code)."
                    ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.checkForUpdate", msg, urlWithBust)
                    return@withContext UpdateCheckResult.Error(msg)
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)

                val verCode = json.optInt("versionCode", 0)
                val verName = json.optString("versionName", json.optString("latestVersion", ""))
                val fileName = json.optString("fileName", "NetPulse-AI-v$verName-signed.apk")
                val apkUrl = json.optString("apkUrl", json.optString("downloadUrl", ""))
                val sizeBytes = json.optLong("size", -1L)
                val sha256 = json.optString("sha256", "").trim().lowercase()
                val notes = json.optString("releaseNotes", "Penambahbaikan prestasi dan kestabilan.")
                val updatedAt = json.optString("updatedAt", "")

                if (verCode <= 0 || apkUrl.isBlank()) {
                    val msg = "Maklumat version.json tidak lengkap."
                    ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.checkForUpdate", msg, body.take(300))
                    return@withContext UpdateCheckResult.Error(msg)
                }

                val info = UpdateInfo(
                    versionCode = verCode,
                    versionName = verName,
                    fileName = sanitizeFileName(fileName),
                    apkUrl = apkUrl,
                    expectedSizeBytes = sizeBytes,
                    expectedSha256 = sha256,
                    releaseNotes = notes,
                    updatedAt = updatedAt
                )

                if (info.isUpdateAvailable) {
                    UpdateCheckResult.Available(info)
                } else {
                    UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            val msg = "Gagal menghubungi GitHub: ${e.localizedMessage ?: "Ralat rangkaian"}"
            ErrorLogManager.log(ErrorCategory.UPDATE, "AppUpdateManager.checkForUpdate", msg, e)
            UpdateCheckResult.Error(msg)
        }
    }

    /**
     * Muat turun APK secara bersih (overwrite, bukan append) dan sahkan saiz sebenar + SHA-256.
     */
    suspend fun downloadAndVerifyApk(
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply {
            if (!exists()) mkdirs()
        }

        // 1. Bersihkan semua fail lama terlebih dahulu supaya tiada fail bertindih / berganda
        updatesDir.listFiles()?.forEach { old ->
            if (old.isFile) old.delete()
        }

        val partFile = File(updatesDir, "${info.fileName}.part")
        val finalFile = File(updatesDir, info.fileName)
        if (partFile.exists()) partFile.delete()
        if (finalFile.exists()) finalFile.delete()

        var conn: HttpURLConnection? = null
        try {
            conn = openFollowedConnection(info.apkUrl)
            val code = conn.responseCode
            if (code !in 200..299) {
                val msg = "Muat turun ditolak pelayan (HTTP $code)."
                ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.downloadApk", msg, info.apkUrl)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val serverLength = conn.contentLengthLong
            val expectedTotal = when {
                info.expectedSizeBytes > 0L -> info.expectedSizeBytes
                serverLength > 0L -> serverLength
                else -> -1L
            }

            // Semak awal jika Content-Length pelayan sudah pelik/berbeza jauh daripada version.json
            if (info.expectedSizeBytes > 0L && serverLength > 0L && serverLength != info.expectedSizeBytes) {
                val msg = "Saiz fail pelayan ($serverLength B) tidak sepadan dengan saiz rasmi release (${info.expectedSizeBytes} B)."
                ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.downloadApk", msg, info.apkUrl)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReportedPct = -1

            // Tulis baharu (append = false) supaya saiz tidak pernah berganda
            conn.inputStream.use { input ->
                FileOutputStream(partFile, false).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read

                        // Hentikan segera jika aliran melebihi saiz rasmi (perlindungan anti-double size)
                        if (info.expectedSizeBytes > 0L && downloaded > info.expectedSizeBytes) {
                            throw IllegalStateException(
                                "Muat turun dibatalkan: saiz melebihi saiz rasmi GitHub (${info.expectedSizeBytes} B)."
                            )
                        }

                        val pct = if (expectedTotal > 0L) {
                            ((downloaded * 100L) / expectedTotal).toInt().coerceIn(0, 100)
                        } else 0

                        if (pct != lastReportedPct || downloaded == expectedTotal) {
                            lastReportedPct = pct
                            onProgress(downloaded, expectedTotal, pct)
                        }
                    }
                    output.flush()
                }
            }

            val actualFileSize = partFile.length()
            if (actualFileSize <= 0L) {
                partFile.delete()
                val msg = "Fail APK yang dimuat turun kosong."
                ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.downloadApk", msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            // 2. Pengesahan ketat saiz fail sebenar berbanding saiz rasmi GitHub Release
            if (info.expectedSizeBytes > 0L && actualFileSize != info.expectedSizeBytes) {
                partFile.delete()
                val msg = "Pengesahan saiz gagal! Dimuat turun: $actualFileSize B, Sepatutnya: ${info.expectedSizeBytes} B."
                ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.verifySize", msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            // 3. Pengesahan ketat cincangan SHA-256
            val computedSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (info.expectedSha256.isNotBlank() && !computedSha256.equals(info.expectedSha256, ignoreCase = true)) {
                partFile.delete()
                val msg = "Pengesahan SHA-256 gagal! Fail mungkin rosak semasa muat turun."
                ErrorLogManager.logDetails(
                    ErrorCategory.UPDATE,
                    "AppUpdateManager.verifySha256",
                    msg,
                    "Expected=${info.expectedSha256}\nActual=$computedSha256"
                )
                return@withContext Result.failure(IllegalStateException(msg))
            }

            // 4. Tukar nama fail .part kepada .apk rasmi
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            onProgress(actualFileSize, actualFileSize, 100)
            Result.success(finalFile)
        } catch (e: Exception) {
            partFile.delete()
            finalFile.delete()
            ErrorLogManager.log(
                ErrorCategory.UPDATE,
                "AppUpdateManager.downloadAndVerifyApk",
                e.localizedMessage ?: "Ralat semasa muat turun APK",
                e
            )
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }

    fun createUnknownSourcesSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createInstallApkIntent(apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun launchApkInstaller(apkFile: File): Boolean {
        return try {
            val intent = createInstallApkIntent(apkFile)
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            ErrorLogManager.log(
                ErrorCategory.UPDATE,
                "AppUpdateManager.launchApkInstaller",
                e.localizedMessage ?: "Gagal membuka pemasang APK",
                e
            )
            false
        }
    }

    private fun openFollowedConnection(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "NetPulse-AI/${BuildConfig.VERSION_NAME}")
            }
            val status = conn.responseCode
            if (status in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect kosong dari pelayan.")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
            } else {
                return conn
            }
        }
        throw IllegalStateException("Terlalu banyak redirect semasa memuat turun.")
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (cleaned.endsWith(".apk", ignoreCase = true)) cleaned else "$cleaned.apk"
    }
}
