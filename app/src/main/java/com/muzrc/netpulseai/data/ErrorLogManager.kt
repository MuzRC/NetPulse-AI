package com.muzrc.netpulseai.data

import android.content.Context
import android.os.Build
import com.muzrc.netpulseai.BuildConfig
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

enum class ErrorCategory(val label: String) {
    CRASH("CRASH"),
    NETWORK("RANGKAIAN"),
    SERVICE("SERVIS"),
    UPDATE("KEMASKINI"),
    JSON("JSON"),
    SYSTEM("SISTEM");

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
 * Pengurus Daftar Error Log Ringan Berasaskan Fail JSON Berasingan:
 * - Tidak mengubah skema Room Database (data pembelajaran AI kekal 100% selamat).
 * - Had automatik 100 rekod terkini (saiz kekal kecil bawah ~50 KB).
 * - Dedup pintar dalam tetingkap 5 minit supaya ralat berulang tidak membanjiri log.
 * - Sokongan penangkap Crash (UncaughtExceptionHandler) secara segerak ke storan.
 */
object ErrorLogManager {

    private const val LOG_FILE_NAME = "netpulse_error_logs.json"
    private const val MAX_ENTRIES = 100
    private const val MAX_DETAILS_CHARS = 1200
    private const val DEDUP_WINDOW_MS = 5 * 60 * 1000L

    private val lock = Any()
    private var logFile: File? = null
    private var crashHandlerInstalled = false

    private val _logsFlow = MutableStateFlow<List<ErrorLogEntry>>(emptyList())
    val logsFlow: StateFlow<List<ErrorLogEntry>> = _logsFlow.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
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
        val cleanMsg = message.trim().ifBlank { "Ralat tidak diketahui" }.take(300)
        val cleanSource = source.trim().ifBlank { "App" }.take(80)
        val cleanDetails = details.trim().take(MAX_DETAILS_CHARS)
        val now = System.currentTimeMillis()

        synchronized(lock) {
            val current = _logsFlow.value.toMutableList()

            // Gabungkan jika ralat sama berlaku berulang dalam tempoh 5 minit (kecuali CRASH)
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

    fun formatAllForShare(): String {
        val items = _logsFlow.value
        val headerFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            appendLine("=== NetPulse AI Error Logs ===")
            appendLine("Versi: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
            appendLine("Peranti: ${Build.MANUFACTURER} ${Build.MODEL} (Android SDK ${Build.VERSION.SDK_INT})")
            appendLine("Dijana pada: ${headerFmt.format(Date())}")
            appendLine("Jumlah rekod: ${items.size}")
            appendLine("==============================")
            if (items.isEmpty()) {
                appendLine("Tiada sebarang ralat direkodkan.")
            } else {
                items.forEachIndexed { idx, entry ->
                    val repeatTag = if (entry.occurrences > 1) " (x${entry.occurrences})" else ""
                    appendLine("${idx + 1}. [${headerFmt.format(Date(entry.timestamp))}] [${entry.category.label}] ${entry.source}$repeatTag")
                    appendLine("   Mesej: ${entry.message}")
                    if (entry.details.isNotBlank()) {
                        appendLine("   Butiran: ${entry.details}")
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
