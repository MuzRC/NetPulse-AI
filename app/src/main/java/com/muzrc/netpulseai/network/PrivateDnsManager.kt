package com.muzrc.netpulseai.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import com.muzrc.netpulseai.data.DnsPresets
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class PrivateDnsEvent {
    IDLE,
    SYNCED_HOST,
    FAILOVER_SWITCHED,
    WIFI_CAPTIVE_FALLBACK,
    WIFI_PORT853_FALLBACK,
    RESTORED_FROM_WIFI_FALLBACK,
    RESTORED_ORIGINAL,
    PROBE_FAILED,
    PERMISSION_MISSING,
    UNSUPPORTED_API,
    WRITE_ERROR
}

data class PrivateDnsSnapshot(
    val isSupported: Boolean,
    val permissionGranted: Boolean,
    val mode: String,
    val specifier: String
)

data class DotProbeResult(
    val hostname: String,
    val reachable: Boolean,
    val latencyMs: Int,
    val error: String? = null
)

data class PrivateDnsApplyResult(
    val success: Boolean,
    val appliedMode: String,
    val appliedHost: String,
    val event: PrivateDnsEvent,
    val errorMessage: String? = null
)

/**
 * Manages Android Private DNS (DNS-over-TLS on TCP port 853) directly via Settings.Global.
 * Requires optional WRITE_SECURE_SETTINGS permission granted once via ADB or Shizuku.
 *
 * Key safety guarantees:
 * - Graceful no-op on API < 28 (Android 8.x) or when permission is not granted.
 * - Pre-flight TLS handshake + hostname verification before changing system specifier.
 * - Bounded auto-try probing (max 3 hosts, stops immediately on first reachable host).
 * - Saves user's original mode/specifier before the first modification for clean restore.
 * - Supports Wi-Fi captive portal ("off") and blocked port 853 ("opportunistic") fallback.
 */
class PrivateDnsManager(private val context: Context) {

    private val connectivityManager: ConnectivityManager? =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    fun hasWriteSecureSettingsPermission(): Boolean {
        return runCatching {
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun getAdbGrantCommand(): String {
        return "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
    }

    fun readCurrentState(): PrivateDnsSnapshot {
        val supported = isSupported()
        val granted = hasWriteSecureSettingsPermission()
        if (!supported) {
            return PrivateDnsSnapshot(
                isSupported = false,
                permissionGranted = granted,
                mode = "",
                specifier = ""
            )
        }
        val resolver = context.contentResolver
        val mode = runCatching {
            Settings.Global.getString(resolver, KEY_PRIVATE_DNS_MODE).orEmpty()
        }.getOrDefault("")
        val specifier = runCatching {
            Settings.Global.getString(resolver, KEY_PRIVATE_DNS_SPECIFIER).orEmpty()
        }.getOrDefault("")
        return PrivateDnsSnapshot(
            isSupported = true,
            permissionGranted = granted,
            mode = mode.ifBlank { MODE_OPPORTUNISTIC },
            specifier = specifier
        )
    }

    fun isWifiCaptivePortal(): Boolean {
        val cm = connectivityManager ?: return false
        return runCatching {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        }.getOrDefault(false)
    }

    suspend fun ensureOriginalBackedUp(prefsRepo: UserPreferencesRepository) {
        if (!isSupported()) return
        val current = readCurrentState()
        prefsRepo.saveOriginalPrivateDnsIfMissing(
            mode = current.mode.ifBlank { MODE_OPPORTUNISTIC },
            specifier = current.specifier
        )
    }

    suspend fun applyHostname(
        hostname: String,
        prefsRepo: UserPreferencesRepository,
        eventOnSuccess: PrivateDnsEvent = PrivateDnsEvent.SYNCED_HOST
    ): PrivateDnsApplyResult {
        if (!isSupported()) {
            return PrivateDnsApplyResult(false, "", "", PrivateDnsEvent.UNSUPPORTED_API, "Android 9+ required")
        }
        if (!hasWriteSecureSettingsPermission()) {
            return PrivateDnsApplyResult(false, "", "", PrivateDnsEvent.PERMISSION_MISSING, "WRITE_SECURE_SETTINGS missing")
        }
        val cleanHost = hostname.trim().lowercase()
        if (!DnsPresets.isValidDotHostname(cleanHost)) {
            return PrivateDnsApplyResult(false, "", "", PrivateDnsEvent.PROBE_FAILED, "Invalid DoT hostname: $cleanHost")
        }

        ensureOriginalBackedUp(prefsRepo)
        return try {
            val resolver = context.contentResolver
            // Set specifier first so mode=hostname never briefly references a blank/stale host
            Settings.Global.putString(resolver, KEY_PRIVATE_DNS_SPECIFIER, cleanHost)
            Settings.Global.putString(resolver, KEY_PRIVATE_DNS_MODE, MODE_HOSTNAME)
            PrivateDnsApplyResult(
                success = true,
                appliedMode = MODE_HOSTNAME,
                appliedHost = cleanHost,
                event = eventOnSuccess
            )
        } catch (e: Exception) {
            ErrorLogManager.log(
                ErrorCategory.SYSTEM,
                "PrivateDnsManager.applyHostname",
                e.localizedMessage ?: "Failed to write private_dns_specifier",
                e
            )
            PrivateDnsApplyResult(
                success = false,
                appliedMode = "",
                appliedHost = "",
                event = PrivateDnsEvent.WRITE_ERROR,
                errorMessage = e.localizedMessage
            )
        }
    }

    suspend fun applyFallbackMode(
        mode: String,
        prefsRepo: UserPreferencesRepository,
        eventOnSuccess: PrivateDnsEvent
    ): PrivateDnsApplyResult {
        if (!isSupported()) {
            return PrivateDnsApplyResult(false, "", "", PrivateDnsEvent.UNSUPPORTED_API, "Android 9+ required")
        }
        if (!hasWriteSecureSettingsPermission()) {
            return PrivateDnsApplyResult(false, "", "", PrivateDnsEvent.PERMISSION_MISSING, "WRITE_SECURE_SETTINGS missing")
        }
        val safeMode = when (mode) {
            MODE_OFF, MODE_OPPORTUNISTIC -> mode
            else -> MODE_OPPORTUNISTIC
        }

        ensureOriginalBackedUp(prefsRepo)
        return try {
            Settings.Global.putString(context.contentResolver, KEY_PRIVATE_DNS_MODE, safeMode)
            val currentSpec = runCatching {
                Settings.Global.getString(context.contentResolver, KEY_PRIVATE_DNS_SPECIFIER).orEmpty()
            }.getOrDefault("")
            PrivateDnsApplyResult(
                success = true,
                appliedMode = safeMode,
                appliedHost = currentSpec,
                event = eventOnSuccess
            )
        } catch (e: Exception) {
            ErrorLogManager.log(
                ErrorCategory.SYSTEM,
                "PrivateDnsManager.applyFallbackMode",
                e.localizedMessage ?: "Failed to update private_dns_mode",
                e
            )
            PrivateDnsApplyResult(
                success = false,
                appliedMode = "",
                appliedHost = "",
                event = PrivateDnsEvent.WRITE_ERROR,
                errorMessage = e.localizedMessage
            )
        }
    }

    suspend fun restoreOriginalDns(prefsRepo: UserPreferencesRepository): PrivateDnsApplyResult {
        if (!isSupported()) {
            return PrivateDnsApplyResult(false, "", "", PrivateDnsEvent.UNSUPPORTED_API, "Android 9+ required")
        }
        if (!hasWriteSecureSettingsPermission()) {
            return PrivateDnsApplyResult(false, "", "", PrivateDnsEvent.PERMISSION_MISSING, "WRITE_SECURE_SETTINGS missing")
        }

        val settings = prefsRepo.getCurrentSettings()
        val targetMode = if (settings.hasSavedOriginalPrivateDns && settings.originalPrivateDnsMode.isNotBlank()) {
            settings.originalPrivateDnsMode
        } else {
            MODE_OPPORTUNISTIC
        }
        val targetSpec = if (settings.hasSavedOriginalPrivateDns) {
            settings.originalPrivateDnsSpecifier.trim().lowercase()
        } else {
            ""
        }

        return try {
            val resolver = context.contentResolver
            if (targetMode == MODE_HOSTNAME && DnsPresets.isValidDotHostname(targetSpec)) {
                Settings.Global.putString(resolver, KEY_PRIVATE_DNS_SPECIFIER, targetSpec)
                Settings.Global.putString(resolver, KEY_PRIVATE_DNS_MODE, MODE_HOSTNAME)
            } else {
                val safeFallbackMode = if (targetMode == MODE_OFF) MODE_OFF else MODE_OPPORTUNISTIC
                Settings.Global.putString(resolver, KEY_PRIVATE_DNS_SPECIFIER, targetSpec)
                Settings.Global.putString(resolver, KEY_PRIVATE_DNS_MODE, safeFallbackMode)
            }
            prefsRepo.clearOriginalPrivateDnsBackup()
            PrivateDnsApplyResult(
                success = true,
                appliedMode = if (targetMode == MODE_HOSTNAME && DnsPresets.isValidDotHostname(targetSpec)) {
                    MODE_HOSTNAME
                } else {
                    if (targetMode == MODE_OFF) MODE_OFF else MODE_OPPORTUNISTIC
                },
                appliedHost = targetSpec,
                event = PrivateDnsEvent.RESTORED_ORIGINAL
            )
        } catch (e: Exception) {
            ErrorLogManager.log(
                ErrorCategory.SYSTEM,
                "PrivateDnsManager.restoreOriginalDns",
                e.localizedMessage ?: "Failed to restore original Private DNS",
                e
            )
            PrivateDnsApplyResult(
                success = false,
                appliedMode = "",
                appliedHost = "",
                event = PrivateDnsEvent.WRITE_ERROR,
                errorMessage = e.localizedMessage
            )
        }
    }

    /**
     * Verifies TCP port 853 connectivity + TLS certificate/hostname match before switching.
     */
    suspend fun probeDoTHostname(
        hostname: String,
        timeoutMs: Int = DEFAULT_DOT_TIMEOUT_MS
    ): DotProbeResult = withContext(Dispatchers.IO) {
        val cleanHost = hostname.trim().lowercase()
        if (!DnsPresets.isValidDotHostname(cleanHost)) {
            return@withContext DotProbeResult(cleanHost, false, -1, "Invalid hostname")
        }

        val rawSocket = Socket()
        var sslSocket: SSLSocket? = null
        try {
            val startNs = System.nanoTime()
            rawSocket.connect(InetSocketAddress(cleanHost, DOT_PORT), timeoutMs)
            rawSocket.soTimeout = timeoutMs

            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            sslSocket = factory.createSocket(rawSocket, cleanHost, DOT_PORT, true) as SSLSocket
            sslSocket.soTimeout = timeoutMs
            sslSocket.startHandshake()

            val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
            val hostVerified = verifier.verify(cleanHost, sslSocket.session)
            if (!hostVerified) {
                return@withContext DotProbeResult(cleanHost, false, -1, "TLS hostname mismatch")
            }

            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            DotProbeResult(cleanHost, true, elapsedMs)
        } catch (e: Exception) {
            DotProbeResult(cleanHost, false, -1, e.localizedMessage ?: "DoT port 853 unreachable")
        } finally {
            runCatching { sslSocket?.close() }
            runCatching { rawSocket.close() }
        }
    }

    /**
     * Stops immediately upon finding the first reachable DoT host (bounded to max 3 attempts).
     */
    suspend fun findFirstReachableHost(
        candidates: List<String>,
        timeoutMs: Int = DEFAULT_DOT_TIMEOUT_MS,
        excludeHost: String? = null
    ): DotProbeResult? {
        val excluded = excludeHost?.trim()?.lowercase()
        val boundedCandidates = candidates
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && it != excluded }
            .distinct()
            .take(MAX_DOT_PROBE_ATTEMPTS)

        for (clean in boundedCandidates) {
            val res = probeDoTHostname(clean, timeoutMs)
            if (res.reachable) return res
        }
        return null
    }

    /**
     * Kept for compatibility; bounded to max 3 attempts and returns immediately on first reachable host
     * to avoid unnecessary port 853 probe stalls.
     */
    suspend fun findFastestReachableHost(
        candidates: List<String>,
        timeoutMs: Int = DEFAULT_DOT_TIMEOUT_MS,
        excludeHost: String? = null
    ): DotProbeResult? {
        return findFirstReachableHost(
            candidates = candidates,
            timeoutMs = timeoutMs,
            excludeHost = excludeHost
        )
    }

    companion object {
        const val KEY_PRIVATE_DNS_MODE = "private_dns_mode"
        const val KEY_PRIVATE_DNS_SPECIFIER = "private_dns_specifier"

        const val MODE_OFF = "off"
        const val MODE_OPPORTUNISTIC = "opportunistic"
        const val MODE_HOSTNAME = "hostname"

        const val DOT_PORT = 853
        const val DEFAULT_DOT_TIMEOUT_MS = 1500
        const val MAX_DOT_PROBE_ATTEMPTS = DnsPresets.MAX_DOT_AUTO_TRY_HOSTS
    }
}
