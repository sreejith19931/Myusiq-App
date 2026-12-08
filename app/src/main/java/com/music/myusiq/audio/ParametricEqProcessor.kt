package com.music.myusiq.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * True parametric EQ as a media3 [AudioProcessor]: a chain of RBJ peaking
 * biquads applied to decoded PCM inside the ExoPlayer audio sink, before it
 * reaches the platform equalizer/effects. Supports live band edits and a
 * global preamp (AutoEQ exports usually carry one).
 *
 * The band configuration lives in [ParametricEqStore] so the UI can edit it
 * live; this instance just follows the store's config version.
 */
@OptIn(UnstableApi::class)
class ParametricEqProcessor : AudioProcessor {

    private var inputEnded = false
    private var buffer = ByteBuffer.allocateDirect(0).order(java.nio.ByteOrder.nativeOrder())
    private var outputBuffer: ByteBuffer = buffer
    private var pendingFormat: AudioFormat = AudioFormat.NOT_SET
    private var outputFormat: AudioFormat = AudioFormat.NOT_SET

    // Per-channel biquad state: [channel][state] flattened
    private var channelStates: Array<DoubleArray> = emptyArray()
    private var configuredChannels = 0

    // Coefficient snapshot
    private var coeffVersionSeen = -1L
    private var bandB0 = DoubleArray(0)
    private var bandB1 = DoubleArray(0)
    private var bandB2 = DoubleArray(0)
    private var bandA1 = DoubleArray(0)
    private var bandA2 = DoubleArray(0)
    private var preampGain = 1.0

    override fun configure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.sampleRate <= 0 || inputAudioFormat.channelCount <= 0) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        pendingFormat = inputAudioFormat
        return inputAudioFormat
    }

    override fun isActive(): Boolean = ParametricEqStore.enabled && ParametricEqStore.bands.isNotEmpty()

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!isActive()) {
            // Disabled: pass PCM through untouched.
            buffer = ensureCapacity(inputBuffer.remaining())
            buffer.put(inputBuffer)
            buffer.flip()
            outputBuffer = buffer
            return
        }
        val sampleCount = inputBuffer.remaining() / pendingFormat.bytesPerFrame
        if (sampleCount == 0) return

        ensureCoefficients(pendingFormat.sampleRate)
        ensureChannelStates(pendingFormat.channelCount)

        buffer = ensureCapacity(inputBuffer.remaining())

        val channels = pendingFormat.channelCount
        val bandCount = bandB0.size
        val isFloat = pendingFormat.encoding == C.ENCODING_PCM_FLOAT
        val frameBytes = pendingFormat.bytesPerFrame

        // Process frame by frame so per-channel state stays aligned.
        val start = inputBuffer.position()
        if (isFloat) {
            val floatBuf = inputBuffer.asFloatBuffer()
            val frames = floatBuf.remaining() / channels
            for (f in 0 until frames) {
                for (ch in 0 until channels) {
                    var x = floatBuf.get().toDouble()
                    for (b in 0 until bandCount) {
                        x = biquad(b, ch, x)
                    }
                    buffer.putFloat((x * preampGain).toFloat())
                }
            }
            inputBuffer.position(start + frames * channels * frameBytes)
        } else {
            val shortBuf = inputBuffer.asShortBuffer()
            val frames = shortBuf.remaining() / channels
            for (f in 0 until frames) {
                for (ch in 0 until channels) {
                    var x = shortBuf.get().toDouble()
                    for (b in 0 until bandCount) {
                        x = biquad(b, ch, x)
                    }
                    val out = (x * preampGain)
                    // Clamp to 16-bit range
                    val clamped = if (out > 32767.0) 32767.0 else if (out < -32768.0) -32768.0 else out
                    buffer.putShort(clamped.toInt().toShort())
                }
            }
            inputBuffer.position(start + frames * channels * frameBytes)
        }

        buffer.flip()
        outputBuffer = buffer
    }

    /** Direct form 1 biquad, single sample. State index layout: 4 doubles per channel. */
    private fun biquad(band: Int, channel: Int, xIn: Double): Double {
        val s = channelStates[channel]
        val base = band * 4
        val x1 = s[base]
        val x2 = s[base + 1]
        val y1 = s[base + 2]
        val y2 = s[base + 3]
        val y0 = bandB0[band] * xIn + bandB1[band] * x1 + bandB2[band] * x2 - bandA1[band] * y1 - bandA2[band] * y2
        s[base] = xIn
        s[base + 1] = x1
        s[base + 2] = y0
        s[base + 3] = y1
        return y0
    }

    private fun ensureCoefficients(sampleRate: Int) {
        val version = ParametricEqStore.configVersion
        if (version == coeffVersionSeen && bandB0.isNotEmpty()) {
            if (preampGain != preampGainFromStore()) recomputePreamp()
            return
        }
        coeffVersionSeen = version
        val bands = ParametricEqStore.bands
        val n = bands.size
        bandB0 = DoubleArray(n); bandB1 = DoubleArray(n); bandB2 = DoubleArray(n)
        bandA1 = DoubleArray(n); bandA2 = DoubleArray(n)
        for (i in 0 until n) {
            val b = bands[i]
            // RBJ peaking EQ
            val A = 10.0.pow(b.gainDb / 40.0)
            val w0 = 2.0 * PI * b.freqHz.coerceIn(1.0, sampleRate / 2.0 - 1.0) / sampleRate
            val cw = cos(w0)
            val alpha = sin(w0) / (2.0 * b.q.coerceAtLeast(0.05))
            val a0 = 1.0 + alpha / A
            bandB0[i] = (1.0 + alpha * A) / a0
            bandB1[i] = (-2.0 * cw) / a0
            bandB2[i] = (1.0 - alpha * A) / a0
            bandA1[i] = (-2.0 * cw) / a0
            bandA2[i] = (1.0 - alpha / A) / a0
        }
        // Reset filter state so stale history doesn't ring
        channelStates = emptyArray()
        recomputePreamp()
    }

    private fun preampGainFromStore(): Double {
        val db = ParametricEqStore.preampDb
        return if (db == 0.0) 1.0 else 10.0.pow(db / 20.0)
    }

    private fun recomputePreamp() {
        preampGain = preampGainFromStore()
    }

    private fun ensureCapacity(bytes: Int): ByteBuffer {
        return if (buffer.capacity() >= bytes) (buffer.clear() as ByteBuffer)
        else ByteBuffer.allocateDirect(bytes).order(java.nio.ByteOrder.nativeOrder())
    }

    private fun ensureChannelStates(channelCount: Int) {
        val needed = bandB0.size * 4
        if (channelStates.size != channelCount || (channelStates.isNotEmpty() && channelStates[0].size != needed)) {
            channelStates = Array(channelCount) { DoubleArray(needed) }
            configuredChannels = channelCount
        }
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer = outputBuffer

    override fun isEnded(): Boolean = inputEnded && outputBuffer.remaining() == 0

    override fun flush(streamMetadata: AudioProcessor.StreamMetadata) {
        reset()
        if (pendingFormat != AudioFormat.NOT_SET) outputFormat = pendingFormat
    }

    override fun reset() {
        inputEnded = false
        buffer = ByteBuffer.allocateDirect(0).order(java.nio.ByteOrder.nativeOrder())
        outputBuffer = buffer
        channelStates = emptyArray()
        outputFormat = AudioFormat.NOT_SET
        pendingFormat = AudioFormat.NOT_SET
        coeffVersionSeen = -1L
    }
}
