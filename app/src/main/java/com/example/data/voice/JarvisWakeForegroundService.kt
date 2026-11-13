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
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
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
 * Shared event bus between [JarvisWakeForegroundService] and `JarvisViewModel` so wake-word
 * commands work seamlessly whether the app is in the foreground, background, or lockscreen.
 */
object JarvisWakeEventBus {
    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isMutedByStop = MutableStateFlow(false)
    val isMutedByStop: StateFlow<Boolean> = _isMutedByStop.asStateFlow()

    private val _wakeEvents = MutableSharedFlow<WakeCommandEvent>(extraBufferCapacity = 8)
    val wakeEvents: SharedFlow<WakeCommandEvent> = _wakeEvents.asSharedFlow()

    fun updateServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
    }

    fun setMutedByStop(muted: Boolean) {
        _isMutedByStop.value = muted
    }

    fun emitWakeCommand(event: WakeCommandEvent) {
        _wakeEvents.tryEmit(event)
    }

    /**
     * Evaluates whether a spoken phrase is addressed to Jarvis vs side conversation with someone else.
     */
    fun isAddressedToJarvisOrCommand(rawTranscript: String, isActiveConversationWindow: Boolean = false): Boolean {
        val lower = rawTranscript.trim().lowercase()
        if (lower.isEmpty()) return false

        // Explicit wake words
        if (lower.contains("jarvis") || lower.contains("जार्विस")) return true

        // Immediate stop / confirm / cancel / beacon words
        val directControlWords = setOf(
            "stop", "ruko", "ruk jao", "chup", "cancel", "confirm", "haan", "yes", "bhej de", "send",
            "where are you", "kahan ho"
        )
        if (lower in directControlWords) return true

        if (isActiveConversationWindow) {
            val directActionStarters = listOf(
                "open ", "khol", "kholo", "launch ", "search ", "call ", "message ", "msg ",
                "whatsapp", "instagram", "insta", "facebook", "youtube", "spotify",
                "screenshot", "ss le", "scroll ", "go back", "go home", "flashlight", "torch",
                "volume", "alarm", "wallpaper", "protocol", "create new note", "search vault",
                "unlock", "wifi", "bluetooth", "battery", "siren", "sentry", "where are you"
            )
            if (directActionStarters.any { lower.contains(it) }) return true
        }

        return false
    }
}

/**
 * Always-On Foreground Service (`foregroundServiceType="microphone"`) that listens for the
 * `"Jarvis"` wake phrase even when the app is in the background or the screen is locked.
 *
 * Uses a hybrid architecture:
 * 1. **Continuous SpeechRecognizer Hotword Loop**: Listens for `"Jarvis"` / `"Hey Jarvis"` and
 *    processes natural Hindi/English/Hinglish commands.
 * 2. **Lightweight Custom `AudioRecord` PCM Stream Hotword & Voiceprint Detector**: When
 *    `SpeechRecognizer` is temporarily unavailable or on standby between turns, monitors a
 *    low-power 16kHz `AudioRecord` PCM stream for 2-syllable vocal energy bursts matching the
 *    owner's enrolled voiceprint (`JarvisVoiceBiometricManager`) and immediately triggers recognition.
 */
class JarvisWakeForegroundService : Service() {

    companion object {
        const val ACTION_START_WAKE = "com.example.action.START_WAKE"
        const val ACTION_STOP_WAKE = "com.example.action.STOP_WAKE"
        const val ACTION_MUTE_SLEEP = "com.example.action.MUTE_SLEEP"
        const val ACTION_RESUME_LISTEN = "com.example.action.RESUME_LISTEN"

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
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var audioRecordMonitorJob: Job? = null
    private lateinit var voiceBiometricManager: JarvisVoiceBiometricManager
    private var isListeningLoopActive = false
    private var isSpeechRecognizerWindowActive = false
    private var lastCommandTimestampMs = 0L

    override fun onCreate() {
        super.onCreate()
        voiceBiometricManager = JarvisVoiceBiometricManager(applicationContext)
        createNotificationChannel()
        acquirePartialWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_WAKE -> {
                stopWakeLoop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MUTE_SLEEP -> {
                JarvisWakeEventBus.setMutedByStop(true)
                updateNotification("Muted ('Jarvis Stop') · Say 'Hey Jarvis' to wake")
            }
            ACTION_RESUME_LISTEN -> {
                JarvisWakeEventBus.setMutedByStop(false)
                updateNotification("Listening for 'Jarvis' (Lockscreen & Background active)")
                scheduleNextRecognition(150L)
            }
            else -> {
                startForegroundWithNotification("Listening for 'Jarvis' (Lockscreen & Background active)")
                JarvisWakeEventBus.updateServiceRunning(true)
                startWakeLoop()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopWakeLoop()
        releaseWakeLock()
        serviceScope.cancel()
        JarvisWakeEventBus.updateServiceRunning(false)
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

    private fun wakeScreenAndBringHudForward() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            @Suppress("DEPRECATION")
            val screenLock = pm?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "jarvis:screen_wakeup"
            )
            screenLock?.acquire(10_000L)

            val launchIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            startActivity(launchIntent)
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
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            scheduleNextRecognition(100L)
        } else {
            startCustomAudioRecordHotwordStream()
        }
    }

    private fun stopWakeLoop() {
        isListeningLoopActive = false
        isSpeechRecognizerWindowActive = false
        audioRecordMonitorJob?.cancel()
        audioRecordMonitorJob = null
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        }
    }

    /**
     * Lightweight custom [AudioRecord] PCM hotword stream detector.
     * Continuously samples 16kHz 16-bit mono PCM audio when SpeechRecognizer is unavailable or
     * in fallback mode, detects vocal energy bursts ("Jarvis" 2-syllable envelope), verifies the
     * owner's voiceprint if locked, and wakes the assistant.
     */
    @SuppressLint("MissingPermission")
    private fun startCustomAudioRecordHotwordStream() {
        if (audioRecordMonitorJob?.isActive == true) return
        audioRecordMonitorJob = serviceScope.launch {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            while (isActive && isListeningLoopActive) {
                if (isSpeechRecognizerWindowActive) {
                    delay(500L)
                    continue
                }
                var recorder: AudioRecord? = null
                try {
                    recorder = AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                    if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                        delay(2000L)
                        continue
                    }
                    recorder.startRecording()
                    val frame = ShortArray(1600) // 100ms frame
                    val speechWindowSamples = ArrayList<Short>(16000)
                    var activeFrames = 0

                    while (isActive && isListeningLoopActive && !isSpeechRecognizerWindowActive) {
                        val read = recorder.read(frame, 0, frame.size)
                        if (read > 0) {
                            var sumSq = 0.0
                            for (i in 0 until read) {
                                val s = frame[i].toDouble()
                                sumSq += s * s
                            }
                            val rms = sqrt(sumSq / read) / 32768.0
                            if (rms > 0.045) {
                                activeFrames++
                                for (i in 0 until read) {
                                    if (speechWindowSamples.size < 24000) {
                                        speechWindowSamples.add(frame[i])
                                    }
                                }
                            } else if (activeFrames in 4..18) {
                                // Detected a ~0.4s-1.8s spoken hotword burst followed by silence
                                val capturedShorts = speechWindowSamples.toShortArray()
                                speechWindowSamples.clear()
                                activeFrames = 0

                                val voiceMatch = if (voiceBiometricManager.isOwnerVoiceOnlyLocked() &&
                                    voiceBiometricManager.isOwnerVoiceEnrolled()
                                ) {
                                    val pcmBytes = ByteArray(capturedShorts.size * 2)
                                    var bIdx = 0
                                    for (s in capturedShorts) {
                                        pcmBytes[bIdx++] = (s.toInt() and 0xFF).toByte()
                                        pcmBytes[bIdx++] = ((s.toInt() shr 8) and 0xFF).toByte()
                                    }
                                    voiceBiometricManager.verifySpeaker(pcmBytes).isMatch
                                } else {
                                    true
                                }

                                if (voiceMatch && !JarvisWakeEventBus.isMutedByStop.value) {
                                    mainHandler.post {
                                        wakeScreenAndBringHudForward()
                                        JarvisWakeEventBus.emitWakeCommand(
                                            WakeCommandEvent(
                                                fullTranscript = "Jarvis",
                                                strippedCommand = "wake",
                                                isStopCommand = false,
                                                isUnlockCommand = false
                                            )
                                        )
                                    }
                                    delay(2500L)
                                }
                            } else {
                                activeFrames = 0
                                speechWindowSamples.clear()
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "AudioRecord hotword stream error: ${e.message}")
                    delay(1500L)
                } finally {
                    runCatching {
                        recorder?.stop()
                        recorder?.release()
                    }
                }
            }
        }
    }

    private fun scheduleNextRecognition(delayMs: Long) {
        if (!isListeningLoopActive) return
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (isListeningLoopActive) {
                startSingleRecognitionWindow()
            }
        }, delayMs)
    }

    private fun startSingleRecognitionWindow() {
        runCatching {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).apply {
                    setRecognitionListener(wakeRecognitionListener)
                }
            }
            val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            isSpeechRecognizerWindowActive = true
            speechRecognizer?.startListening(recognizerIntent)
        }.onFailure { e ->
            isSpeechRecognizerWindowActive = false
            Log.w(TAG, "Failed to start wake recognition window: ${e.message}")
            startCustomAudioRecordHotwordStream()
        }
    }

    private val wakeRecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            isSpeechRecognizerWindowActive = true
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            isSpeechRecognizerWindowActive = false
        }

        override fun onError(error: Int) {
            isSpeechRecognizerWindowActive = false
            val backoff = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1500L
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 350L
                else -> 900L
            }
            scheduleNextRecognition(backoff)
        }

        override fun onResults(results: Bundle?) {
            isSpeechRecognizerWindowActive = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val topTranscript = matches.firstOrNull()?.trim().orEmpty()
            if (topTranscript.isNotBlank()) {
                handleRecognizedSpeech(topTranscript)
            }
            scheduleNextRecognition(350L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val partial = matches.firstOrNull()?.trim()?.lowercase().orEmpty()
            if (partial == "jarvis stop" || partial == "stop" || partial == "ruko" || partial == "jarvis chup") {
                handleRecognizedSpeech(partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleRecognizedSpeech(transcript: String) {
        val lower = transcript.trim().lowercase()
        val now = System.currentTimeMillis()

        // 1. Check for "Jarvis stop" / "Jarvis chup" / "Jarvis sleep"
        if (lower.contains("jarvis stop") ||
            lower.contains("jarvis chup") ||
            lower.contains("jarvis sleep") ||
            lower == "stop" ||
            lower == "ruko"
        ) {
            JarvisWakeEventBus.setMutedByStop(true)
            updateNotification("Muted ('Jarvis Stop') · Say 'Hey Jarvis' to wake")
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

        // 2. If currently muted by "Jarvis stop", ONLY respond if the user explicitly says "Jarvis"
        val containsWakeWord = lower.contains("jarvis") || lower.contains("जार्विस")
        if (JarvisWakeEventBus.isMutedByStop.value) {
            if (!containsWakeWord) {
                return
            }
            JarvisWakeEventBus.setMutedByStop(false)
            updateNotification("Listening for 'Jarvis' (Lockscreen & Background active)")
        }

        // 3. Distinguish whether the user is talking to Jarvis vs talking to someone else
        val isRecentTurnWindow = (now - lastCommandTimestampMs) < 18_000L
        if (!JarvisWakeEventBus.isAddressedToJarvisOrCommand(transcript, isRecentTurnWindow)) {
            Log.d(TAG, "Ignored side conversation not addressed to Jarvis: $transcript")
            return
        }

        lastCommandTimestampMs = now

        val stripped = transcript
            .replace(Regex("(?i)^(hey|hi|ok|oye|hello|sun|suno)?\\s*jarvis[,:\\s-]*"), "")
            .trim()
            .ifBlank { "wake" }

        val isUnlock = lower.contains("unlock") || lower.contains("wake up") || lower.contains("screen on")
        wakeScreenAndBringHudForward()

        JarvisWakeEventBus.emitWakeCommand(
            WakeCommandEvent(
                fullTranscript = transcript,
                strippedCommand = stripped,
                isStopCommand = false,
                isUnlockCommand = isUnlock
            )
        )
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
            .setContentTitle("J.A.R.V.I.S. Always-On Voice")
            .setContentText(statusText)
            .setOngoing(true)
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
                "JARVIS Voice Wake Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps JARVIS wake word active in background and on lockscreen"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }
}
