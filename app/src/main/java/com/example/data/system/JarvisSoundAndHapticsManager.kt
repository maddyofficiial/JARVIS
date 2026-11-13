package com.example.data.system

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Synthesizes authentic Stark Industries holographic sound effects (Boot power-up hum,
 * Listening chirp, Command confirmation blip, Error buzz, Tab switch) via real-time PCM [AudioTrack]
 * and triggers structured tactile vibration patterns via [VibrationEffect] and [HapticFeedbackConstants].
 */
class JarvisSoundAndHapticsManager(private val context: Context) {

    @Volatile
    var isSoundEnabled: Boolean = true

    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    fun playBootChord(scope: CoroutineScope) {
        if (!isSoundEnabled) return
        scope.launch(Dispatchers.IO) {
            playSynthesizedSweep(startHz = 180.0, endHz = 740.0, durationMs = 420, volume = 0.22f)
        }
    }

    fun playListeningStartChirp(scope: CoroutineScope, view: View? = null) {
        triggerHapticTick(view)
        if (!isSoundEnabled) return
        scope.launch(Dispatchers.IO) {
            playSynthesizedSweep(startHz = 520.0, endHz = 1040.0, durationMs = 130, volume = 0.18f)
        }
    }

    fun playListeningStopChirp(scope: CoroutineScope, view: View? = null) {
        triggerHapticTick(view)
        if (!isSoundEnabled) return
        scope.launch(Dispatchers.IO) {
            playSynthesizedSweep(startHz = 960.0, endHz = 480.0, durationMs = 110, volume = 0.16f)
        }
    }

    fun playCommandAcceptedBlip(scope: CoroutineScope, view: View? = null) {
        triggerDoublePulseHaptic(view)
        if (!isSoundEnabled) return
        scope.launch(Dispatchers.IO) {
            playSynthesizedSweep(startHz = 660.0, endHz = 1320.0, durationMs = 110, volume = 0.20f)
        }
    }

    fun playErrorOrDeniedBuzz(scope: CoroutineScope, view: View? = null) {
        triggerWarningTripleBuzz(view)
        if (!isSoundEnabled) return
        scope.launch(Dispatchers.IO) {
            playSynthesizedSweep(startHz = 240.0, endHz = 140.0, durationMs = 220, volume = 0.24f)
        }
    }

    fun triggerHapticTick(view: View? = null) {
        view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(14L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    fun triggerDoublePulseHaptic(view: View? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } else {
            view?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 16L, 45L, 22L), -1))
            }
        }
    }

    fun triggerWarningTripleBuzz(view: View? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view?.performHapticFeedback(HapticFeedbackConstants.REJECT)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 25L, 30L, 25L, 30L, 35L), -1))
            }
        }
    }

    private fun playSynthesizedSweep(
        startHz: Double,
        endHz: Double,
        durationMs: Int,
        volume: Float
    ) {
        runCatching {
            val sampleRate = 24000
            val numSamples = (sampleRate * durationMs) / 1000
            val pcm = ShortArray(numSamples)
            var phase = 0.0
            for (i in 0 until numSamples) {
                val progress = i.toDouble() / numSamples.toDouble()
                val freq = startHz + (endHz - startHz) * progress
                val envelope = sin(PI * progress)
                phase += (2.0 * PI * freq) / sampleRate
                val sample = (sin(phase) * envelope * volume * Short.MAX_VALUE).toInt()
                pcm[i] = sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }

            val byteLen = numSamples * 2
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(byteLen)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(pcm, 0, numSamples)
            track.play()
            Thread.sleep(durationMs.toLong() + 40L)
            track.stop()
            track.release()
        }
    }
}
