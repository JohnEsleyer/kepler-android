package com.esper.android.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Plain-text activity log shared by the settings page. Only ADD and DELETE
 * actions are recorded; updates are intentionally ignored so the log stays a
 * useful history rather than a save-by-save feed.
 */
class ActivityLogStore(context: Context) {

    private val lock = Any()
    private val logFile = File(context.filesDir, "activity_logs.txt")
    private val maxLines = 5000

    private val _logs = MutableStateFlow<List<String>>(readFromDisk())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private fun readFromDisk(): List<String> {
        synchronized(lock) {
            if (!logFile.exists()) return emptyList()
            return try {
                logFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            try {
                if (logFile.exists()) logFile.delete()
            } catch (_: Exception) {
            }
            _logs.value = emptyList()
        }
    }

    fun log(action: String, targetPath: String) {
        val normalizedAction = action.trim().uppercase()
        if (normalizedAction != "ADD" && normalizedAction != "DELETE") return

        val cleanPath = targetPath
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
            .trim('/')
        if (cleanPath.isEmpty()) return

        val entry = "- $normalizedAction - $cleanPath"
        synchronized(lock) {
            val updated = (_logs.value + entry).let { list ->
                if (list.size > maxLines) list.takeLast(maxLines) else list
            }
            try {
                logFile.parentFile?.mkdirs()
                if (updated.size < _logs.value.size + 1) {
                    logFile.writeText(updated.joinToString("\n") + "\n", Charsets.UTF_8)
                } else {
                    logFile.appendText(entry + "\n", Charsets.UTF_8)
                }
            } catch (_: Exception) {
            }
            _logs.value = updated
        }
    }
}
