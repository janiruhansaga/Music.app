package com.example.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

@Immutable
data class AudioBeatState(
    val bassLevel: Float = 0f,
    val midLevel: Float = 0f,
    val highLevel: Float = 0f,
    val energyLevel: Float = 0f,
    val beatPulse: Float = 0f,
    val bands: List<Float> = EMPTY_BANDS,
) {
    companion object {
        const val BAND_COUNT = 16
        val EMPTY_BANDS: List<Float> = List(BAND_COUNT) { 0f }
        val SILENT = AudioBeatState()
    }
}

/**
 * Zero-permission, real-time PCM audio beat, bass, and 16-band spectrum analyzer attached
 * directly to Media3 ExoPlayer's [androidx.media3.exoplayer.audio.AudioSink].
 *
 * Passes decoded audio samples through untouched while extracting live sub-bass (<160 Hz),
 * kick-drum onset pulses, and logarithmic frequency bands for UI animations.
 */
@OptIn(UnstableApi::class)
@Singleton
class AudioBeatAnalyzer @Inject constructor() {

    private val _beatState = MutableStateFlow(AudioBeatState.SILENT)
    val beatState: StateFlow<AudioBeatState> = _beatState.asStateFlow()

    fun createAudioProcessor(): AudioProcessor = RealTimeBeatAudioProcessor()

    fun resetToSilence() {
        _beatState.value = AudioBeatState.SILENT
    }

    private inner class RealTimeBeatAudioProcessor : BaseAudioProcessor() {

        private var sampleRate = 44_100
        private var channelCount = 2
        private var encoding = C.ENCODING_PCM_16BIT

        // Two-pole low-pass filter state for sub-bass isolation (<160 Hz)
        private var lp1 = 0f
        private var lp2 = 0f
        private var midLp = 0f

        // Smooth envelopes & adaptive AGC peaks
        private var smoothBass = 0f
        private var smoothMid = 0f
        private var smoothHigh = 0f
        private var smoothEnergy = 0f
        private var avgBass = 0.05f
        private var beatPulse = 0f
        private var runningBassPeak = 0.18f
        private var runningMidPeak = 0.16f
        private var runningHighPeak = 0.10f
        private var runningEnergyPeak = 0.22f

        // Ring buffer for 256-sample Goertzel 16-band spectrum
        private val windowSize = 256
        private val monoWindow = FloatArray(windowSize)
        private var windowPos = 0
        private val smoothBands = FloatArray(AudioBeatState.BAND_COUNT)
        private val bandPeaks = FloatArray(AudioBeatState.BAND_COUNT) { 0.12f }
        private val goertzelCoeffs = FloatArray(AudioBeatState.BAND_COUNT)
        private val hannWindow = FloatArray(windowSize) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (windowSize - 1)))).toFloat()
        }

        private var lastEmitElapsedMs = 0L

        override fun onConfigure(
            inputAudioFormat: AudioProcessor.AudioFormat,
        ): AudioProcessor.AudioFormat {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
                inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
            ) {
                return AudioProcessor.AudioFormat.NOT_SET
            }
            sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
            channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
            encoding = inputAudioFormat.encoding
            recomputeGoertzelCoefficients()
            return inputAudioFormat
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val remaining = inputBuffer.remaining()
            if (remaining <= 0) return

            // Analyze a read-only duplicate preserving exact ByteOrder (duplicate() resets to BIG_ENDIAN!)
            runCatching {
                analyzeBuffer(inputBuffer.duplicate().order(inputBuffer.order()))
            }

            val output = replaceOutputBuffer(remaining)
            output.put(inputBuffer)
            output.flip()
        }

        override fun onFlush() {
            resetFilters()
        }

        override fun onReset() {
            resetFilters()
            _beatState.value = AudioBeatState.SILENT
        }

        private fun resetFilters() {
            lp1 = 0f
            lp2 = 0f
            midLp = 0f
            smoothBass = 0f
            smoothMid = 0f
            smoothHigh = 0f
            smoothEnergy = 0f
            beatPulse = 0f
            avgBass = 0.05f
            runningBassPeak = 0.18f
            runningMidPeak = 0.16f
            runningHighPeak = 0.10f
            runningEnergyPeak = 0.22f
            windowPos = 0
            monoWindow.fill(0f)
            smoothBands.fill(0f)
            bandPeaks.fill(0.12f)
        }

        private fun sanitizeUnit(value: Float): Float =
            if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

        private fun recomputeGoertzelCoefficients() {
            val sr = sampleRate.toDouble()
            for (b in BAND_FREQUENCIES_HZ.indices) {
                val freq = BAND_FREQUENCIES_HZ[b].coerceAtMost(sr * 0.45)
                val k = (0.5 + (windowSize * freq) / sr).toInt().coerceIn(1, windowSize / 2 - 1)
                val omega = (2.0 * PI * k) / windowSize
                goertzelCoeffs[b] = (2.0 * cos(omega)).toFloat()
            }
        }

        private fun analyzeBuffer(buf: ByteBuffer) {
            val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
            val frameBytes = bytesPerSample * channelCount
            if (frameBytes <= 0) return
            val totalFrames = buf.remaining() / frameBytes
            if (totalFrames <= 0) return

            // Low-pass cutoff alpha values (~155 Hz for sub-bass, ~2400 Hz for mid/high split)
            val bassAlpha = (2f * PI.toFloat() * 155f / (sampleRate + 2f * PI.toFloat() * 155f))
                .coerceIn(0.005f, 0.25f)
            val midAlpha = (2f * PI.toFloat() * 2400f / (sampleRate + 2f * PI.toFloat() * 2400f))
                .coerceIn(0.05f, 0.65f)

            var bassSq = 0.0
            var midSq = 0.0
            var highSq = 0.0
            var totalSq = 0.0

            val startPos = buf.position()
            for (frame in 0 until totalFrames) {
                var mono = 0f
                val frameOffset = startPos + frame * frameBytes
                if (encoding == C.ENCODING_PCM_16BIT) {
                    for (ch in 0 until channelCount) {
                        val idx = frameOffset + ch * 2
                        val lo = buf.get(idx).toInt() and 0xFF
                        val hi = buf.get(idx + 1).toInt()
                        val pcm = ((hi shl 8) or lo).toShort().toFloat() / 32768f
                        mono += pcm
                    }
                } else {
                    for (ch in 0 until channelCount) {
                        val idx = frameOffset + ch * 4
                        val rawSample = buf.getFloat(idx)
                        if (rawSample.isFinite()) {
                            mono += rawSample.coerceIn(-2f, 2f)
                        }
                    }
                }
                mono = (mono / channelCount).let { if (it.isFinite()) it.coerceIn(-2f, 2f) else 0f }

                // 2-pole cascaded LPF isolates punchy kick & sub-bass
                lp1 += bassAlpha * (mono - lp1)
                lp2 += bassAlpha * (lp1 - lp2)
                midLp += midAlpha * (mono - midLp)

                if (!lp1.isFinite() || !lp2.isFinite() || !midLp.isFinite()) {
                    lp1 = 0f
                    lp2 = 0f
                    midLp = 0f
                }

                val bassSample = lp2
                val midSample = midLp - lp2
                val highSample = mono - midLp

                bassSq += (bassSample * bassSample).toDouble()
                midSq += (midSample * midSample).toDouble()
                highSq += (highSample * highSample).toDouble()
                totalSq += (mono * mono).toDouble()

                monoWindow[windowPos] = mono
                windowPos = (windowPos + 1) % windowSize
            }

            val invN = 1.0 / totalFrames
            val rawBass = sqrt((bassSq * invN).coerceAtLeast(0.0)).toFloat().let { if (it.isFinite()) it else 0f }
            val rawMid = sqrt((midSq * invN).coerceAtLeast(0.0)).toFloat().let { if (it.isFinite()) it else 0f }
            val rawHigh = sqrt((highSq * invN).coerceAtLeast(0.0)).toFloat().let { if (it.isFinite()) it else 0f }
            val rawEnergy = sqrt((totalSq * invN).coerceAtLeast(0.0)).toFloat().let { if (it.isFinite()) it else 0f }

            // Adaptive peak tracking so both soft acoustic & booming bass tracks react vibrantly
            runningBassPeak = maxOf(rawBass, runningBassPeak * 0.996f, 0.08f).let { if (it.isFinite()) it else 0.18f }
            runningMidPeak = maxOf(rawMid, runningMidPeak * 0.996f, 0.07f).let { if (it.isFinite()) it else 0.16f }
            runningHighPeak = maxOf(rawHigh, runningHighPeak * 0.996f, 0.04f).let { if (it.isFinite()) it else 0.10f }
            runningEnergyPeak = maxOf(rawEnergy, runningEnergyPeak * 0.996f, 0.10f).let { if (it.isFinite()) it else 0.22f }

            val normBass = sanitizeUnit(rawBass / runningBassPeak)
            val normMid = sanitizeUnit(rawMid / runningMidPeak)
            val normHigh = sanitizeUnit(rawHigh / runningHighPeak)
            val normEnergy = sanitizeUnit(rawEnergy / runningEnergyPeak)

            // Fast attack, smooth release envelopes
            smoothBass = sanitizeUnit(
                if (normBass > smoothBass) {
                    smoothBass * 0.25f + normBass * 0.75f
                } else {
                    smoothBass * 0.78f + normBass * 0.22f
                },
            )
            smoothMid = sanitizeUnit(
                if (normMid > smoothMid) {
                    smoothMid * 0.30f + normMid * 0.70f
                } else {
                    smoothMid * 0.80f + normMid * 0.20f
                },
            )
            smoothHigh = sanitizeUnit(
                if (normHigh > smoothHigh) {
                    smoothHigh * 0.30f + normHigh * 0.70f
                } else {
                    smoothHigh * 0.76f + normHigh * 0.24f
                },
            )
            smoothEnergy = sanitizeUnit(smoothEnergy * 0.60f + normEnergy * 0.40f)

            // Kick/beat onset detection
            avgBass = (avgBass * 0.90f + rawBass * 0.10f).let { if (it.isFinite()) it.coerceAtLeast(0f) else 0.05f }
            val onsetRatio = if (avgBass > 0.005f) rawBass / avgBass else 0f
            if (onsetRatio.isFinite() && onsetRatio > 1.22f && normBass > 0.32f) {
                val hit = sanitizeUnit((onsetRatio - 1.15f) * 1.35f).coerceIn(0.35f, 1f)
                beatPulse = maxOf(beatPulse, hit)
            } else {
                beatPulse *= 0.80f
                if (!beatPulse.isFinite() || beatPulse < 0.02f) beatPulse = 0f
            }

            // Throttle UI state emission to ~50fps (~20ms)
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastEmitElapsedMs < 20L) return
            lastEmitElapsedMs = nowMs

            // Compute 16 logarithmic frequency bands via Goertzel on the latest 256 mono samples
            val bandList = ArrayList<Float>(AudioBeatState.BAND_COUNT)
            for (b in 0 until AudioBeatState.BAND_COUNT) {
                val coeff = goertzelCoeffs[b]
                var s0 = 0f
                var s1 = 0f
                var s2 = 0f
                var idx = windowPos
                for (n in 0 until windowSize) {
                    val sample = monoWindow[idx] * hannWindow[n]
                    s0 = sample + coeff * s1 - s2
                    s2 = s1
                    s1 = s0
                    idx++
                    if (idx == windowSize) idx = 0
                }
                val power = (s1 * s1 + s2 * s2 - coeff * s1 * s2).let { if (it.isFinite() && it > 0f) it else 0f }
                val mag = (sqrt(power) / (windowSize * 0.45f)).let { if (it.isFinite()) it else 0f }
                bandPeaks[b] = maxOf(mag, bandPeaks[b] * 0.994f, 0.05f).let { if (it.isFinite()) it else 0.12f }
                val normalized = sanitizeUnit(mag / bandPeaks[b])
                val prev = sanitizeUnit(smoothBands[b])
                val next = sanitizeUnit(
                    if (normalized > prev) {
                        prev * 0.25f + normalized * 0.75f
                    } else {
                        prev * 0.72f + normalized * 0.28f
                    },
                )
                smoothBands[b] = next
                bandList.add(next)
            }

            _beatState.value = AudioBeatState(
                bassLevel = smoothBass,
                midLevel = smoothMid,
                highLevel = smoothHigh,
                energyLevel = smoothEnergy,
                beatPulse = sanitizeUnit(beatPulse),
                bands = bandList,
            )
        }
    }

    companion object {
        private val BAND_FREQUENCIES_HZ = doubleArrayOf(
            60.0, 95.0, 140.0, 200.0,
            290.0, 420.0, 600.0, 860.0,
            1220.0, 1720.0, 2400.0, 3300.0,
            4500.0, 6200.0, 8500.0, 11500.0,
        )
    }
}
