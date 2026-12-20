package com.example.ai

import com.example.BuildConfig
import com.google.firebase.ai.type.InvalidAPIKeyException
import com.google.firebase.ai.type.PromptBlockedException
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.ServerException
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class FirebaseAiErrorKind {
    APP_CHECK_ATTESTATION_FAILED,
    APP_CHECK_TOKEN_EXPIRED_OR_INVALID,
    APP_CHECK_RATE_LIMITED,
    NETWORK_UNAVAILABLE,
    TIMEOUT,
    QUOTA_EXCEEDED,
    SERVICE_UNAVAILABLE,
    CONTENT_BLOCKED,
    AI_CONFIGURATION_ERROR,
    UNKNOWN,
}

class FirebaseAiFailureException(
    val kind: FirebaseAiErrorKind,
    val userMessage: String,
    cause: Throwable? = null,
) : IllegalStateException(userMessage, cause)

/**
 * Classifies Firebase App Check, Firebase AI Logic, and network failures into structured
 * categories and user-friendly messages so raw HTTP/SDK errors never leak into the UI.
 */
object FirebaseAiErrorMapper {

    private val HTTP_403_REGEX = Regex("\\b403\\b")
    private val HTTP_400_401_REGEX = Regex("\\b(?:400|401)\\b")
    private val HTTP_429_REGEX = Regex("\\b429\\b")
    private val HTTP_5XX_REGEX = Regex("\\b(?:500|502|503|504)\\b")

    private val QUOTA_PHRASES = listOf(
        "quota",
        "resource exhausted",
        "resource_exhausted",
        "rate limit",
        "too many requests",
    )

    private val SERVICE_UNAVAILABLE_PHRASES = listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "service unavailable",
        "internal error",
        "bad gateway",
    )

    private val NETWORK_PHRASES = listOf(
        "unable to resolve host",
        "failed to connect",
        "network is unreachable",
        "no address associated with hostname",
        "software caused connection abort",
        "connection reset",
        "connection refused",
        "offline",
        "no internet",
    )

    fun classify(error: Throwable): FirebaseAiErrorKind {
        if (error is FirebaseAiFailureException) {
            return error.kind
        }

        val chain = generateSequence(error) { it.cause }.toList()
        val combinedMessage = chain
            .mapNotNull { it.message?.takeIf(String::isNotBlank) }
            .joinToString(" | ")
            .lowercase()

        // 1. App Check specific failures (must be detected before generic 4xx/5xx/network checks)
        if ("too many attempts" in combinedMessage &&
            ("app check" in combinedMessage || "attestation" in combinedMessage || "firebase" in combinedMessage || isAppCheckCause(chain))
        ) {
            return FirebaseAiErrorKind.APP_CHECK_RATE_LIMITED
        }

        if ("app attestation failed" in combinedMessage ||
            ("app check" in combinedMessage && HTTP_403_REGEX.containsMatchIn(combinedMessage)) ||
            ("attestation" in combinedMessage && HTTP_403_REGEX.containsMatchIn(combinedMessage)) ||
            ("firebaseappcheck" in combinedMessage && HTTP_403_REGEX.containsMatchIn(combinedMessage)) ||
            ("app check" in combinedMessage && "permission" in combinedMessage) ||
            ("app check" in combinedMessage && "forbidden" in combinedMessage) ||
            ("app check" in combinedMessage && "unauthenticated" in combinedMessage) ||
            (isAppCheckCause(chain) && HTTP_403_REGEX.containsMatchIn(combinedMessage))
        ) {
            return FirebaseAiErrorKind.APP_CHECK_ATTESTATION_FAILED
        }

        if (("app check" in combinedMessage && ("expired" in combinedMessage || "invalid" in combinedMessage || "empty token" in combinedMessage || "token" in combinedMessage)) ||
            ("x-firebase-appcheck" in combinedMessage) ||
            (isAppCheckCause(chain) && ("expired" in combinedMessage || "invalid" in combinedMessage))
        ) {
            return FirebaseAiErrorKind.APP_CHECK_TOKEN_EXPIRED_OR_INVALID
        }

        // 2. Timeouts
        if (chain.any {
                it is TimeoutCancellationException ||
                    it is RequestTimeoutException ||
                    it is SocketTimeoutException
            } || "deadline exceeded" in combinedMessage || "timed out" in combinedMessage
        ) {
            return FirebaseAiErrorKind.TIMEOUT
        }

        // 3. Quota / rate limiting
        if (chain.any { it is QuotaExceededException } ||
            HTTP_429_REGEX.containsMatchIn(combinedMessage) ||
            QUOTA_PHRASES.any { it in combinedMessage }
        ) {
            return FirebaseAiErrorKind.QUOTA_EXCEEDED
        }

        // 4. Network / connectivity
        if (chain.any {
                it is UnknownHostException ||
                    it is ConnectException ||
                    it is NoRouteToHostException ||
                    it is SSLException
            } || NETWORK_PHRASES.any { it in combinedMessage }
        ) {
            return FirebaseAiErrorKind.NETWORK_UNAVAILABLE
        }

        // 5. Safety / blocked content
        if (chain.any { it is PromptBlockedException || it is ResponseStoppedException }) {
            return FirebaseAiErrorKind.CONTENT_BLOCKED
        }

        // 6. Configuration / API key / non-App-Check 400-403
        if (chain.any { it is InvalidAPIKeyException } ||
            "api key not valid" in combinedMessage ||
            "firebase ai logic" in combinedMessage && "not enabled" in combinedMessage
        ) {
            return FirebaseAiErrorKind.AI_CONFIGURATION_ERROR
        }

        if (HTTP_403_REGEX.containsMatchIn(combinedMessage)) {
            // Firebase AI Logic returns HTTP 403 when App Check enforcement rejects an unverified request.
            return FirebaseAiErrorKind.APP_CHECK_ATTESTATION_FAILED
        }

        if (HTTP_400_401_REGEX.containsMatchIn(combinedMessage)) {
            return FirebaseAiErrorKind.AI_CONFIGURATION_ERROR
        }

        // 7. Transient backend availability errors
        if (HTTP_5XX_REGEX.containsMatchIn(combinedMessage) ||
            SERVICE_UNAVAILABLE_PHRASES.any { it in combinedMessage } ||
            chain.any { it is ServerException }
        ) {
            return FirebaseAiErrorKind.SERVICE_UNAVAILABLE
        }

        if (chain.any { it is IOException }) {
            return FirebaseAiErrorKind.NETWORK_UNAVAILABLE
        }

        return FirebaseAiErrorKind.UNKNOWN
    }

    fun isTransientForFailover(error: Throwable): Boolean {
        return when (classify(error)) {
            FirebaseAiErrorKind.TIMEOUT,
            FirebaseAiErrorKind.QUOTA_EXCEEDED,
            FirebaseAiErrorKind.SERVICE_UNAVAILABLE,
            -> true

            FirebaseAiErrorKind.APP_CHECK_ATTESTATION_FAILED,
            FirebaseAiErrorKind.APP_CHECK_TOKEN_EXPIRED_OR_INVALID,
            FirebaseAiErrorKind.APP_CHECK_RATE_LIMITED,
            FirebaseAiErrorKind.NETWORK_UNAVAILABLE,
            FirebaseAiErrorKind.CONTENT_BLOCKED,
            FirebaseAiErrorKind.AI_CONFIGURATION_ERROR,
            FirebaseAiErrorKind.UNKNOWN,
            -> false
        }
    }

    fun toUserMessage(
        error: Throwable,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
    ): String {
        if (error is FirebaseAiFailureException && error.userMessage.isNotBlank()) {
            return error.userMessage
        }
        return userMessageFor(classify(error), isDebugBuild)
    }

    fun userMessageFor(
        kind: FirebaseAiErrorKind,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
    ): String {
        return when (kind) {
            FirebaseAiErrorKind.APP_CHECK_ATTESTATION_FAILED -> {
                if (isDebugBuild) {
                    "App security verification failed (HTTP 403). For debug builds, register the App Check debug token from Logcat in Firebase Console → App Check → Manage debug tokens, then try again."
                } else {
                    "Could not verify this app build with Firebase security. Please ensure you are using an official JH Music release with an active internet connection and try again."
                }
            }

            FirebaseAiErrorKind.APP_CHECK_TOKEN_EXPIRED_OR_INVALID -> {
                "App verification session expired. Please wait a moment and try again."
            }

            FirebaseAiErrorKind.APP_CHECK_RATE_LIMITED -> {
                "App verification is temporarily cooling down after repeated attempts. Please wait a minute and try again."
            }

            FirebaseAiErrorKind.NETWORK_UNAVAILABLE -> {
                "No internet connection detected. Please check your network and try again."
            }

            FirebaseAiErrorKind.TIMEOUT -> {
                "The AI request timed out. Please check your connection and try again."
            }

            FirebaseAiErrorKind.QUOTA_EXCEEDED -> {
                "AI generation limit reached right now. Please wait a moment and try again."
            }

            FirebaseAiErrorKind.SERVICE_UNAVAILABLE -> {
                "The AI service is temporarily busy. Please try again in a few moments."
            }

            FirebaseAiErrorKind.CONTENT_BLOCKED -> {
                "This AI request could not be completed due to safety filters. Try adjusting the song details or language."
            }

            FirebaseAiErrorKind.AI_CONFIGURATION_ERROR -> {
                "AI service configuration is currently unavailable. Please update the app or try again later."
            }

            FirebaseAiErrorKind.UNKNOWN -> {
                "Could not complete the AI request right now. Please try again."
            }
        }
    }

    fun toFailureException(
        error: Throwable,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
    ): FirebaseAiFailureException {
        if (error is FirebaseAiFailureException) {
            return error
        }
        val kind = classify(error)
        return FirebaseAiFailureException(
            kind = kind,
            userMessage = userMessageFor(kind, isDebugBuild),
            cause = error,
        )
    }

    private fun isAppCheckCause(chain: List<Throwable>): Boolean {
        return chain.any { throwable ->
            val name = throwable.javaClass.name.lowercase()
            "appcheck" in name || "recaptcha" in name || "integrity" in name
        }
    }
}
