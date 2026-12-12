package com.example.player

import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

@Immutable
data class SpatialAudioState(
    val slowedReverbEnabled: Boolean = false,
    val slowedSpeed: Float = 0.85f,       // 0.72f .. 0.96f (applies to both speed & tape pitch)
    val reverbAmount: Float = 0.52f,      // 0.0f .. 1.0f wet hall reverb mix
    val audio8dEnabled: Boolean = false,
    val audio8dSpeedHz: Float = 0.16f,    // 0.08f .. 0.36f Hz (360° orbit rate around head)
)

/**
 * Real-time zero-permission Media3 PCM DSP engine providing:
 * 1. **Slowed + Reverb**: Lush stereo Freeverb (4 damped comb filters + 2 allpass diffusers per channel)
 *    paired with ExoPlayer's tape-style speed + pitch drop.
 * 2. **8D Spatial Audio**: 360° equal-power stereo rotation + Interaural Time Difference (ITD) micro-delay +
 *    front/back pinna head-shadow filtering + wide spatial hall tail.
 *
 * Processes both PCM 16-bit and PCM Float streams with soft-limiting headroom protection so audio never clips.
 */
@OptIn(UnstableApi::class)
@Singleton
class SpatialReverbAudioProcessor @Inject constructor() {

    private val _state = MutableStateFlow(SpatialAudioState())
    val state: StateFlow<SpatialAudioState> = _state.asStateFlow()

    @Volatile
    private var snapshotState: SpatialAudioState = SpatialAudioState()

    fun createAudioProcessor(): AudioProcessor = RealTimeSpatialReverbProcessor()

    fun setSlowedReverbEnabled(enabled: Boolean) {
        updateState { it.copy(slowedReverbEnabled = enabled) }
    }

    fun setSlowedSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.72f, 0.96f)
        updateState { it.copy(slowedSpeed = clamped) }
    }

    fun setReverbAmount(amount: Float) {
        val clamped = amount.coerceIn(0f, 1f)
        updateState { it.copy(reverbAmount = clamped) }
    }

    fun setAudio8dEnabled(enabled: Boolean) {
        updateState { it.copy(audio8dEnabled = enabled) }
    }

    fun setAudio8dSpeedHz(speedHz: Float) {
        val clamped = speedHz.coerceIn(0.08f, 0.36f)
        updateState { it.copy(audio8dSpeedHz = clamped) }
    }

    private inline fun updateState(transform: (SpatialAudioState) -> SpatialAudioState) {
        _state.update { prev ->
            val next = transform(prev)
            snapshotState = next
            next
        }
    }

    private inner class RealTimeSpatialReverbProcessor : BaseAudioProcessor() {

        private var sampleRate = 44_100
        private var channelCount = 2
        private var encoding = C.ENCODING_PCM_16BIT

        // Stereo Freeverb comb + allpass banks
        private var combsL: Array<CombFilter> = emptyArray()
        private var combsR: Array<CombFilter> = emptyArray()
        private var allpassesL: Array<AllpassFilter> = emptyArray()
        private var allpassesR: Array<AllpassFilter> = emptyArray()

        // 8D Binaural ITD ring buffers (up to ~1ms micro-delay) & head-shadow LPF state
        private val itdBufferSize = 64
        private val itdBufL = FloatArray(itdBufferSize)
        private val itdBufR = FloatArray(itdBufferSize)
        private var itdWriteIdx = 0
        private var lfoPhase = 0.0
        private var backShadowLpL = 0f
        private var backShadowLpR = 0f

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
            rebuildDelayLines(sampleRate)
            return inputAudioFormat
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val remaining = inputBuffer.remaining()
            if (remaining <= 0) return

            val cfg = snapshotState
            val needsProcessing = (cfg.slowedReverbEnabled && cfg.reverbAmount > 0.01f) || cfg.audio8dEnabled

            val output = replaceOutputBuffer(remaining)
            if (!needsProcessing) {
                output.put(inputBuffer)
                output.flip()
                return
            }

            val startPosition = inputBuffer.position()
            val processed = runCatching {
                if (encoding == C.ENCODING_PCM_16BIT) {
                    processPcm16(inputBuffer, output, cfg)
                } else {
                    processPcmFloat(inputBuffer, output, cfg)
                }
                // Copy any trailing non-frame-aligned bytes untouched so inputBuffer is always fully consumed
                if (inputBuffer.hasRemaining()) {
                    output.put(inputBuffer)
                }
            }
            if (processed.isFailure) {
                clearFilterStates()
                inputBuffer.position(startPosition)
                output.clear()
                output.put(inputBuffer)
            }
            output.flip()
        }

        override fun onFlush() {
            clearFilterStates()
        }

        override fun onReset() {
            clearFilterStates()
        }

        private fun rebuildDelayLines(sr: Int) {
            val scale = sr / 44_100.0
            val stereoSpread = (23 * scale).roundToInt().coerceAtLeast(8)
            val baseCombs = intArrayOf(1116, 1188, 1356, 1557)
            val baseAllpasses = intArrayOf(556, 441)

            combsL = Array(baseCombs.size) { i ->
                CombFilter((baseCombs[i] * scale).roundToInt().coerceAtLeast(64))
            }
            combsR = Array(baseCombs.size) { i ->
                CombFilter(((baseCombs[i] * scale).roundToInt() + stereoSpread).coerceAtLeast(64))
            }
            allpassesL = Array(baseAllpasses.size) { i ->
                AllpassFilter((baseAllpasses[i] * scale).roundToInt().coerceAtLeast(32))
            }
            allpassesR = Array(baseAllpasses.size) { i ->
                AllpassFilter(((baseAllpasses[i] * scale).roundToInt() + stereoSpread).coerceAtLeast(32))
            }
            clearFilterStates()
        }

        private fun clearFilterStates() {
            combsL.forEach { it.clear() }
            combsR.forEach { it.clear() }
            allpassesL.forEach { it.clear() }
            allpassesR.forEach { it.clear() }
            itdBufL.fill(0f)
            itdBufR.fill(0f)
            itdWriteIdx = 0
            backShadowLpL = 0f
            backShadowLpR = 0f
        }

        private fun processPcm16(input: ByteBuffer, output: ByteBuffer, cfg: SpatialAudioState) {
            val frameBytes = 2 * channelCount
            val frames = input.remaining() / frameBytes
            val lfoStep = (2.0 * PI * cfg.audio8dSpeedHz) / sampleRate.toDouble()
            val maxItdSamples = (sampleRate * 0.00045f).coerceIn(2f, 24f)

            val wetMix = computeEffectiveWet(cfg)
            val feedback = computeFeedback(cfg)
            val damp = 0.32f

            for (f in 0 until frames) {
                var inL: Float
                var inR: Float
                if (channelCount == 1) {
                    val s = readShortSample(input)
                    inL = s
                    inR = s
                } else {
                    inL = readShortSample(input)
                    inR = readShortSample(input)
                    // Skip extra surround channels if > 2
                    for (extra in 2 until channelCount) {
                        readShortSample(input)
                    }
                }

                var procL = inL
                var procR = inR

                if (cfg.audio8dEnabled) {
                    val theta = lfoPhase
                    lfoPhase += lfoStep
                    if (lfoPhase >= 2.0 * PI) lfoPhase -= 2.0 * PI

                    val pan = (sin(theta) * 0.86).toFloat() // -0.86 (L) to +0.86 (R)
                    val frontBack = cos(theta).toFloat()    // +1 front, -1 behind head

                    // Blend source slightly toward center before spatial orbiting so stereo vocals orbit cleanly
                    val monoCore = (procL + procR) * 0.5f
                    val orbL = monoCore * 0.72f + procL * 0.28f
                    val orbR = monoCore * 0.72f + procR * 0.28f

                    // Subtle rear-head low-pass shadow when sound passes behind the listener
                    val behindAmount = ((-frontBack).coerceAtLeast(0f)) * 0.45f
                    val lpAlpha = (0.38f - behindAmount * 0.22f).coerceIn(0.12f, 0.45f)
                    backShadowLpL += lpAlpha * (orbL - backShadowLpL)
                    backShadowLpR += lpAlpha * (orbR - backShadowLpR)
                    val shapedL = orbL * (1f - behindAmount) + backShadowLpL * behindAmount
                    val shapedR = orbR * (1f - behindAmount) + backShadowLpR * behindAmount

                    // Write to micro-delay ITD ring buffer
                    itdBufL[itdWriteIdx] = shapedL
                    itdBufR[itdWriteIdx] = shapedR

                    val delaySamplesL = (if (pan > 0f) pan * maxItdSamples else 0f).roundToInt()
                    val delaySamplesR = (if (pan < 0f) -pan * maxItdSamples else 0f).roundToInt()
                    val delayedL = itdBufL[(itdWriteIdx - delaySamplesL + itdBufferSize) % itdBufferSize]
                    val delayedR = itdBufR[(itdWriteIdx - delaySamplesR + itdBufferSize) % itdBufferSize]
                    itdWriteIdx = (itdWriteIdx + 1) % itdBufferSize

                    // Equal-power stereo rotation gains
                    val angle = ((pan + 1f) * 0.25f * PI.toFloat())
                    val gainL = cos(angle) * 1.18f
                    val gainR = sin(angle) * 1.18f

                    procL = delayedL * gainL
                    procR = delayedR * gainR
                }

                if (wetMix > 0.005f && combsL.isNotEmpty()) {
                    val monoSend = (procL + procR) * 0.22f
                    var revL = 0f
                    var revR = 0f
                    for (i in combsL.indices) {
                        revL += combsL[i].process(monoSend, feedback, damp)
                        revR += combsR[i].process(monoSend, feedback, damp)
                    }
                    for (i in allpassesL.indices) {
                        revL = allpassesL[i].process(revL)
                        revR = allpassesR[i].process(revR)
                    }

                    val dry = 1f - (wetMix * 0.38f)
                    procL = procL * dry + revL * wetMix
                    procR = procR * dry + revR * wetMix
                }

                // Soft limiter prevents digital clipping while preserving warm punch
                val outL = softLimit(procL)
                val outR = softLimit(procR)

                if (channelCount == 1) {
                    writeShortSample(output, (outL + outR) * 0.5f)
                } else {
                    writeShortSample(output, outL)
                    writeShortSample(output, outR)
                    for (extra in 2 until channelCount) {
                        writeShortSample(output, (outL + outR) * 0.5f)
                    }
                }
            }
        }

        private fun processPcmFloat(input: ByteBuffer, output: ByteBuffer, cfg: SpatialAudioState) {
            val frameBytes = 4 * channelCount
            val frames = input.remaining() / frameBytes
            val lfoStep = (2.0 * PI * cfg.audio8dSpeedHz) / sampleRate.toDouble()
            val maxItdSamples = (sampleRate * 0.00045f).coerceIn(2f, 24f)

            val wetMix = computeEffectiveWet(cfg)
            val feedback = computeFeedback(cfg)
            val damp = 0.32f

            for (f in 0 until frames) {
                var inL: Float
                var inR: Float
                if (channelCount == 1) {
                    val s = sanitizeSample(input.getFloat())
                    inL = s
                    inR = s
                } else {
                    inL = sanitizeSample(input.getFloat())
                    inR = sanitizeSample(input.getFloat())
                    for (extra in 2 until channelCount) {
                        input.getFloat()
                    }
                }

                var procL = inL
                var procR = inR

                if (cfg.audio8dEnabled) {
                    val theta = lfoPhase
                    lfoPhase += lfoStep
                    if (lfoPhase >= 2.0 * PI) lfoPhase -= 2.0 * PI

                    val pan = (sin(theta) * 0.86).toFloat()
                    val frontBack = cos(theta).toFloat()

                    val monoCore = (procL + procR) * 0.5f
                    val orbL = monoCore * 0.72f + procL * 0.28f
                    val orbR = monoCore * 0.72f + procR * 0.28f

                    val behindAmount = ((-frontBack).coerceAtLeast(0f)) * 0.45f
                    val lpAlpha = (0.38f - behindAmount * 0.22f).coerceIn(0.12f, 0.45f)
                    backShadowLpL += lpAlpha * (orbL - backShadowLpL)
                    backShadowLpR += lpAlpha * (orbR - backShadowLpR)
                    val shapedL = orbL * (1f - behindAmount) + backShadowLpL * behindAmount
                    val shapedR = orbR * (1f - behindAmount) + backShadowLpR * behindAmount

                    itdBufL[itdWriteIdx] = shapedL
                    itdBufR[itdWriteIdx] = shapedR

                    val delaySamplesL = (if (pan > 0f) pan * maxItdSamples else 0f).roundToInt()
                    val delaySamplesR = (if (pan < 0f) -pan * maxItdSamples else 0f).roundToInt()
                    val delayedL = itdBufL[(itdWriteIdx - delaySamplesL + itdBufferSize) % itdBufferSize]
                    val delayedR = itdBufR[(itdWriteIdx - delaySamplesR + itdBufferSize) % itdBufferSize]
                    itdWriteIdx = (itdWriteIdx + 1) % itdBufferSize

                    val angle = ((pan + 1f) * 0.25f * PI.toFloat())
                    procL = delayedL * (cos(angle) * 1.18f)
                    procR = delayedR * (sin(angle) * 1.18f)
                }

                if (wetMix > 0.005f && combsL.isNotEmpty()) {
                    val monoSend = (procL + procR) * 0.22f
                    var revL = 0f
                    var revR = 0f
                    for (i in combsL.indices) {
                        revL += combsL[i].process(monoSend, feedback, damp)
                        revR += combsR[i].process(monoSend, feedback, damp)
                    }
                    for (i in allpassesL.indices) {
                        revL = allpassesL[i].process(revL)
                        revR = allpassesR[i].process(revR)
                    }

                    val dry = 1f - (wetMix * 0.38f)
                    procL = procL * dry + revL * wetMix
                    procR = procR * dry + revR * wetMix
                }

                val outL = softLimit(procL)
                val outR = softLimit(procR)

                if (channelCount == 1) {
                    output.putFloat((outL + outR) * 0.5f)
                } else {
                    output.putFloat(outL)
                    output.putFloat(outR)
                    for (extra in 2 until channelCount) {
                        output.putFloat((outL + outR) * 0.5f)
                    }
                }
            }
        }

        private fun computeEffectiveWet(cfg: SpatialAudioState): Float {
            val slowedWet = if (cfg.slowedReverbEnabled) cfg.reverbAmount * 0.72f else 0f
            val spatial8dWet = if (cfg.audio8dEnabled) 0.30f else 0f
            return maxOf(slowedWet, spatial8dWet).coerceIn(0f, 0.80f)
        }

        private fun computeFeedback(cfg: SpatialAudioState): Float {
            return if (cfg.slowedReverbEnabled) {
                0.76f + cfg.reverbAmount * 0.14f // Rich lush tail (0.76..0.90)
            } else {
                0.80f // Spacious 8D concert hall room
            }
        }

        private fun sanitizeSample(x: Float): Float =
            if (x.isFinite()) x.coerceIn(-2f, 2f) else 0f

        private fun softLimit(x: Float): Float {
            if (!x.isFinite()) return 0f
            return if (x > 0.88f || x < -0.88f) {
                tanh(x.toDouble()).toFloat()
            } else {
                x
            }
        }

        private fun readShortSample(buf: ByteBuffer): Float {
            val lo = buf.get().toInt() and 0xFF
            val hi = buf.get().toInt()
            return ((hi shl 8) or lo).toShort().toFloat() / 32768f
        }

        private fun writeShortSample(buf: ByteBuffer, sample: Float) {
            val safe = if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f
            val scaled = (safe * 32767f).roundToInt()
            buf.put((scaled and 0xFF).toByte())
            buf.put(((scaled ushr 8) and 0xFF).toByte())
        }
    }

    private class CombFilter(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0
        private var filterStore = 0f

        fun process(input: Float, feedback: Float, damp: Float): Float {
            val output = buffer[index]
            filterStore = output * (1f - damp) + filterStore * damp
            buffer[index] = input + filterStore * feedback
            index++
            if (index >= buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
            index = 0
            filterStore = 0f
        }
    }

    private class AllpassFilter(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0

        fun process(input: Float): Float {
            val buffered = buffer[index]
            val output = -input + buffered
            buffer[index] = input + buffered * 0.5f
            index++
            if (index >= buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
            index = 0
        }
    }
}
