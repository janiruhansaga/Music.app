package com.example.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class EqualizerBandState(
    val bandIndex: Int,
    val label: String,
    val levelMb: Int,
)

@Immutable
data class AudioEffectsState(
    val isSupported: Boolean = false,
    val isEnabled: Boolean = false,
    val minBandLevelMb: Int = -1500,
    val maxBandLevelMb: Int = 1500,
    val bands: List<EqualizerBandState> = DEFAULT_BANDS,
    val activePreset: String = "Flat",
    val bassBoostStrength: Int = 0,
) {
    companion object {
        val PRESETS = listOf("Flat", "Bass Boost", "Pop", "Rock", "Vocal", "Acoustic")
        val DEFAULT_BANDS = listOf(
            EqualizerBandState(0, "60Hz", 0),
            EqualizerBandState(1, "230Hz", 0),
            EqualizerBandState(2, "910Hz", 0),
            EqualizerBandState(3, "3.6kHz", 0),
            EqualizerBandState(4, "14kHz", 0),
        )
    }
}

/**
 * Manages real Android hardware [Equalizer] and [BassBoost] attached to ExoPlayer's `audioSessionId`.
 */
@Singleton
class AudioEffectsController @Inject constructor() {

    private val _state = MutableStateFlow(AudioEffectsState())
    val state: StateFlow<AudioEffectsState> = _state.asStateFlow()

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var attachedSessionId: Int = 0

    fun attachToAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == attachedSessionId) return
        release()
        attachedSessionId = audioSessionId

        runCatching {
            val eq = Equalizer(0, audioSessionId)
            val bb = runCatching { BassBoost(0, audioSessionId) }.getOrNull()

            val range = eq.bandLevelRange
            val minMb = range.getOrElse(0) { (-1500).toShort() }.toInt()
            val maxMb = range.getOrElse(1) { 1500.toShort() }.toInt()
            val numBands = eq.numberOfBands.toInt().coerceAtMost(5)

            val bands = (0 until numBands).map { i ->
                val centerHz = eq.getCenterFreq(i.toShort()) / 1000
                val label = if (centerHz >= 1000) {
                    val khz = centerHz / 1000f
                    if (khz == khz.toInt().toFloat()) "${khz.toInt()}kHz" else "%.1fkHz".format(khz)
                } else {
                    "${centerHz}Hz"
                }
                EqualizerBandState(
                    bandIndex = i,
                    label = label,
                    levelMb = eq.getBandLevel(i.toShort()).toInt(),
                )
            }

            equalizer = eq
            bassBoost = bb

            val current = _state.value
            eq.enabled = current.isEnabled
            bb?.enabled = current.isEnabled && current.bassBoostStrength > 0
            if (current.bassBoostStrength > 0) {
                runCatching { bb?.setStrength(current.bassBoostStrength.toShort()) }
            }

            _state.update {
                it.copy(
                    isSupported = true,
                    minBandLevelMb = minMb,
                    maxBandLevelMb = maxMb,
                    bands = if (bands.isNotEmpty()) bands else it.bands,
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "Hardware AudioEffect unavailable on this device: ${err.message}")
            _state.update { it.copy(isSupported = false) }
        }
    }

    fun setEnabled(enabled: Boolean) {
        runCatching {
            equalizer?.enabled = enabled
            bassBoost?.enabled = enabled && _state.value.bassBoostStrength > 0
        }
        _state.update { it.copy(isEnabled = enabled) }
    }

    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        val current = _state.value
        val clamped = levelMb.coerceIn(current.minBandLevelMb, current.maxBandLevelMb)
        runCatching {
            if (equalizer?.enabled == false) equalizer?.enabled = true
            equalizer?.setBandLevel(bandIndex.toShort(), clamped.toShort())
        }
        _state.update { prev ->
            prev.copy(
                isEnabled = true,
                activePreset = "Custom",
                bands = prev.bands.map { band ->
                    if (band.bandIndex == bandIndex) band.copy(levelMb = clamped) else band
                },
            )
        }
    }

    fun applyPreset(presetName: String) {
        val current = _state.value
        val targets = when (presetName) {
            "Bass Boost" -> listOf(750, 450, 50, -50, 100)
            "Pop" -> listOf(-100, 250, 450, 300, -100)
            "Rock" -> listOf(550, 250, -150, 350, 550)
            "Vocal" -> listOf(-250, 100, 550, 450, 100)
            "Acoustic" -> listOf(350, 150, 200, 350, 250)
            else -> listOf(0, 0, 0, 0, 0) // Flat
        }

        val updatedBands = current.bands.mapIndexed { idx, band ->
            val raw = targets.getOrElse(idx) { 0 }
            val clamped = raw.coerceIn(current.minBandLevelMb, current.maxBandLevelMb)
            runCatching { equalizer?.setBandLevel(band.bandIndex.toShort(), clamped.toShort()) }
            band.copy(levelMb = clamped)
        }
        val shouldEnable = presetName != "Flat" || current.bassBoostStrength > 0
        runCatching { equalizer?.enabled = shouldEnable }

        _state.update {
            it.copy(
                isEnabled = shouldEnable,
                activePreset = presetName,
                bands = updatedBands,
            )
        }
    }

    fun setBassBoostStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            bassBoost?.enabled = clamped > 0
            bassBoost?.setStrength(clamped.toShort())
        }
        _state.update {
            it.copy(
                isEnabled = if (clamped > 0) true else it.isEnabled,
                bassBoostStrength = clamped,
            )
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
        attachedSessionId = 0
    }

    companion object {
        private const val TAG = "AudioEffectsController"
    }
}
