package com.example.ai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.security.ensureAppCheckConfigured
import com.example.security.getAppCheckState
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerationConfig
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.firebase.appcheck.FirebaseAppCheck
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

private const val TAG = "FirebaseAiGateway"

private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"

private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val TOKEN_FETCH_TIMEOUT_MS = 12_000L
private const val FORCE_REFRESH_COOLDOWN_MS = 60_000L

/**
 * Shared Firebase AI Logic & App Check gateway for all AI-powered features in JH Music.
 *
 * Guarantees that:
 * 1. Firebase App Check is configured before any model call.
 * 2. A valid App Check token is obtained prior to streaming from Firebase AI Logic.
 * 3. Expired tokens trigger at most one cooldown-guarded force refresh (never hammering
 *    App Check on HTTP 403 attestation failures, which avoids RetryManager lockouts).
 * 4. Primary (`gemini-4-hydrogen`, `ThinkingLevel.LOW`) fails over automatically to
 *    fallback (`gemini-3.5-flash-lite`, `ThinkingLevel.MINIMAL`) ONLY on transient
 *    timeout, quota, or 5xx errors — never masking HTTP 403 App Check errors or cancellation.
 * 5. All failures are translated through [FirebaseAiErrorMapper] into clear user-facing errors.
 */
@Singleton
class FirebaseAiGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val lastForceRefreshElapsedMs = AtomicLong(0L)

    fun createJsonModelPair(
        responseSchema: Schema,
        systemInstruction: Content,
        maxOutputTokens: Int = 4096,
    ): Pair<GenerativeModel, GenerativeModel> {
        ensureAppCheckConfigured(context)
        val primary = buildModel(
            modelName = PRIMARY_MODEL_NAME,
            config = generationConfig {
                responseMimeType = "application/json"
                this.responseSchema = responseSchema
                this.maxOutputTokens = maxOutputTokens
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = systemInstruction,
        )
        val fallback = buildModel(
            modelName = FALLBACK_MODEL_NAME,
            config = generationConfig {
                responseMimeType = "application/json"
                this.responseSchema = responseSchema
                this.maxOutputTokens = maxOutputTokens
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = systemInstruction,
        )
        return primary to fallback
    }

    suspend fun generateTextWithFailover(
        primaryModel: GenerativeModel,
        fallbackModel: GenerativeModel,
        prompt: String,
    ): String {
        ensureAppCheckConfigured(context)
        val appCheckState = getAppCheckState()
        Log.d(
            TAG,
            "Executing Firebase AI request (appCheckMode=${appCheckState.mode}, appId=${appCheckState.firebaseAppId})",
        )

        ensureAppCheckTokenReady(forceRefresh = false)

        return try {
            executeWithModelFailover(
                primaryModel = primaryModel,
                fallbackModel = fallbackModel,
                prompt = prompt,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val kind = FirebaseAiErrorMapper.classify(e)
            if (kind == FirebaseAiErrorKind.APP_CHECK_TOKEN_EXPIRED_OR_INVALID && canAttemptForceRefresh()) {
                Log.w(TAG, "Cached App Check token appears expired; attempting one guarded token refresh.")
                ensureAppCheckTokenReady(forceRefresh = true)
                try {
                    executeWithModelFailover(
                        primaryModel = primaryModel,
                        fallbackModel = fallbackModel,
                        prompt = prompt,
                    )
                } catch (retryError: CancellationException) {
                    throw retryError
                } catch (retryError: Exception) {
                    Log.e(TAG, "Firebase AI request failed after App Check token refresh", retryError)
                    throw FirebaseAiErrorMapper.toFailureException(retryError)
                }
            } else {
                Log.e(TAG, "Firebase AI request failed (kind=$kind, mode=${appCheckState.mode})", e)
                throw FirebaseAiErrorMapper.toFailureException(e)
            }
        }
    }

    private fun buildModel(
        modelName: String,
        config: GenerationConfig,
        systemInstruction: Content,
    ): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = config,
            systemInstruction = systemInstruction,
        )
    }

    private suspend fun ensureAppCheckTokenReady(forceRefresh: Boolean) {
        try {
            val token = withTimeout(TOKEN_FETCH_TIMEOUT_MS) {
                suspendCancellableCoroutine<String> { cont ->
                    FirebaseAppCheck.getInstance()
                        .getAppCheckToken(forceRefresh)
                        .addOnSuccessListener { result ->
                            if (cont.isActive) {
                                cont.resume(result.token)
                            }
                        }
                        .addOnFailureListener { err ->
                            if (cont.isActive) {
                                cont.resumeWith(Result.failure(err))
                            }
                        }
                }
            }
            if (token.isBlank()) {
                throw FirebaseAiFailureException(
                    kind = FirebaseAiErrorKind.APP_CHECK_TOKEN_EXPIRED_OR_INVALID,
                    userMessage = FirebaseAiErrorMapper.userMessageFor(
                        FirebaseAiErrorKind.APP_CHECK_TOKEN_EXPIRED_OR_INVALID,
                    ),
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "App Check token request timed out (forceRefresh=$forceRefresh)", e)
            throw FirebaseAiErrorMapper.toFailureException(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val state = getAppCheckState()
            Log.e(
                TAG,
                "App Check token fetch failed (forceRefresh=$forceRefresh, mode=${state.mode}, appId=${state.firebaseAppId})",
                e,
            )
            throw FirebaseAiErrorMapper.toFailureException(e)
        }
    }

    private suspend fun executeWithModelFailover(
        primaryModel: GenerativeModel,
        fallbackModel: GenerativeModel,
        prompt: String,
    ): String {
        return try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                streamText(primaryModel, prompt)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) timed out; failing over to $FALLBACK_MODEL_NAME", e)
            runFallback(fallbackModel, prompt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (FirebaseAiErrorMapper.isTransientForFailover(e)) {
                currentCoroutineContext().ensureActive()
                Log.w(
                    TAG,
                    "Primary model ($PRIMARY_MODEL_NAME) transient failure (${FirebaseAiErrorMapper.classify(e)}); failing over to $FALLBACK_MODEL_NAME",
                    e,
                )
                runFallback(fallbackModel, prompt)
            } else {
                throw e
            }
        }
    }

    private suspend fun runFallback(
        fallbackModel: GenerativeModel,
        prompt: String,
    ): String {
        return try {
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamText(fallbackModel, prompt)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Fallback model ($FALLBACK_MODEL_NAME) failed", e)
            throw e
        }
    }

    private suspend fun streamText(model: GenerativeModel, prompt: String): String {
        val builder = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            chunk.text?.let { builder.append(it) }
        }
        val result = builder.toString().trim()
        if (result.isEmpty()) {
            throw FirebaseAiFailureException(
                kind = FirebaseAiErrorKind.SERVICE_UNAVAILABLE,
                userMessage = "AI returned an empty response. Please try again.",
            )
        }
        return result
    }

    private fun canAttemptForceRefresh(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val prev = lastForceRefreshElapsedMs.get()
        if (prev != 0L && now - prev < FORCE_REFRESH_COOLDOWN_MS) {
            return false
        }
        return lastForceRefreshElapsedMs.compareAndSet(prev, now)
    }
}
