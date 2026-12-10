package com.assistant.gemini.diagnostics

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Serializable
enum class LogLevel {
    INFO,
    WARN,
    ERROR,
    CRASH
}

@Serializable
data class LogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String,
    val details: String? = null
)

/**
 * Pure secret scrubber so API keys, tokens, and Telegram hashes are never persisted or exported in
 * error logs or bug reports.
 */
object SecretRedactor {
    private val PATTERNS = listOf(
        // Google / Gemini API keys
        Regex("AIza[0-9A-Za-z_-]{20,}") to "[REDACTED_GEMINI_KEY]",
        // OpenRouter / OpenAI style keys
        Regex("sk-or-v1-[0-9a-zA-Z_-]{16,}") to "[REDACTED_OPENROUTER_KEY]",
        Regex("sk-[0-9a-zA-Z_-]{20,}") to "[REDACTED_API_KEY]",
        // Authorization Bearer headers
        Regex("(?i)(Bearer\\s+)[0-9a-zA-Z._-]{12,}") to "$1[REDACTED_TOKEN]",
        // Telegram api_hash / generic key=value secrets
        Regex("(?i)(api_hash|api_key|x-goog-api-key|token|password)([\\s:=\\\"']+)[^\\s,\\\"'}]{8,}") to "$1$2[REDACTED]"
    )

    fun redact(input: String): String {
        var result = input
        for ((regex, replacement) in PATTERNS) {
            result = regex.replace(result, replacement)
        }
        return result
    }
}

/**
 * Application-wide persistent error and diagnostic log ring buffer with uncaught crash capture.
 */
object AppLogger {
    private const val MAX_ENTRIES = 300
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var logFile: File? = null
    private var crashHandlerInstalled = false

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val _errorCount = MutableStateFlow(0)
    val errorCount: StateFlow<Int> = _errorCount.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            val dir = File(context.applicationContext.filesDir, "logs").apply { mkdirs() }
            logFile = File(dir, "assistant_log.jsonl")
            loadPersistedLogsLocked()
            installCrashHandlerLocked()
        }
        info("App", "Assistant's Assistant started.")
    }

    fun info(tag: String, message: String, details: String? = null) {
        record(LogLevel.INFO, tag, message, details)
    }

    fun warn(tag: String, message: String, details: String? = null) {
        record(LogLevel.WARN, tag, message, details)
    }

    fun error(tag: String, message: String, throwable: Throwable? = null, details: String? = null) {
        val stack = throwable?.let { stackTraceToString(it) }
        val combinedDetails = listOfNotNull(details?.takeIf { it.isNotBlank() }, stack)
            .joinToString("\n\n")
            .ifBlank { null }
        record(LogLevel.ERROR, tag, message, combinedDetails)
    }

    fun clear() {
        synchronized(lock) {
            _entries.value = emptyList()
            _errorCount.value = 0
            runCatching { logFile?.writeText("") }
        }
    }

    private fun record(level: LogLevel, tag: String, message: String, details: String?) {
        val entry = LogEntry(
            timestamp = nowTimestamp(),
            level = level,
            tag = tag,
            message = SecretRedactor.redact(message.trim()),
            details = details?.trim()?.takeIf { it.isNotEmpty() }?.let { SecretRedactor.redact(it).take(4000) }
        )

        synchronized(lock) {
            val updated = (_entries.value + entry).takeLast(MAX_ENTRIES)
            _entries.value = updated
            _errorCount.value = updated.count { it.level == LogLevel.ERROR || it.level == LogLevel.CRASH }
            persistEntryLocked(entry, updated)
        }
    }

    private fun loadPersistedLogsLocked() {
        val file = logFile ?: return
        if (!file.exists()) return
        val loaded = runCatching {
            file.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull { line -> runCatching { json.decodeFromString<LogEntry>(line) }.getOrNull() }
                .takeLast(MAX_ENTRIES)
        }.getOrDefault(emptyList())
        _entries.value = loaded
        _errorCount.value = loaded.count { it.level == LogLevel.ERROR || it.level == LogLevel.CRASH }
    }

    private fun persistEntryLocked(entry: LogEntry, allEntries: List<LogEntry>) {
        val file = logFile ?: return
        runCatching {
            if (allEntries.size >= MAX_ENTRIES) {
                file.writeText(allEntries.joinToString("\n") { json.encodeToString(it) } + "\n")
            } else {
                file.appendText(json.encodeToString(entry) + "\n")
            }
        }
    }

    private fun installCrashHandlerLocked() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val entry = LogEntry(
                    timestamp = nowTimestamp(),
                    level = LogLevel.CRASH,
                    tag = "Crash",
                    message = SecretRedactor.redact("Uncaught exception on ${thread.name}: ${throwable.message ?: throwable.javaClass.simpleName}"),
                    details = SecretRedactor.redact(stackTraceToString(throwable)).take(4000)
                )
                logFile?.appendText(json.encodeToString(entry) + "\n")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun nowTimestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    private fun stackTraceToString(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        return sw.toString()
    }
}
