package com.example.data.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.data.ai.GeminiService
import com.example.data.system.JarvisAccessibilityService
import com.example.data.system.JarvisSystemController
import com.example.data.system.ScrollDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

private const val TAG = "JarvisWakeService"
private const val CHANNEL_ID = "jarvis_always_on_wake_channel"
private const val NOTIFICATION_ID = 4085

data class WakeCommandEvent(
    val fullTranscript: String,
    val strippedCommand: String,
    val isStopCommand: Boolean,
    val isUnlockCommand: Boolean
)

/**
 * Moving Average Amplitude Filter with Adaptive Ambient Noise Floor & Vocal Zero-Crossing Gate.
 *
 * Smooths raw microphone RMS input over a sliding window ([windowSize] frames) combined with an
 * exponentially weighted moving average (EMA) to suppress transient clicks, taps, and ambient room spikes.
 * Continuously estimates the ambient noise floor during quiet intervals and computes a dynamic
 * Signal-to-Noise Ratio (SNR) wake threshold (`maxOf(baseWakeThresholdRms, ambientNoiseFloorRms * snrMultiplier)`)
 * so background hum or chatter does not trigger false wake positives.
 */
class MovingAverageAmplitudeFilter(
    private val windowSize: Int = 5,
    private val baseWakeThresholdRms: Float = 0.015f,
    private val snrMultiplier: Float = 2.15f
) {
    private val ringBuffer = FloatArray(windowSize.coerceAtLeast(2))
    private var writeIndex = 0
    private var filledCount = 0
    private var runningSum = 0f

    var smoothedRms: Float = 0f
        private set

    var ambientNoiseFloorRms: Float = 0.006f
        private set

    val effectiveWakeThresholdRms: Float
        get() = maxOf(baseWakeThresholdRms, ambientNoiseFloorRms * snrMultiplier).coerceIn(baseWakeThresholdRms, 0.042f)

    fun reset() {
        ringBuffer.fill(0f)
        writeIndex = 0
        filledCount = 0
        runningSum = 0f
        smoothedRms = 0f
        ambientNoiseFloorRms = 0.006f
    }

    /**
     * Feeds a new raw RMS sample and zero-crossing rate into the moving average filter
     * and returns the noise-filtered RMS value.
     */
    fun filterSample(rawRms: Float, zeroCrossingRate: Float = 0.08f, isSpeechActive: Boolean = false): Float {
        val clamped = rawRms.coerceIn(0f, 1f)
        runningSum -= ringBuffer[writeIndex]
        ringBuffer[writeIndex] = clamped
        runningSum += clamped
        writeIndex = (writeIndex + 1) % ringBuffer.size
        if (filledCount < ringBuffer.size) {
            filledCount++
        }

        val simpleMovingAvg = runningSum / filledCount.coerceAtLeast(1)
        smoothedRms = if (smoothedRms == 0f) {
            simpleMovingAvg
        } else {
            simpleMovingAvg * 0.62f + clamped * 0.38f
        }

        // Adapt ambient noise floor during non-speech frames or steady non-vocal hum
        val isVocalFrequencyBand = zeroCrossingRate in 0.012f..0.40f
        if (!isSpeechActive && (smoothedRms < effectiveWakeThresholdRms || !isVocalFrequencyBand)) {
            ambientNoiseFloorRms = (ambientNoiseFloorRms * 0.94f + smoothedRms * 0.06f).coerceIn(0.004f, 0.026f)
        } else if (clamped < ambientNoiseFloorRms) {
            // Always allow noise floor to decay downward if room becomes quieter
            ambientNoiseFloorRms = (ambientNoiseFloorRms * 0.90f + clamped * 0.10f).coerceIn(0.004f, 0.026f)
        }

        return smoothedRms
    }

    /**
     * Evaluates whether the current frame represents genuine human speech above the moving-average
     * ambient noise threshold and within the human vocal zero-crossing band.
     */
    fun isRobustSpeechFrame(rawRms: Float, zeroCrossingRate: Float, isSpeechAlreadyActive: Boolean): Boolean {
        val filtered = filterSample(rawRms, zeroCrossingRate, isSpeechAlreadyActive)
        val isVocalZcr = zeroCrossingRate in 0.012f..0.40f
        // Apply hysteresis: slightly lower continuation threshold once speech has started
        val threshold = if (isSpeechAlreadyActive) {
            effectiveWakeThresholdRms * 0.82f
        } else {
            effectiveWakeThresholdRms
        }
        return filtered >= threshold && isVocalZcr
    }

    /**
     * Computes a noise-floor-subtracted `[0f..1f]` visual amplitude for the HUD Canvas pulse visualizer.
     */
    fun getNormalizedVisualAmplitude(): Float {
        val aboveFloor = (smoothedRms - ambientNoiseFloorRms * 1.15f).coerceAtLeast(0f)
        return (aboveFloor * 12.5f).coerceIn(0f, 1f)
    }
}

/**
 * Shared event bus between [JarvisWakeForegroundService], [JarvisFloatingOverlayService], and `JarvisViewModel`
 * so wake-word and cross-app voice commands work seamlessly with ZERO system "tung-tung" beeps.
 */
object JarvisWakeEventBus {
    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isMutedByStop = MutableStateFlow(false)
    val isMutedByStop: StateFlow<Boolean> = _isMutedByStop.asStateFlow()

    private val _isForegroundRecordingActive = MutableStateFlow(false)
    val isForegroundRecordingActive: StateFlow<Boolean> = _isForegroundRecordingActive.asStateFlow()

    private val _liveMicAmplitude = MutableStateFlow(0f)
    val liveMicAmplitude: StateFlow<Float> = _liveMicAmplitude.asStateFlow()

    private val _wakeEvents = MutableSharedFlow<WakeCommandEvent>(extraBufferCapacity = 8)
    val wakeEvents: SharedFlow<WakeCommandEvent> = _wakeEvents.asSharedFlow()

    fun updateServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
        if (!running) {
            _liveMicAmplitude.value = 0f
        }
    }

    fun setMutedByStop(muted: Boolean) {
        _isMutedByStop.value = muted
    }

    fun setForegroundRecordingActive(active: Boolean) {
        _isForegroundRecordingActive.value = active
    }

    fun updateLiveMicAmplitude(amplitude: Float) {
        _liveMicAmplitude.value = amplitude.coerceIn(0f, 1f)
    }

    fun emitWakeCommand(event: WakeCommandEvent) {
        _wakeEvents.tryEmit(event)
    }

    /**
     * Evaluates whether a spoken phrase is addressed to Jarvis vs side conversation with someone else.
     */
    fun isAddressedToJarvisOrCommand(rawTranscript: String, isActiveConversationWindow: Boolean = true): Boolean {
        val lower = rawTranscript.trim().lowercase()
        if (lower.isEmpty()) return false

        if (lower.contains("jarvis") || lower.contains("जार्विस")) return true

        val directControlWords = setOf(
            "stop", "ruko", "ruk jao", "chup", "cancel", "confirm", "haan", "yes", "bhej de", "send",
            "where are you", "kahan ho"
        )
        if (lower in directControlWords) return true

        if (isActiveConversationWindow) {
            val directActionStarters = listOf(
                "open ", "khol", "kholo", "launch ", "search ", "call ", "message ", "msg ", "bhej",
                "chat ", "whatsapp", "instagram", "insta", "facebook", "youtube", "spotify",
                "screenshot", "ss le", "scroll ", "swipe ", "go back", "back", "go home", "home",
                "flashlight", "torch", "volume", "silent", "vibrate", "mute", "alarm", "wallpaper",
                "protocol", "create new note", "search vault", "lock", "unlock", "wifi", "bluetooth",
                "battery", "siren", "sentry", "where are you", "skip ad", "type "
            )
            if (directActionStarters.any { lower.contains(it) }) return true
        }

        return false
    }
}

/**
 * 100% Silent Always-On Foreground Service (`foregroundServiceType="microphone"`).
 *
 * CRITICAL FIX:
 * - Does NOT use Android's `SpeechRecognizer.startListening()` loop, which causes Google Speech Services
 *   to play annoying "tung-tung" start/stop chimes every 4 seconds.
 * - Instead, uses a completely silent 16kHz 16-bit Mono `AudioRecord` PCM stream with Voice Activity
 *   Detection (Auto-VAD).
 * - Works even when you are inside WhatsApp, Instagram, YouTube, or on the lockscreen: captures your
 *   spoken command silently, verifies your voiceprint if locked, transcribes & routes the intent via
 *   [GeminiService] + [JarvisSystemController] + [JarvisAccessibilityService], and speaks the response
 *   in a deep male J.A.R.V.I.S. voice.
 */
class JarvisWakeForegroundService : Service() {

    companion object {
        const val ACTION_START_WAKE = "com.example.action.START_WAKE"
        const val ACTION_STOP_WAKE = "com.example.action.STOP_WAKE"
        const val ACTION_MUTE_SLEEP = "com.example.action.MUTE_SLEEP"
        const val ACTION_RESUME_LISTEN = "com.example.action.RESUME_LISTEN"
        const val ACTION_TRIGGER_IMMEDIATE_LISTEN = "com.example.action.TRIGGER_IMMEDIATE_LISTEN"

        fun startService(context: Context) {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) return

            val intent = Intent(context, JarvisWakeForegroundService::class.java).apply {
                action = ACTION_START_WAKE
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stopService(context: Context) {
            runCatching {
                context.stopService(Intent(context, JarvisWakeForegroundService::class.java))
            }
            JarvisWakeEventBus.updateServiceRunning(false)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioRecordMonitorJob: Job? = null
    private lateinit var voiceBiometricManager: JarvisVoiceBiometricManager
    private lateinit var systemController: JarvisSystemController
    private lateinit var voiceEngine: JarvisAudioRecorderAndTts
    private val geminiService = GeminiService()
    private var isListeningLoopActive = false
    private var lastCommandTimestampMs = System.currentTimeMillis()

    private lateinit var advancedEngine: com.example.data.system.JarvisAdvancedCapabilitiesEngine

    override fun onCreate() {
        super.onCreate()
        voiceBiometricManager = JarvisVoiceBiometricManager(applicationContext)
        systemController = JarvisSystemController(applicationContext)
        advancedEngine = com.example.data.system.JarvisAdvancedCapabilitiesEngine(applicationContext)
        voiceEngine = JarvisAudioRecorderAndTts(applicationContext)
        createNotificationChannel()
        acquirePartialWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_WAKE -> {
                JarvisVoiceStateMachine.interruptAndClearSession(
                    reason = "Service stopped by user",
                    blockAutoRestart = true
                )
                stopWakeLoop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MUTE_SLEEP -> {
                JarvisVoiceStateMachine.interruptAndClearSession(
                    reason = "Muted ('Jarvis Stop')",
                    blockAutoRestart = true
                )
                voiceEngine.stopSpeaking()
                updateNotification("Paused ('Jarvis Stop') · Tap Resume to listen")
                return START_NOT_STICKY
            }
            ACTION_RESUME_LISTEN, ACTION_TRIGGER_IMMEDIATE_LISTEN -> {
                JarvisWakeEventBus.setMutedByStop(false)
                JarvisVoiceStateMachine.setAutoRestartAllowed(true)
                lastCommandTimestampMs = System.currentTimeMillis()
                updateNotification("Silent Background Mic Active (Works in WhatsApp/Insta/Lockscreen)")
                if (!isListeningLoopActive) {
                    startWakeLoop()
                }
            }
            else -> {
                startForegroundWithNotification("Silent Background Mic Active (Zero Beep)")
                JarvisWakeEventBus.updateServiceRunning(true)
                JarvisVoiceStateMachine.setAutoRestartAllowed(true)
                startWakeLoop()
            }
        }
        // Use START_NOT_STICKY so Android does not unexpectedly auto-restart the mic service if stopped/interrupted
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopWakeLoop()
        releaseWakeLock()
        runCatching { voiceEngine.release() }
        serviceScope.cancel()
        JarvisWakeEventBus.updateServiceRunning(false)
        JarvisVoiceStateMachine.setAutoRestartAllowed(false)
        super.onDestroy()
    }

    private fun acquirePartialWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeLock?.isHeld == true) return
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "jarvis:always_on_wake_service"
            ).apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        }
    }

    private fun startWakeLoop() {
        if (isListeningLoopActive) return
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            stopSelf()
            return
        }
        isListeningLoopActive = true
        startSilentAudioRecordVadStream()
    }

    private fun stopWakeLoop() {
        isListeningLoopActive = false
        audioRecordMonitorJob?.cancel()
        audioRecordMonitorJob = null
    }

    /**
     * 100% Silent `AudioRecord` PCM Voice Activity Detection (VAD) stream governed by
     * [JarvisVoiceStateMachine].
     * - Never invokes `SpeechRecognizer`, so Android NEVER plays any "tung-tung" mic beep!
     * - Strictly yields whenever foreground listening, Live Voice, intent processing, TTS speech,
     *   post-speech echo cooldown, or user Stop/Pause is active.
     */
    @SuppressLint("MissingPermission")
    private fun startSilentAudioRecordVadStream() {
        if (audioRecordMonitorJob?.isActive == true) return
        audioRecordMonitorJob = serviceScope.launch {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            while (isActive && isListeningLoopActive) {
                // Consult centralized VoiceSessionStateMachine: pause when foreground mic, TTS, echo cooldown, or user interrupt is active
                if (!JarvisVoiceStateMachine.canBackgroundServiceListen() || voiceEngine.isSpeaking.value) {
                    delay(350L)
                    continue
                }

                var recorder: AudioRecord? = null
                try {
                    recorder = runCatching {
                        AudioRecord(
                            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                            sampleRate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            minBuf * 2
                        ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                    }.getOrNull() ?: AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                    if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                        delay(1500L)
                        continue
                    }
                    JarvisVoiceStateMachine.attachHardwareAudioFilters(recorder.audioSessionId)
                    recorder.startRecording()

                    val frameShorts = ShortArray(1600) // 100ms per frame at 16kHz
                    val utterancePcmBuffer = ByteArrayOutputStream()
                    val preRollBytes = ByteArray(3200) // 100ms pre-roll
                    var activeSpeechFrames = 0
                    var silenceFramesAfterSpeech = 0
                    val amplitudeFilter = MovingAverageAmplitudeFilter(
                        windowSize = 5,
                        baseWakeThresholdRms = 0.015f,
                        snrMultiplier = 2.15f
                    )

                    while (isActive &&
                        isListeningLoopActive &&
                        JarvisVoiceStateMachine.canBackgroundServiceListen() &&
                        !voiceEngine.isSpeaking.value
                    ) {
                        val read = recorder.read(frameShorts, 0, frameShorts.size)
                        if (read <= 0) {
                            delay(50L)
                            continue
                        }

                        var sumSq = 0.0
                        var zeroCrossings = 0
                        var prevSample: Short = 0
                        val chunkBuf = ByteBuffer.allocate(read * 2).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until read) {
                            val s = frameShorts[i]
                            chunkBuf.putShort(s)
                            sumSq += s.toDouble() * s.toDouble()
                            if (i > 0 && ((s >= 0 && prevSample < 0) || (s < 0 && prevSample >= 0))) {
                                zeroCrossings++
                            }
                            prevSample = s
                        }
                        val rms = (sqrt(sumSq / read) / 32768.0).toFloat()
                        val zcr = zeroCrossings.toFloat() / read.toFloat()
                        val isRobustSpeech = amplitudeFilter.isRobustSpeechFrame(
                            rawRms = rms,
                            zeroCrossingRate = zcr,
                            isSpeechAlreadyActive = activeSpeechFrames > 0
                        )
                        JarvisWakeEventBus.updateLiveMicAmplitude(amplitudeFilter.getNormalizedVisualAmplitude())

                        if (isRobustSpeech) {
                            if (activeSpeechFrames == 0) {
                                utterancePcmBuffer.reset()
                                utterancePcmBuffer.write(preRollBytes)
                            }
                            activeSpeechFrames++
                            silenceFramesAfterSpeech = 0
                            if (utterancePcmBuffer.size() < sampleRate * 2 * 10) { // max 10s
                                utterancePcmBuffer.write(chunkBuf.array())
                            }
                        } else {
                            // Keep last 100ms as pre-roll
                            val arr = chunkBuf.array()
                            if (arr.size >= preRollBytes.size) {
                                System.arraycopy(arr, 0, preRollBytes, 0, preRollBytes.size)
                            }
                            if (activeSpeechFrames > 0) {
                                silenceFramesAfterSpeech++
                                utterancePcmBuffer.write(arr)
                                // Require >= 300ms of moving-average-verified speech followed by 500ms of silence (or 7s max)
                                if ((activeSpeechFrames >= 3 && silenceFramesAfterSpeech >= 5) || activeSpeechFrames >= 70) {
                                    val capturedPcm = utterancePcmBuffer.toByteArray()
                                    utterancePcmBuffer.reset()
                                    activeSpeechFrames = 0
                                    silenceFramesAfterSpeech = 0
                                    amplitudeFilter.reset()
                                    JarvisWakeEventBus.updateLiveMicAmplitude(0f)
                                    // Stop recorder before processing/speaking to eliminate any possibility of feedback loop
                                    runCatching { recorder.stop() }
                                    processCapturedBackgroundUtterance(capturedPcm, sampleRate)
                                    break
                                } else if (activeSpeechFrames < 3 && silenceFramesAfterSpeech >= 4) {
                                    // Reject transient clicks/coughs shorter than 300ms
                                    utterancePcmBuffer.reset()
                                    activeSpeechFrames = 0
                                    silenceFramesAfterSpeech = 0
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Silent AudioRecord VAD loop error: ${e.message}")
                    delay(1200L)
                } finally {
                    JarvisWakeEventBus.updateLiveMicAmplitude(0f)
                    runCatching {
                        recorder?.stop()
                        recorder?.release()
                    }
                }
            }
        }
    }

    private fun containsFuzzyJarvisWakeWord(lowerTranscript: String): Boolean {
        if (lowerTranscript.contains("jarvis") || lowerTranscript.contains("जार्विस")) return true
        val phoneticVariants = listOf("jarves", "jarviz", "jarviss", "javis", "harvis", "charvis", "jarwis")
        return phoneticVariants.any { lowerTranscript.contains(it) }
    }

    private suspend fun processCapturedBackgroundUtterance(pcmBytes: ByteArray, sampleRate: Int) {
        if (pcmBytes.size < sampleRate / 3) return // At least ~0.18s
        if (!JarvisVoiceStateMachine.canBackgroundServiceListen()) return
        val wavBytes = encodePcm16MonoToWav(pcmBytes, sampleRate)

        // 1. Transcribe and classify via fast Gemini 2.5 Flash
        val resolution = geminiService.processVoiceAudioCommand(
            wavBytes = wavBytes,
            vaultNotes = emptyList(),
            skills = emptyList()
        ).getOrNull() ?: return

        val transcript = resolution.transcript.trim()
        if (transcript.isBlank()) return
        if (!JarvisVoiceStateMachine.shouldProcessRecognizedCommand(transcript)) return
        val lower = transcript.lowercase()
        val hasJarvisWord = containsFuzzyJarvisWakeWord(lower)

        // 2. Owner Voice Biometric Verification (with tolerance for short wake words like "Jarvis")
        if (voiceBiometricManager.isOwnerVoiceOnlyLocked() && voiceBiometricManager.isOwnerVoiceEnrolled()) {
            val verify = voiceBiometricManager.verifySpeaker(wavBytes)
            val allowShortWakeWord = hasJarvisWord && verify.similarityPercent >= 40
            if (!verify.isMatch && !allowShortWakeWord) {
                Log.d(TAG, "Rejected non-owner voice (${verify.reason})")
                updateNotification("Blocked non-owner voice (${verify.similarityPercent}% match · ${verify.estimatedPitchHz}Hz)")
                return
            }
        } else if (!voiceBiometricManager.isOwnerVoiceEnrolled() && hasJarvisWord) {
            // Auto-enroll owner's voice on their first valid "Jarvis" command if not yet enrolled
            voiceBiometricManager.enrollOwnerVoiceFromWav(wavBytes)
        }

        // 3. Check for "Jarvis Stop" / "Ruko" / "Chup"
        if (lower.contains("jarvis stop") || lower.contains("jarvis chup") || lower == "stop" || lower == "ruko") {
            JarvisVoiceStateMachine.interruptAndClearSession(
                reason = "Voice command: '$transcript'",
                blockAutoRestart = true
            )
            systemController.stopAllSystemJobs()
            voiceEngine.stopSpeaking()
            updateNotification("Paused ('Jarvis Stop') · Say 'Jarvis' or tap Resume")
            JarvisWakeEventBus.emitWakeCommand(
                WakeCommandEvent(
                    fullTranscript = transcript,
                    strippedCommand = "stop",
                    isStopCommand = true,
                    isUnlockCommand = false
                )
            )
            return
        }

        // 4. If muted by "Jarvis Stop", wake immediately when user says "Jarvis"
        if (JarvisWakeEventBus.isMutedByStop.value) {
            if (!hasJarvisWord) return
            JarvisWakeEventBus.setMutedByStop(false)
            JarvisVoiceStateMachine.setAutoRestartAllowed(true)
            updateNotification("Silent Background Mic Active")
        }

        val now = System.currentTimeMillis()
        val isRecentWindow = (now - lastCommandTimestampMs) < 300_000L // 5-minute active session window
        if (!hasJarvisWord &&
            !resolution.isAddressedToJarvis &&
            !JarvisWakeEventBus.isAddressedToJarvisOrCommand(transcript, isRecentWindow)
        ) {
            return
        }
        lastCommandTimestampMs = now

        val stripped = transcript
            .replace(Regex("(?i)^(hey|hi|ok|oye|hello|sun|suno|bhai)?\\s*(jarvis|jarves|jarviz|javis|harvis|charvis|जार्विस)[,:\\s-]*"), "")
            .trim()
            .ifBlank { "jarvis" }

        // If user said "Jarvis" / "Hey Jarvis", wake screen & ALWAYS respond both visually and audibly
        if (stripped.equals("jarvis", ignoreCase = true) || stripped.equals("wake", ignoreCase = true)) {
            systemController.wakeScreenAndRequestStandardUnlock()
            lastCommandTimestampMs = System.currentTimeMillis()
            if (JarvisVoiceStateMachine.snapshot.value.isAppInForeground) {
                JarvisWakeEventBus.emitWakeCommand(
                    WakeCommandEvent(
                        fullTranscript = transcript,
                        strippedCommand = "wake",
                        isStopCommand = false,
                        isUnlockCommand = true
                    )
                )
            } else {
                voiceEngine.speakWithAndroidTts("Yes boss, Jarvis system online. Boliye kya karna hai?")
            }
            return
        }

        // 5. Single-Owner Execution Guard:
        if (JarvisVoiceStateMachine.snapshot.value.isAppInForeground) {
            JarvisWakeEventBus.emitWakeCommand(
                WakeCommandEvent(
                    fullTranscript = transcript,
                    strippedCommand = stripped,
                    isStopCommand = false,
                    isUnlockCommand = lower.contains("unlock")
                )
            )
        } else {
            val executedFeedback = executeCrossAppOrHardwareCommand(stripped, resolution.spokenResponse)
            if (!executedFeedback.isNullOrBlank()) {
                voiceEngine.speakWithAndroidTts(executedFeedback)
            }
        }
    }

    /**
     * Executes commands directly from the background service so when the user is inside WhatsApp,
     * Instagram, YouTube, or on the lockscreen, Jarvis performs the action immediately without
     * requiring the Jarvis app window to be open.
     */
    private fun executeCrossAppOrHardwareCommand(command: String, aiSpokenFallback: String): String? {
        val matched = KeywordTriggerRouter.matchKeywordTrigger(command)
        val access = JarvisAccessibilityService.activeInstance

        val lower = command.lowercase()
        val activePkg = access?.rootInActiveWindow?.packageName?.toString()?.lowercase().orEmpty()
        if (access != null && (activePkg.contains("whatsapp") || activePkg.contains("instagram"))) {
            if (lower.contains("isko") && (lower.contains("msg") || lower.contains("message") || lower.contains("bhej") || lower.contains("likh"))) {
                val msgBody = command
                    .replace(Regex("(?i)\\b(isko|ispe|yahan|msg|message|bhej|de|send|kr|karo|likh|type|ki)\\b"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (msgBody.isNotBlank()) {
                    val res = access.typeAndSendInCurrentChat(msgBody, autoSend = true)
                    return res.getOrElse { it.message ?: "Typed message" }
                }
            }
            if (lower.contains("chat khol") || lower.contains("ka chat") || lower.contains("ki chat")) {
                val targetName = KeywordTriggerRouter.extractCleanContactName(command)
                if (targetName.isNotBlank()) {
                    access.openChatInActiveMessagingApp(targetName, messageToSend = "", scope = serviceScope)
                    return "Opening $targetName chat."
                }
            }
        }

        if (matched != null) {
            return when (matched) {
                is KeywordTriggerAction.InstantWakeUp -> {
                    systemController.wakeScreenAndRequestStandardUnlock()
                    "Yes boss, Jarvis system online and listening."
                }
                is KeywordTriggerAction.StopAll -> {
                    systemController.stopAllSystemJobs()
                    voiceEngine.stopSpeaking()
                    "Stopped."
                }
                is KeywordTriggerAction.TakeScreenshot -> {
                    systemController.takeSystemScreenshot().getOrElse { it.message ?: "Screenshot failed" }
                }
                is KeywordTriggerAction.WakeAndUnlockPhone -> {
                    systemController.wakeScreenAndRequestStandardUnlock().getOrElse { "Screen awake." }
                }
                is KeywordTriggerAction.RunSystemDiagnosticReport -> {
                    advancedEngine.buildSpokenSystemReport()
                }
                is KeywordTriggerAction.StartCountdownTimer -> {
                    advancedEngine.startSystemCountdownTimer(matched.seconds, matched.label).getOrElse { "Timer started." }
                }
                is KeywordTriggerAction.StartFocusPomodoro -> {
                    systemController.setRingerModeByVoice("vibrate")
                    advancedEngine.startSystemCountdownTimer(matched.minutes * 60, "JARVIS Focus Pomodoro")
                    "Focus Pomodoro started for ${matched.minutes} minutes. Notifications muted."
                }
                is KeywordTriggerAction.SmartClipboardAction -> {
                    val clip = advancedEngine.readClipboardText()
                    if (clip.isBlank()) "System clipboard is currently empty." else "Clipboard contains: ${clip.take(160)}"
                }
                is KeywordTriggerAction.AdjustBrightness -> {
                    advancedEngine.adjustScreenBrightnessOrOpenSettings(matched.percent).getOrElse { "Brightness updated." }
                }
                is KeywordTriggerAction.TriggerSosEmergency -> {
                    systemController.toggleEmergencySiren(serviceScope)
                    "Emergency SOS protocol activated."
                }
                is KeywordTriggerAction.DirectWhatsAppNumber -> {
                    advancedEngine.openDirectWhatsAppToUnsavedNumber(matched.phoneDigits, matched.messageText)
                        .getOrElse { "Opening WhatsApp chat." }
                }
                is KeywordTriggerAction.OpenAppOrDeepAction -> {
                    systemController.openAppOrExecuteDeepAction(
                        appNameOrRawCommand = matched.appName,
                        subAction = matched.subAction,
                        queryOrTarget = matched.queryOrTarget,
                        messageText = matched.messageText,
                        scope = serviceScope
                    ).getOrElse { it.message ?: "Opened ${matched.appName}" }
                }
                is KeywordTriggerAction.DirectCall -> {
                    systemController.placeCallOrOpenDialer(
                        phoneOrQuery = matched.targetNameOrNumber,
                        speakerphone = true,
                        scope = serviceScope
                    ).getOrElse { it.message ?: "Calling ${matched.targetNameOrNumber}" }
                }
                is KeywordTriggerAction.InAppChatOrSend -> {
                    if (access != null) {
                        if (matched.contactName.isNotBlank()) {
                            access.openChatInActiveMessagingApp(
                                contactName = matched.contactName,
                                messageToSend = matched.messageText,
                                scope = serviceScope
                            )
                            if (matched.messageText.isNotBlank()) {
                                "Opening ${matched.contactName} chat and sending message."
                            } else {
                                "Opening ${matched.contactName} chat."
                            }
                        } else {
                            access.typeAndSendInCurrentChat(matched.messageText, autoSend = true)
                                .getOrElse { it.message ?: "Sent message." }
                        }
                    } else {
                        systemController.openAppOrExecuteDeepAction(
                            appNameOrRawCommand = "whatsapp",
                            subAction = "MESSAGE",
                            queryOrTarget = matched.contactName,
                            messageText = matched.messageText,
                            scope = serviceScope
                        ).getOrElse { "Enable Jarvis Accessibility Service for in-chat typing." }
                    }
                }
                is KeywordTriggerAction.SystemNavigation -> {
                    when (matched.navAction) {
                        "BACK" -> systemController.performAccessibilityBack().getOrElse { it.message }
                        "HOME" -> systemController.performAccessibilityHome().getOrElse { it.message }
                        "LOCK_SCREEN" -> systemController.lockPhoneScreen().getOrElse { it.message }
                        "SCROLL_UP" -> systemController.performAccessibilityScroll(ScrollDirection.UP).getOrElse { it.message }
                        "SCROLL_LEFT" -> systemController.performAccessibilityScroll(ScrollDirection.LEFT).getOrElse { it.message }
                        "SCROLL_RIGHT" -> systemController.performAccessibilityScroll(ScrollDirection.RIGHT).getOrElse { it.message }
                        "CRUISE_SCROLL" -> {
                            val on = systemController.toggleCruiseScroll(serviceScope, ScrollDirection.DOWN)
                            if (on) "Auto scroll started." else "Auto scroll stopped."
                        }
                        else -> systemController.performAccessibilityScroll(ScrollDirection.DOWN).getOrElse { it.message }
                    }
                }
                is KeywordTriggerAction.SetVolumeOrRinger -> {
                    if (matched.volumePercent != null) {
                        systemController.setMediaVolumePercent(matched.volumePercent)
                        "Volume set to ${matched.volumePercent} percent."
                    } else if (matched.ringerMode != null) {
                        systemController.setRingerModeByVoice(matched.ringerMode).getOrElse { "Ringer updated." }
                    } else null
                }
                is KeywordTriggerAction.ToggleTorch -> {
                    systemController.toggleTorch(matched.enable)
                    "Flashlight ${if (matched.enable) "on" else "off"}."
                }
                is KeywordTriggerAction.ToggleSentryMode -> {
                    systemController.toggleSentryMode(serviceScope).getOrNull()
                }
                is KeywordTriggerAction.TriggerWhereAreYouBeacon -> {
                    systemController.triggerWhereAreYouBeacon(serviceScope) { voiceEngine.speakWithAndroidTts(it) }.getOrNull()
                }
                is KeywordTriggerAction.ToggleFloatingOverlay -> {
                    systemController.toggleFloatingOverlay().getOrNull()
                }
                else -> aiSpokenFallback.ifBlank { null }
            }
        }
        return aiSpokenFallback.ifBlank { null }
    }

    private fun encodePcm16MonoToWav(pcmData: ByteArray, sampleRate: Int): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + pcmData.size)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmData.size)

        val wavBytes = ByteArray(44 + pcmData.size)
        System.arraycopy(header.array(), 0, wavBytes, 0, 44)
        System.arraycopy(pcmData, 0, wavBytes, 44, pcmData.size)
        return wavBytes
    }

    private fun startForegroundWithNotification(statusText: String) {
        val notification = buildNotification(statusText)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun updateNotification(statusText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteIntent = Intent(this, JarvisWakeForegroundService::class.java).apply {
            action = if (JarvisWakeEventBus.isMutedByStop.value) ACTION_RESUME_LISTEN else ACTION_MUTE_SLEEP
        }
        val mutePending = PendingIntent.getService(
            this,
            1,
            muteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, JarvisWakeForegroundService::class.java).apply {
            action = ACTION_STOP_WAKE
        }
        val stopPending = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("J.A.R.V.I.S. Silent Voice OS")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(
                android.R.drawable.ic_media_pause,
                if (JarvisWakeEventBus.isMutedByStop.value) "Resume" else "Mute",
                mutePending
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
                stopPending
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "JARVIS Silent Voice Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent AudioRecord background listener (no system beeps)"
                setShowBadge(false)
                setSound(null, null)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }
}
