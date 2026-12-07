package com.example.commute

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private const val VOICE_TAG = "CommuteVoice"

/**
 * Announces approaching bus/train stops clearly through headphones, Bluetooth earbuds,
 * or phone speaker using on-device Android TextToSpeech (works offline on commutes)
 * paired with gentle haptic vibration.
 */
@Singleton
class CommuteVoiceAnnouncer @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var pendingUtterance: (() -> Unit)? = null
    private var repeatAlertJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null

    private val speechAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun ensureInitialized(onReady: () -> Unit) {
        if (isTtsReady && tts != null) {
            onReady()
            return
        }
        pendingUtterance = onReady
        if (tts != null) return

        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isTtsReady = true
                tts?.setAudioAttributes(speechAttributes)
                tts?.setSpeechRate(0.95f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == UTTERANCE_FINAL) {
                            abandonAudioFocus()
                        }
                    }

                    @Deprecated("Deprecated in Android SDK")
                    override fun onError(utteranceId: String?) {
                        abandonAudioFocus()
                    }
                })
                val action = pendingUtterance
                pendingUtterance = null
                action?.invoke()
            } else {
                Log.w(VOICE_TAG, "TextToSpeech init failed with status=$status")
                pendingUtterance = null
            }
        }
    }

    /**
     * Announces arrival twice (with a brief pause) plus a distinct double-pulse vibration
     * so commuters wearing headphones or resting on a bus/train definitely notice.
     */
    fun announceArrival(
        stopName: String,
        radiusMeters: Int,
        language: VoiceAlertLanguage,
    ) {
        stopSpeaking()
        vibrateArrivalPattern()
        repeatAlertJob = scope.launch {
            speakOnceInternal(stopName, radiusMeters, language, isFinalPass = false)
            delay(6_500L)
            vibrateArrivalPattern()
            speakOnceInternal(stopName, radiusMeters, language, isFinalPass = true)
        }
    }

    fun testVoice(
        stopName: String,
        radiusMeters: Int,
        language: VoiceAlertLanguage,
    ) {
        stopSpeaking()
        speakOnceInternal(stopName.ifBlank { "Colombo Fort" }, radiusMeters, language, isFinalPass = true)
    }

    fun stopSpeaking() {
        repeatAlertJob?.cancel()
        repeatAlertJob = null
        runCatching { tts?.stop() }
        cancelVibration()
        abandonAudioFocus()
    }

    private fun speakOnceInternal(
        stopName: String,
        radiusMeters: Int,
        language: VoiceAlertLanguage,
        isFinalPass: Boolean,
    ) {
        ensureInitialized {
            val engine = tts ?: return@ensureInitialized
            requestAudioFocus()
            val cleanStop = stopName.trim().ifBlank { "your stop" }
            val sinhalaLocale = Locale("si", "LK")
            val englishLocale = Locale.US
            val sinhalaSupported = isLocaleAvailable(engine, sinhalaLocale)

            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }

            val finalId = if (isFinalPass) UTTERANCE_FINAL else UTTERANCE_INTERMEDIATE

            when (language) {
                VoiceAlertLanguage.SINHALA -> {
                    if (sinhalaSupported) {
                        engine.language = sinhalaLocale
                        val text = "ඔබේ ගමනාන්තයට ළඟයි! $cleanStop නැවතුමට මීටර් $radiusMeters ක් පමණයි. කරුණාකර බැසීමට සූදානම් වන්න."
                        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, finalId)
                    } else {
                        // Graceful fallback when Sinhala voice pack is not downloaded on device
                        engine.language = englishLocale
                        val text = "Attention! Approaching $cleanStop. Only $radiusMeters meters remaining. Please get ready to get off."
                        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, finalId)
                    }
                }

                VoiceAlertLanguage.ENGLISH -> {
                    engine.language = englishLocale
                    val text = "Attention! You are approaching $cleanStop. Less than $radiusMeters meters remaining. Please get ready to get off."
                    engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, finalId)
                }

                VoiceAlertLanguage.BOTH -> {
                    if (sinhalaSupported) {
                        engine.language = sinhalaLocale
                        val siText = "ඔබේ ගමනාන්තයට ළඟයි! $cleanStop ළඟයි. කරුණාකර සූදානම් වන්න."
                        engine.speak(siText, TextToSpeech.QUEUE_FLUSH, params, UTTERANCE_INTERMEDIATE)
                        // Queue English right after Sinhala for maximum clarity
                        scope.launch {
                            delay(3_400L)
                            if (tts != null) {
                                engine.language = englishLocale
                                val enText = "Approaching $cleanStop. Less than $radiusMeters meters remaining."
                                engine.speak(enText, TextToSpeech.QUEUE_ADD, params, finalId)
                            }
                        }
                    } else {
                        engine.language = englishLocale
                        val text = "Attention! Approaching $cleanStop. Less than $radiusMeters meters remaining. Please get ready to get off."
                        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, finalId)
                    }
                }
            }
        }
    }

    private fun isLocaleAvailable(engine: TextToSpeech, locale: Locale): Boolean {
        val result = engine.isLanguageAvailable(locale)
        return result == TextToSpeech.LANG_AVAILABLE ||
            result == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
            result == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(speechAttributes)
                .setAcceptsDelayedFocusGain(false)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            )
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(null)
        }
    }

    private fun vibrateArrivalPattern() {
        runCatching {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val timings = longArrayOf(0L, 400L, 200L, 400L, 200L, 600L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amplitudes = intArrayOf(0, 220, 0, 240, 0, 255)
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        }
    }

    private fun cancelVibration() {
        runCatching { getVibrator()?.cancel() }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    companion object {
        private const val UTTERANCE_INTERMEDIATE = "commute_alert_mid"
        private const val UTTERANCE_FINAL = "commute_alert_final"
    }
}
