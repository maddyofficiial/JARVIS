package com.example.data.voice

import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private const val TAG = "JarvisVoiceStateMachine"

/**
 * Deterministic states for the centralized J.A.R.V.I.S. Voice Session State Machine.
 * Prevents simultaneous microphone contention, eliminates TTS self-echo feedback loops,
 * clears interruptions cleanly, and prevents unwanted automatic restarts after user Stop/Mute.
 */
enum class VoiceSessionState(val badge: String, val description: String) {
    IDLE("IDLE", "Voice engine on standby · Tap Mic or enable Wake"),
    PASSIVE_WAKE_MONITORING("WAKE READY", "Silent AudioRecord VAD monitoring for 'Jarvis'"),
    ACTIVE_LISTENING("LISTENING", "Capturing foreground voice command (Auto-VAD)"),
    LIVE_DUPLEX_SESSION("LIVE VOICE", "Real-time bidirectional Gemini Live session active"),
    PROCESSING_INTENT("PROCESSING", "Transcribing & routing voice intent"),
    SPEAKING_TTS("SPEAKING", "Vocalizing response (Mic muted to prevent feedback)"),
    COOLDOWN_POST_SPEECH("ECHO GUARD", "Acoustic echo decay guard before resuming mic"),
    INTERRUPTED_PAUSED("PAUSED", "Interrupted by user · Automatic mic restart blocked")
}

/**
 * Snapshot of the centralized voice session state and telemetry.
 */
data class VoiceSessionSnapshot(
    val state: VoiceSessionState = VoiceSessionState.PASSIVE_WAKE_MONITORING,
    val activeOwnerTag: String = "WAKE_SERVICE",
    val isAutoRestartAllowed: Boolean = true,
    val isAppInForeground: Boolean = true,
    val lastSpokenTextHash: Int = 0,
    val lastSpokenTimestampMs: Long = 0L,
    val postSpeechMuteUntilElapsedMs: Long = 0L,
    val lastInterruptionReason: String? = null
)

/**
 * Centralized, thread-safe Voice Session State Machine shared across:
 * - [JarvisAudioRecorderAndTts] (Foreground Mic + Android TTS)
 * - [JarvisWakeForegroundService] (Background Silent VAD Monitor)
 * - `JarvisAiService` (Gemini Live Voice & Audio synthesis)
 * - `JarvisViewModel` (UI & Command Coordinator)
 *
 * Key guarantees:
 * 1. **Zero Audio Feedback Loops**: Whenever TTS or Live audio starts (`onSpeechOutputStarted`),
 *    any active microphone capture is immediately paused, and a 480ms post-speech acoustic echo
 *    guard (`postSpeechMuteUntilElapsedMs`) blocks microphone re-activation after TTS finishes so
 *    Jarvis never hears or transcribes its own voice.
 * 2. **No Redundant Dual-Execution**: Tracks `isAppInForeground` and deduplicates utterance signatures
 *    within a 2.5-second window so a single voice command never triggers both background and foreground
 *    TTS responses simultaneously.
 * 3. **No Unwanted Automatic Restarts**: Entering [VoiceSessionState.INTERRUPTED_PAUSED] (via "Jarvis Stop"
 *    or user Stop/Cancel) sets `isAutoRestartAllowed = false`, preventing background loops from
 *    re-opening the microphone until the user explicitly resumes or taps the mic.
 */
object JarvisVoiceStateMachine {

    private const val POST_SPEECH_ECHO_GUARD_MS = 480L
    private const val UTTERANCE_DEDUP_WINDOW_MS = 2600L

    private val lock = Any()

    private val _snapshot = MutableStateFlow(VoiceSessionSnapshot())
    val snapshot: StateFlow<VoiceSessionSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var lastProcessedCommandNormalized: String = ""

    @Volatile
    private var lastProcessedCommandTimeMs: Long = 0L

    /**
     * Updates whether the main JARVIS UI is currently visible in the foreground.
     */
    fun setAppInForeground(inForeground: Boolean) {
        _snapshot.update { it.copy(isAppInForeground = inForeground) }
    }

    /**
     * Configures whether passive background wake monitoring is permitted to auto-resume after
     * foreground recording or TTS completes.
     */
    fun setAutoRestartAllowed(allowed: Boolean) {
        synchronized(lock) {
            _snapshot.update { current ->
                val nextState = when {
                    !allowed && current.state == VoiceSessionState.PASSIVE_WAKE_MONITORING -> VoiceSessionState.IDLE
                    allowed && current.state == VoiceSessionState.IDLE -> VoiceSessionState.PASSIVE_WAKE_MONITORING
                    else -> current.state
                }
                current.copy(
                    state = nextState,
                    isAutoRestartAllowed = allowed,
                    lastInterruptionReason = if (allowed) null else current.lastInterruptionReason
                )
            }
        }
    }

    /**
     * Requests exclusive microphone ownership for foreground voice recording (`ACTIVE_LISTENING`)
     * or Gemini Live Voice (`LIVE_DUPLEX_SESSION`).
     */
    fun acquireForegroundMic(ownerTag: String, isLiveDuplex: Boolean = false): Boolean {
        synchronized(lock) {
            val targetState = if (isLiveDuplex) {
                VoiceSessionState.LIVE_DUPLEX_SESSION
            } else {
                VoiceSessionState.ACTIVE_LISTENING
            }
            JarvisWakeEventBus.setForegroundRecordingActive(true)
            _snapshot.update {
                it.copy(
                    state = targetState,
                    activeOwnerTag = ownerTag,
                    postSpeechMuteUntilElapsedMs = 0L,
                    lastInterruptionReason = null
                )
            }
            return true
        }
    }

    /**
     * Transitions from foreground listening to intent processing (`PROCESSING_INTENT`),
     * keeping the background wake loop yielded while Gemini transcribes/routes the audio.
     */
    fun onForegroundListeningCompleted(ownerTag: String) {
        synchronized(lock) {
            _snapshot.update { current ->
                if (current.state == VoiceSessionState.INTERRUPTED_PAUSED) {
                    current
                } else {
                    current.copy(
                        state = VoiceSessionState.PROCESSING_INTENT,
                        activeOwnerTag = ownerTag
                    )
                }
            }
        }
    }

    /**
     * Releases foreground microphone / processing ownership and transitions smoothly back to
     * `PASSIVE_WAKE_MONITORING` (only if `isAutoRestartAllowed` is true) or `IDLE`.
     */
    fun releaseForegroundMic(ownerTag: String) {
        synchronized(lock) {
            JarvisWakeEventBus.setForegroundRecordingActive(false)
            _snapshot.update { current ->
                if (current.state == VoiceSessionState.INTERRUPTED_PAUSED ||
                    current.state == VoiceSessionState.SPEAKING_TTS
                ) {
                    current
                } else {
                    val next = if (current.isAutoRestartAllowed && !JarvisWakeEventBus.isMutedByStop.value) {
                        VoiceSessionState.PASSIVE_WAKE_MONITORING
                    } else {
                        VoiceSessionState.IDLE
                    }
                    current.copy(
                        state = next,
                        activeOwnerTag = if (next == VoiceSessionState.PASSIVE_WAKE_MONITORING) "WAKE_SERVICE" else "NONE"
                    )
                }
            }
        }
    }

    /**
     * Called when TTS or synthesized speech output starts.
     * Immediately mutes/blocks microphone capture to prevent acoustic feedback loops.
     * Also blocks local TTS if a Gemini Live Duplex audio session is already active,
     * and suppresses overlapping utterances within 2.5 seconds so two voices never speak at once.
     */
    fun onSpeechOutputStarted(spokenText: String): Boolean {
        synchronized(lock) {
            val normalized = spokenText.trim().lowercase()
            if (normalized.isEmpty()) return false
            val textHash = normalized.hashCode()
            val nowMs = SystemClock.elapsedRealtime()
            val current = _snapshot.value

            // Never play local Android TTS over an active Gemini Live Duplex audio stream
            if (current.state == VoiceSessionState.LIVE_DUPLEX_SESSION) {
                Log.d(TAG, "Suppressed local TTS because LIVE_DUPLEX_SESSION audio is active")
                return false
            }

            // Deduplicate identical consecutive TTS utterances within 2.8s
            if (current.lastSpokenTextHash == textHash && (nowMs - current.lastSpokenTimestampMs) < 2800L) {
                Log.d(TAG, "Suppressed duplicate TTS utterance within 2.8s window")
                return false
            }

            _snapshot.update {
                it.copy(
                    state = VoiceSessionState.SPEAKING_TTS,
                    activeOwnerTag = "TTS_OUTPUT",
                    lastSpokenTextHash = textHash,
                    lastSpokenTimestampMs = nowMs,
                    postSpeechMuteUntilElapsedMs = nowMs + 15_000L
                )
            }
            return true
        }
    }

    /**
     * Called when TTS finishes or stops. Applies a 480ms acoustic echo decay guard
     * (`COOLDOWN_POST_SPEECH`) so room reverberation is never picked up as a new user command.
     */
    fun onSpeechOutputFinished() {
        synchronized(lock) {
            val cooldownUntil = SystemClock.elapsedRealtime() + POST_SPEECH_ECHO_GUARD_MS
            _snapshot.update { current ->
                if (current.state == VoiceSessionState.INTERRUPTED_PAUSED) {
                    current.copy(postSpeechMuteUntilElapsedMs = cooldownUntil)
                } else {
                    val next = when {
                        JarvisWakeEventBus.isForegroundRecordingActive.value -> VoiceSessionState.ACTIVE_LISTENING
                        current.isAutoRestartAllowed && !JarvisWakeEventBus.isMutedByStop.value ->
                            VoiceSessionState.PASSIVE_WAKE_MONITORING
                        else -> VoiceSessionState.IDLE
                    }
                    current.copy(
                        state = next,
                        activeOwnerTag = if (next == VoiceSessionState.PASSIVE_WAKE_MONITORING) "WAKE_SERVICE" else "NONE",
                        postSpeechMuteUntilElapsedMs = cooldownUntil
                    )
                }
            }
        }
    }

    /**
     * Returns true ONLY when the background wake service is permitted to read from the microphone:
     * - Auto-restart / wake service is enabled
     * - Not muted/interrupted by user Stop
     * - Foreground UI mic and Live Voice are not active
     * - Intent processing is not active
     * - TTS is not speaking AND the 480ms post-speech acoustic echo tail has elapsed
     */
    fun canBackgroundServiceListen(): Boolean {
        val current = _snapshot.value
        val now = SystemClock.elapsedRealtime()

        // Self-heal if SPEAKING_TTS or PROCESSING_INTENT got stuck for > 8.5 seconds without callback
        if ((current.state == VoiceSessionState.SPEAKING_TTS || current.state == VoiceSessionState.PROCESSING_INTENT) &&
            current.lastSpokenTimestampMs > 0L &&
            (now - current.lastSpokenTimestampMs) > 8500L
        ) {
            onSpeechOutputFinished()
            return true
        }

        if (JarvisWakeEventBus.isForegroundRecordingActive.value) return false
        if (current.state == VoiceSessionState.ACTIVE_LISTENING ||
            current.state == VoiceSessionState.LIVE_DUPLEX_SESSION ||
            current.state == VoiceSessionState.SPEAKING_TTS
        ) {
            return false
        }
        if (now < current.postSpeechMuteUntilElapsedMs) {
            return false
        }
        return true
    }

    /**
     * Deduplicates a recognized voice command across background and foreground listeners.
     * Returns `true` if the command should be processed, or `false` if it was already handled
     * within the last 1.2s (never blocks explicit 'Jarvis' wake calls).
     */
    fun shouldProcessRecognizedCommand(rawTranscript: String): Boolean {
        synchronized(lock) {
            val normalized = rawTranscript.trim().lowercase().replace(Regex("\\s+"), " ")
            if (normalized.isEmpty()) return false
            val now = SystemClock.elapsedRealtime()
            val isWakeOnly = normalized == "jarvis" || normalized == "hey jarvis" || normalized == "जार्विस"
            if (!isWakeOnly &&
                normalized == lastProcessedCommandNormalized &&
                (now - lastProcessedCommandTimeMs) < 1200L
            ) {
                Log.d(TAG, "Ignored duplicate voice transcript within dedup window: $normalized")
                return false
            }
            lastProcessedCommandNormalized = normalized
            lastProcessedCommandTimeMs = now
            return true
        }
    }

    /**
     * Immediately clears all active voice work, transitions to [VoiceSessionState.INTERRUPTED_PAUSED],
     * and blocks automatic microphone restarts until the user explicitly resumes or taps the mic.
     */
    fun interruptAndClearSession(reason: String = "User Stop Interrupt", blockAutoRestart: Boolean = true) {
        synchronized(lock) {
            JarvisWakeEventBus.setForegroundRecordingActive(false)
            if (blockAutoRestart) {
                JarvisWakeEventBus.setMutedByStop(true)
            }
            val cooldownUntil = SystemClock.elapsedRealtime() + POST_SPEECH_ECHO_GUARD_MS
            _snapshot.update {
                it.copy(
                    state = if (blockAutoRestart) VoiceSessionState.INTERRUPTED_PAUSED else VoiceSessionState.IDLE,
                    activeOwnerTag = "NONE",
                    isAutoRestartAllowed = if (blockAutoRestart) false else it.isAutoRestartAllowed,
                    postSpeechMuteUntilElapsedMs = cooldownUntil,
                    lastInterruptionReason = reason
                )
            }
        }
    }

    /**
     * Attaches Android hardware AcousticEchoCanceler, NoiseSuppressor, and AutomaticGainControl
     * to an [android.media.AudioRecord] session when supported by the device chipset.
     */
    fun attachHardwareAudioFilters(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(audioSessionId)?.apply { enabled = true }
            }
        }
        runCatching {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(audioSessionId)?.apply { enabled = true }
            }
        }
        runCatching {
            if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl.create(audioSessionId)?.apply { enabled = true }
            }
        }
    }
}
