package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlin.math.tanh

enum class EarbudChannelSide {
    LEFT,
    RIGHT,
}

/**
 * Real-time Media3 PCM AudioProcessor that routes an entire track cleanly into
 * ONLY the Left stereo channel (Left Earbud / Left Neckband) or ONLY the Right
 * stereo channel (Right Earbud / Right Neckband).
 *
 * - Always outputs 2-channel Stereo PCM (even if the input track is mono) so
 *   Android's AudioTrack strictly preserves Left/Right separation across all
 *   Bluetooth earbuds, Bluetooth neckbands, and wired/USB-C earphones.
 * - Downmixes stereo input `(L + R) * 0.5f` so vocals and instruments panned to
 *   either side of the original mix are fully audible inside the single earbud.
 * - Supports instant glitch-free channel switching via `@Volatile var side`.
 */
@OptIn(UnstableApi::class)
class StereoChannelPannerAudioProcessor(
    initialSide: EarbudChannelSide,
) : BaseAudioProcessor() {

    @Volatile
    var side: EarbudChannelSide = initialSide

    private var inputChannelCount: Int = 2
    private var encoding: Int = C.ENCODING_PCM_16BIT

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        inputChannelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        encoding = inputAudioFormat.encoding
        // Always output 2-channel Stereo so Left/Right earbud isolation works even on mono sources
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            2,
            inputAudioFormat.encoding,
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val inputFrameBytes = bytesPerSample * inputChannelCount
        val frameCount = remaining / inputFrameBytes
        if (frameCount <= 0) return

        val outputFrameBytes = bytesPerSample * 2
        val output = replaceOutputBuffer(frameCount * outputFrameBytes)
        val isLeft = side == EarbudChannelSide.LEFT

        if (encoding == C.ENCODING_PCM_16BIT) {
            processPcm16(inputBuffer, output, frameCount, isLeft)
        } else {
            processPcmFloat(inputBuffer, output, frameCount, isLeft)
        }
        output.flip()
    }

    private fun processPcm16(
        input: ByteBuffer,
        output: ByteBuffer,
        frameCount: Int,
        isLeft: Boolean,
    ) {
        for (i in 0 until frameCount) {
            val mono = when (inputChannelCount) {
                1 -> readShortSample(input)
                2 -> {
                    val l = readShortSample(input)
                    val r = readShortSample(input)
                    (l + r) * 0.5f
                }
                else -> {
                    val l = readShortSample(input)
                    val r = readShortSample(input)
                    for (extra in 2 until inputChannelCount) {
                        readShortSample(input)
                    }
                    (l + r) * 0.5f
                }
            }

            val cleanSample = softLimit(mono)
            if (isLeft) {
                writeShortSample(output, cleanSample)
                writeShortSample(output, 0f)
            } else {
                writeShortSample(output, 0f)
                writeShortSample(output, cleanSample)
            }
        }
    }

    private fun processPcmFloat(
        input: ByteBuffer,
        output: ByteBuffer,
        frameCount: Int,
        isLeft: Boolean,
    ) {
        for (i in 0 until frameCount) {
            val mono = when (inputChannelCount) {
                1 -> input.getFloat()
                2 -> (input.getFloat() + input.getFloat()) * 0.5f
                else -> {
                    val l = input.getFloat()
                    val r = input.getFloat()
                    for (extra in 2 until inputChannelCount) {
                        input.getFloat()
                    }
                    (l + r) * 0.5f
                }
            }

            val cleanSample = softLimit(mono)
            if (isLeft) {
                output.putFloat(cleanSample)
                output.putFloat(0f)
            } else {
                output.putFloat(0f)
                output.putFloat(cleanSample)
            }
        }
    }

    private fun softLimit(x: Float): Float {
        return if (x > 0.92f || x < -0.92f) {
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
        val scaled = (sample.coerceIn(-1f, 1f) * 32767f).roundToInt()
        buf.put((scaled and 0xFF).toByte())
        buf.put(((scaled ushr 8) and 0xFF).toByte())
    }
}
