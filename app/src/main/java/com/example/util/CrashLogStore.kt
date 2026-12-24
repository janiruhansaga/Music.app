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
 * Lightweight on-device crash diagnostic recorder with automatic PII & secret redaction.
 * Captures uncaught exceptions into app-private `filesDir/last_crash.txt` (chaining to the
 * system default handler) while scrubbing emails, Bearer/OAuth/JWT tokens, query credentials,
 * and Firebase user paths before writing to disk.
 */
object CrashLogStore {

    private const val CRASH_FILE_NAME = "last_crash.txt"
    private const val MAX_LOG_CHARS = 16_000

    private val EMAIL_REGEX = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val BEARER_REGEX = Regex("""(?i)\b(Bearer\s+)[A-Za-z0-9._~+/=-]{8,}""")
    private val GOOGLE_OAUTH_REGEX = Regex("""\bya29\.[A-Za-z0-9._-]{12,}\b""")
    private val JWT_REGEX = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b""")
    private val SENSITIVE_QUERY_PARAM_REGEX =
        Regex("""(?i)([?&](?:key|api_key|apikey|token|access_token|id_token|refresh_token|auth|sig|signature|passphrase|password|secret)=)[^&\s#]+""")
    private val SENSITIVE_KEY_VALUE_REGEX =
        Regex("""(?i)\b(passphrase|password|accessToken|idToken|refreshToken|apiKey|authorization)\s*[:=]\s*[^\s,;}\]]+""")
    private val FIRESTORE_USER_PATH_REGEX =
        Regex("""\b(users|chat_users)/([A-Za-z0-9_-]{20,40})\b""")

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

    fun redactSensitiveText(raw: String): String {
        if (raw.isEmpty()) return raw
        return raw
            .replace(BEARER_REGEX, "$1[REDACTED_TOKEN]")
            .replace(GOOGLE_OAUTH_REGEX, "[REDACTED_OAUTH_TOKEN]")
            .replace(JWT_REGEX, "[REDACTED_JWT]")
            .replace(SENSITIVE_QUERY_PARAM_REGEX, "$1[REDACTED]")
            .replace(SENSITIVE_KEY_VALUE_REGEX, "$1=[REDACTED]")
            .replace(EMAIL_REGEX, "[REDACTED_EMAIL]")
            .replace(FIRESTORE_USER_PATH_REGEX, "$1/[REDACTED_UID]")
    }

    private fun writeCrash(context: Context, thread: Thread, throwable: Throwable) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val rawReport = buildString {
            appendLine("JH Music v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
            appendLine("Time: $timestamp")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine("Error: ${throwable.javaClass.name}: ${throwable.message}")
            appendLine("---")
            append(sw.toString())
        }
        val redacted = redactSensitiveText(rawReport).take(MAX_LOG_CHARS)

        val file = File(context.filesDir, CRASH_FILE_NAME)
        file.writeText(redacted)
    }

    fun readLastCrash(context: Context): String? = runCatching {
        val file = File(context.filesDir, CRASH_FILE_NAME)
        if (file.exists() && file.length() > 0L) redactSensitiveText(file.readText()) else null
    }.getOrNull()

    fun clearLastCrash(context: Context) {
        runCatching {
            File(context.filesDir, CRASH_FILE_NAME).delete()
        }
    }
}
