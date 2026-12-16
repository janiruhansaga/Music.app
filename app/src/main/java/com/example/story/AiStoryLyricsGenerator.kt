package com.example.story

import android.util.Log
import com.example.domain.model.Track
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.firebase.appcheck.FirebaseAppCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.roundToLong

private const val TAG = "AiStoryLyricsGen"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val TOKEN_REFRESH_TIMEOUT_MS = 12_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

/**
 * Generates rhythmically timed Story & Status lyric captions via Firebase AI Logic (Gemini),
 * using `gemini-4-hydrogen` (`ThinkingLevel.LOW`) with automatic transient failover to
 * `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`) and structured JSON output.
 */
@Singleton
class AiStoryLyricsGenerator @Inject constructor() {

    private val lyricsResponseSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "lines" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "offsetSec" to Schema.double("Start time in seconds within the story clip (0.0 to clip duration)"),
                            "text" to Schema.string("Short rhythmic lyric line (3 to 9 words) suitable for a 9:16 music story"),
                        ),
                    ),
                    description = "Ordered list of timed lyric lines for the story clip",
                ),
            ),
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = lyricsResponseSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are a creative music story lyric timing assistant for short vertical Instagram Stories and WhatsApp Status videos. " +
                        "Always output strictly valid JSON matching the schema with evenly spaced, rhythmic, emotionally fitting short lyric lines " +
                        "(3 to 9 words each) that fit cleanly on a mobile vertical screen.",
                )
            },
        )

    private val primaryModel: GenerativeModel by lazy {
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel: GenerativeModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    suspend fun generateTimedStoryLyrics(
        track: Track,
        clipDurationSec: Int,
        language: StoryAiLanguage,
        existingLyricsSnippet: String? = null,
    ): List<StoryTimedLine> = withContext(Dispatchers.IO) {
        val targetCount = if (clipDurationSec >= 25) 9 else 6
        val prompt = buildString {
            appendLine("Create $targetCount rhythmically timed lyric lines for a $clipDurationSec-second vertical Instagram Story / WhatsApp Status video.")
            appendLine("Song Title: ${track.title}")
            appendLine("Artist: ${track.artist}")
            if (track.album.isNotBlank()) {
                appendLine("Album: ${track.album}")
            }
            appendLine("Language requirement: ${language.promptDirective}")
            if (!existingLyricsSnippet.isNullOrBlank()) {
                appendLine("Reference lyrics excerpt from the song (adapt/select the best $targetCount punchy lines and time them cleanly from 0.4s to ${clipDurationSec - 2}s):")
                appendLine(existingLyricsSnippet.take(900))
            } else {
                appendLine("No external synced lyrics file was available. Write $targetCount authentic, evocative, music-story-ready lyric/vibe lines matching the song's title, artist style, and mood.")
            }
            appendLine("Rules:")
            appendLine("- offsetSec must strictly increase between 0.4 and ${(clipDurationSec - 1.8).coerceAtLeast(3.0)}.")
            appendLine("- Keep each line short (3 to 8 words) so animated karaoke/typewriter typography looks crisp on a phone screen.")
            appendLine("- Never include timestamps or numbering inside the 'text' field.")
        }

        val rawJson = executeWithTokenRefreshAndFailover(prompt)
        parseTimedLines(rawJson = rawJson, clipDurationSec = clipDurationSec)
    }

    private suspend fun executeWithTokenRefreshAndFailover(prompt: String): String {
        return try {
            runPrimaryOrFailover(prompt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isAppCheckTokenError(e)) {
                throw e
            }
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "App Check token error detected (${e.message}); forcing token refresh and retrying once")
            val (refreshed, refreshError) = forceRefreshAppCheckToken()
            if (!refreshed) {
                if (!refreshError.isNullOrBlank()) {
                    throw IllegalStateException("${e.message ?: "Firebase App Check token is invalid."} ($refreshError)", e)
                }
                throw e
            }
            currentCoroutineContext().ensureActive()
            runPrimaryOrFailover(prompt)
        }
    }

    private suspend fun runPrimaryOrFailover(prompt: String): String {
        return try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                streamText(primaryModel, prompt)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out, failing over to gemini-3.5-flash-lite", e)
            runFallback(prompt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isTransientAiFailure(e)) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary model transient error (${e.message}), failing over to gemini-3.5-flash-lite", e)
                runFallback(prompt)
            } else {
                Log.e(TAG, "Primary AI lyrics generation failed", e)
                throw e
            }
        }
    }

    private suspend fun forceRefreshAppCheckToken(): Pair<Boolean, String?> {
        return try {
            withTimeout(TOKEN_REFRESH_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    FirebaseAppCheck.getInstance()
                        .getAppCheckToken(true)
                        .addOnSuccessListener { result ->
                            if (cont.isActive) {
                                cont.resume((result.token.isNotBlank()) to null)
                            }
                        }
                        .addOnFailureListener { err ->
                            Log.w(TAG, "Forced App Check token refresh failed", err)
                            if (cont.isActive) {
                                cont.resume(false to err.message?.take(120))
                            }
                        }
                }
            }
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                Log.w(TAG, "Forced App Check token refresh timed out")
                false to "App Check timed out"
            } else {
                throw e
            }
        } catch (e: Exception) {
            Log.w(TAG, "Forced App Check token refresh threw exception", e)
            false to e.message?.take(120)
        }
    }

    private suspend fun runFallback(prompt: String): String {
        return try {
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamText(fallbackModel, prompt)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Fallback AI lyrics request timed out", e)
            throw IllegalStateException("AI lyrics generation timed out. Please try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Fallback AI lyrics generation failed", e)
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
            throw IllegalStateException("AI returned an empty response. Please try again.")
        }
        return result
    }

    private fun parseTimedLines(
        rawJson: String,
        clipDurationSec: Int,
    ): List<StoryTimedLine> {
        val cleanedJson = sanitizeJsonPayload(rawJson)
        val root = JSONObject(cleanedJson)
        val array = root.optJSONArray("lines")
            ?: throw IllegalStateException("AI response did not include lyric lines.")
        val maxOffsetMs = ((clipDurationSec * 1000L) - 1200L).coerceAtLeast(1500L)
        val parsed = mutableListOf<StoryTimedLine>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val text = item.optString("text").trim()
            if (text.isBlank()) continue
            val rawSec = item.optDouble("offsetSec", -1.0)
            val offsetMs = if (rawSec.isFinite() && rawSec >= 0.0) {
                (rawSec * 1000.0).roundToLong().coerceIn(0L, maxOffsetMs)
            } else {
                ((i.toFloat() / array.length().coerceAtLeast(1)) * maxOffsetMs).toLong()
            }
            parsed += StoryTimedLine(offsetMs = offsetMs, text = text)
        }
        if (parsed.isEmpty()) {
            throw IllegalStateException("No lyric lines were generated. Please try again.")
        }
        return parsed.sortedBy { it.offsetMs }
    }

    private fun sanitizeJsonPayload(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) {
            trimmed.substring(start, end + 1)
        } else {
            trimmed
        }
    }

    private fun isAppCheckTokenError(e: Exception): Boolean {
        val message = buildString {
            var cur: Throwable? = e
            while (cur != null) {
                append(' ').append(cur.message.orEmpty())
                cur = cur.cause
            }
        }.lowercase()
        return "app check" in message ||
            "token is invalid" in message ||
            "invalid token" in message ||
            "attestation" in message
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }
}
