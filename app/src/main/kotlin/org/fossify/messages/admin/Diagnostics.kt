package org.fossify.messages.admin

import android.content.Context
import java.io.File

/**
 * Local-only, bounded and rotating diagnostic records. Stores event codes and
 * safe scalar fields only; never message bodies, attachments, or phone numbers.
 */
object Diagnostics {
    private const val LOG_NAME = "diagnostics.txt"
    private const val MAX_FILE_BYTES = 64 * 1024
    private const val RETAINED_FILES = 3
    private const val EXPORT_NAME = "diagnostics-export.txt"

    private val log = DiagnosticLog()
    @Volatile private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            record("app_error", mapOf("thread" to thread.name, "exception" to throwable.javaClass.name))
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun record(event: String, fields: Map<String, String> = emptyMap()) {
        val line = log.record(event, fields)
        val context = appContext ?: return
        try {
            val dir = File(context.filesDir, "diagnostics").apply { mkdirs() }
            val current = File(dir, LOG_NAME)
            if (current.exists() && current.length() >= MAX_FILE_BYTES) rotate(dir)
            current.appendText(line + "\n")
        } catch (_: Exception) {
            // Diagnostics must never break messaging.
        }
    }

    fun snapshot(): List<DiagnosticEntry> = log.snapshot()

    /** Includes rotated files so IT still sees failures after the in-memory log rolls over. */
    fun hasArchiveFailures(): Boolean {
        val context = appContext ?: return false
        val dir = File(context.filesDir, "diagnostics")
        return (0 until RETAINED_FILES).any { i ->
            val name = if (i == 0) LOG_NAME else "$LOG_NAME.$i"
            val file = File(dir, name)
            if (!file.exists()) {
                false
            } else {
                try {
                    file.useLines { lines -> lines.any(::isArchiveFailure) }
                } catch (_: Exception) {
                    false
                }
            }
        }
    }

    private fun isArchiveFailure(line: String): Boolean {
        val event = line.substringAfter('|').substringBefore('|')
        return event.startsWith("archive_") &&
            (event.contains("failed") || event == "archive_capture_incomplete")
    }

    /** Export helper for the IT area; content is already sanitized at record time. */
    fun exportFile(): File? {
        if (!AdminSession.isUnlocked()) return null
        val context = appContext ?: return null
        return try {
            val sourceDir = File(context.filesDir, "diagnostics")
            val outDir = File(context.cacheDir, "diagnostics").apply { mkdirs() }
            val out = File(outDir, EXPORT_NAME)
            val parts = mutableListOf<String>()
            for (i in RETAINED_FILES - 1 downTo 1) {
                val rotated = File(sourceDir, "$LOG_NAME.$i")
                if (rotated.exists()) parts += rotated.readText()
            }
            val current = File(sourceDir, LOG_NAME)
            if (current.exists()) parts += current.readText()
            out.writeText(parts.filter { it.isNotBlank() }.joinToString("\n"))
            out
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        log.clear()
        val context = appContext ?: return
        try {
            File(context.filesDir, "diagnostics").listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    private fun rotate(dir: File) {
        val oldest = File(dir, "$LOG_NAME.${RETAINED_FILES - 1}")
        if (oldest.exists()) oldest.delete()
        for (i in RETAINED_FILES - 2 downTo 1) {
            val from = File(dir, "$LOG_NAME.$i")
            if (from.exists()) from.renameTo(File(dir, "$LOG_NAME.${i + 1}"))
        }
        File(dir, LOG_NAME).renameTo(File(dir, "$LOG_NAME.1"))
    }
}
