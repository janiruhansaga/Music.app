package com.example.util

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight on-device crash diagnostic recorder.
 * Captures uncaught exceptions into app-private `filesDir/last_crash.txt` (chaining to the
 * system default handler) so users/developers can copy the exact stacktrace in Settings if
 * an unexpected crash ever occurs on a specific device model.
 */
object CrashLogStore {

    private const val CRASH_FILE_NAME = "last_crash.txt"
    private const val MAX_LOG_CHARS = 16_000

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                writeCrash(appContext, thread, throwable)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    private fun writeCrash(context: Context, thread: Thread, throwable: Throwable) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val report = buildString {
            appendLine("JH Music v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
            appendLine("Time: $timestamp")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine("Error: ${throwable.javaClass.name}: ${throwable.message}")
            appendLine("---")
            append(sw.toString())
        }.take(MAX_LOG_CHARS)

        val file = File(context.filesDir, CRASH_FILE_NAME)
        file.writeText(report)
    }

    fun readLastCrash(context: Context): String? = runCatching {
        val file = File(context.filesDir, CRASH_FILE_NAME)
        if (file.exists() && file.length() > 0L) file.readText() else null
    }.getOrNull()

    fun clearLastCrash(context: Context) {
        runCatching {
            File(context.filesDir, CRASH_FILE_NAME).delete()
        }
    }
}
