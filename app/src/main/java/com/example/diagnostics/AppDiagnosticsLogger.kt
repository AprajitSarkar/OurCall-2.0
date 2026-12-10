package com.example.diagnostics

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DiagnosticLogEntry(
    val id: String,
    val timestampMs: Long,
    val level: String, // CRASH, ERROR, WARN, INFO
    val category: String,
    val title: String,
    val message: String,
    val stackTrace: String = ""
)

/**
 * Persistent crash & feature error diagnostics logger for OurCall.
 * Writes crash reports and non-fatal feature errors to app-external storage:
 * `getExternalFilesDir(null)/OurCallLogs/` (`crashes.log`, `latest_crash.txt`,
 * `app_events.log`, and structured `diagnostics_entries.json`) so logs survive restarts.
 */
object AppDiagnosticsLogger {

    private const val LOG_FOLDER_NAME = "OurCallLogs"
    private const val CRASHES_FILE = "crashes.log"
    private const val LATEST_CRASH_FILE = "latest_crash.txt"
    private const val EVENTS_FILE = "app_events.log"
    private const val ENTRIES_JSON_FILE = "diagnostics_entries.json"
    private const val MAX_ENTRIES = 120

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var installed = false

    private val lock = Any()

    fun install(context: Context) {
        appContext = context.applicationContext
        if (installed) return
        synchronized(lock) {
            if (installed) return
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    logCrash(context.applicationContext, thread.name, throwable)
                } catch (_: Exception) {
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
            installed = true
        }
        logEvent(
            category = "Lifecycle",
            title = "OurCall started",
            message = "Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})",
            level = "INFO"
        )
    }

    fun getLogDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, LOG_FOLDER_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getLogFolderPath(context: Context): String = getLogDir(context).absolutePath

    fun logCrash(context: Context, threadName: String, throwable: Throwable) {
        val trace = stackTraceToString(throwable)
        val entry = DiagnosticLogEntry(
            id = "crash_${System.currentTimeMillis()}",
            timestampMs = System.currentTimeMillis(),
            level = "CRASH",
            category = "UncaughtException",
            title = "${throwable.javaClass.simpleName} on thread '$threadName'",
            message = throwable.message ?: "Fatal uncaught exception",
            stackTrace = trace
        )
        synchronized(lock) {
            val dir = getLogDir(context)
            val formatted = formatEntryBlock(entry)
            runCatching { File(dir, CRASHES_FILE).appendText(formatted + "\n") }
            runCatching { File(dir, LATEST_CRASH_FILE).writeText(formatted) }
            appendJsonEntryLocked(dir, entry)
        }
    }

    fun logError(category: String, title: String, throwable: Throwable? = null, details: String? = null) {
        val ctx = appContext ?: return
        val trace = throwable?.let { stackTraceToString(it) } ?: ""
        val msg = details ?: throwable?.message ?: "Unexpected error"
        val entry = DiagnosticLogEntry(
            id = "err_${System.currentTimeMillis()}_${(Math.random() * 9999).toInt()}",
            timestampMs = System.currentTimeMillis(),
            level = "ERROR",
            category = category,
            title = title,
            message = msg,
            stackTrace = trace
        )
        synchronized(lock) {
            val dir = getLogDir(ctx)
            runCatching { File(dir, EVENTS_FILE).appendText(formatEntryBlock(entry) + "\n") }
            appendJsonEntryLocked(dir, entry)
        }
    }

    fun logEvent(category: String, title: String, message: String, level: String = "INFO") {
        val ctx = appContext ?: return
        val entry = DiagnosticLogEntry(
            id = "evt_${System.currentTimeMillis()}_${(Math.random() * 9999).toInt()}",
            timestampMs = System.currentTimeMillis(),
            level = level,
            category = category,
            title = title,
            message = message,
            stackTrace = ""
        )
        synchronized(lock) {
            val dir = getLogDir(ctx)
            runCatching { File(dir, EVENTS_FILE).appendText(formatEntryBlock(entry) + "\n") }
            appendJsonEntryLocked(dir, entry)
        }
    }

    fun loadEntries(context: Context): List<DiagnosticLogEntry> {
        synchronized(lock) {
            val file = File(getLogDir(context), ENTRIES_JSON_FILE)
            if (!file.exists()) return emptyList()
            return try {
                val arr = JSONArray(file.readText())
                val result = mutableListOf<DiagnosticLogEntry>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    result += DiagnosticLogEntry(
                        id = obj.optString("id"),
                        timestampMs = obj.optLong("timestampMs"),
                        level = obj.optString("level", "INFO"),
                        category = obj.optString("category", "General"),
                        title = obj.optString("title"),
                        message = obj.optString("message"),
                        stackTrace = obj.optString("stackTrace")
                    )
                }
                result.sortedByDescending { it.timestampMs }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun exportAllText(context: Context): String {
        val entries = loadEntries(context)
        if (entries.isEmpty()) return "OurCall Diagnostics Report — No entries recorded."
        val header = buildString {
            appendLine("=== OurCall Diagnostics & Crash Report ===")
            appendLine("Folder: ${getLogFolderPath(context)}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
            appendLine("Entries: ${entries.size}")
            appendLine()
        }
        return header + entries.joinToString("\n") { formatEntryBlock(it) }
    }

    fun clearLogs(context: Context) {
        synchronized(lock) {
            val dir = getLogDir(context)
            listOf(CRASHES_FILE, LATEST_CRASH_FILE, EVENTS_FILE, ENTRIES_JSON_FILE).forEach { name ->
                runCatching { File(dir, name).delete() }
            }
        }
    }

    private fun appendJsonEntryLocked(dir: File, entry: DiagnosticLogEntry) {
        val file = File(dir, ENTRIES_JSON_FILE)
        val existing = try {
            if (file.exists()) JSONArray(file.readText()) else JSONArray()
        } catch (_: Exception) {
            JSONArray()
        }
        val list = mutableListOf<JSONObject>()
        for (i in 0 until existing.length()) {
            existing.optJSONObject(i)?.let { list += it }
        }
        list += JSONObject().apply {
            put("id", entry.id)
            put("timestampMs", entry.timestampMs)
            put("level", entry.level)
            put("category", entry.category)
            put("title", entry.title)
            put("message", entry.message)
            put("stackTrace", entry.stackTrace)
        }
        val trimmed = if (list.size > MAX_ENTRIES) list.takeLast(MAX_ENTRIES) else list
        val outArr = JSONArray()
        trimmed.forEach { outArr.put(it) }
        runCatching { file.writeText(outArr.toString()) }
    }

    private fun formatEntryBlock(entry: DiagnosticLogEntry): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val ts = fmt.format(Date(entry.timestampMs))
        return buildString {
            append("[$ts] [${entry.level}] [${entry.category}] ${entry.title}\n")
            if (entry.message.isNotBlank()) append("Message: ${entry.message}\n")
            if (entry.stackTrace.isNotBlank()) append("StackTrace:\n${entry.stackTrace}\n")
            append("----------------------------------------")
        }
    }

    private fun stackTraceToString(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        return sw.toString().take(8000)
    }
}
