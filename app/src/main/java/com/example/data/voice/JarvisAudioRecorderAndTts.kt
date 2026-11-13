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

    private var ttsEngine: TextToSpeech? = null
    private var isTtsReady = false
    private var pendingSpeechText: String? = null
    private var speechStateCallback: ((Boolean) -> Unit)? = null

    val voiceBiometricManager = JarvisVoiceBiometricManager(context)

    init {
        initTextToSpeech()
    }

    private fun initTextToSpeech() {
        runCatching {
            ttsEngine = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    isTtsReady = true
                    ttsEngine?.language = Locale.US
                    ttsEngine?.setSpeechRate(1.03f)
                    ttsEngine?.setPitch(0.96f)
                    ttsEngine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                            speechStateCallback?.invoke(true)
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                            speechStateCallback?.invoke(false)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                            speechStateCallback?.invoke(false)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            _isSpeaking.value = false
                            speechStateCallback?.invoke(false)
                        }
                    })
                    val queued = pendingSpeechText
                    if (!queued.isNullOrBlank()) {
                        pendingSpeechText = null
                        speakInternal(queued)
                    }
                } else {
                    Log.w(TAG, "Android TextToSpeech initialization returned status: $status")
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "TextToSpeech unavailable in current environment", e)
        }
    }

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Starts capturing raw microphone audio using the Android [AudioRecord] API.
     * Supports automatic end-of-speech silence detection ([onAutoSilenceDetected]) so the user
     * can speak naturally without having to tap Stop manually.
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

        // Stop any active TTS before opening the microphone
        stopSpeaking()

        return runCatching {
            val minBufferSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT
            ).coerceAtLeast(SAMPLE_RATE * 2)

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                minBufferSize
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                throw IllegalStateException("AudioRecord failed to initialize.")
            }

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
                            _audioLevel.value = (rms * 4.5f).coerceIn(0.05f, 1f)

                            val now = System.currentTimeMillis()
                            if (rms >= SPEECH_RMS_THRESHOLD) {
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
     * Stops the active [AudioRecord] session and returns a 16kHz 16-bit Mono WAV byte array
     * ready to send to `GeminiService` and `JarvisVoiceBiometricManager`.
     */
    suspend fun stopRecordingAndBuildWav(): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            _isRecording.value = false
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
                throw IllegalStateException("Voice recording was too short. Speak clearly into the microphone.")
            }

            encodePcm16MonoToWav(rawPcm, SAMPLE_RATE)
        }
    }

    fun cancelRecording() {
        _isRecording.value = false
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
     * Reads out note summaries, executive briefs, or skill responses using the Android [TextToSpeech] engine.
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
        speechStateCallback = onStateChanged

        if (!isTtsReady || ttsEngine == null) {
            pendingSpeechText = cleaned
            _isSpeaking.value = true
            onStateChanged?.invoke(true)
            initTextToSpeech()
            return
        }

        speakInternal(cleaned)
    }

    private fun speakInternal(cleanedText: String) {
        val engine = ttsEngine ?: return
        val utteranceId = "jarvis_tts_${UUID.randomUUID()}"
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        _isSpeaking.value = true
        speechStateCallback?.invoke(true)
        val result = engine.speak(cleanedText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            _isSpeaking.value = false
            speechStateCallback?.invoke(false)
        }
    }

    fun stopSpeaking() {
        pendingSpeechText = null
        runCatching { ttsEngine?.stop() }
        _isSpeaking.value = false
        speechStateCallback?.invoke(false)
    }

    fun release() {
        cancelRecording()
        stopSpeaking()
        runCatching { ttsEngine?.shutdown() }
        ttsEngine = null
        isTtsReady = false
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
