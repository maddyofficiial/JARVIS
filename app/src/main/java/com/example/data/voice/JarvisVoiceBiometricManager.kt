package com.example.data.voice

import android.content.Context
import android.content.SharedPreferences
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

data class VoiceVerificationResult(
    val isMatch: Boolean,
    val similarityPercent: Int,
    val estimatedPitchHz: Int,
    val reason: String
)

/**
 * On-device acoustic speaker voiceprint extractor and verifier for J.A.R.V.I.S.
 * Extracts a 12-dimensional normalized acoustic feature vector from 16kHz 16-bit Mono PCM/WAV
 * voice recordings (Fundamental Pitch F0 contour via autocorrelation, Zero-Crossing Rate,
 * Spectral Difference ratio, and 8-band vocal energy envelope) and stores the owner's voice
 * signature locally on the device (never uploaded).
 */
class JarvisVoiceBiometricManager(context: Context) {

    companion object {
        private const val PREFS_NAME = "jarvis_voice_biometrics"
        private const val KEY_ENROLLED_VECTOR = "owner_voice_vector"
        private const val KEY_ENROLLED_PITCH = "owner_voice_pitch_hz"
        private const val KEY_SAMPLE_COUNT = "owner_voice_sample_count"
        private const val KEY_VOICE_LOCK_ENABLED = "owner_voice_lock_enabled"
        private const val SAMPLE_RATE = 16000
        private const val MATCH_THRESHOLD_PERCENT = 68
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isOwnerVoiceEnrolled(): Boolean {
        return !prefs.getString(KEY_ENROLLED_VECTOR, null).isNullOrBlank()
    }

    fun isOwnerVoiceOnlyLocked(): Boolean {
        return isOwnerVoiceEnrolled() && prefs.getBoolean(KEY_VOICE_LOCK_ENABLED, true)
    }

    fun setOwnerVoiceOnlyLocked(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE_LOCK_ENABLED, enabled).apply()
    }

    fun clearEnrollment() {
        prefs.edit()
            .remove(KEY_ENROLLED_VECTOR)
            .remove(KEY_ENROLLED_PITCH)
            .remove(KEY_SAMPLE_COUNT)
            .putBoolean(KEY_VOICE_LOCK_ENABLED, false)
            .apply()
    }

    /**
     * Enrolls or refines the owner's acoustic voiceprint from a 16kHz 16-bit Mono WAV or PCM recording.
     */
    fun enrollOwnerVoiceFromWav(wavOrPcmBytes: ByteArray): Result<Int> = runCatching {
        val samples = extractActiveSpeechSamples(wavOrPcmBytes)
        if (samples.size < SAMPLE_RATE / 3) {
            throw IllegalArgumentException("Voice sample too short. Speak clearly for 1–2 seconds.")
        }

        val (newVector, pitchHz) = computeAcousticFeatureVector(samples)
        val existingRaw = prefs.getString(KEY_ENROLLED_VECTOR, null)
        val existingCount = prefs.getInt(KEY_SAMPLE_COUNT, 0)

        val mergedVector = if (!existingRaw.isNullOrBlank() && existingCount > 0) {
            val existing = existingRaw.split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()
            if (existing.size == newVector.size) {
                val weightExisting = existingCount.coerceAtMost(4).toFloat()
                FloatArray(newVector.size) { idx ->
                    (existing[idx] * weightExisting + newVector[idx]) / (weightExisting + 1f)
                }.let { normalizeL2(it) }
            } else {
                newVector
            }
        } else {
            newVector
        }

        val existingPitch = prefs.getFloat(KEY_ENROLLED_PITCH, pitchHz)
        val mergedPitch = if (existingCount > 0) {
            (existingPitch * existingCount.coerceAtMost(4) + pitchHz) / (existingCount.coerceAtMost(4) + 1)
        } else {
            pitchHz
        }

        prefs.edit()
            .putString(KEY_ENROLLED_VECTOR, mergedVector.joinToString(",") { "%.5f".format(java.util.Locale.US, it) })
            .putFloat(KEY_ENROLLED_PITCH, mergedPitch)
            .putInt(KEY_SAMPLE_COUNT, existingCount + 1)
            .putBoolean(KEY_VOICE_LOCK_ENABLED, true)
            .apply()

        mergedPitch.toInt()
    }

    /**
     * Verifies whether the speaker in [wavOrPcmBytes] matches the enrolled owner voiceprint.
     */
    fun verifySpeaker(wavOrPcmBytes: ByteArray): VoiceVerificationResult {
        if (!isOwnerVoiceOnlyLocked()) {
            return VoiceVerificationResult(
                isMatch = true,
                similarityPercent = 100,
                estimatedPitchHz = 140,
                reason = "Voice lock disabled"
            )
        }

        val enrolledRaw = prefs.getString(KEY_ENROLLED_VECTOR, null)
        if (enrolledRaw.isNullOrBlank()) {
            return VoiceVerificationResult(
                isMatch = true,
                similarityPercent = 100,
                estimatedPitchHz = 140,
                reason = "No voiceprint enrolled yet"
            )
        }

        val enrolledVec = enrolledRaw.split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()
        val enrolledPitch = prefs.getFloat(KEY_ENROLLED_PITCH, 145f)

        val samples = extractActiveSpeechSamples(wavOrPcmBytes)
        if (samples.size < SAMPLE_RATE / 4) {
            return VoiceVerificationResult(
                isMatch = false,
                similarityPercent = 0,
                estimatedPitchHz = 0,
                reason = "Insufficient speech energy detected"
            )
        }

        val (candidateVec, candidatePitch) = computeAcousticFeatureVector(samples)
        if (enrolledVec.size != candidateVec.size) {
            return VoiceVerificationResult(
                isMatch = true,
                similarityPercent = 85,
                estimatedPitchHz = candidatePitch.toInt(),
                reason = "Vector schema updated"
            )
        }

        // Cosine similarity in [-1, 1] mapped to [0, 100]
        var dot = 0f
        for (i in enrolledVec.indices) {
            dot += enrolledVec[i] * candidateVec[i]
        }
        val cosineScore = ((dot.coerceIn(-1f, 1f) + 1f) * 50f)

        // Fundamental pitch proximity score
        val pitchDiffRatio = abs(candidatePitch - enrolledPitch) / enrolledPitch.coerceAtLeast(80f)
        val pitchScore = ((1f - (pitchDiffRatio * 1.35f)).coerceIn(0f, 1f)) * 100f

        val combinedSimilarity = (cosineScore * 0.72f + pitchScore * 0.28f).toInt().coerceIn(0, 100)
        val matched = combinedSimilarity >= MATCH_THRESHOLD_PERCENT

        return VoiceVerificationResult(
            isMatch = matched,
            similarityPercent = combinedSimilarity,
            estimatedPitchHz = candidatePitch.toInt(),
            reason = if (matched) {
                "Owner voice verified ($combinedSimilarity%)"
            } else {
                "Speaker mismatch ($combinedSimilarity% < $MATCH_THRESHOLD_PERCENT% required)"
            }
        )
    }

    private fun extractActiveSpeechSamples(wavOrPcmBytes: ByteArray): FloatArray {
        val isWav = wavOrPcmBytes.size > 44 &&
            wavOrPcmBytes[0] == 'R'.code.toByte() &&
            wavOrPcmBytes[1] == 'I'.code.toByte() &&
            wavOrPcmBytes[2] == 'F'.code.toByte() &&
            wavOrPcmBytes[3] == 'F'.code.toByte()

        val offset = if (isWav) 44 else 0
        val usableBytes = (wavOrPcmBytes.size - offset).coerceAtLeast(0)
        val totalShorts = usableBytes / 2
        if (totalShorts <= 0) return FloatArray(0)

        val buf = ByteBuffer.wrap(wavOrPcmBytes, offset, totalShorts * 2).order(ByteOrder.LITTLE_ENDIAN)
        val allSamples = FloatArray(totalShorts) {
            buf.short / 32768f
        }

        // Filter to active voiced frames (RMS > 0.015) so silence doesn't dilute the voiceprint
        val frameSize = 320 // 20ms at 16kHz
        val activeFrames = ArrayList<Float>(allSamples.size)
        var i = 0
        while (i + frameSize <= allSamples.size) {
            var sumSq = 0f
            for (j in 0 until frameSize) {
                val s = allSamples[i + j]
                sumSq += s * s
            }
            val rms = sqrt(sumSq / frameSize)
            if (rms > 0.014f) {
                for (j in 0 until frameSize) {
                    activeFrames.add(allSamples[i + j])
                }
            }
            i += frameSize
        }
        return if (activeFrames.size >= SAMPLE_RATE / 4) {
            activeFrames.toFloatArray()
        } else {
            allSamples
        }
    }

    private fun computeAcousticFeatureVector(samples: FloatArray): Pair<FloatArray, Float> {
        val n = samples.size.coerceAtLeast(1)

        // 1. Zero-Crossing Rate (ZCR)
        var zeroCrossings = 0
        var firstDiffEnergy = 0f
        var totalEnergy = 1e-6f
        for (i in 1 until n) {
            if ((samples[i] >= 0f && samples[i - 1] < 0f) || (samples[i] < 0f && samples[i - 1] >= 0f)) {
                zeroCrossings++
            }
            val diff = samples[i] - samples[i - 1]
            firstDiffEnergy += diff * diff
            totalEnergy += samples[i] * samples[i]
        }
        val zcr = zeroCrossings.toFloat() / n
        val spectralTilt = sqrt(firstDiffEnergy / totalEnergy)

        // 2. Fundamental Pitch (F0) estimation via frame autocorrelation (75Hz..340Hz)
        val minLag = SAMPLE_RATE / 340 // ~47 samples
        val maxLag = SAMPLE_RATE / 75  // ~213 samples
        val frameLen = 512
        val pitches = ArrayList<Float>()
        var frameStart = 0
        while (frameStart + frameLen <= n && pitches.size < 30) {
            var bestLag = minLag
            var maxCorr = 0f
            for (lag in minLag..maxLag) {
                var corr = 0f
                val limit = frameLen - lag
                for (k in 0 until limit) {
                    corr += samples[frameStart + k] * samples[frameStart + k + lag]
                }
                if (corr > maxCorr) {
                    maxCorr = corr
                    bestLag = lag
                }
            }
            if (maxCorr > 0.02f) {
                pitches.add(SAMPLE_RATE.toFloat() / bestLag)
            }
            frameStart += frameLen
        }

        val meanPitch = if (pitches.isNotEmpty()) pitches.average().toFloat() else 145f
        val pitchStd = if (pitches.size > 1) {
            var varSum = 0f
            for (p in pitches) {
                val d = p - meanPitch
                varSum += d * d
            }
            sqrt(varSum / pitches.size)
        } else {
            15f
        }

        // 3. Multi-scale temporal/frequency band energies using dyadic moving-average differences
        val bandEnergies = FloatArray(8)
        for (b in 0 until 8) {
            val step = 1 shl (b.coerceAtMost(6))
            var bandSum = 1e-6f
            var count = 0
            var idx = step
            while (idx < n) {
                val delta = samples[idx] - samples[idx - step]
                bandSum += delta * delta
                count++
                idx += 2
            }
            bandEnergies[b] = ln((bandSum / count.coerceAtLeast(1)) + 1e-5f)
        }

        val rawFeatures = floatArrayOf(
            meanPitch / 250f,
            pitchStd / 80f,
            zcr * 4f,
            spectralTilt,
            bandEnergies[0],
            bandEnergies[1],
            bandEnergies[2],
            bandEnergies[3],
            bandEnergies[4],
            bandEnergies[5],
            bandEnergies[6],
            bandEnergies[7]
        )

        return normalizeL2(rawFeatures) to meanPitch
    }

    private fun normalizeL2(vec: FloatArray): FloatArray {
        var normSq = 0f
        for (v in vec) normSq += v * v
        val norm = sqrt(normSq).coerceAtLeast(1e-6f)
        return FloatArray(vec.size) { i -> vec[i] / norm }
    }
}
