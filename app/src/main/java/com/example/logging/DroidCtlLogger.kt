package com.example.logging

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogCategory {
    SYSTEM,
    MCP,
    TUNNEL,
    TOOL,
    ERROR
}

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val category: LogCategory,
    val message: String
) {
    fun formatLine(): String = "$timestamp [${category.name}] $message"
}

class DroidCtlLogger(private val logFile: File) {
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var nextId = 1L
    private val buffer = ArrayDeque<LogEntry>(MAX_MEMORY_ENTRIES)

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    init {
        loadTailFromDisk()
    }

    fun log(category: LogCategory, rawMessage: String) {
        val safeMessage = redactSecrets(rawMessage).replace('\n', ' ').trim()
        synchronized(lock) {
            val entry = LogEntry(
                id = nextId++,
                timestamp = timeFormat.format(Date()),
                category = category,
                message = safeMessage
            )
            if (buffer.size >= MAX_MEMORY_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList()
            appendToRollingFile(entry.formatLine())
        }
    }

    fun info(message: String) = log(LogCategory.SYSTEM, message)
    fun mcp(message: String) = log(LogCategory.MCP, message)
    fun tunnel(message: String) = log(LogCategory.TUNNEL, message)
    fun tool(message: String) = log(LogCategory.TOOL, message)
    fun error(message: String, throwable: Throwable? = null) {
        val detail = if (throwable != null) "$message: ${throwable.message ?: throwable::class.java.simpleName}" else message
        log(LogCategory.ERROR, detail)
    }

    fun recentLines(count: Int = 50): List<LogEntry> {
        val all = _entries.value
        return if (all.size <= count) all else all.subList(all.size - count, all.size)
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
            runCatching {
                if (logFile.exists()) logFile.writeText("")
                val backup = File(logFile.parentFile, "${logFile.name}.1")
                if (backup.exists()) backup.delete()
            }
        }
    }

    fun logFilePath(): String = logFile.absolutePath

    private fun appendToRollingFile(line: String) {
        runCatching {
            logFile.parentFile?.mkdirs()
            if (logFile.exists() && logFile.length() >= MAX_FILE_BYTES) {
                val backup = File(logFile.parentFile, "${logFile.name}.1")
                if (backup.exists()) backup.delete()
                logFile.renameTo(backup)
            }
            logFile.appendText("$line\n")
        }
    }

    private fun loadTailFromDisk() {
        synchronized(lock) {
            runCatching {
                if (!logFile.exists()) return
                val lines = logFile.readLines().takeLast(120)
                for (line in lines) {
                    val parsed = parseLine(line)
                    if (buffer.size >= MAX_MEMORY_ENTRIES) buffer.removeFirst()
                    buffer.addLast(parsed)
                }
                _entries.value = buffer.toList()
            }
        }
    }

    private fun parseLine(line: String): LogEntry {
        val match = Regex("^(\\d{2}:\\d{2}:\\d{2}\\.\\d{3}) \\[(\\w+)] (.*)$").find(line)
        return if (match != null) {
            val cat = runCatching { LogCategory.valueOf(match.groupValues[2]) }
                .getOrDefault(LogCategory.SYSTEM)
            LogEntry(nextId++, match.groupValues[1], cat, match.groupValues[3])
        } else {
            LogEntry(nextId++, "--:--:--.---", LogCategory.SYSTEM, line)
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 5L * 1024L * 1024L // 5 MB rolling log limit
        private const val MAX_MEMORY_ENTRIES = 500
        private const val LOG_FILE_NAME = "droidctl.log"

        private val PEM_BLOCK_REGEX =
            Regex("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----")
        private val PHONE_TOKEN_REGEX = Regex("(/phone-)([A-Za-z0-9._~-]+)")
        private val AUTH_HEADER_REGEX = Regex("(?i)(Authorization:\\s*(?:Bearer|Basic)\\s+)([^\\s,;]+)")

        @Volatile
        private var sensitiveAuthToken: String = ""

        fun setSensitiveAuthToken(token: String) {
            sensitiveAuthToken = token.trim()
        }

        fun redactSecrets(input: String): String {
            var scrubbed = input
                .replace(PEM_BLOCK_REGEX, "[REDACTED_PRIVATE_KEY]")
                .replace(PHONE_TOKEN_REGEX, "$1[REDACTED]")
                .replace(AUTH_HEADER_REGEX, "$1[REDACTED]")
            val activeToken = sensitiveAuthToken
            if (activeToken.length >= 6) {
                scrubbed = scrubbed.replace(activeToken, "[REDACTED_AUTH_TOKEN]")
            }
            return scrubbed
        }

        @Volatile
        private var instance: DroidCtlLogger? = null

        fun getInstance(context: Context): DroidCtlLogger {
            return instance ?: synchronized(this) {
                instance ?: DroidCtlLogger(
                    File(context.applicationContext.filesDir, LOG_FILE_NAME)
                ).also { instance = it }
            }
        }
    }
}
