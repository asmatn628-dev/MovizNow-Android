package com.moviznow.app.data.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class DialogueBoostMode(
    val storageKey: String,
    val shortLabel: String,
    val title: String,
    val subtitle: String,
    val badgeText: String?
) {
    OFF(
        storageKey = "off",
        shortLabel = "Voice+",
        title = "Off (Original Mix)",
        subtitle = "Standard movie audio without voice boost",
        badgeText = null
    ),
    CLEAR(
        storageKey = "clear",
        shortLabel = "Voice+ Clear",
        title = "Clear Voice",
        subtitle = "Lifts spoken dialogue clarity and boosts quiet voices",
        badgeText = "VOICE+"
    ),
    HIGH(
        storageKey = "high",
        shortLabel = "Voice+ High",
        title = "High Boost",
        subtitle = "Maximum dialogue clarity & high volume with peak protection",
        badgeText = "MAX"
    );

    fun next(): DialogueBoostMode = when (this) {
        OFF -> CLEAR
        CLEAR -> HIGH
        HIGH -> OFF
    }

    companion object {
        fun fromStorageKey(raw: String?): DialogueBoostMode {
            val norm = raw.orEmpty().trim().lowercase()
            return entries.firstOrNull { it.storageKey == norm } ?: OFF
        }
    }
}

/**
 * Real-time Media3 PCM AudioProcessor that boosts spoken dialogue intelligibility and overall
 * voice loudness without harsh clipping or pipeline rebuild glitches when toggled mid-playback.
 *
 * Processing stages when active:
 * 1. Multi-channel dialogue lift (when 5.1/7.1 surround PCM is decoded, boosts center channel
 *    speech and gently tames LFE rumble and surround ambience).
 * 2. 2-stage RBJ Biquad vocal EQ per channel:
 *    - Sub-bass high-pass filter (~115-130 Hz) to clear mud and speaker rattle.
 *    - Speech presence peaking filter (~2.2-2.35 kHz) to sharpen consonants and voice formants.
 * 3. Smooth envelope-following AGC makeup gain + soft ceiling limiter so quiet dialogue gets
 *    substantially louder while sudden explosions or music peaks never clip.
 */
@OptIn(UnstableApi::class)
class DialogueBoostAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var mode: DialogueBoostMode = DialogueBoostMode.OFF

    private var lastConfiguredSampleRate: Int = 0
    private var lastConfiguredMode: DialogueBoostMode? = null

    // High-pass biquad coefficients (normalized a0 = 1)
    private var hpB0 = 1f
    private var hpB1 = 0f
    private var hpB2 = 0f
    private var hpA1 = 0f
    private var hpA2 = 0f

    // Vocal presence peaking biquad coefficients (normalized a0 = 1)
    private var pkB0 = 1f
    private var pkB1 = 0f
    private var pkB2 = 0f
    private var pkA1 = 0f
    private var pkA2 = 0f

    // Per-channel biquad delay lines
    private var hpX1 = FloatArray(0)
    private var hpX2 = FloatArray(0)
    private var hpY1 = FloatArray(0)
    private var hpY2 = FloatArray(0)

    private var pkX1 = FloatArray(0)
    private var pkX2 = FloatArray(0)
    private var pkY1 = FloatArray(0)
    private var pkY2 = FloatArray(0)

    // Scratch buffer for single multi-channel frame during processing
    private var frameDry = FloatArray(0)
    private var frameWet = FloatArray(0)

    // Smooth transition & dynamic loudness state
    private var smoothedMix = 0f
    private var smoothedGain = 1f
    private var envelope = 0f

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)

        allocateChannelState(channels)
        resetFilterMemories()
        updateFilterCoefficients(sampleRate, mode)
        smoothedMix = if (mode == DialogueBoostMode.OFF) 0f else 1f
        smoothedGain = 1f
        envelope = 0f

        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val currentMode = mode
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        val encoding = inputAudioFormat.encoding
        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val bytesPerFrame = channels * bytesPerSample

        if (channels != hpX1.size) {
            allocateChannelState(channels)
            resetFilterMemories()
        }
        if (lastConfiguredSampleRate != sampleRate || lastConfiguredMode != currentMode) {
            updateFilterCoefficients(sampleRate, currentMode)
        }

        val outputBuffer = replaceOutputBuffer(remaining)

        // Zero-cost passthrough when booster is OFF and crossfade has settled
        if (currentMode == DialogueBoostMode.OFF && smoothedMix <= 0.0005f) {
            smoothedMix = 0f
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        val frameCount = remaining / bytesPerFrame
        val leftoverBytes = remaining % bytesPerFrame

        val targetMix = if (currentMode == DialogueBoostMode.OFF) 0f else 1f
        val mixStep = (1f / (0.025f * sampleRate)).coerceIn(0.0005f, 0.05f)
        val attackCoeff = (1f - kotlin.math.exp(-1.0 / (0.005 * sampleRate))).toFloat()
        val releaseCoeff = (1f - kotlin.math.exp(-1.0 / (0.180 * sampleRate))).toFloat()
        val gainSmoothCoeff = (1f - kotlin.math.exp(-1.0 / (0.020 * sampleRate))).toFloat()

        val makeupGain: Float
        val targetCeiling: Float
        val centerScale: Float
        val lfeScale: Float
        val surroundScale: Float
        when (currentMode) {
            DialogueBoostMode.OFF -> {
                makeupGain = 1.0f
                targetCeiling = 0.85f
                centerScale = 1.0f
                lfeScale = 1.0f
                surroundScale = 1.0f
            }
            DialogueBoostMode.CLEAR -> {
                makeupGain = 2.25f
                targetCeiling = 0.78f
                centerScale = 1.45f
                lfeScale = 0.65f
                surroundScale = 0.86f
            }
            DialogueBoostMode.HIGH -> {
                makeupGain = 3.35f
                targetCeiling = 0.84f
                centerScale = 1.85f
                lfeScale = 0.50f
                surroundScale = 0.76f
            }
        }

        val isSurround = channels >= 6

        for (frame in 0 until frameCount) {
            smoothedMix += (targetMix - smoothedMix) * mixStep
            var framePeak = 0f

            // Stage 1 & 2: Read samples, apply channel speech weighting + High-Pass + Presence EQ
            for (ch in 0 until channels) {
                val dry = if (encoding == C.ENCODING_PCM_FLOAT) {
                    inputBuffer.getFloat()
                } else {
                    inputBuffer.getShort() / 32768f
                }
                frameDry[ch] = dry

                val channelWeighted = if (isSurround) {
                    when (ch) {
                        2 -> dry * centerScale // Center channel carries spoken dialogue
                        3 -> dry * lfeScale    // LFE sub-bass
                        in 4 until channels -> dry * surroundScale
                        else -> dry
                    }
                } else {
                    dry
                }

                // High-pass filter (Direct Form I)
                val hpY = hpB0 * channelWeighted + hpB1 * hpX1[ch] + hpB2 * hpX2[ch] -
                    hpA1 * hpY1[ch] - hpA2 * hpY2[ch]
                hpX2[ch] = hpX1[ch]
                hpX1[ch] = channelWeighted
                hpY2[ch] = hpY1[ch]
                hpY1[ch] = sanitizeFloat(hpY)

                // Vocal presence peaking EQ (Direct Form I)
                val pkInput = hpY1[ch]
                val pkY = pkB0 * pkInput + pkB1 * pkX1[ch] + pkB2 * pkX2[ch] -
                    pkA1 * pkY1[ch] - pkA2 * pkY2[ch]
                pkX2[ch] = pkX1[ch]
                pkX1[ch] = pkInput
                pkY2[ch] = pkY1[ch]
                val eqOut = sanitizeFloat(pkY)
                pkY1[ch] = eqOut

                frameWet[ch] = eqOut
                val absEq = abs(eqOut)
                if (absEq > framePeak) framePeak = absEq
            }

            // Stage 3: Smooth envelope follower + adaptive loudness gain
            val envCoeff = if (framePeak > envelope) attackCoeff else releaseCoeff
            envelope += (framePeak - envelope) * envCoeff

            val desiredGain = if (envelope * makeupGain > targetCeiling && envelope > 0.0001f) {
                (targetCeiling / envelope).coerceIn(0.65f, makeupGain)
            } else {
                makeupGain
            }
            smoothedGain += (desiredGain - smoothedGain) * gainSmoothCoeff

            // Stage 4: Soft ceiling limiter + dry/wet mix + write output
            for (ch in 0 until channels) {
                val amplified = frameWet[ch] * smoothedGain
                val limited = softLimit(amplified)
                val mixed = frameDry[ch] + smoothedMix * (limited - frameDry[ch])

                if (encoding == C.ENCODING_PCM_FLOAT) {
                    outputBuffer.putFloat(mixed.coerceIn(-1.0f, 1.0f))
                } else {
                    val pcm16 = (mixed * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                    outputBuffer.putShort(pcm16)
                }
            }
        }

        // Preserve any trailing partial-frame bytes untouched if ever encountered
        for (i in 0 until leftoverBytes) {
            outputBuffer.put(inputBuffer.get())
        }

        outputBuffer.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        resetFilterMemories()
        envelope = 0f
        smoothedGain = 1f
        smoothedMix = if (mode == DialogueBoostMode.OFF) 0f else 1f
    }

    override fun onReset() {
        hpX1 = FloatArray(0)
        hpX2 = FloatArray(0)
        hpY1 = FloatArray(0)
        hpY2 = FloatArray(0)
        pkX1 = FloatArray(0)
        pkX2 = FloatArray(0)
        pkY1 = FloatArray(0)
        pkY2 = FloatArray(0)
        frameDry = FloatArray(0)
        frameWet = FloatArray(0)
        lastConfiguredSampleRate = 0
        lastConfiguredMode = null
        envelope = 0f
        smoothedGain = 1f
        smoothedMix = 0f
    }

    private fun allocateChannelState(channels: Int) {
        hpX1 = FloatArray(channels)
        hpX2 = FloatArray(channels)
        hpY1 = FloatArray(channels)
        hpY2 = FloatArray(channels)
        pkX1 = FloatArray(channels)
        pkX2 = FloatArray(channels)
        pkY1 = FloatArray(channels)
        pkY2 = FloatArray(channels)
        frameDry = FloatArray(channels)
        frameWet = FloatArray(channels)
    }

    private fun resetFilterMemories() {
        hpX1.fill(0f)
        hpX2.fill(0f)
        hpY1.fill(0f)
        hpY2.fill(0f)
        pkX1.fill(0f)
        pkX2.fill(0f)
        pkY1.fill(0f)
        pkY2.fill(0f)
    }

    private fun updateFilterCoefficients(sampleRate: Int, boostMode: DialogueBoostMode) {
        lastConfiguredSampleRate = sampleRate
        lastConfiguredMode = boostMode

        if (boostMode == DialogueBoostMode.OFF) {
            hpB0 = 1f; hpB1 = 0f; hpB2 = 0f; hpA1 = 0f; hpA2 = 0f
            pkB0 = 1f; pkB1 = 0f; pkB2 = 0f; pkA1 = 0f; pkA2 = 0f
            return
        }

        val hpFreq = if (boostMode == DialogueBoostMode.HIGH) 130.0 else 115.0
        val peakFreq = if (boostMode == DialogueBoostMode.HIGH) 2350.0 else 2200.0
        val peakGainDb = if (boostMode == DialogueBoostMode.HIGH) 6.8 else 4.5
        val peakQ = if (boostMode == DialogueBoostMode.HIGH) 0.80 else 0.85

        // 1. RBJ 2nd-order High-Pass Filter (Q = 0.7071 Butterworth)
        val hpOmega = (2.0 * PI * hpFreq.coerceAtMost(sampleRate * 0.40)) / sampleRate.toDouble()
        val hpCos = cos(hpOmega)
        val hpAlpha = sin(hpOmega) / (2.0 * 0.70710678)
        val hpA0 = 1.0 + hpAlpha
        hpB0 = (((1.0 + hpCos) / 2.0) / hpA0).toFloat()
        hpB1 = (-(1.0 + hpCos) / hpA0).toFloat()
        hpB2 = hpB0
        hpA1 = ((-2.0 * hpCos) / hpA0).toFloat()
        hpA2 = ((1.0 - hpAlpha) / hpA0).toFloat()

        // 2. RBJ 2nd-order Peaking EQ Filter for spoken vocal presence
        val pkOmega = (2.0 * PI * peakFreq.coerceAtMost(sampleRate * 0.42)) / sampleRate.toDouble()
        val pkCos = cos(pkOmega)
        val pkAlpha = sin(pkOmega) / (2.0 * peakQ)
        val amp = 10.0.pow(peakGainDb / 40.0)
        val pkA0 = 1.0 + pkAlpha / amp
        pkB0 = ((1.0 + pkAlpha * amp) / pkA0).toFloat()
        pkB1 = ((-2.0 * pkCos) / pkA0).toFloat()
        pkB2 = ((1.0 - pkAlpha * amp) / pkA0).toFloat()
        pkA1 = pkB1
        pkA2 = ((1.0 - pkAlpha / amp) / pkA0).toFloat()
    }

    private fun softLimit(sample: Float): Float {
        val absVal = abs(sample)
        if (absVal <= 0.85f) return sample
        val over = (absVal - 0.85f) / 0.15f
        val compressed = 0.85f + 0.14f * (over / (1f + over))
        return if (sample >= 0f) compressed else -compressed
    }

    private fun sanitizeFloat(value: Float): Float {
        return if (value.isFinite()) max(-4f, kotlin.math.min(4f, value)) else 0f
    }
}
