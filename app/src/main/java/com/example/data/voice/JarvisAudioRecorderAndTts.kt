package com.example.data.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.math.sqrt

private const val TAG = "JarvisVoiceEngine"

/**
 * Captures user voice input using the Android [AudioRecord] API (16kHz 16-bit Mono PCM encoded to WAV)
 * with built-in Voice Activity Detection (Auto-VAD auto-stop on silence after speech)
 * and synthesizes spoken responses using the Android [TextToSpeech] engine.
 */
class JarvisAudioRecorderAndTts(
    private val context: Context
) {
    companion object {
        private const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val SPEECH_RMS_THRESHOLD = 0.022f
        private const val AUTO_STOP_SILENCE_MS = 1400L
        private const val MAX_RECORD_DURATION_MS = 14_000L
    }

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private val pcmOutputBuffer = ByteArrayOutputStream()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var speechStateCallback: ((Boolean) -> Unit)? = null

    val voiceBiometricManager = JarvisVoiceBiometricManager(context)

    init {
        SharedJarvisMaleTtsCoordinator.ensureInitialized(context.applicationContext)
    }

    private fun initTextToSpeech() {
        SharedJarvisMaleTtsCoordinator.ensureInitialized(context.applicationContext)
    }

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Starts capturing raw microphone audio using the Android [AudioRecord] API.
     * Supports automatic end-of-speech silence detection ([onAutoSilenceDetected]) and attaches
     * hardware [android.media.audiofx.AcousticEchoCanceler] + [android.media.audiofx.NoiseSuppressor]
     * via [JarvisVoiceStateMachine] to eliminate audio feedback loops.
     */
    @SuppressLint("MissingPermission")
    fun startRecording(
        scope: CoroutineScope,
        enableAutoSilenceStop: Boolean = true,
        onAutoSilenceDetected: (() -> Unit)? = null
    ): Result<Unit> {
        if (_isRecording.value) return Result.success(Unit)
        if (!hasRecordPermission()) {
            return Result.failure(SecurityException("Microphone permission is required to record voice input."))
        }

        // Stop any active TTS and claim exclusive foreground microphone ownership in the state machine
        stopSpeaking()
        JarvisVoiceStateMachine.acquireForegroundMic(ownerTag = "FOREGROUND_MIC", isLiveDuplex = false)

        return runCatching {
            val minBufferSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT
            ).coerceAtLeast(SAMPLE_RATE * 2)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT,
                    minBufferSize
                ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            }.getOrNull() ?: AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                minBufferSize
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                JarvisVoiceStateMachine.releaseForegroundMic("FOREGROUND_MIC")
                throw IllegalStateException("AudioRecord failed to initialize.")
            }

            JarvisVoiceStateMachine.attachHardwareAudioFilters(recorder.audioSessionId)

            synchronized(pcmOutputBuffer) {
                pcmOutputBuffer.reset()
            }

            audioRecord = recorder
            recorder.startRecording()
            _isRecording.value = true

            recordingJob = scope.launch(Dispatchers.IO) {
                val readBuffer = ShortArray(1024)
                val byteChunk = ByteBuffer.allocate(readBuffer.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                val startTimeMs = System.currentTimeMillis()
                var hasDetectedSpeech = false
                var lastSpeechTimestampMs = startTimeMs
                val amplitudeFilter = MovingAverageAmplitudeFilter(
                    windowSize = 5,
                    baseWakeThresholdRms = SPEECH_RMS_THRESHOLD,
                    snrMultiplier = 2.0f
                )

                try {
                    while (isActive && _isRecording.value) {
                        val shortsRead = recorder.read(readBuffer, 0, readBuffer.size)
                        if (shortsRead > 0) {
                            byteChunk.clear()
                            var sumSquares = 0.0
                            var zeroCrossings = 0
                            var prevSample: Short = 0
                            for (i in 0 until shortsRead) {
                                val sample = readBuffer[i]
                                byteChunk.putShort(sample)
                                sumSquares += sample.toDouble() * sample.toDouble()
                                if (i > 0 && ((sample >= 0 && prevSample < 0) || (sample < 0 && prevSample >= 0))) {
                                    zeroCrossings++
                                }
                                prevSample = sample
                            }
                            synchronized(pcmOutputBuffer) {
                                pcmOutputBuffer.write(byteChunk.array(), 0, shortsRead * 2)
                            }
                            val rms = (sqrt(sumSquares / shortsRead) / 32768.0).toFloat()
                            val zcr = zeroCrossings.toFloat() / shortsRead.toFloat()
                            val isSpeechFrame = amplitudeFilter.isRobustSpeechFrame(
                                rawRms = rms,
                                zeroCrossingRate = zcr,
                                isSpeechAlreadyActive = hasDetectedSpeech
                            )
                            _audioLevel.value = amplitudeFilter.getNormalizedVisualAmplitude().coerceIn(0.05f, 1f)

                            val now = System.currentTimeMillis()
                            if (isSpeechFrame) {
                                hasDetectedSpeech = true
                                lastSpeechTimestampMs = now
                            }

                            if (enableAutoSilenceStop && onAutoSilenceDetected != null) {
                                val silenceElapsed = now - lastSpeechTimestampMs
                                val totalElapsed = now - startTimeMs
                                if ((hasDetectedSpeech && silenceElapsed >= AUTO_STOP_SILENCE_MS && totalElapsed >= 1100L) ||
                                    totalElapsed >= MAX_RECORD_DURATION_MS
                                ) {
                                    withContext(Dispatchers.Main) {
                                        if (_isRecording.value) {
                                            onAutoSilenceDetected.invoke()
                                        }
                                    }
                                    break
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "AudioRecord read loop interrupted", e)
                } finally {
                    _audioLevel.value = 0f
                }
            }
        }
    }

    /**
     * Captures a continuous 30-second microphone audio sample (16kHz 16-bit Mono PCM) without premature
     * silence cutoffs so the user can read the multi-phrase calibration script to build a high-accuracy
     * speaker-verification profile.
     */
    @SuppressLint("MissingPermission")
    fun startThirtySecondVoiceCalibration(
        scope: CoroutineScope,
        durationSeconds: Int = 30,
        onProgressTick: (elapsedSeconds: Int, remainingSeconds: Int, liveLevel: Float) -> Unit,
        onCalibrationFinished: () -> Unit
    ): Result<Unit> {
        if (_isRecording.value) {
            cancelRecording()
        }
        if (!hasRecordPermission()) {
            return Result.failure(SecurityException("Microphone permission is required for 30-second Voice Calibration."))
        }

        stopSpeaking()
        JarvisVoiceStateMachine.acquireForegroundMic(ownerTag = "VOICE_CALIBRATION_30S", isLiveDuplex = false)

        return runCatching {
            val minBufferSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT
            ).coerceAtLeast(SAMPLE_RATE * 2)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT,
                    minBufferSize
                ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            }.getOrNull() ?: AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                minBufferSize
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                JarvisVoiceStateMachine.releaseForegroundMic("VOICE_CALIBRATION_30S")
                throw IllegalStateException("AudioRecord failed to initialize for Voice Calibration.")
            }

            JarvisVoiceStateMachine.attachHardwareAudioFilters(recorder.audioSessionId)

            synchronized(pcmOutputBuffer) {
                pcmOutputBuffer.reset()
            }

            audioRecord = recorder
            recorder.startRecording()
            _isRecording.value = true

            val targetDurationMs = durationSeconds.coerceIn(10, 60) * 1000L

            recordingJob = scope.launch(Dispatchers.IO) {
                val readBuffer = ShortArray(1024)
                val byteChunk = ByteBuffer.allocate(readBuffer.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                val startTimeMs = System.currentTimeMillis()
                var lastReportedSecond = -1

                try {
                    while (isActive && _isRecording.value) {
                        val shortsRead = recorder.read(readBuffer, 0, readBuffer.size)
                        if (shortsRead > 0) {
                            byteChunk.clear()
                            var sumSquares = 0.0
                            for (i in 0 until shortsRead) {
                                val sample = readBuffer[i]
                                byteChunk.putShort(sample)
                                sumSquares += sample.toDouble() * sample.toDouble()
                            }
                            synchronized(pcmOutputBuffer) {
                                pcmOutputBuffer.write(byteChunk.array(), 0, shortsRead * 2)
                            }
                            val rms = (sqrt(sumSquares / shortsRead) / 32768.0).toFloat()
                            val scaledLevel = (rms * 4.5f).coerceIn(0.05f, 1f)
                            _audioLevel.value = scaledLevel

                            val elapsedMs = System.currentTimeMillis() - startTimeMs
                            val elapsedSec = (elapsedMs / 1000L).toInt().coerceIn(0, durationSeconds)
                            val remainingSec = (durationSeconds - elapsedSec).coerceAtLeast(0)

                            if (elapsedSec != lastReportedSecond) {
                                lastReportedSecond = elapsedSec
                                withContext(Dispatchers.Main) {
                                    onProgressTick(elapsedSec, remainingSec, scaledLevel)
                                }
                            }

                            if (elapsedMs >= targetDurationMs) {
                                withContext(Dispatchers.Main) {
                                    if (_isRecording.value) {
                                        onCalibrationFinished()
                                    }
                                }
                                break
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "30-second Voice Calibration loop interrupted", e)
                } finally {
                    _audioLevel.value = 0f
                }
            }
        }
    }

    /**
     * Stops the active [AudioRecord] session and returns a 16kHz 16-bit Mono WAV byte array
     * ready to send to `GeminiService` and `JarvisVoiceBiometricManager`.
     */
    suspend fun stopRecordingAndBuildWav(): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            _isRecording.value = false
            JarvisVoiceStateMachine.onForegroundListeningCompleted("FOREGROUND_MIC")
            recordingJob?.cancel()
            recordingJob?.join()
            recordingJob = null

            val recorder = audioRecord
            audioRecord = null
            if (recorder != null) {
                runCatching {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop()
                    }
                }
                runCatching { recorder.release() }
            }
            _audioLevel.value = 0f

            val rawPcm = synchronized(pcmOutputBuffer) {
                val bytes = pcmOutputBuffer.toByteArray()
                pcmOutputBuffer.reset()
                bytes
            }

            if (rawPcm.size < 640) {
                JarvisVoiceStateMachine.releaseForegroundMic("FOREGROUND_MIC")
                throw IllegalStateException("Voice recording was too short. Speak clearly into the microphone.")
            }

            encodePcm16MonoToWav(rawPcm, SAMPLE_RATE)
        }
    }

    fun cancelRecording() {
        _isRecording.value = false
        JarvisVoiceStateMachine.releaseForegroundMic("FOREGROUND_MIC")
        recordingJob?.cancel()
        recordingJob = null
        val recorder = audioRecord
        audioRecord = null
        if (recorder != null) {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
        synchronized(pcmOutputBuffer) {
            pcmOutputBuffer.reset()
        }
        _audioLevel.value = 0f
    }

    /**
     * Reads out note summaries, executive briefs, or skill responses using the process-wide
     * [SharedJarvisMaleTtsCoordinator] so two TTS engines or a female background voice can never overlap.
     */
    fun speakWithAndroidTts(
        text: String,
        onStateChanged: ((Boolean) -> Unit)? = null
    ) {
        val cleaned = text
            .replace(Regex("[#*`_~>]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(1800)

        if (cleaned.isBlank()) return
        if (!JarvisVoiceStateMachine.onSpeechOutputStarted(cleaned)) {
            onStateChanged?.invoke(false)
            return
        }
        if (_isRecording.value) {
            cancelRecording()
        }
        speechStateCallback = onStateChanged
        SharedJarvisMaleTtsCoordinator.speakExclusiveMaleJarvis(
            appContext = context.applicationContext,
            cleanedText = cleaned
        ) { speaking ->
            _isSpeaking.value = speaking
            speechStateCallback?.invoke(speaking)
        }
    }

    fun stopSpeaking() {
        SharedJarvisMaleTtsCoordinator.stopSpeaking()
        if (_isSpeaking.value) {
            _isSpeaking.value = false
            JarvisVoiceStateMachine.onSpeechOutputFinished()
        }
        speechStateCallback?.invoke(false)
    }

    fun release() {
        cancelRecording()
        stopSpeaking()
    }

    /**
     * Prepends a standard 44-byte RIFF/WAVE header to 16-bit Mono PCM audio bytes.
     */
    private fun encodePcm16MonoToWav(pcmData: ByteArray, sampleRate: Int): ByteArray {
        val numChannels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * numChannels * (bitsPerSample / 8)
        val blockAlign = (numChannels * (bitsPerSample / 8)).toShort()
        val dataSize = pcmData.size
        val chunkSize = 36 + dataSize

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(chunkSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM Subchunk1Size
        header.putShort(1) // AudioFormat 1 = PCM
        header.putShort(numChannels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign)
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)

        val wavBytes = ByteArray(44 + dataSize)
        System.arraycopy(header.array(), 0, wavBytes, 0, 44)
        System.arraycopy(pcmData, 0, wavBytes, 44, dataSize)
        return wavBytes
    }
}

/**
 * Process-wide singleton coordinator for Android [TextToSpeech] that guarantees:
 * 1. Only ONE [TextToSpeech] engine ever exists across `MainActivity`, `JarvisViewModel`,
 *    `JarvisWakeForegroundService`, and `JarvisAiService` — eliminating any possibility of two
 *    voices speaking simultaneously when switching apps (e.g. launching WhatsApp or Instagram).
 * 2. Strict anti-female voice filter: inspects all installed `Voice` profiles, excludes any female
 *    voice ID (`female`, `f00`, `sfg`, `end`, `ena`, `gba`, `gbc`, `iob`, `iol`, `tpf`), and locks
 *    onto a deep British/Indian/US male J.A.R.V.I.S. voice (`pitch = 0.78f`, `speechRate = 1.04f`).
 */
object SharedJarvisMaleTtsCoordinator {
    private val lock = Any()
    private var ttsEngine: TextToSpeech? = null
    private var isReady: Boolean = false
    private var pendingSpeechText: String? = null
    private var activeCallback: ((Boolean) -> Unit)? = null

    private val femaleVoiceMarkers = listOf(
        "female", "#female", "f00", "sfg", "end", "ena", "gba", "gbc", "iob", "iol", "tpf", "wavenet-a", "wavenet-c", "wavenet-f"
    )
    private val preferredMaleVoiceMarkers = listOf(
        "en-gb-x-rjs", "en-gb-x-gbd", "en-gb-x-gbg", "en-in-x-ene", "en-in-x-enc", "en-in-x-end-network",
        "en-us-x-iom", "en-us-x-tpd", "en-us-x-iog", "male", "#male", "rjs", "gbd", "iom", "tpd", "ene"
    )

    fun ensureInitialized(appContext: Context) {
        synchronized(lock) {
            if (ttsEngine != null) return
            runCatching {
                ttsEngine = TextToSpeech(appContext.applicationContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        synchronized(lock) {
                            isReady = true
                            ttsEngine?.let { applyStrictMaleJarvisVoice(it) }
                            ttsEngine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                override fun onStart(utteranceId: String?) {
                                    activeCallback?.invoke(true)
                                }

                                override fun onDone(utteranceId: String?) {
                                    JarvisVoiceStateMachine.onSpeechOutputFinished()
                                    activeCallback?.invoke(false)
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onError(utteranceId: String?) {
                                    JarvisVoiceStateMachine.onSpeechOutputFinished()
                                    activeCallback?.invoke(false)
                                }

                                override fun onError(utteranceId: String?, errorCode: Int) {
                                    JarvisVoiceStateMachine.onSpeechOutputFinished()
                                    activeCallback?.invoke(false)
                                }
                            })
                            val queued = pendingSpeechText
                            if (!queued.isNullOrBlank()) {
                                pendingSpeechText = null
                                speakNowLocked(queued)
                            }
                        }
                    } else {
                        Log.w(TAG, "SharedJarvisMaleTtsCoordinator init status: $status")
                    }
                }
            }
        }
    }

    private fun applyStrictMaleJarvisVoice(engine: TextToSpeech) {
        runCatching {
            val allVoices = engine.voices.orEmpty()
            val englishVoices = allVoices.filter { v ->
                v.locale.language.equals("en", ignoreCase = true) ||
                    v.locale.language.equals("hi", ignoreCase = true)
            }
            val nonFemaleVoices = englishVoices.filter { v ->
                val nameLower = v.name.lowercase()
                val featLower = v.features?.joinToString(" ")?.lowercase().orEmpty()
                femaleVoiceMarkers.none { marker -> nameLower.contains(marker) || featLower.contains(marker) }
            }
            val chosenMaleVoice = nonFemaleVoices.firstOrNull { v ->
                val nameLower = v.name.lowercase()
                val featLower = v.features?.joinToString(" ")?.lowercase().orEmpty()
                preferredMaleVoiceMarkers.any { marker -> nameLower.contains(marker) || featLower.contains(marker) }
            } ?: nonFemaleVoices.firstOrNull { v ->
                v.locale.country.equals("GB", ignoreCase = true) || v.locale.country.equals("IN", ignoreCase = true)
            } ?: nonFemaleVoices.firstOrNull()

            if (chosenMaleVoice != null) {
                engine.voice = chosenMaleVoice
            } else {
                engine.language = Locale.UK
            }
            engine.setPitch(0.78f) // Deep resonant male J.A.R.V.I.S. timbre
            engine.setSpeechRate(1.04f)
        }
    }

    fun speakExclusiveMaleJarvis(
        appContext: Context,
        cleanedText: String,
        onStateChanged: ((Boolean) -> Unit)? = null
    ) {
        synchronized(lock) {
            activeCallback = onStateChanged
            if (!isReady || ttsEngine == null) {
                pendingSpeechText = cleanedText
                onStateChanged?.invoke(true)
                ensureInitialized(appContext)
                return
            }
            speakNowLocked(cleanedText)
        }
    }

    private fun speakNowLocked(cleanedText: String) {
        val engine = ttsEngine ?: return
        runCatching { engine.stop() }
        applyStrictMaleJarvisVoice(engine)
        val utteranceId = "jarvis_male_tts_${UUID.randomUUID()}"
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        activeCallback?.invoke(true)
        val res = engine.speak(cleanedText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (res == TextToSpeech.ERROR) {
            JarvisVoiceStateMachine.onSpeechOutputFinished()
            activeCallback?.invoke(false)
        }
    }

    fun stopSpeaking() {
        synchronized(lock) {
            pendingSpeechText = null
            runCatching { ttsEngine?.stop() }
            activeCallback?.invoke(false)
        }
    }
}

