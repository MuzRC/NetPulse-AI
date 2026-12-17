package com.muzrc.netpulseai.data

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import com.muzrc.netpulseai.BuildConfig
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ErrorCategory(
    val label: String,
    @StringRes val labelRes: Int
) {
    CRASH("CRASH", R.string.err_cat_crash),
    NETWORK("NETWORK", R.string.err_cat_network),
    SERVICE("SERVICE", R.string.err_cat_service),
    UPDATE("UPDATE", R.string.err_cat_update),
    JSON("JSON", R.string.err_cat_json),
    SYSTEM("SYSTEM", R.string.err_cat_system);

    companion object {
        fun fromName(raw: String?): ErrorCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

data class ErrorLogEntry(
    val id: Long,
    val timestamp: Long,
    val category: ErrorCategory,
    val source: String,
    val message: String,
    val details: String = "",
    val occurrences: Int = 1
)

/**
 * Lightweight standalone JSON-based Error Log Registry:
 * - Does not alter Room Database schema (AI learning data stays 100% intact).
 * - Automatically capped at the 100 most recent entries (~50 KB max).
 * - Smart deduplication within a 5-minute window to avoid log flooding.
 * - Captures uncaught crashes synchronously to storage.
 */
object ErrorLogManager {

    private const val LOG_FILE_NAME = "netpulse_error_logs.json"
    private const val MAX_ENTRIES = 100
    private const val MAX_DETAILS_CHARS = 1200
    private const val DEDUP_WINDOW_MS = 5 * 60 * 1000L

    private val lock = Any()
    private var appContext: Context? = null
    private var logFile: File? = null
    private var crashHandlerInstalled = false

    private val _logsFlow = MutableStateFlow<List<ErrorLogEntry>>(emptyList())
    val logsFlow: StateFlow<List<ErrorLogEntry>> = _logsFlow.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (appContext == null) {
                appContext = context.applicationContext
            }
            if (logFile == null) {
                logFile = File(context.applicationContext.filesDir, LOG_FILE_NAME)
            }
            val loaded = loadFromDiskLocked()
            _logsFlow.value = loaded
        }
    }

    fun installCrashHandler(context: Context) {
        init(context)
        synchronized(lock) {
            if (crashHandlerInstalled) return
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    log(
                        category = ErrorCategory.CRASH,
                        source = "Thread:${thread.name}",
                        message = throwable.localizedMessage ?: throwable.javaClass.simpleName,
                        throwable = throwable
                    )
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
            crashHandlerInstalled = true
        }
    }

    fun log(
        category: ErrorCategory,
        source: String,
        message: String,
        throwable: Throwable? = null
    ) {
        val stack = throwable?.let { extractStackTrace(it) }.orEmpty()
        logDetails(category, source, message, stack)
    }

    fun logDetails(
        category: ErrorCategory,
        source: String,
        message: String,
        details: String = ""
    ) {
        val unknownFallback = appContext?.let {
            LocaleManager.localizedContext(it).getString(R.string.err_unknown)
        } ?: "Unknown error"
        val cleanMsg = message.trim().ifBlank { unknownFallback }.take(300)
        val cleanSource = source.trim().ifBlank { "App" }.take(80)
        val cleanDetails = details.trim().take(MAX_DETAILS_CHARS)
        val now = System.currentTimeMillis()

        synchronized(lock) {
            val current = _logsFlow.value.toMutableList()

            // Merge identical recurring errors within 5 minutes (except CRASH)
            val existingIdx = if (category != ErrorCategory.CRASH) {
                current.indexOfFirst {
                    it.category == category &&
                        it.source == cleanSource &&
                        it.message == cleanMsg &&
                        (now - it.timestamp) <= DEDUP_WINDOW_MS
                }
            } else {
                -1
            }

            if (existingIdx >= 0) {
                val old = current.removeAt(existingIdx)
                current.add(
                    0,
                    old.copy(
                        timestamp = now,
                        details = cleanDetails.ifBlank { old.details },
                        occurrences = old.occurrences + 1
                    )
                )
            } else {
                current.add(
                    0,
                    ErrorLogEntry(
                        id = now * 1000L + (System.nanoTime() and 0x3FFL),
                        timestamp = now,
                        category = category,
                        source = cleanSource,
                        message = cleanMsg,
                        details = cleanDetails,
                        occurrences = 1
                    )
                )
            }

            val trimmed = if (current.size > MAX_ENTRIES) {
                current.subList(0, MAX_ENTRIES).toList()
            } else {
                current.toList()
            }

            _logsFlow.value = trimmed
            saveToDiskLocked(trimmed)
        }
    }

    fun getLogs(): List<ErrorLogEntry> = _logsFlow.value

    fun clearLogs() {
        synchronized(lock) {
            _logsFlow.value = emptyList()
            runCatching {
                logFile?.let { if (it.exists()) it.delete() }
            }
        }
    }

    fun formatTimestamp(millis: Long): String {
        val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)
        return fmt.format(Date(millis))
    }

    fun formatAllForShare(context: Context? = null): String {
        val loc = (context ?: appContext)?.let { LocaleManager.localizedContext(it) }
        val items = _logsFlow.value
        val headerFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val nowStr = headerFmt.format(Date())

        return buildString {
            appendLine(loc?.getString(R.string.err_share_header) ?: "=== NetPulse AI Error Logs ===")
            appendLine(
                loc?.getString(R.string.err_share_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                    ?: "Version: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
            )
            appendLine(
                loc?.getString(R.string.err_share_device, Build.MANUFACTURER, Build.MODEL, Build.VERSION.SDK_INT)
                    ?: "Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android SDK ${Build.VERSION.SDK_INT})"
            )
            appendLine(
                loc?.getString(R.string.err_share_generated, nowStr) ?: "Generated at: $nowStr"
            )
            appendLine(
                loc?.getString(R.string.err_share_count, items.size) ?: "Total records: ${items.size}"
            )
            appendLine("==============================")
            if (items.isEmpty()) {
                appendLine(loc?.getString(R.string.err_share_empty) ?: "No errors recorded.")
            } else {
                items.forEachIndexed { idx, entry ->
                    val repeatTag = if (entry.occurrences > 1) " (x${entry.occurrences})" else ""
                    val catLabel = loc?.getString(entry.category.labelRes) ?: entry.category.label
                    appendLine("${idx + 1}. [${headerFmt.format(Date(entry.timestamp))}] [$catLabel] ${entry.source}$repeatTag")
                    appendLine(
                        loc?.getString(R.string.err_share_message, entry.message)
                            ?: "   Message: ${entry.message}"
                    )
                    if (entry.details.isNotBlank()) {
                        appendLine(
                            loc?.getString(R.string.err_share_details, entry.details)
                                ?: "   Details: ${entry.details}"
                        )
                    }
                    appendLine()
                }
            }
        }
    }

    private fun extractStackTrace(t: Throwable): String {
        return runCatching {
            val sw = StringWriter()
            t.printStackTrace(PrintWriter(sw))
            sw.toString().take(MAX_DETAILS_CHARS)
        }.getOrDefault(t.toString().take(MAX_DETAILS_CHARS))
    }

    private fun loadFromDiskLocked(): List<ErrorLogEntry> {
        val file = logFile ?: return emptyList()
        if (!file.exists()) return emptyList()
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            val arr = JSONArray(raw)
            val list = mutableListOf<ErrorLogEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    ErrorLogEntry(
                        id = obj.optLong("id", i.toLong()),
                        timestamp = obj.optLong("timestamp", 0L),
                        category = ErrorCategory.fromName(obj.optString("category")),
                        source = obj.optString("source", "App"),
                        message = obj.optString("message", ""),
                        details = obj.optString("details", ""),
                        occurrences = obj.optInt("occurrences", 1).coerceAtLeast(1)
                    )
                )
            }
            list.sortedByDescending { it.timestamp }.take(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }

    private fun saveToDiskLocked(entries: List<ErrorLogEntry>) {
        val file = logFile ?: return
        runCatching {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(JSONObject().apply {
                    put("id", e.id)
                    put("timestamp", e.timestamp)
                    put("category", e.category.name)
                    put("source", e.source)
                    put("message", e.message)
                    put("details", e.details)
                    put("occurrences", e.occurrences)
                })
            }
            val tmpFile = File(file.parentFile, "$LOG_FILE_NAME.tmp")
            tmpFile.writeText(arr.toString(), Charsets.UTF_8)
            if (!tmpFile.renameTo(file)) {
                tmpFile.copyTo(file, overwrite = true)
                tmpFile.delete()
            }
        }
    }
}
