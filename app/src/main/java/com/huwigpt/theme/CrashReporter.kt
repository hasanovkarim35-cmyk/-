package com.huwigpt.theme

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CrashReporter(private val context: Context) {

    private val crashFile: File
        get() = File(context.filesDir, "logs/last_crash.log")

    private val historyDir: File
        get() = File(context.filesDir, "logs/history")

    fun installGlobalHandler() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                recordCrash(thread.name, throwable)
            } catch (_: Exception) {
                // Игнорируем вторичные ошибки при записи лога
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun recordCrash(threadName: String, throwable: Throwable): File {
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        throwable.printStackTrace(pw)
        pw.flush()

        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val report = buildString {
            appendLine("=== HuwiGpt Crash Report ===")
            appendLine("Time: $timestamp")
            appendLine("Thread: $threadName")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Exception: ${throwable.javaClass.name}: ${throwable.message ?: "no message"}")
            appendLine("--- Stacktrace ---")
            appendLine(sw.toString())
        }

        crashFile.parentFile?.mkdirs()
        crashFile.writeText(report, Charsets.UTF_8)

        historyDir.mkdirs()
        val safeName = "crash_${System.currentTimeMillis()}.log"
        File(historyDir, safeName).writeText(report, Charsets.UTF_8)
        trimOldHistoryFiles(maxFiles = 15)

        return crashFile
    }

    fun hasCrashReport(): Boolean = crashFile.exists() && crashFile.length() > 0L

    fun readLastCrashReport(): String {
        if (!hasCrashReport()) {
            return "Отчётов о сбоях пока нет. Приложение работает стабильно."
        }
        return try {
            crashFile.readText(Charsets.UTF_8)
        } catch (ex: Exception) {
            "Не удалось прочитать файл отчёта: ${ex.message}"
        }
    }

    fun clearCrashReport(): Boolean {
        return try {
            if (crashFile.exists()) crashFile.delete() else true
        } catch (_: Exception) {
            false
        }
    }

    fun listHistoryLogs(): List<File> {
        if (!historyDir.exists()) return emptyList()
        return historyDir.listFiles()
            ?.filter { it.isFile && it.extension == "log" }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    private fun trimOldHistoryFiles(maxFiles: Int) {
        val files = listHistoryLogs()
        if (files.size > maxFiles) {
            files.drop(maxFiles).forEach { file ->
                try {
                    file.delete()
                } catch (_: Exception) {
                    // Безопасно пропускаем
                }
            }
        }
    }
}
