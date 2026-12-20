package com.example.story

import com.example.ai.FirebaseAiErrorKind
import com.example.ai.FirebaseAiErrorMapper
import com.example.ai.FirebaseAiFailureException
import com.example.ai.FirebaseAiGateway
import com.example.domain.model.Track
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong

/**
 * Generates rhythmically timed Story & Status lyric captions via the shared [FirebaseAiGateway]
 * (Firebase AI Logic + Firebase App Check), using `gemini-4-hydrogen` (`ThinkingLevel.LOW`) with
 * automatic transient failover to `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`) and
 * structured JSON output.
 */
@Singleton
class AiStoryLyricsGenerator @Inject constructor(
    private val aiGateway: FirebaseAiGateway,
) {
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

    private val systemPrompt by lazy {
        content {
            text(
                "You are a creative music story lyric timing assistant for short vertical Instagram Stories and WhatsApp Status videos. " +
                    "Always output strictly valid JSON matching the schema with evenly spaced, rhythmic, emotionally fitting short lyric lines " +
                    "(3 to 9 words each) that fit cleanly on a mobile vertical screen.",
            )
        }
    }

    private val modelPair: Pair<GenerativeModel, GenerativeModel> by lazy {
        aiGateway.createJsonModelPair(
            responseSchema = lyricsResponseSchema,
            systemInstruction = systemPrompt,
            maxOutputTokens = 4096,
        )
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

        val (primaryModel, fallbackModel) = modelPair
        val rawJson = aiGateway.generateTextWithFailover(
            primaryModel = primaryModel,
            fallbackModel = fallbackModel,
            prompt = prompt,
        )
        try {
            parseTimedLines(rawJson = rawJson, clipDurationSec = clipDurationSec)
        } catch (e: JSONException) {
            throw FirebaseAiFailureException(
                kind = FirebaseAiErrorKind.UNKNOWN,
                userMessage = "Received an unexpected AI lyrics format. Please try again.",
                cause = e,
            )
        } catch (e: FirebaseAiFailureException) {
            throw e
        } catch (e: Exception) {
            throw FirebaseAiErrorMapper.toFailureException(e)
        }
    }

    internal fun parseTimedLines(
        rawJson: String,
        clipDurationSec: Int,
    ): List<StoryTimedLine> {
        val cleanedJson = sanitizeJsonPayload(rawJson)
        val root = JSONObject(cleanedJson)
        val array = root.optJSONArray("lines")
            ?: throw FirebaseAiFailureException(
                kind = FirebaseAiErrorKind.UNKNOWN,
                userMessage = "AI response did not include lyric lines. Please try again.",
            )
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
            throw FirebaseAiFailureException(
                kind = FirebaseAiErrorKind.UNKNOWN,
                userMessage = "No lyric lines were generated. Please try again.",
            )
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
}
