package com.muzrc.netpulseai.network

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.muzrc.netpulseai.BuildConfig
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.service.InstallResultReceiver
import com.muzrc.netpulseai.shizuku.ShizukuBridge
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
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
 * In-App Updater aligned with GitHub Actions version.json:
 * - Cleans old cached APK files before starting a fresh download
 * - Forces 'Accept-Encoding: identity' across GitHub Releases redirects
 * - Verifies exact byte size AND SHA-256 hash before permitting installation
 * - Supports optional silent installation via Shizuku UID 2000 stream (ParcelFileDescriptor)
 *   with automatic fallback to Android PackageInstaller.Session API (no install freeze)
 */
class AppUpdateManager(private val context: Context) {

    companion object {
        private const val MAX_REDIRECTS = 6
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_SIZE = 16 * 1024
        private const val INSTALL_REQUEST_CODE = 4001
    }

    private fun loc(): Context = LocaleManager.localizedContext(context)

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val locCtx = loc()
        try {
            val urlWithBust = "${BuildConfig.VERSION_JSON_URL}?t=${System.currentTimeMillis()}"
            val conn = openFollowedConnection(urlWithBust)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val msg = locCtx.getString(R.string.update_err_http, code)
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
                val notes = json.optString("releaseNotes", "").ifBlank {
                    locCtx.getString(R.string.update_default_notes)
                }
                val updatedAt = json.optString("updatedAt", "")

                if (verCode <= 0 || apkUrl.isBlank()) {
                    val msg = locCtx.getString(R.string.update_err_incomplete_json)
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
            val detail = e.localizedMessage ?: locCtx.getString(R.string.update_err_network_generic)
            val msg = locCtx.getString(R.string.update_err_github_connect, detail)
            ErrorLogManager.log(ErrorCategory.UPDATE, "AppUpdateManager.checkForUpdate", msg, e)
            UpdateCheckResult.Error(msg)
        }
    }

    /**
     * Downloads APK cleanly (overwrite, not append) and verifies exact byte size + SHA-256.
     */
    suspend fun downloadAndVerifyApk(
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val locCtx = loc()
        val updatesDir = File(context.cacheDir, "updates").apply {
            if (!exists()) mkdirs()
        }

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
                val msg = locCtx.getString(R.string.update_err_download_http, code)
                ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.downloadApk", msg, info.apkUrl)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val serverLength = conn.contentLengthLong
            val expectedTotal = when {
                info.expectedSizeBytes > 0L -> info.expectedSizeBytes
                serverLength > 0L -> serverLength
                else -> -1L
            }

            if (info.expectedSizeBytes > 0L && serverLength > 0L && serverLength != info.expectedSizeBytes) {
                val msg = locCtx.getString(
                    R.string.update_err_size_mismatch_server,
                    serverLength,
                    info.expectedSizeBytes
                )
                ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.downloadApk", msg, info.apkUrl)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReportedPct = -1

            conn.inputStream.use { input ->
                FileOutputStream(partFile, false).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read

                        if (info.expectedSizeBytes > 0L && downloaded > info.expectedSizeBytes) {
                            throw IllegalStateException(
                                locCtx.getString(R.string.update_err_size_exceeded, info.expectedSizeBytes)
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
                val msg = locCtx.getString(R.string.update_err_empty_apk)
                ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.downloadApk", msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            if (info.expectedSizeBytes > 0L && actualFileSize != info.expectedSizeBytes) {
                partFile.delete()
                val msg = locCtx.getString(
                    R.string.update_err_size_verify,
                    actualFileSize,
                    info.expectedSizeBytes
                )
                ErrorLogManager.logDetails(ErrorCategory.UPDATE, "AppUpdateManager.verifySize", msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val computedSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (info.expectedSha256.isNotBlank() && !computedSha256.equals(info.expectedSha256, ignoreCase = true)) {
                partFile.delete()
                val msg = locCtx.getString(R.string.update_err_sha256_verify)
                ErrorLogManager.logDetails(
                    ErrorCategory.UPDATE,
                    "AppUpdateManager.verifySha256",
                    msg,
                    "Expected=${info.expectedSha256}\nActual=$computedSha256"
                )
                return@withContext Result.failure(IllegalStateException(msg))
            }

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
                e.localizedMessage ?: locCtx.getString(R.string.update_err_download_generic),
                e
            )
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Silent installation via Shizuku shell UID 2000 (streams APK over ParcelFileDescriptor).
     * Returns failure cleanly if Shizuku is not active so caller can fall back to PackageInstaller.Session.
     */
    suspend fun installApkViaShizuku(apkFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        if (!ShizukuBridge.isReady()) {
            return@withContext Result.failure(IllegalStateException("Shizuku not ready"))
        }
        val res = ShizukuBridge.installApkSilently(apkFile)
        if (res.isSuccess) {
            runCatching { apkFile.delete() }
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(res.output.ifBlank { "Shizuku pm install failed (${res.exitCode})" }))
        }
    }

    /**
     * Stages and commits APK via Android's official PackageInstaller.Session API.
     */
    suspend fun installApkViaSession(apkFile: File, versionName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val locCtx = loc()
        val packageInstaller = context.packageManager.packageInstaller
        var session: PackageInstaller.Session? = null
        var sessionId = -1

        try {
            abandonStaleSessions(packageInstaller)

            val apkSize = apkFile.length()
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            ).apply {
                setSize(apkSize)
                setAppPackageName(context.packageName)
            }

            sessionId = packageInstaller.createSession(params)
            session = packageInstaller.openSession(sessionId)

            FileInputStream(apkFile).use { input ->
                session.openWrite("base.apk", 0L, apkSize).use { out ->
                    val buf = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        out.write(buf, 0, read)
                    }
                    session.fsync(out)
                }
            }

            val callbackIntent = Intent(context, InstallResultReceiver::class.java).apply {
                action = InstallResultReceiver.ACTION_INSTALL_STATUS
                putExtra(InstallResultReceiver.EXTRA_APK_PATH, apkFile.absolutePath)
                putExtra(InstallResultReceiver.EXTRA_VERSION_NAME, versionName)
                putExtra(InstallResultReceiver.EXTRA_APK_SIZE, apkSize)
            }

            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

            val pendingIntent = PendingIntent.getBroadcast(
                context,
                INSTALL_REQUEST_CODE,
                callbackIntent,
                piFlags
            )

            session.commit(pendingIntent.intentSender)
            Result.success(Unit)
        } catch (e: Exception) {
            runCatching { session?.abandon() }
            if (sessionId >= 0) {
                runCatching { packageInstaller.abandonSession(sessionId) }
            }
            val msg = e.localizedMessage ?: locCtx.getString(R.string.msg_install_session_err)
            ErrorLogManager.log(
                ErrorCategory.UPDATE,
                "AppUpdateManager.installApkViaSession",
                msg,
                e
            )
            Result.failure(e)
        } finally {
            runCatching { session?.close() }
        }
    }

    private fun abandonStaleSessions(packageInstaller: PackageInstaller) {
        runCatching {
            packageInstaller.mySessions.forEach { info ->
                runCatching { packageInstaller.abandonSession(info.sessionId) }
            }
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
                e.localizedMessage ?: loc().getString(R.string.update_err_open_installer),
                e
            )
            false
        }
    }

    private fun openFollowedConnection(initialUrl: String): HttpURLConnection {
        val locCtx = loc()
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
                    throw IllegalStateException(locCtx.getString(R.string.update_err_empty_redirect))
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
            } else {
                return conn
            }
        }
        throw IllegalStateException(locCtx.getString(R.string.update_err_too_many_redirects))
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (cleaned.endsWith(".apk", ignoreCase = true)) cleaned else "$cleaned.apk"
    }
}
