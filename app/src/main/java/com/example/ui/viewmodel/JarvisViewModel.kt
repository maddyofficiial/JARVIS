package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.GeminiService
import com.example.data.ai.JarvisAiService
import com.example.data.ai.VaultIntelligenceBrief
import com.example.data.local.CachedVoiceCommandEntity
import com.example.data.local.TaskExecutionHistoryEntity
import com.example.data.model.ChatMessage
import com.example.data.model.JarvisEngineMode
import com.example.data.model.Skill
import com.example.data.model.VaultNote
import com.example.data.repository.JarvisVaultRepository
import com.example.data.system.ActionRiskLevel
import com.example.data.system.BatteryHealthUsageSnapshot
import com.example.data.system.BiometricSecurityState
import com.example.data.system.JarvisAccessibilityService
import com.example.data.system.JarvisAdvancedCapabilitiesEngine
import com.example.data.system.JarvisBatteryHealthService
import com.example.data.system.JarvisBatteryMonitorBus
import com.example.data.system.JarvisBiometricAuthManager
import com.example.data.system.JarvisDeepDiagnosticReport
import com.example.data.system.JarvisSystemController
import com.example.data.system.PendingActionConfirmation
import com.example.data.system.PrivacyMode
import com.example.data.system.ScrollDirection
import com.example.data.system.SystemHardwareTelemetry
import com.example.data.system.WallpaperTarget
import com.example.data.voice.JarvisAudioRecorderAndTts
import com.example.data.voice.JarvisWakeEventBus
import com.example.data.voice.JarvisWakeForegroundService
import com.example.data.voice.KeywordTriggerAction
import com.example.data.voice.KeywordTriggerRouter
import com.example.data.voice.VoiceCalibrationProfileSummary
import com.example.ui.components.VisualEffectsMode
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private const val TAG = "JarvisViewModel"

sealed interface DataState<out T> {
    data object Loading : DataState<Nothing>
    data class Success<T>(val data: T) : DataState<T>
    data class Error(val message: String) : DataState<Nothing>
}

data class LiveTranscriptItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val speaker: String,
    val text: String
)

enum class VaultSortOrder(val label: String) {
    MOST_RECENT("Most Recent"),
    ALPHABETICAL("Alphabetical"),
    CATEGORY("Category")
}

data class JarvisUiState(
    val engineMode: JarvisEngineMode = JarvisEngineMode.STANDARD,
    val activeModelUsedLabel: String = "gemini-3.8-flash",
    val enableSearchGrounding: Boolean = false,
    val enableMapsGrounding: Boolean = false,
    val isGenerating: Boolean = false,
    val streamingText: String = "",
    val streamingThoughts: String = "",
    val streamingGrounding: List<String> = emptyList(),
    val activeSkillBanner: String? = null,
    val isSpeakingTts: Boolean = false,
    val speakingNoteId: String? = null,
    val ttsStatusMessage: String? = null,
    val isRecordingAudio: Boolean = false,
    val recordingAudioLevel: Float = 0f,
    val isProcessingVoiceCommand: Boolean = false,
    val isBuildingSkill: Boolean = false,
    val isCompilingInterview: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    val canUndoDelete: Boolean = false,
    // Always-On Wake Word ("Jarvis"), 30s Voice Calibration & BiometricPrompt Security state
    val isAlwaysOnWakeEnabled: Boolean = false,
    val isWakeSleeping: Boolean = false,
    val isOwnerVoiceEnrolled: Boolean = false,
    val isOwnerVoiceOnlyLocked: Boolean = false,
    val isEnrollingOwnerVoice: Boolean = false,
    val lastSpeakerMatchPercent: Int? = null,
    val voiceStrictnessPercent: Int = 80,
    val enrolledPitchHz: Int = 0,
    val calibrationSummary: VoiceCalibrationProfileSummary = VoiceCalibrationProfileSummary(),
    val showVoiceCalibrationDialog: Boolean = false,
    val isCalibrating30SecVoice: Boolean = false,
    val calibrationElapsedSeconds: Int = 0,
    val calibrationRemainingSeconds: Int = 30,
    val biometricSecurityState: BiometricSecurityState = BiometricSecurityState(),
    // Vault Dashboard search, sort & GeminiService state
    val vaultSearchQuery: String = "",
    val vaultSortOrder: VaultSortOrder = VaultSortOrder.MOST_RECENT,
    val vaultBrief: VaultIntelligenceBrief? = null,
    val isGeneratingVaultBrief: Boolean = false,
    val enhancingNoteId: String? = null,
    val vaultTaskResult: String? = null,
    val isRunningVaultTask: Boolean = false,
    val requestOpenNewNoteDialog: Boolean = false,
    val lastKeywordTriggerLabel: String? = null,
    // System, Privacy, Confirmation Gate, 3D Visuals, Deep Telemetry, Battery Health & Wallpaper Studio state
    val visualEffectsMode: VisualEffectsMode = VisualEffectsMode.HIGH,
    val hardwareTelemetry: SystemHardwareTelemetry = SystemHardwareTelemetry(),
    val deepDiagnostics: JarvisDeepDiagnosticReport = JarvisDeepDiagnosticReport(),
    val batteryHealthSnapshot: BatteryHealthUsageSnapshot = BatteryHealthUsageSnapshot(),
    val privacyMode: PrivacyMode = PrivacyMode.PRIVATE,
    val pendingConfirmation: PendingActionConfirmation? = null,
    val isApplyingWallpaper: Boolean = false,
    val lastWallpaperSummary: String? = null,
    // Live Voice session state
    val isLiveConnected: Boolean = false,
    val isLiveConnecting: Boolean = false,
    val isLiveMicActive: Boolean = false,
    val liveTranscripts: List<LiveTranscriptItem> = emptyList(),
    val liveStatusText: String = "Standby"
)

class JarvisViewModel(
    private val repository: JarvisVaultRepository,
    private val aiService: JarvisAiService,
    private val currentUserId: String,
    private val geminiService: GeminiService = GeminiService(),
    private val systemController: JarvisSystemController? = null,
    private val voiceEngine: JarvisAudioRecorderAndTts? = null,
    private val appContext: Context? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    val cachedVoiceCommandsState: StateFlow<List<CachedVoiceCommandEntity>> = repository
        .observeTopCachedVoiceCommands(limit = 14)
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val recentTaskHistoryState: StateFlow<List<TaskExecutionHistoryEntity>> = repository
        .observeRecentTaskHistory(userId = currentUserId, limit = 20)
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val vaultNotesState: StateFlow<DataState<List<VaultNote>>> = repository.observeVaultNotes(currentUserId)
        .map<List<VaultNote>, DataState<List<VaultNote>>> { DataState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing vault notes", rootError)
            emit(DataState.Error(rootError.message ?: "Failed to load Vault"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DataState.Loading
        )

    val skillsState: StateFlow<DataState<List<Skill>>> = repository.observeSkills(currentUserId)
        .map<List<Skill>, DataState<List<Skill>>> { DataState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing skills", rootError)
            emit(DataState.Error(rootError.message ?: "Failed to load Skills"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DataState.Loading
        )

    val chatMessagesState: StateFlow<DataState<List<ChatMessage>>> = repository.observeChatMessages(currentUserId)
        .map<List<ChatMessage>, DataState<List<ChatMessage>>> { DataState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing chat messages", rootError)
            emit(DataState.Error(rootError.message ?: "Failed to load messages"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DataState.Loading
        )

    @OptIn(PublicPreviewAPI::class)
    private var activeLiveSession: LiveSession? = null
    private var liveReceiveJob: Job? = null
    private var activeGenerationJob: Job? = null

    private var lastDeletedNote: VaultNote? = null
    private var lastDeletedSkill: Skill? = null

    val interviewQuestions = listOf(
        "1. Business Name & One-Line Core Summary",
        "2. Main Offers, Packages & Pricing",
        "3. Deliverables & Turnaround Times",
        "4. Ideal Customer Profile (Industry, Role, Stage)",
        "5. Top Customer Pain Points Solved",
        "6. Core Competitive Advantage",
        "7. Brand Voice & Communication Style",
        "8. Words or Phrases to Avoid",
        "9. 90-Day Revenue & Growth Target",
        "10. Weekly Key Performance Metrics"
    )

    private val advancedEngine: JarvisAdvancedCapabilitiesEngine? =
        appContext?.let { JarvisAdvancedCapabilitiesEngine(it) }
    private val biometricAuthManager: JarvisBiometricAuthManager? =
        appContext?.let { JarvisBiometricAuthManager(it) }

    init {
        refreshHardwareTelemetry()
        syncVoiceBiometricState()
        biometricAuthManager?.let { manager ->
            viewModelScope.launch {
                manager.securityState.collect { secState ->
                    _uiState.update { it.copy(biometricSecurityState = secState) }
                }
            }
        }
        // Start Battery Health & Usage Service + Always-On "Jarvis" Wake Service
        appContext?.let { ctx ->
            JarvisBatteryHealthService.startService(ctx)
            JarvisBatteryMonitorBus.updateSnapshot(
                JarvisBatteryHealthService.inspectBatteryHealthAndUsage(ctx)
            )
            val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                ctx,
                android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (hasMic && !JarvisWakeEventBus.isServiceRunning.value) {
                com.example.data.voice.JarvisVoiceStateMachine.setAutoRestartAllowed(true)
                JarvisWakeEventBus.setMutedByStop(false)
                JarvisWakeForegroundService.startService(ctx)
            }
        }
        viewModelScope.launch {
            JarvisBatteryMonitorBus.snapshot.collect { snap ->
                _uiState.update { it.copy(batteryHealthSnapshot = snap) }
            }
        }
        viewModelScope.launch {
            JarvisBatteryMonitorBus.lowBatteryAdvisoryEvent.collect { advisory ->
                if (!advisory.isNullOrBlank()) {
                    JarvisBatteryMonitorBus.consumeLowBatteryAdvisory()
                    _uiState.update { it.copy(statusBanner = advisory) }
                    speakMessageWithTts(advisory)
                }
            }
        }
        viewModelScope.launch {
            repository.seedCriticalCachedVoiceCommandsIfEmpty()
            repository.ensureStarterFoundationSeeded()
                .onFailure { e ->
                    Log.w(TAG, "Failed to seed starter vault foundation", e)
                }
        }
        if (voiceEngine != null) {
            viewModelScope.launch {
                voiceEngine.audioLevel.collect { level ->
                    val wakeAmp = JarvisWakeEventBus.liveMicAmplitude.value
                    _uiState.update { it.copy(recordingAudioLevel = maxOf(level, wakeAmp)) }
                }
            }
            viewModelScope.launch {
                voiceEngine.isRecording.collect { recording ->
                    _uiState.update { it.copy(isRecordingAudio = recording) }
                }
            }
        }
        viewModelScope.launch {
            JarvisWakeEventBus.liveMicAmplitude.collect { wakeAmp ->
                val fgAmp = voiceEngine?.audioLevel?.value ?: 0f
                _uiState.update { it.copy(recordingAudioLevel = maxOf(fgAmp, wakeAmp)) }
            }
        }
        viewModelScope.launch {
            JarvisWakeEventBus.isServiceRunning.collect { running ->
                _uiState.update { it.copy(isAlwaysOnWakeEnabled = running) }
            }
        }
        viewModelScope.launch {
            JarvisWakeEventBus.isMutedByStop.collect { muted ->
                _uiState.update { it.copy(isWakeSleeping = muted) }
            }
        }
        viewModelScope.launch {
            JarvisWakeEventBus.wakeEvents.collect { event ->
                syncVoiceBiometricState()
                if (event.isStopCommand) {
                    stopAllActiveWork()
                    _uiState.update {
                        it.copy(
                            isWakeSleeping = true,
                            statusBanner = "Jarvis Paused ('Jarvis Stop') · Auto-restart blocked"
                        )
                    }
                } else if (event.isUnlockCommand || event.strippedCommand.equals("wake", ignoreCase = true)) {
                    val res = systemController?.wakeScreenAndRequestStandardUnlock()?.getOrNull()
                        ?: "J.A.R.V.I.S. awake and listening."
                    _uiState.update {
                        it.copy(
                            isWakeSleeping = false,
                            statusBanner = res
                        )
                    }
                    speakMessageWithTts("Yes boss, system online and ready.")
                } else {
                    _uiState.update { it.copy(isWakeSleeping = false) }
                    sendPromptOrSkill(event.strippedCommand)
                }
            }
        }
    }

    private fun syncVoiceBiometricState() {
        val bio = voiceEngine?.voiceBiometricManager ?: return
        _uiState.update {
            it.copy(
                isOwnerVoiceEnrolled = bio.isOwnerVoiceEnrolled(),
                isOwnerVoiceOnlyLocked = bio.isOwnerVoiceOnlyLocked(),
                voiceStrictnessPercent = bio.getStrictnessThresholdPercent(),
                enrolledPitchHz = bio.getEnrolledPitchHz(),
                calibrationSummary = bio.getCalibrationSummary()
            )
        }
    }

    // --- ANDROID BIOMETRICPROMPT AUTHENTICATION & 30-SECOND VOICE CALIBRATION UTILITY ---

    fun openVoiceCalibrationUtility() {
        syncVoiceBiometricState()
        _uiState.update {
            it.copy(
                showVoiceCalibrationDialog = true,
                calibrationElapsedSeconds = 0,
                calibrationRemainingSeconds = 30,
                errorBanner = null
            )
        }
    }

    fun closeVoiceCalibrationUtility() {
        if (_uiState.value.isCalibrating30SecVoice) {
            cancelThirtySecondVoiceCalibration()
        }
        _uiState.update { it.copy(showVoiceCalibrationDialog = false) }
    }

    fun authenticateWithBiometricPrompt(
        activityContext: Context,
        onVerified: (() -> Unit)? = null
    ) {
        val manager = biometricAuthManager
        if (manager == null) {
            onVerified?.invoke()
            return
        }
        manager.authenticatePrimaryUser(
            activityContext = activityContext,
            title = "J.A.R.V.I.S. Biometric Security Shield",
            subtitle = "Primary Owner Identity Verification",
            description = "Verify your identity via BiometricPrompt to unlock the Vault and calibrate your 30-second voice profile."
        ) { success, message ->
            _uiState.update {
                it.copy(
                    statusBanner = if (success) message else null,
                    errorBanner = if (!success) message else null
                )
            }
            if (success) {
                speakMessageWithTts("Biometric identity verified.")
                onVerified?.invoke()
            }
        }
    }

    fun toggleVaultBiometricGate(
        activityContext: Context,
        enable: Boolean = !_uiState.value.biometricSecurityState.isVaultBiometricGateEnabled
    ) {
        val manager = biometricAuthManager ?: return
        if (enable) {
            manager.authenticatePrimaryUser(
                activityContext = activityContext,
                title = "Arm J.A.R.V.I.S. Biometric Vault Lock",
                subtitle = "Confirm primary owner identity",
                description = "Authenticate with Fingerprint, Face, or PIN to enable BiometricPrompt protection."
            ) { success, msg ->
                if (success) {
                    manager.setVaultBiometricGateEnabled(true)
                    _uiState.update { it.copy(statusBanner = "BiometricPrompt Vault Lock ARMED") }
                    speakMessageWithTts("Biometric Vault Lock armed.")
                } else {
                    _uiState.update { it.copy(errorBanner = msg) }
                }
            }
        } else {
            manager.setVaultBiometricGateEnabled(false)
            _uiState.update { it.copy(statusBanner = "Biometric Vault Lock disabled") }
        }
    }

    fun lockBiometricSessionNow() {
        biometricAuthManager?.lockSessionNow()
        _uiState.update { it.copy(statusBanner = "Vault locked — BiometricPrompt required") }
    }

    fun startThirtySecondVoiceCalibration() {
        val engine = voiceEngine ?: return
        _uiState.update {
            it.copy(
                showVoiceCalibrationDialog = true,
                isCalibrating30SecVoice = true,
                calibrationElapsedSeconds = 0,
                calibrationRemainingSeconds = 30,
                statusBanner = "30-Second Voice Calibration active — read the displayed phrases aloud",
                errorBanner = null
            )
        }
        engine.startThirtySecondVoiceCalibration(
            scope = viewModelScope,
            durationSeconds = 30,
            onProgressTick = { elapsed, remaining, _ ->
                _uiState.update {
                    it.copy(
                        calibrationElapsedSeconds = elapsed,
                        calibrationRemainingSeconds = remaining
                    )
                }
            },
            onCalibrationFinished = {
                finishAndSaveThirtySecondVoiceCalibration()
            }
        ).onFailure { err ->
            _uiState.update {
                it.copy(
                    isCalibrating30SecVoice = false,
                    errorBanner = err.localizedMessage ?: "Microphone permission required for 30s Voice Calibration"
                )
            }
        }
    }

    fun finishAndSaveThirtySecondVoiceCalibration() {
        val engine = voiceEngine ?: return
        if (!_uiState.value.isCalibrating30SecVoice && !_uiState.value.isRecordingAudio) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCalibrating30SecVoice = false,
                    isRecordingAudio = false,
                    isProcessingVoiceCommand = true,
                    statusBanner = "Synthesizing 24D MFCC + Formant Speaker Verification Profile…"
                )
            }
            val wavResult = engine.stopRecordingAndBuildWav()
            com.example.data.voice.JarvisVoiceStateMachine.releaseForegroundMic("VOICE_CALIBRATION_30S")

            wavResult.onSuccess { wavBytes ->
                engine.voiceBiometricManager.calibrateFromThirtySecondSample(wavBytes)
                    .onSuccess { summary ->
                        syncVoiceBiometricState()
                        val msg = "30s Voice Calibration Locked: Pitch ${summary.enrolledPitchHz}Hz (${summary.pitchMinHz}–${summary.pitchMaxHz}Hz) · ${summary.analyzedWindowsCount} acoustic windows"
                        _uiState.update {
                            it.copy(
                                isProcessingVoiceCommand = false,
                                lastSpeakerMatchPercent = 100,
                                enrolledPitchHz = summary.enrolledPitchHz,
                                calibrationSummary = summary,
                                statusBanner = msg,
                                errorBanner = null
                            )
                        }
                        speakMessageWithTts("Thirty second voice calibration complete. Speaker verification profile locked at ${summary.enrolledPitchHz} Hertz.")
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isProcessingVoiceCommand = false,
                                errorBanner = err.localizedMessage ?: "Voice calibration failed — speak clearly into the mic"
                            )
                        }
                    }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isProcessingVoiceCommand = false,
                        errorBanner = err.localizedMessage ?: "Failed to build calibration audio"
                    )
                }
            }
        }
    }

    fun cancelThirtySecondVoiceCalibration() {
        voiceEngine?.cancelRecording()
        com.example.data.voice.JarvisVoiceStateMachine.releaseForegroundMic("VOICE_CALIBRATION_30S")
        _uiState.update {
            it.copy(
                isCalibrating30SecVoice = false,
                isRecordingAudio = false,
                calibrationElapsedSeconds = 0,
                calibrationRemainingSeconds = 30,
                statusBanner = "30-second Voice Calibration cancelled"
            )
        }
    }

    fun toggleAlwaysOnWakeService(enable: Boolean = !_uiState.value.isAlwaysOnWakeEnabled) {
        val ctx = appContext ?: return
        if (enable) {
            com.example.data.voice.JarvisVoiceStateMachine.setAutoRestartAllowed(true)
            JarvisWakeEventBus.setMutedByStop(false)
            JarvisWakeForegroundService.startService(ctx)
            _uiState.update {
                it.copy(
                    isAlwaysOnWakeEnabled = true,
                    isWakeSleeping = false,
                    statusBanner = "Always-On 'Jarvis' Wake active (Silent AudioRecord VAD)"
                )
            }
            speakMessageWithTts("Always on wake word Jarvis activated.")
        } else {
            com.example.data.voice.JarvisVoiceStateMachine.interruptAndClearSession(
                reason = "Wake service disabled by user",
                blockAutoRestart = true
            )
            JarvisWakeForegroundService.stopService(ctx)
            _uiState.update {
                it.copy(
                    isAlwaysOnWakeEnabled = false,
                    statusBanner = "Always-On Wake disabled (Auto-restart blocked)"
                )
            }
        }
    }

    fun startOwnerVoiceEnrollment() {
        openVoiceCalibrationUtility()
    }

    fun toggleOwnerVoiceLock(enable: Boolean = !_uiState.value.isOwnerVoiceOnlyLocked) {
        val bio = voiceEngine?.voiceBiometricManager ?: return
        if (!bio.isOwnerVoiceEnrolled()) {
            openVoiceCalibrationUtility()
            return
        }
        bio.setOwnerVoiceOnlyLocked(enable)
        syncVoiceBiometricState()
        val msg = if (enable) "Speaker Lock ON: Responding only to your voice" else "Speaker Lock OFF"
        _uiState.update { it.copy(statusBanner = msg) }
        speakMessageWithTts(msg)
    }

    fun cycleVoiceStrictness() {
        val bio = voiceEngine?.voiceBiometricManager ?: return
        val current = bio.getStrictnessThresholdPercent()
        val next = when {
            current < 82 -> 85
            current < 88 -> 90
            else -> 78
        }
        bio.setStrictnessThresholdPercent(next)
        syncVoiceBiometricState()
        val msg = "Speaker Biometric Strictness set to $next% match threshold"
        _uiState.update { it.copy(statusBanner = msg) }
        speakMessageWithTts("Voice security threshold set to $next percent.")
    }

    fun refreshHardwareTelemetry() {
        val controller = systemController ?: return
        val diag = advancedEngine?.collectDeepDiagnostics() ?: _uiState.value.deepDiagnostics
        val batterySnap = appContext?.let { ctx ->
            val snap = JarvisBatteryHealthService.inspectBatteryHealthAndUsage(ctx)
            JarvisBatteryMonitorBus.updateSnapshot(snap)
            snap
        } ?: _uiState.value.batteryHealthSnapshot

        _uiState.update {
            it.copy(
                hardwareTelemetry = controller.readTelemetry(),
                deepDiagnostics = diag,
                batteryHealthSnapshot = batterySnap
            )
        }
        syncVoiceBiometricState()
        // Ensure Always-On "Jarvis" Wake Service is active if mic permission was just granted
        appContext?.let { ctx ->
            val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                ctx,
                android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (hasMic && !JarvisWakeEventBus.isServiceRunning.value && !_uiState.value.isWakeSleeping) {
                com.example.data.voice.JarvisVoiceStateMachine.setAutoRestartAllowed(true)
                JarvisWakeForegroundService.startService(ctx)
            }
        }
    }

    private fun logVoiceCommandToRoomCache(
        spokenOrTypedCommand: String,
        actionCategory: String,
        resultSummary: String,
        executionStatus: String = "SUCCESS",
        canonicalCommand: String = spokenOrTypedCommand,
        executedOffline: Boolean = !(systemController?.isNetworkOnline() ?: true),
        latencyMs: Long = 14L,
        isPinnedCritical: Boolean = false
    ) {
        val batteryPct = _uiState.value.batteryHealthSnapshot.levelPercent
        viewModelScope.launch {
            repository.recordVoiceCommandAndTaskHistory(
                userId = currentUserId,
                spokenOrTypedCommand = spokenOrTypedCommand,
                actionCategory = actionCategory,
                executionStatus = executionStatus,
                resultSummary = resultSummary,
                canonicalCommand = canonicalCommand,
                executedOffline = executedOffline,
                latencyMs = latencyMs,
                batteryLevelAtRun = batteryPct,
                isPinnedCritical = isPinnedCritical
            )
        }
    }

    fun executeCachedCommandFromRoom(cached: CachedVoiceCommandEntity) {
        val startMs = System.currentTimeMillis()
        val isOnline = systemController?.isNetworkOnline() ?: true
        val triggered = executeKeywordTrigger(cached.canonicalCommand)
        if (!triggered) {
            if (!isOnline && cached.cachedSpokenResponse.isNotBlank()) {
                val msg = "[Room Offline Recall · ${cached.displayPhrase}] ${cached.cachedSpokenResponse}"
                _uiState.update {
                    it.copy(
                        lastKeywordTriggerLabel = "Room Cache: ${cached.displayPhrase}",
                        statusBanner = msg,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = cached.displayPhrase,
                    actionCategory = cached.actionCategory,
                    resultSummary = cached.cachedSpokenResponse,
                    executionStatus = "CACHED_OFFLINE",
                    canonicalCommand = cached.canonicalCommand,
                    executedOffline = true,
                    latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(2L),
                    isPinnedCritical = cached.isPinnedCritical
                )
                speakMessageWithTts(cached.cachedSpokenResponse)
            } else {
                sendPromptOrSkill(cached.canonicalCommand)
            }
        }
    }

    fun clearLocalTaskHistory() {
        viewModelScope.launch {
            repository.clearLocalTaskHistory(currentUserId)
            _uiState.update {
                it.copy(statusBanner = "Cleared local Room task execution history")
            }
        }
    }

    /**
     * AI Intent & System Handler: Reports device battery health, current draw (mA), voltage, temperature,
     * and estimated remaining runtime, or activates J.A.R.V.I.S. Power-Saving Mode when battery is low.
     */
    fun reportBatteryPowerStatusWithAi(enablePowerSaver: Boolean = false) {
        val startMs = System.currentTimeMillis()
        refreshHardwareTelemetry()
        if (enablePowerSaver) {
            toggleJarvisPowerSavingMode(enable = true)
            return
        }

        val snap = _uiState.value.batteryHealthSnapshot
        val isOnline = systemController?.isNetworkOnline() ?: true

        viewModelScope.launch {
            val aiAdvisory = if (isOnline) {
                geminiService.generateAiBatteryPowerAdvisory(snap).getOrElse {
                    JarvisBatteryHealthService.buildSpokenPowerStatusReport(snap)
                }
            } else {
                JarvisBatteryHealthService.buildSpokenPowerStatusReport(snap)
            }

            val suggestionsBlock = snap.powerSavingSuggestions.joinToString("\n") { "  • $it" }
            val markdownCard = buildString {
                appendLine("🔋 **J.A.R.V.I.S. BATTERY HEALTH & POWER TELEMETRY**")
                appendLine("• **Charge & Status**: ${snap.levelPercent}% (${snap.statusLabel} · ${snap.powerSourceLabel})")
                appendLine("• **Battery Health**: ${snap.healthConditionLabel} (${snap.technology} · ~${snap.chargeCounterMah} mAh remaining)")
                appendLine("• **Current & Drain Rate**: ${snap.currentNowMilliamps} mA (Avg ${snap.averageCurrentMilliamps} mA · ~${snap.estimatedDrainPercentPerHour}%/hr · ${snap.formattedRemainingTime})")
                appendLine("• **Thermal & Voltage**: ${snap.temperatureCelsius}°C · ${snap.voltageMillivolts} mV")
                appendLine("• **Power-Saving Mode**: ${if (snap.isJarvisPowerSaverActive || snap.isSystemBatterySaverOn) "ACTIVE (30fps HUD + Optimized Brightness)" else "STANDBY"}")
                appendLine("• **AI Power Recommendations**:")
                appendLine(suggestionsBlock)
                appendLine()
                append(aiAdvisory)
            }

            repository.addChatMessage(
                role = "model",
                content = markdownCard,
                modelUsed = if (isOnline) "BATTERY_AI" else "OFFLINE_BATTERY"
            )

            logVoiceCommandToRoomCache(
                spokenOrTypedCommand = "Jarvis battery status",
                actionCategory = "BATTERY_POWER",
                resultSummary = aiAdvisory,
                executionStatus = if (isOnline) "SUCCESS" else "CACHED_OFFLINE",
                canonicalCommand = "battery status",
                executedOffline = !isOnline,
                latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(5L),
                isPinnedCritical = true
            )

            _uiState.update {
                it.copy(
                    lastKeywordTriggerLabel = "Battery AI: ${snap.levelPercent}% (${snap.healthConditionLabel})",
                    statusBanner = aiAdvisory,
                    canUndoDelete = false
                )
            }
            speakMessageWithTts(aiAdvisory)
        }
    }

    /**
     * Toggles J.A.R.V.I.S. Power-Saving Mode: throttles 3D HUD animations to 30fps (`VisualEffectsMode.BATTERY_SAVER`),
     * dims screen brightness to 25%, disables Torch/Siren drains, and updates [JarvisBatteryHealthService].
     */
    fun toggleJarvisPowerSavingMode(enable: Boolean = !_uiState.value.batteryHealthSnapshot.isJarvisPowerSaverActive) {
        val startMs = System.currentTimeMillis()
        JarvisBatteryHealthService.setJarvisPowerSaverActive(enable, appContext)
        if (enable) {
            systemController?.toggleTorch(false)
            systemController?.setRingerModeByVoice("VIBRATE")
            advancedEngine?.adjustScreenBrightnessOrOpenSettings(25)
            setVisualEffectsMode(VisualEffectsMode.BATTERY_SAVER)
        } else {
            setVisualEffectsMode(VisualEffectsMode.HIGH)
        }
        refreshHardwareTelemetry()
        val snap = _uiState.value.batteryHealthSnapshot
        val spoken = if (enable) {
            "Power-Saving Mode activated at ${snap.levelPercent} percent battery. 3D HUD throttled to 30 frames per second, brightness dimmed to 25 percent, and background drains disabled."
        } else {
            "Power-Saving Mode disengaged. Full 60 frames per second 3D HUD rendering restored."
        }
        logVoiceCommandToRoomCache(
            spokenOrTypedCommand = if (enable) "Activate power saving mode" else "Disable power saving mode",
            actionCategory = "BATTERY_POWER",
            resultSummary = spoken,
            executionStatus = "SUCCESS",
            canonicalCommand = if (enable) "activate power saving mode" else "disable power saving mode",
            latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(4L),
            isPinnedCritical = true
        )
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = if (enable) "Power Saver: ON" else "Power Saver: OFF",
                statusBanner = spoken,
                canUndoDelete = false
            )
        }
        speakMessageWithTts(spoken)
    }

    fun openSystemBatterySaverSettings() {
        val ctx = appContext ?: return
        val opened = JarvisBatteryHealthService.openSystemBatterySaverSettings(ctx)
        _uiState.update {
            it.copy(
                statusBanner = if (opened) "Opened Android System Battery Saver Settings" else "Battery Saver settings unavailable"
            )
        }
    }

    /**
     * Proactively closes high-drain background apps via [JarvisBatteryHealthService.closeHighDrainBackgroundApps]
     * (`ActivityManager.killBackgroundProcesses`) to extend session longevity, updates the Recharts telemetry
     * snapshot, caches the command in Room, and vocalizes the longevity gain.
     */
    fun optimizePowerAndCloseHighDrainApps(targetPackageOrAppName: String? = null) {
        val startMs = System.currentTimeMillis()
        val ctx = appContext ?: return
        val spokenSummary = JarvisBatteryHealthService.closeHighDrainBackgroundApps(ctx, targetPackageOrAppName)
        refreshHardwareTelemetry()
        val snap = _uiState.value.batteryHealthSnapshot

        viewModelScope.launch {
            repository.addChatMessage(
                role = "model",
                content = "⚡ **POWER OPTIMIZATION & BACKGROUND APP KILLER**\n• $spokenSummary\n• **Current Battery**: ${snap.levelPercent}% (${snap.currentNowMilliamps}mA · ~${snap.estimatedDrainPercentPerHour}%/hr · ${snap.formattedRemainingTime})",
                modelUsed = "POWER_OPTIMIZER"
            )
        }

        logVoiceCommandToRoomCache(
            spokenOrTypedCommand = if (targetPackageOrAppName.isNullOrBlank()) "Optimize battery and close background apps" else "Close background app $targetPackageOrAppName",
            actionCategory = "POWER_OPTIMIZER",
            resultSummary = spokenSummary,
            executionStatus = "SUCCESS",
            canonicalCommand = "optimize battery",
            latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(4L),
            isPinnedCritical = true
        )

        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "Power Optimizer: Background Apps Closed",
                statusBanner = spokenSummary,
                canUndoDelete = false
            )
        }
        speakMessageWithTts(spokenSummary)
    }

    fun cyclePrivacyMode() {
        val next = when (_uiState.value.privacyMode) {
            PrivacyMode.PRIVATE -> PrivacyMode.HEADPHONES_ONLY
            PrivacyMode.HEADPHONES_ONLY -> PrivacyMode.PUBLIC_SAFE
            PrivacyMode.PUBLIC_SAFE -> PrivacyMode.PRIVATE
        }
        if (next == PrivacyMode.PUBLIC_SAFE) {
            stopTts()
        }
        _uiState.update {
            it.copy(
                privacyMode = next,
                statusBanner = "Privacy Mode: ${next.label}"
            )
        }
    }

    /**
     * Universal Immediate Stop Interrupt: halts generation, AudioRecord, TTS, Live Voice, Siren, and Cruise Scroll,
     * and transitions the centralized [com.example.data.voice.JarvisVoiceStateMachine] to `INTERRUPTED_PAUSED`
     * so the microphone does not automatically restart.
     */
    fun stopAllActiveWork() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        com.example.data.voice.JarvisVoiceStateMachine.interruptAndClearSession(
            reason = "User Stop Interrupt",
            blockAutoRestart = true
        )
        voiceEngine?.cancelRecording()
        voiceEngine?.stopSpeaking()
        aiService.stopAudioPlayback()
        systemController?.stopAllSystemJobs()
        disconnectLiveSession()
        refreshHardwareTelemetry()
        _uiState.update {
            it.copy(
                isGenerating = false,
                isRecordingAudio = false,
                isProcessingVoiceCommand = false,
                isEnrollingOwnerVoice = false,
                recordingAudioLevel = 0f,
                isSpeakingTts = false,
                speakingNoteId = null,
                ttsStatusMessage = null,
                activeSkillBanner = null,
                pendingConfirmation = null,
                isWakeSleeping = true,
                statusBanner = "Voice & System Paused — Auto-restart blocked until you tap Mic"
            )
        }
    }

    fun setEngineMode(mode: JarvisEngineMode) {
        _uiState.update {
            it.copy(
                engineMode = mode,
                activeModelUsedLabel = mode.modelName,
                errorBanner = null
            )
        }
    }

    fun toggleSearchGrounding() {
        _uiState.update { it.copy(enableSearchGrounding = !it.enableSearchGrounding, errorBanner = null) }
    }

    fun toggleMapsGrounding() {
        _uiState.update { it.copy(enableMapsGrounding = !it.enableMapsGrounding, errorBanner = null) }
    }

    fun dismissBanners() {
        _uiState.update { it.copy(statusBanner = null, errorBanner = null, canUndoDelete = false) }
    }

    fun setVaultSearchQuery(query: String) {
        _uiState.update { it.copy(vaultSearchQuery = query) }
    }

    fun setVaultSortOrder(order: VaultSortOrder) {
        _uiState.update { it.copy(vaultSortOrder = order) }
    }

    fun setVisualEffectsMode(mode: VisualEffectsMode) {
        _uiState.update {
            it.copy(
                visualEffectsMode = mode,
                statusBanner = "Visual Effects: ${mode.label}"
            )
        }
    }

    fun consumeOpenNewNoteDialogRequest() {
        _uiState.update { it.copy(requestOpenNewNoteDialog = false) }
    }

    /**
     * Evaluates deterministic keyword triggers (apps, social deep-links, screenshots, unlock,
     * voice confirmations, speaker enrollment, notes, Vault search, battery/power-saving, and Stop/Ruko interrupts)
     * from voice or text input, caches the command in the local Room database, and executes the action immediately.
     */
    fun executeKeywordTrigger(
        rawPhrase: String,
        onNavigateToVault: (() -> Unit)? = null,
        onNavigateToEngine: (() -> Unit)? = null
    ): Boolean {
        val startMs = System.currentTimeMillis()
        val matched = KeywordTriggerRouter.matchKeywordTrigger(rawPhrase) ?: return false
        when (matched) {
            is KeywordTriggerAction.StopAll -> {
                stopAllActiveWork()
            }

            is KeywordTriggerAction.ConfirmPendingAction -> {
                val pending = _uiState.value.pendingConfirmation
                if (pending != null) {
                    confirmPendingAction(pending.targetSummary, pending.payloadText)
                    speakMessageWithTts("Confirmed.")
                } else {
                    _uiState.update { it.copy(statusBanner = "No pending action to confirm") }
                }
            }

            is KeywordTriggerAction.CancelPendingAction -> {
                cancelPendingAction()
                speakMessageWithTts("Cancelled.")
            }

            is KeywordTriggerAction.TakeScreenshot -> {
                val res = systemController?.takeSystemScreenshot()
                val msg = res?.getOrElse { it.message ?: "Screenshot unavailable" } ?: "Taking screenshot"
                _uiState.update {
                    it.copy(
                        lastKeywordTriggerLabel = "Keyword: Screenshot",
                        statusBanner = msg,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = rawPhrase,
                    actionCategory = "SYSTEM_NAV",
                    resultSummary = msg,
                    latencyMs = System.currentTimeMillis() - startMs,
                    isPinnedCritical = true
                )
                speakMessageWithTts(msg)
            }

            is KeywordTriggerAction.WakeAndUnlockPhone -> {
                val res = systemController?.wakeScreenAndRequestStandardUnlock()?.getOrNull()
                    ?: "Screen awake and unlock requested."
                JarvisWakeEventBus.setMutedByStop(false)
                _uiState.update {
                    it.copy(
                        isWakeSleeping = false,
                        lastKeywordTriggerLabel = "Keyword: Wake & Unlock",
                        statusBanner = res,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = rawPhrase,
                    actionCategory = "SYSTEM_NAV",
                    resultSummary = res,
                    latencyMs = System.currentTimeMillis() - startMs
                )
                speakMessageWithTts(res)
            }

            is KeywordTriggerAction.EnrollOwnerVoice -> {
                startOwnerVoiceEnrollment()
            }

            is KeywordTriggerAction.ToggleOwnerVoiceLock -> {
                toggleOwnerVoiceLock(matched.enable)
            }

            is KeywordTriggerAction.ToggleAlwaysOnWake -> {
                toggleAlwaysOnWakeService(matched.enable)
            }

            is KeywordTriggerAction.OpenAppOrDeepAction -> {
                val res = systemController?.openAppOrExecuteDeepAction(
                    appNameOrRawCommand = matched.appName,
                    subAction = matched.subAction,
                    queryOrTarget = matched.queryOrTarget,
                    messageText = matched.messageText,
                    scope = viewModelScope
                )
                val msg = res?.getOrElse { it.message ?: "Could not open ${matched.appName}" }
                    ?: "Opening ${matched.appName}"
                _uiState.update {
                    it.copy(
                        lastKeywordTriggerLabel = "Action: $msg",
                        statusBanner = msg,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = rawPhrase,
                    actionCategory = "APP_LAUNCH",
                    resultSummary = msg,
                    latencyMs = System.currentTimeMillis() - startMs,
                    isPinnedCritical = matched.subAction == "OPEN"
                )
                speakMessageWithTts(msg)
            }

            is KeywordTriggerAction.SystemNavigation -> {
                val controller = systemController
                val access = JarvisAccessibilityService.activeInstance
                val msg = when (matched.navAction) {
                    "BACK" -> controller?.performAccessibilityBack()?.getOrElse { it.message } ?: "Enable Accessibility for Back"
                    "HOME" -> controller?.performAccessibilityHome()?.getOrElse { it.message } ?: "Enable Accessibility for Home"
                    "NOTIFICATIONS" -> access?.openNotificationsShade()?.getOrElse { it.message } ?: "Enable Accessibility for Notifications"
                    "QUICK_SETTINGS" -> access?.openQuickSettingsShade()?.getOrElse { it.message } ?: "Enable Accessibility for Quick Settings"
                    "RECENTS" -> access?.openRecentApps()?.getOrElse { it.message } ?: "Enable Accessibility for Recent Apps"
                    "LOCK_SCREEN" -> controller?.lockPhoneScreen()?.getOrElse { it.message } ?: "Enable Accessibility to lock screen"
                    "CRUISE_SCROLL" -> {
                        val active = controller?.toggleCruiseScroll(viewModelScope, ScrollDirection.DOWN) == true
                        refreshHardwareTelemetry()
                        if (active) "Auto-scroll active" else "Auto-scroll stopped"
                    }
                    "SCROLL_UP" -> controller?.performAccessibilityScroll(ScrollDirection.UP)?.getOrElse { it.message } ?: "Scroll up"
                    "SCROLL_LEFT" -> controller?.performAccessibilityScroll(ScrollDirection.LEFT)?.getOrElse { it.message } ?: "Scroll left"
                    "SCROLL_RIGHT" -> controller?.performAccessibilityScroll(ScrollDirection.RIGHT)?.getOrElse { it.message } ?: "Scroll right"
                    else -> controller?.performAccessibilityScroll(ScrollDirection.DOWN)?.getOrElse { it.message } ?: "Scroll down"
                }
                _uiState.update {
                    it.copy(
                        lastKeywordTriggerLabel = "Nav: $msg",
                        statusBanner = msg,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = rawPhrase,
                    actionCategory = "SYSTEM_NAV",
                    resultSummary = msg,
                    latencyMs = System.currentTimeMillis() - startMs
                )
                speakMessageWithTts(msg)
            }

            is KeywordTriggerAction.SetVolumeOrRinger -> {
                if (matched.volumePercent != null) {
                    setSystemVolume(matched.volumePercent)
                    val msg = "Volume set to ${matched.volumePercent} percent."
                    logVoiceCommandToRoomCache(rawPhrase, "HARDWARE", msg, latencyMs = System.currentTimeMillis() - startMs)
                    speakMessageWithTts(msg)
                } else if (matched.ringerMode != null) {
                    val res = systemController?.setRingerModeByVoice(matched.ringerMode)?.getOrNull()
                        ?: "Updated ringer mode."
                    _uiState.update { it.copy(statusBanner = res) }
                    logVoiceCommandToRoomCache(rawPhrase, "HARDWARE", res, latencyMs = System.currentTimeMillis() - startMs)
                    speakMessageWithTts(res)
                }
            }

            is KeywordTriggerAction.DirectCall -> {
                val msg = systemController?.placeCallOrOpenDialer(
                    matched.targetNameOrNumber,
                    speakerphone = true,
                    scope = viewModelScope
                )?.getOrElse { it.message ?: "Call failed" } ?: "Calling ${matched.targetNameOrNumber}"
                _uiState.update {
                    it.copy(
                        lastKeywordTriggerLabel = "Call: $msg",
                        statusBanner = msg,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(rawPhrase, "COMMS", msg, latencyMs = System.currentTimeMillis() - startMs)
                speakMessageWithTts(msg)
            }

            is KeywordTriggerAction.InAppChatOrSend -> {
                val access = JarvisAccessibilityService.activeInstance
                val msg = if (matched.contactName.isNotBlank() && matched.messageText.isBlank()) {
                    systemController?.openAppOrExecuteDeepAction(
                        appNameOrRawCommand = "whatsapp",
                        subAction = "SEARCH",
                        queryOrTarget = matched.contactName,
                        messageText = "",
                        scope = viewModelScope
                    )?.getOrElse { it.message ?: "Could not open chat" }
                        ?: "Opening chat for ${matched.contactName}"
                } else if (matched.messageText.isNotBlank() && matched.contactName.isBlank()) {
                    val inChatResult = access?.typeAndSendInCurrentChat(matched.messageText, true)?.getOrNull()
                    inChatResult ?: systemController?.openAppOrExecuteDeepAction(
                        appNameOrRawCommand = "whatsapp",
                        subAction = "MESSAGE",
                        queryOrTarget = "",
                        messageText = matched.messageText,
                        scope = viewModelScope
                    )?.getOrElse { it.message ?: "Could not send message" }
                        ?: "Sending message"
                } else {
                    systemController?.openAppOrExecuteDeepAction(
                        appNameOrRawCommand = "whatsapp",
                        subAction = "MESSAGE",
                        queryOrTarget = matched.contactName,
                        messageText = matched.messageText,
                        scope = viewModelScope
                    )?.getOrElse { it.message ?: "Could not send message" }
                        ?: "Sending message to ${matched.contactName}"
                }
                _uiState.update {
                    it.copy(
                        lastKeywordTriggerLabel = "Chat: $msg",
                        statusBanner = msg,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(rawPhrase, "COMMS", msg, latencyMs = System.currentTimeMillis() - startMs)
                speakMessageWithTts(msg)
            }

            is KeywordTriggerAction.CreateNewNote -> {
                if (matched.openEditor) {
                    _uiState.update {
                        it.copy(
                            requestOpenNewNoteDialog = true,
                            lastKeywordTriggerLabel = "Keyword: Create New Note",
                            statusBanner = "Keyword Trigger: Opening New Note editor",
                            canUndoDelete = false
                        )
                    }
                    onNavigateToVault?.invoke()
                    logVoiceCommandToRoomCache(rawPhrase, "VAULT", "Opening new note editor.")
                    speakMessageWithTts("Opening new note editor.")
                } else {
                    saveVaultNote(
                        fileName = matched.fileName,
                        title = matched.title,
                        category = "memory",
                        content = matched.content
                    )
                    _uiState.update {
                        it.copy(
                            lastKeywordTriggerLabel = "Keyword: Created ${matched.fileName}",
                            statusBanner = "Keyword Trigger: Saved ${matched.fileName}",
                            canUndoDelete = false
                        )
                    }
                    onNavigateToVault?.invoke()
                    logVoiceCommandToRoomCache(rawPhrase, "VAULT", "Created note ${matched.title}.")
                    speakMessageWithTts("Created note ${matched.title}.")
                }
            }

            is KeywordTriggerAction.SearchVault -> {
                _uiState.update {
                    it.copy(
                        vaultSearchQuery = matched.query,
                        lastKeywordTriggerLabel = "Keyword: Search Vault '${matched.query}'",
                        statusBanner = if (matched.query.isBlank())
                            "Keyword Trigger: Opened Vault Search"
                        else
                            "Keyword Trigger: Filtered Vault by '${matched.query}'",
                        canUndoDelete = false
                    )
                }
                onNavigateToVault?.invoke()
                val spoken = if (matched.query.isBlank()) "Vault search ready." else "Searching Vault for ${matched.query}."
                logVoiceCommandToRoomCache(rawPhrase, "VAULT", spoken)
                speakMessageWithTts(spoken)
            }

            is KeywordTriggerAction.ClearVaultSearch -> {
                _uiState.update {
                    it.copy(
                        vaultSearchQuery = "",
                        lastKeywordTriggerLabel = "Keyword: Clear Search",
                        statusBanner = "Cleared Vault search filter",
                        canUndoDelete = false
                    )
                }
                onNavigateToVault?.invoke()
                speakMessageWithTts("Cleared Vault search filter.")
            }

            is KeywordTriggerAction.GenerateExecutiveBrief -> {
                onNavigateToVault?.invoke()
                generateVaultBrief()
                speakMessageWithTts("Generating executive brief from your Vault.")
            }

            is KeywordTriggerAction.ToggleTorch -> {
                systemController?.toggleTorch(matched.enable)
                refreshHardwareTelemetry()
                val msg = "Flashlight ${if (matched.enable) "enabled" else "disabled"}."
                _uiState.update {
                    it.copy(
                        lastKeywordTriggerLabel = "Keyword: $msg",
                        statusBanner = msg,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(rawPhrase, "HARDWARE", msg, isPinnedCritical = true)
                speakMessageWithTts(msg)
            }

            is KeywordTriggerAction.ToggleSentryMode -> {
                toggleSentryMode()
            }

            is KeywordTriggerAction.TriggerWhereAreYouBeacon -> {
                triggerWhereAreYouBeacon()
            }

            is KeywordTriggerAction.ToggleFloatingOverlay -> {
                toggleFloatingOverlayHud()
            }

            is KeywordTriggerAction.ResetToFreshOsMemory -> {
                resetToFreshOsMemory()
            }

            is KeywordTriggerAction.ReplyToNotification -> {
                val msg = systemController?.replyToLatestNotification(
                    replyText = matched.replyText,
                    senderQuery = matched.senderQuery
                )?.getOrElse { it.message ?: "Reply failed" } ?: "Notification service unavailable"
                _uiState.update {
                    it.copy(
                        lastKeywordTriggerLabel = "Reply: $msg",
                        statusBanner = msg,
                        canUndoDelete = false
                    )
                }
                logVoiceCommandToRoomCache(rawPhrase, "COMMS", msg)
                speakMessageWithTts(msg)
            }

            is KeywordTriggerAction.InstantWakeUp -> {
                val res = systemController?.wakeScreenAndRequestStandardUnlock()?.getOrNull()
                    ?: "J.A.R.V.I.S. Online and ready."
                JarvisWakeEventBus.setMutedByStop(false)
                _uiState.update {
                    it.copy(
                        isWakeSleeping = false,
                        lastKeywordTriggerLabel = "Wake: Instant Activation",
                        statusBanner = res,
                        canUndoDelete = false
                    )
                }
                speakMessageWithTts("Yes boss, system online and ready.")
            }

            is KeywordTriggerAction.QueryBatteryOrPowerSaving -> {
                reportBatteryPowerStatusWithAi(enablePowerSaver = matched.enablePowerSaver)
            }

            is KeywordTriggerAction.OptimizePowerAndCloseDrainApps -> {
                optimizePowerAndCloseHighDrainApps(matched.targetAppName.takeIf { it.isNotBlank() })
            }

            is KeywordTriggerAction.RunSystemDiagnosticReport -> {
                runSystemDiagnosticReport()
            }

            is KeywordTriggerAction.StartCountdownTimer -> {
                startQuickTimer(matched.seconds, matched.label)
            }

            is KeywordTriggerAction.StartFocusPomodoro -> {
                startFocusPomodoro(matched.minutes)
            }

            is KeywordTriggerAction.SmartClipboardAction -> {
                processClipboardWithAi(matched.mode)
            }

            is KeywordTriggerAction.AdjustBrightness -> {
                adjustScreenBrightness(matched.percent)
            }

            is KeywordTriggerAction.TriggerSosEmergency -> {
                triggerSosEmergencyProtocol()
            }

            is KeywordTriggerAction.DirectWhatsAppNumber -> {
                openDirectWhatsAppNumber(matched.phoneDigits, matched.messageText)
            }

            is KeywordTriggerAction.RunProtocol -> {
                runSystemProtocol(matched.protocolName)
                logVoiceCommandToRoomCache(rawPhrase, "PROTOCOL", "Running ${matched.protocolName}.")
                speakMessageWithTts("Running ${matched.protocolName}.")
            }

            is KeywordTriggerAction.TriggerSkill -> {
                onNavigateToEngine?.invoke()
                sendPromptOrSkill(matched.command)
            }
        }
        return true
    }

    // --- 12 NEW ADVANCED CYBERNETIC OS & AI FEATURES ---

    fun runSystemDiagnosticReport() {
        val engine = advancedEngine ?: return
        val report = engine.collectDeepDiagnostics()
        val spoken = engine.buildSpokenSystemReport()
        _uiState.update {
            it.copy(
                deepDiagnostics = report,
                lastKeywordTriggerLabel = "Diagnostics: Full System Report",
                statusBanner = spoken,
                canUndoDelete = false
            )
        }
        viewModelScope.launch {
            repository.addChatMessage(
                role = "model",
                content = "⚡ **CYBERNETIC SYSTEM DIAGNOSTIC REPORT**\n• Battery: ${report.batteryPercent}% (${report.batteryTempCelsius}°C · ${report.batteryVoltageMv}mV · ${report.batteryHealthLabel} · ${report.chargingSourceLabel})\n• Memory (RAM): ${report.ramUsedGb} GB / ${report.ramTotalGb} GB (${report.ramUsagePercent}%)\n• Internal Storage: ${report.storageFreeGb} GB free / ${report.storageTotalGb} GB\n• Network: ${report.networkTransportLabel} (${report.networkDownlinkMbps} Mbps down / ${report.networkUplinkMbps} Mbps up · IP ${report.localIpAddress})\n• 3-Axis Sensor: ${report.gForceMagnitude}G (${report.deviceTiltDegrees}° Tilt)",
                modelUsed = "DIAGNOSTICS"
            )
        }
        speakMessageWithTts(spoken)
    }

    fun startQuickTimer(seconds: Int, label: String = "J.A.R.V.I.S. Timer") {
        val msg = advancedEngine?.startSystemCountdownTimer(seconds, label)
            ?.getOrElse { it.message ?: "Timer failed" } ?: "Timer started"
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "Timer: $msg",
                statusBanner = msg,
                canUndoDelete = false
            )
        }
        speakMessageWithTts(msg)
    }

    fun startFocusPomodoro(minutes: Int = 25) {
        systemController?.setRingerModeByVoice("VIBRATE")
        val msg = advancedEngine?.startSystemCountdownTimer(minutes * 60, "J.A.R.V.I.S. Focus Protocol")
            ?.getOrElse { it.message ?: "Focus timer started" }
            ?: "Focus Pomodoro active for $minutes minutes"
        refreshHardwareTelemetry()
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "Focus: $minutes-Min Cyber-Protocol",
                statusBanner = "$msg · Phone set to Vibrate",
                canUndoDelete = false
            )
        }
        speakMessageWithTts("Focus Pomodoro activated for $minutes minutes. Ringer set to vibrate.")
    }

    fun processClipboardWithAi(mode: String) {
        val clipText = advancedEngine?.readClipboardText().orEmpty()
        if (clipText.isBlank()) {
            val msg = "Clipboard is empty — copy any text first."
            _uiState.update { it.copy(statusBanner = msg) }
            speakMessageWithTts(msg)
            return
        }
        when (mode) {
            "READ" -> {
                _uiState.update { it.copy(statusBanner = "Clipboard: ${clipText.take(100)}") }
                speakMessageWithTts("Clipboard contains: ${clipText.take(260)}")
            }
            "SAVE_VAULT" -> {
                saveVaultNote(
                    fileName = "clipboard-capture.md",
                    title = "Clipboard Capture",
                    category = "memory",
                    content = clipText
                )
                speakMessageWithTts("Clipboard text saved to your Vault.")
            }
            "TRANSLATE_HINDI" -> {
                sendPromptOrSkill("Translate this copied clipboard text into clear Hindi and Hinglish:\n\n$clipText")
            }
            else -> {
                sendPromptOrSkill("Summarize and extract key action points from this clipboard text:\n\n$clipText")
            }
        }
    }

    fun openDirectWhatsAppNumber(phoneNumber: String, messageText: String = "") {
        val msg = advancedEngine?.openDirectWhatsAppToUnsavedNumber(phoneNumber, messageText)
            ?.getOrElse { it.message ?: "Could not open WhatsApp number" }
            ?: "Opening WhatsApp chat"
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "WhatsApp Bridge: $phoneNumber",
                statusBanner = msg,
                canUndoDelete = false
            )
        }
        speakMessageWithTts(msg)
    }

    fun adjustScreenBrightness(percent: Int) {
        val msg = advancedEngine?.adjustScreenBrightnessOrOpenSettings(percent)
            ?.getOrElse { it.message ?: "Brightness update failed" }
            ?: "Adjusting brightness to $percent%"
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "Display: $msg",
                statusBanner = msg,
                canUndoDelete = false
            )
        }
        speakMessageWithTts(msg)
    }

    fun triggerSosEmergencyProtocol() {
        val controller = systemController ?: return
        controller.toggleEmergencySiren(viewModelScope)
        controller.placeCallOrOpenDialer("112", speakerphone = true)
        refreshHardwareTelemetry()
        val msg = "SOS Emergency Protocol Active: Siren + Strobe + Emergency Dialer 112"
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "SOS: Emergency Protocol",
                statusBanner = msg,
                canUndoDelete = false
            )
        }
        speakMessageWithTts("Emergency S O S protocol activated.")
    }

    fun openAccessibilitySettings() {
        val msg = systemController?.openAccessibilitySettings()?.getOrNull()
            ?: "Opening Accessibility Settings — enable 'Jarvis OS'"
        refreshHardwareTelemetry()
        _uiState.update { it.copy(statusBanner = msg) }
    }

    // --- OS-LEVEL SENTRY MODE, AUDIO BEACON, FLOATING OVERLAY HUD & MEMORY RESET ---

    fun toggleSentryMode() {
        val controller = systemController ?: return
        val msg = controller.toggleSentryMode(viewModelScope).getOrElse { it.message ?: "Sentry mode failed" }
        refreshHardwareTelemetry()
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "Security: $msg",
                statusBanner = msg,
                canUndoDelete = false
            )
        }
        speakMessageWithTts(msg)
    }

    fun triggerWhereAreYouBeacon() {
        val controller = systemController ?: return
        val msg = controller.triggerWhereAreYouBeacon(viewModelScope) { spoken ->
            speakMessageWithTts(spoken)
        }.getOrElse { it.message ?: "Beacon failed" }
        refreshHardwareTelemetry()
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "Beacon: $msg",
                statusBanner = msg,
                canUndoDelete = false
            )
        }
    }

    fun toggleFloatingOverlayHud() {
        val controller = systemController ?: return
        val msg = controller.toggleFloatingOverlay().getOrElse { it.message ?: "Overlay unavailable" }
        refreshHardwareTelemetry()
        _uiState.update {
            it.copy(
                lastKeywordTriggerLabel = "Overlay: $msg",
                statusBanner = msg,
                canUndoDelete = false
            )
        }
        speakMessageWithTts(msg)
    }

    fun resetToFreshOsMemory() {
        viewModelScope.launch {
            repository.resetToFreshJarvisOsMemory()
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            statusBanner = "All legacy notes purged · Fresh J.A.R.V.I.S. OS memory initialized",
                            canUndoDelete = false
                        )
                    }
                    speakMessageWithTts("All legacy notes purged. Fresh Jarvis Operating System memory initialized.")
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorBanner = err.localizedMessage ?: "Failed to reset memory")
                    }
                }
        }
    }

    // --- CONFIRMATION & READ-BACK GATE FOR EXTERNAL / DESTRUCTIVE ACTIONS ---

    fun requestExternalActionConfirmation(
        title: String,
        targetSummary: String,
        payloadText: String,
        riskLevel: ActionRiskLevel,
        actionType: String
    ) {
        _uiState.update {
            it.copy(
                pendingConfirmation = PendingActionConfirmation(
                    title = title,
                    targetSummary = targetSummary,
                    payloadText = payloadText,
                    riskLevel = riskLevel,
                    actionType = actionType
                )
            )
        }
    }

    fun cancelPendingAction() {
        _uiState.update {
            it.copy(
                pendingConfirmation = null,
                statusBanner = "Action cancelled"
            )
        }
    }

    fun confirmPendingAction(editedTarget: String, editedPayload: String) {
        val pending = _uiState.value.pendingConfirmation ?: return
        _uiState.update { it.copy(pendingConfirmation = null) }
        val controller = systemController

        viewModelScope.launch {
            when (pending.actionType) {
                "CALL" -> {
                    val res = controller?.placeCallOrOpenDialer(editedTarget, speakerphone = true)
                    _uiState.update {
                        it.copy(statusBanner = res?.getOrNull() ?: "Dialer opened for $editedTarget")
                    }
                }
                "WHATSAPP" -> {
                    val res = controller?.sendWhatsAppOrSms(editedTarget, editedPayload, preferWhatsApp = true)
                    _uiState.update {
                        it.copy(statusBanner = res?.getOrNull() ?: "WhatsApp draft opened")
                    }
                }
                "SMS" -> {
                    val res = controller?.sendWhatsAppOrSms(editedTarget, editedPayload, preferWhatsApp = false)
                    _uiState.update {
                        it.copy(statusBanner = res?.getOrNull() ?: "SMS draft opened")
                    }
                }
                "SAFE_DELETE" -> {
                    repository.clearChatHistory()
                    _uiState.update {
                        it.copy(statusBanner = "Session history cleared")
                    }
                }
                "SIREN" -> {
                    val active = controller?.toggleEmergencySiren(viewModelScope) == true
                    refreshHardwareTelemetry()
                    _uiState.update {
                        it.copy(statusBanner = if (active) "Security Siren Active" else "Security Siren Stopped")
                    }
                }
            }
        }
    }

    // --- SYSTEM & WALLPAPER STUDIO ACTIONS (S01-S18) ---

    fun applyAiWallpaper(prompt: String, target: WallpaperTarget = WallpaperTarget.BOTH) {
        val controller = systemController ?: return
        if (_uiState.value.isApplyingWallpaper) return
        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingWallpaper = true, errorBanner = null) }
            controller.wallpaperStudio.generateAndApplyWallpaper(prompt, target)
                .onSuccess { item ->
                    _uiState.update {
                        it.copy(
                            isApplyingWallpaper = false,
                            lastWallpaperSummary = "${item.prompt} (${item.target.label})",
                            statusBanner = "Wallpaper applied to ${item.target.label}",
                            canUndoDelete = false
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            isApplyingWallpaper = false,
                            errorBanner = e.localizedMessage ?: "Wallpaper update failed"
                        )
                    }
                }
        }
    }

    fun restorePreviousWallpaper() {
        val controller = systemController ?: return
        viewModelScope.launch {
            controller.wallpaperStudio.restorePreviousWallpaper()
                .onSuccess { item ->
                    _uiState.update {
                        it.copy(
                            lastWallpaperSummary = "${item.prompt} (${item.target.label})",
                            statusBanner = "Previous wallpaper restored",
                            canUndoDelete = false
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(errorBanner = e.localizedMessage ?: "No previous wallpaper available")
                    }
                }
        }
    }

    fun toggleTorch() {
        val controller = systemController ?: return
        controller.toggleTorch()
            .onSuccess { isOn ->
                refreshHardwareTelemetry()
                _uiState.update { it.copy(statusBanner = if (isOn) "Torch ON" else "Torch OFF", canUndoDelete = false) }
            }
            .onFailure { e ->
                _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Torch unavailable") }
            }
    }

    fun setSystemVolume(percent: Int) {
        val controller = systemController ?: return
        controller.setMediaVolumePercent(percent)
            .onSuccess { applied ->
                refreshHardwareTelemetry()
                _uiState.update { it.copy(statusBanner = "Volume set to $applied%", canUndoDelete = false) }
            }
    }

    fun runSystemProtocol(protocolName: String) {
        val controller = systemController ?: return
        viewModelScope.launch {
            controller.executeProtocol(protocolName)
                .onSuccess { summary ->
                    refreshHardwareTelemetry()
                    _uiState.update { it.copy(statusBanner = summary, canUndoDelete = false) }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Protocol failed") }
                }
        }
    }

    fun toggleEmergencySiren() {
        val controller = systemController ?: return
        val active = controller.toggleEmergencySiren(viewModelScope)
        refreshHardwareTelemetry()
        _uiState.update {
            it.copy(
                statusBanner = if (active) "Security Siren & Strobe Active" else "Security Siren Disengaged",
                canUndoDelete = false
            )
        }
    }

    private suspend fun executeLocalSystemSkillIfMatched(rawInput: String): String? {
        val lower = rawInput.lowercase().trim()
        if (lower == "stop" || lower == "/stop" || lower == "jarvis stop" || lower == "ruko" || lower == "jarvis chup") {
            stopAllActiveWork()
            return "All active tasks stopped."
        }
        val controller = systemController ?: return null
        return when {
            lower.startsWith("/screen-vision") || lower.contains("screenshot") || lower.contains("ss le") -> {
                controller.takeSystemScreenshot().getOrElse { it.message ?: "Screenshot unavailable" }
            }
            lower.startsWith("/wake-unlock") || lower.contains("unlock phone") || lower.contains("phone unlock") -> {
                controller.wakeScreenAndRequestStandardUnlock().getOrElse { it.message ?: "Wake/Unlock requested" }
            }
            lower.startsWith("/wallpaper") || (lower.contains("wallpaper") && (lower.contains("set") || lower.contains("laga") || lower.contains("change") || lower.contains("bana"))) -> {
                val prompt = rawInput.removePrefix("/wallpaper").trim().ifBlank { "Arc Reactor Cyan Cyber HUD" }
                val target = controller.wallpaperStudio.detectTargetFromCommand(rawInput)
                controller.wallpaperStudio.generateAndApplyWallpaper(prompt, target)
                    .map { "Applied 9:16 AMOLED wallpaper (${it.prompt}) to ${it.target.label}." }
                    .getOrNull()
            }
            lower.startsWith("/hardware") || lower.contains("flashlight") || lower.contains("torch") -> {
                val enable = !lower.contains("off") && !lower.contains("band")
                controller.toggleTorch(enable)
                refreshHardwareTelemetry()
                "Flashlight ${if (enable) "enabled" else "disabled"}."
            }
            lower.startsWith("/protocol") || lower.contains("protocol ") -> {
                val result = controller.executeProtocol(rawInput).getOrNull()
                refreshHardwareTelemetry()
                result
            }
            lower.startsWith("/siren") -> {
                val active = controller.toggleEmergencySiren(viewModelScope)
                refreshHardwareTelemetry()
                if (active) "Security Siren & Strobe Active." else "Security Siren Stopped."
            }
            lower.startsWith("/call") -> {
                val arg = rawInput.removePrefix("/call").trim().ifBlank { "112" }
                controller.placeCallOrOpenDialer(arg, speakerphone = true).getOrElse { it.message ?: "Calling $arg" }
            }
            lower.startsWith("/message") -> {
                val arg = rawInput.removePrefix("/message").trim().ifBlank { "Hello" }
                controller.openAppOrExecuteDeepAction(
                    appNameOrRawCommand = "whatsapp",
                    subAction = "MESSAGE",
                    queryOrTarget = "",
                    messageText = arg,
                    scope = viewModelScope
                ).getOrElse { it.message ?: "Opening WhatsApp message" }
            }
            lower.startsWith("/safe-delete") -> {
                requestExternalActionConfirmation(
                    title = "Confirm History Cleanup",
                    targetSummary = "Terminal Session Log",
                    payloadText = "Clear current command conversation history",
                    riskLevel = ActionRiskLevel.DESTRUCTIVE,
                    actionType = "SAFE_DELETE"
                )
                "[NEEDS_USER] Awaiting confirmation for Safe Delete."
            }
            lower.startsWith("/media") -> {
                val arg = rawInput.removePrefix("/media").trim()
                controller.controlMediaPlayback(arg).getOrNull()
            }
            lower.startsWith("/schedule") -> {
                controller.setSystemAlarm(8, 0, "J.A.R.V.I.S.").getOrNull()
            }
            lower.startsWith("/camera-eye") -> {
                controller.openCameraScanner().getOrNull()
            }
            lower.startsWith("/scroll-pilot") || lower.startsWith("scroll ") -> {
                val direction = when {
                    lower.contains("up") -> ScrollDirection.UP
                    lower.contains("left") -> ScrollDirection.LEFT
                    lower.contains("right") -> ScrollDirection.RIGHT
                    else -> ScrollDirection.DOWN
                }
                if (lower.contains("cruise") || lower == "/scroll-pilot") {
                    val active = controller.toggleCruiseScroll(viewModelScope, direction)
                    refreshHardwareTelemetry()
                    if (active) {
                        if (controller.readTelemetry().isAccessibilityEnabled) {
                            "[SUCCESS] Accessibility Cruise Auto-Scroll active (auto-stops on banking/password screens)."
                        } else {
                            "[NEEDS_USER] Cruise loop active; enable Jarvis OS in Accessibility Settings for cross-app scrolling."
                        }
                    } else {
                        "Auto-scroll stopped."
                    }
                } else {
                    controller.performAccessibilityScroll(direction).getOrElse { it.message ?: "Scroll unavailable" }
                }
            }
            lower.startsWith("/ui-agent") || lower == "go back" || lower == "go home" -> {
                val arg = rawInput.removePrefix("/ui-agent").trim()
                when {
                    lower.contains("back") -> controller.performAccessibilityBack().getOrElse { it.message }
                    lower.contains("home") -> controller.performAccessibilityHome().getOrElse { it.message }
                    lower.contains("accessibility") -> controller.openAccessibilitySettings().getOrNull()
                    arg.isNotBlank() -> controller.openAppOrExecuteDeepAction(
                        appNameOrRawCommand = arg,
                        subAction = "OPEN",
                        queryOrTarget = "",
                        messageText = "",
                        scope = viewModelScope
                    ).getOrNull()
                    else -> controller.openSystemPanel(arg).getOrNull()
                }
            }
            lower.startsWith("/iot-bridge") -> {
                controller.sendWakeOnLanPacket().getOrNull()
            }
            else -> null
        }
    }

    fun sendPromptOrSkill(rawInput: String, onNavigateToVault: (() -> Unit)? = null) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank() || _uiState.value.isGenerating) return

        // Check deterministic keyword triggers first ("Create new note", "Search vault ...", "Open Instagram/WhatsApp", "Screenshot", "Stop / Ruko / Cancel")
        if (!trimmed.startsWith("/") && executeKeywordTrigger(trimmed, onNavigateToVault = onNavigateToVault)) {
            return
        }

        refreshHardwareTelemetry()
        val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()
        val currentSkills = (skillsState.value as? DataState.Success)?.data.orEmpty()
        val currentHistory = (chatMessagesState.value as? DataState.Success)?.data.orEmpty()

        val matchedSkill = if (trimmed.startsWith("/")) {
            val token = trimmed.substringBefore(" ").lowercase()
            currentSkills.firstOrNull { it.command.lowercase() == token }
        } else {
            null
        }

        val stateSnapshot = _uiState.value
        var effectiveModelLabel = stateSnapshot.engineMode.badge

        activeGenerationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    streamingText = "",
                    streamingThoughts = "",
                    streamingGrounding = emptyList(),
                    activeSkillBanner = matchedSkill?.let { s -> "${s.command} · ${s.name}" },
                    errorBanner = null,
                    canUndoDelete = false
                )
            }

            repository.addChatMessage(
                role = "user",
                content = trimmed,
                modelUsed = effectiveModelLabel,
                skillCommand = matchedSkill?.command.orEmpty()
            )

            if (matchedSkill != null && matchedSkill.id.isNotBlank()) {
                repository.incrementSkillRunCount(matchedSkill.id)
            }

            val startElapsedMs = android.os.SystemClock.elapsedRealtime()
            val systemExecutionNote = runCatching { executeLocalSystemSkillIfMatched(trimmed) }.getOrNull()

            // Offline deterministic fallback when device has no internet connection (checks Room CachedVoiceCommandEntity first)
            val isDeviceOnline = systemController?.isNetworkOnline() ?: true
            if (!isDeviceOnline) {
                val cachedRoomCmd = runCatching { repository.lookupCachedVoiceCommand(trimmed) }.getOrNull()
                val cachedReply = cachedRoomCmd?.cachedSpokenResponse?.takeIf { it.isNotBlank() }?.let {
                    "[Room Offline Recall · Hit #${cachedRoomCmd.hitCount + 1}] $it"
                }
                val offlineResponse = systemExecutionNote
                    ?: cachedReply
                    ?: buildOfflineVaultFallback(trimmed, currentNotes, matchedSkill)
                repository.addChatMessage(
                    role = "model",
                    content = offlineResponse,
                    modelUsed = "OFFLINE",
                    skillCommand = matchedSkill?.command.orEmpty()
                )
                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = trimmed,
                    actionCategory = cachedRoomCmd?.actionCategory ?: matchedSkill?.command ?: "OFFLINE_RECALL",
                    resultSummary = offlineResponse.take(240),
                    executionStatus = "CACHED_OFFLINE",
                    canonicalCommand = cachedRoomCmd?.canonicalCommand ?: matchedSkill?.command ?: trimmed,
                    executedOffline = true,
                    latencyMs = (android.os.SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L),
                    isPinnedCritical = cachedRoomCmd?.isPinnedCritical ?: true
                )
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        streamingText = "",
                        streamingThoughts = "",
                        streamingGrounding = emptyList(),
                        activeSkillBanner = null,
                        activeModelUsedLabel = "OFFLINE"
                    )
                }
                return@launch
            }

            val effectivePrompt = if (matchedSkill != null) {
                val extraContext = trimmed.removePrefix(matchedSkill.command).trim()
                buildString {
                    appendLine("SKILL: ${matchedSkill.command} (${matchedSkill.name})")
                    appendLine("Instructions: ${matchedSkill.instructions}")
                    if (!systemExecutionNote.isNullOrBlank()) {
                        appendLine("System Action Completed: $systemExecutionNote")
                    }
                    if (extraContext.isNotBlank()) {
                        appendLine("Context: $extraContext")
                    }
                }
            } else if (!systemExecutionNote.isNullOrBlank()) {
                "$trimmed\n[System Action Executed: $systemExecutionNote]"
            } else {
                trimmed
            }

            var finalText = ""
            var finalThoughts = ""
            var finalGrounding = emptyList<String>()

            try {
                aiService.streamJarvisChat(
                    prompt = effectivePrompt,
                    history = currentHistory,
                    vaultNotes = currentNotes,
                    skills = currentSkills,
                    activeSkill = matchedSkill,
                    mode = stateSnapshot.engineMode,
                    enableSearchGrounding = stateSnapshot.enableSearchGrounding,
                    enableMapsGrounding = stateSnapshot.enableMapsGrounding
                ).collect { update ->
                    finalText = update.accumulatedText
                    finalThoughts = update.thoughtSummary
                    finalGrounding = update.groundingLinks
                    if (update.modelUsed.isNotBlank()) {
                        effectiveModelLabel = update.modelUsed
                    }
                    _uiState.update {
                        it.copy(
                            streamingText = update.accumulatedText,
                            streamingThoughts = update.thoughtSummary,
                            streamingGrounding = update.groundingLinks,
                            activeModelUsedLabel = effectiveModelLabel
                        )
                    }
                }

                val completeContent = buildString {
                    if (!systemExecutionNote.isNullOrBlank()) {
                        appendLine("⚡ $systemExecutionNote\n")
                    }
                    if (finalThoughts.isNotBlank()) {
                        appendLine(finalThoughts.trim())
                        appendLine("\n---\n")
                    }
                    append(finalText.ifBlank { systemExecutionNote ?: "Done." })
                }

                repository.addChatMessage(
                    role = "model",
                    content = completeContent,
                    modelUsed = effectiveModelLabel,
                    skillCommand = matchedSkill?.command.orEmpty(),
                    groundingSummary = finalGrounding.joinToString("\n")
                )

                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = trimmed,
                    actionCategory = matchedSkill?.command ?: if (!systemExecutionNote.isNullOrBlank()) "SYSTEM_SKILL" else "AI_PROMPT",
                    resultSummary = completeContent.take(240),
                    executionStatus = "SUCCESS",
                    canonicalCommand = matchedSkill?.command ?: trimmed,
                    executedOffline = false,
                    latencyMs = (android.os.SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L),
                    isPinnedCritical = !systemExecutionNote.isNullOrBlank() || matchedSkill != null
                )

                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        streamingText = "",
                        streamingThoughts = "",
                        streamingGrounding = emptyList(),
                        activeSkillBanner = null,
                        activeModelUsedLabel = effectiveModelLabel
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Jarvis generation timed out", e)
                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = trimmed,
                    actionCategory = matchedSkill?.command ?: "AI_PROMPT",
                    resultSummary = "Request timed out",
                    executionStatus = "TIMEOUT",
                    canonicalCommand = matchedSkill?.command ?: trimmed,
                    executedOffline = false,
                    latencyMs = (android.os.SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L),
                    isPinnedCritical = false
                )
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        activeSkillBanner = null,
                        errorBanner = "Request timed out. Please try again."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Jarvis generation failed", e)
                val cachedRoomCmd = runCatching { repository.lookupCachedVoiceCommand(trimmed) }.getOrNull()
                val cachedReply = cachedRoomCmd?.cachedSpokenResponse?.takeIf { it.isNotBlank() }
                val fallback = systemExecutionNote
                    ?: cachedReply
                    ?: buildOfflineVaultFallback(trimmed, currentNotes, matchedSkill)
                repository.addChatMessage(
                    role = "model",
                    content = fallback,
                    modelUsed = "LOCAL",
                    skillCommand = matchedSkill?.command.orEmpty()
                )
                logVoiceCommandToRoomCache(
                    spokenOrTypedCommand = trimmed,
                    actionCategory = cachedRoomCmd?.actionCategory ?: matchedSkill?.command ?: "LOCAL_FALLBACK",
                    resultSummary = fallback.take(240),
                    executionStatus = "FALLBACK",
                    canonicalCommand = cachedRoomCmd?.canonicalCommand ?: matchedSkill?.command ?: trimmed,
                    executedOffline = true,
                    latencyMs = (android.os.SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(1L),
                    isPinnedCritical = true
                )
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        activeSkillBanner = null,
                        activeModelUsedLabel = "LOCAL"
                    )
                }
            }
        }
    }

    private fun buildOfflineVaultFallback(
        query: String,
        notes: List<VaultNote>,
        matchedSkill: Skill?
    ): String {
        if (matchedSkill != null) {
            val relevant = notes.filter { note ->
                matchedSkill.requiredFiles.contains(note.fileName, ignoreCase = true)
            }.ifEmpty { notes.take(2) }
            return buildString {
                appendLine("[Offline Mode · ${matchedSkill.command}]")
                relevant.forEach { n ->
                    appendLine("• ${n.fileName} (${n.title}):")
                    appendLine(n.content.lines().take(5).joinToString("\n"))
                }
            }.trim()
        }
        val matchedNote = notes.firstOrNull {
            it.fileName.contains(query, ignoreCase = true) ||
                it.title.contains(query, ignoreCase = true) ||
                it.content.contains(query, ignoreCase = true)
        } ?: notes.firstOrNull()
        return if (matchedNote != null) {
            "[Offline Vault Recall · ${matchedNote.fileName}]\n${matchedNote.content.take(500)}"
        } else {
            "[Offline Mode] Command logged. Say 'Open WhatsApp', 'Open Instagram', 'Take screenshot', 'Flashlight on', or 'Create new note'."
        }
    }

    fun saveVaultNote(
        fileName: String,
        title: String,
        category: String,
        content: String,
        existingNoteId: String? = null
    ) {
        viewModelScope.launch {
            repository.saveVaultNote(fileName, title, category, content, existingNoteId)
                .onSuccess {
                    _uiState.update { it.copy(statusBanner = "Saved $fileName", canUndoDelete = false) }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to save note") }
                }
        }
    }

    /**
     * Deletes a VaultNote and caches a recoverable backup for 1-tap Undo.
     */
    fun deleteVaultNote(noteId: String) {
        val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()
        val targetNote = currentNotes.firstOrNull { it.id == noteId }
        viewModelScope.launch {
            repository.deleteVaultNote(noteId)
                .onSuccess {
                    lastDeletedNote = targetNote
                    lastDeletedSkill = null
                    _uiState.update {
                        it.copy(
                            statusBanner = "Removed ${targetNote?.fileName ?: "note"}",
                            canUndoDelete = targetNote != null
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to delete note") }
                }
        }
    }

    /**
     * Deletes a Skill and caches a recoverable backup for 1-tap Undo.
     */
    fun deleteSkill(skillId: String) {
        val currentSkills = (skillsState.value as? DataState.Success)?.data.orEmpty()
        val targetSkill = currentSkills.firstOrNull { it.id == skillId }
        viewModelScope.launch {
            repository.deleteSkill(skillId)
                .onSuccess {
                    lastDeletedSkill = targetSkill
                    lastDeletedNote = null
                    _uiState.update {
                        it.copy(
                            statusBanner = "Removed ${targetSkill?.command ?: "skill"}",
                            canUndoDelete = targetSkill != null
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to delete skill") }
                }
        }
    }

    /**
     * Restores the most recently swipe-deleted VaultNote or Skill back to Firestore.
     */
    fun undoLastDelete() {
        val noteToRestore = lastDeletedNote
        val skillToRestore = lastDeletedSkill
        lastDeletedNote = null
        lastDeletedSkill = null

        viewModelScope.launch {
            if (noteToRestore != null) {
                repository.saveVaultNote(
                    fileName = noteToRestore.fileName,
                    title = noteToRestore.title,
                    category = noteToRestore.category,
                    content = noteToRestore.content,
                    existingNoteId = noteToRestore.id.ifBlank { null }
                ).onSuccess {
                    _uiState.update {
                        it.copy(
                            statusBanner = "Restored ${noteToRestore.fileName}",
                            canUndoDelete = false
                        )
                    }
                }
            } else if (skillToRestore != null) {
                repository.saveSkill(
                    command = skillToRestore.command,
                    name = skillToRestore.name,
                    description = skillToRestore.description,
                    instructions = skillToRestore.instructions,
                    requiredFiles = skillToRestore.requiredFiles,
                    existingSkillId = skillToRestore.id.ifBlank { null }
                ).onSuccess {
                    _uiState.update {
                        it.copy(
                            statusBanner = "Restored ${skillToRestore.command}",
                            canUndoDelete = false
                        )
                    }
                }
            }
        }
    }

    fun generateVaultBrief() {
        if (_uiState.value.isGeneratingVaultBrief) return
        val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()
        val currentSkills = (skillsState.value as? DataState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingVaultBrief = true, errorBanner = null) }
            geminiService.generateVaultExecutiveBrief(currentNotes, currentSkills)
                .onSuccess { brief ->
                    _uiState.update {
                        it.copy(
                            vaultBrief = brief,
                            isGeneratingVaultBrief = false,
                            statusBanner = "Executive Brief ready",
                            canUndoDelete = false
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            isGeneratingVaultBrief = false,
                            errorBanner = e.localizedMessage ?: "Failed to generate brief"
                        )
                    }
                }
        }
    }

    fun enhanceVaultNoteWithAi(note: VaultNote) {
        if (_uiState.value.enhancingNoteId != null) return
        val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _uiState.update { it.copy(enhancingNoteId = note.id, errorBanner = null) }
            geminiService.enhanceVaultNote(note, currentNotes)
                .onSuccess { polishedContent ->
                    repository.saveVaultNote(
                        fileName = note.fileName,
                        title = note.title,
                        category = note.category,
                        content = polishedContent,
                        existingNoteId = note.id.ifBlank { null }
                    ).onSuccess {
                        _uiState.update {
                            it.copy(
                                enhancingNoteId = null,
                                statusBanner = "Updated ${note.fileName}",
                                canUndoDelete = false
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                enhancingNoteId = null,
                                errorBanner = err.localizedMessage ?: "Failed to save note"
                            )
                        }
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            enhancingNoteId = null,
                            errorBanner = e.localizedMessage ?: "Failed to enhance ${note.fileName}"
                        )
                    }
                }
        }
    }

    fun generateVaultBusinessTask(taskPrompt: String) {
        val trimmed = taskPrompt.trim()
        if (trimmed.isBlank() || _uiState.value.isRunningVaultTask) return
        val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()
        val currentSkills = (skillsState.value as? DataState.Success)?.data.orEmpty()
        val mode = _uiState.value.engineMode

        viewModelScope.launch {
            _uiState.update { it.copy(isRunningVaultTask = true, errorBanner = null) }
            geminiService.generateBusinessTaskContent(
                taskPrompt = trimmed,
                vaultNotes = currentNotes,
                skills = currentSkills,
                mode = mode
            ).onSuccess { output ->
                _uiState.update {
                    it.copy(
                        isRunningVaultTask = false,
                        vaultTaskResult = output
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isRunningVaultTask = false,
                        errorBanner = e.localizedMessage ?: "Task generation failed"
                    )
                }
            }
        }
    }

    fun clearVaultTaskResult() {
        _uiState.update { it.copy(vaultTaskResult = null) }
    }

    fun compileBusinessInterview(answers: List<String>, onComplete: () -> Unit) {
        if (_uiState.value.isCompilingInterview) return
        val qaPairs = interviewQuestions.mapIndexed { idx, q ->
            q to (answers.getOrNull(idx) ?: "")
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isCompilingInterview = true, errorBanner = null) }
            aiService.compileInterviewIntoVaultFiles(qaPairs)
                .onSuccess { files ->
                    repository.saveVaultNote("CLAUDE.md", "Master Operating Manual", "index", files.claudeMd)
                    repository.saveVaultNote("offers.md", "Offers & Pricing", "memory", files.offersMd)
                    repository.saveVaultNote("customers.md", "Ideal Customers", "memory", files.customersMd)
                    repository.saveVaultNote("voice.md", "Brand Voice", "memory", files.voiceMd)
                    repository.saveVaultNote("goals.md", "Goals & Priorities", "memory", files.goalsMd)
                    _uiState.update {
                        it.copy(
                            isCompilingInterview = false,
                            statusBanner = "Vault profile files updated",
                            canUndoDelete = false
                        )
                    }
                    onComplete()
                }
                .onFailure { e ->
                    Log.e(TAG, "Interview compilation failed", e)
                    _uiState.update {
                        it.copy(
                            isCompilingInterview = false,
                            errorBanner = e.localizedMessage ?: "Failed to update Vault files"
                        )
                    }
                }
        }
    }

    fun teachSkillFromNaturalLanguage(
        jobDescription: String,
        onComplete: () -> Unit
    ) {
        if (jobDescription.isBlank() || _uiState.value.isBuildingSkill) return
        val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()
        viewModelScope.launch {
            _uiState.update { it.copy(isBuildingSkill = true, errorBanner = null) }
            aiService.generateSkillFromDescription(jobDescription, currentNotes)
                .onSuccess { blueprint ->
                    repository.saveSkill(
                        command = blueprint.command,
                        name = blueprint.name,
                        description = blueprint.description,
                        instructions = blueprint.instructions,
                        requiredFiles = blueprint.requiredFiles
                    ).onSuccess {
                        _uiState.update {
                            it.copy(
                                isBuildingSkill = false,
                                statusBanner = "Skill ${blueprint.command} saved",
                                canUndoDelete = false
                            )
                        }
                        onComplete()
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isBuildingSkill = false,
                                errorBanner = err.localizedMessage ?: "Failed to save skill"
                            )
                        }
                    }
                }
                .onFailure { e ->
                    Log.e(TAG, "Skill generation failed", e)
                    _uiState.update {
                        it.copy(
                            isBuildingSkill = false,
                            errorBanner = e.localizedMessage ?: "Failed to generate skill"
                        )
                    }
                }
        }
    }

    fun saveManualSkill(
        command: String,
        name: String,
        description: String,
        instructions: String,
        requiredFiles: String,
        existingId: String? = null
    ) {
        viewModelScope.launch {
            repository.saveSkill(command, name, description, instructions, requiredFiles, existingId)
                .onSuccess {
                    _uiState.update { it.copy(statusBanner = "Skill $command saved", canUndoDelete = false) }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to save skill") }
                }
        }
    }

    fun clearTerminalHistory() {
        viewModelScope.launch {
            repository.clearChatHistory()
        }
    }

    /**
     * Toggles microphone capture using the Android [android.media.AudioRecord] API with automatic Voice Activity Detection (Auto-VAD).
     * Automatically processes the spoken command when silence is detected after speech, verifies owner voice biometrics if locked,
     * filters out side conversations, and executes phone/app/Vault/Skill actions hands-free.
     */
    fun toggleAudioRecordVoiceCapture(
        onNavigateToVault: (() -> Unit)? = null,
        onSkillTriggered: ((String) -> Unit)? = null
    ) {
        val engine = voiceEngine
        if (engine == null) {
            _uiState.update { it.copy(errorBanner = "Voice engine is unavailable") }
            return
        }

        if (_uiState.value.isRecordingAudio) {
            viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        isRecordingAudio = false,
                        isProcessingVoiceCommand = true,
                        statusBanner = "Processing voice input…",
                        errorBanner = null
                    )
                }

                val wavResult = engine.stopRecordingAndBuildWav()
                val wavBytes = wavResult.getOrElse { err ->
                    _uiState.update {
                        it.copy(
                            isProcessingVoiceCommand = false,
                            isEnrollingOwnerVoice = false,
                            statusBanner = null,
                            errorBanner = err.localizedMessage ?: "Failed to capture audio"
                        )
                    }
                    return@launch
                }

                // 1. Explicit Owner Voice Biometric Enrollment Flow
                if (_uiState.value.isEnrollingOwnerVoice) {
                    engine.voiceBiometricManager.enrollOwnerVoiceFromWav(wavBytes)
                        .onSuccess {
                            syncVoiceBiometricState()
                            val pitchHz = engine.voiceBiometricManager.getEnrolledPitchHz()
                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    isEnrollingOwnerVoice = false,
                                    lastSpeakerMatchPercent = 100,
                                    enrolledPitchHz = pitchHz,
                                    statusBanner = "Owner 24D MFCC + Formant Voiceprint enrolled (${pitchHz}Hz · 100% locked)",
                                    errorBanner = null
                                )
                            }
                            speakMessageWithTts("Voice biometric signature enrolled at $pitchHz Hertz. I will now respond strictly to your voice.")
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    isEnrollingOwnerVoice = false,
                                    errorBanner = err.localizedMessage ?: "Voice enrollment failed"
                                )
                            }
                        }
                    return@launch
                }

                // 2. Auto-Enroll Owner Voice on First Command if Not Yet Enrolled ("Sirf Meri Awaaz Pehchane")
                if (!engine.voiceBiometricManager.isOwnerVoiceEnrolled()) {
                    engine.voiceBiometricManager.enrollOwnerVoiceFromWav(wavBytes)
                        .onSuccess {
                            syncVoiceBiometricState()
                            _uiState.update {
                                it.copy(
                                    lastSpeakerMatchPercent = 100,
                                    statusBanner = "Owner voiceprint auto-calibrated & locked (${engine.voiceBiometricManager.getEnrolledPitchHz()}Hz)"
                                )
                            }
                        }
                } else if (engine.voiceBiometricManager.isOwnerVoiceOnlyLocked()) {
                    // 3. Strict 24D MFCC + Formant + F0 Pitch Speaker Verification
                    val verification = engine.voiceBiometricManager.verifySpeaker(wavBytes)
                    _uiState.update { it.copy(lastSpeakerMatchPercent = verification.similarityPercent) }
                    if (!verification.isMatch) {
                        val ownerPitch = engine.voiceBiometricManager.getEnrolledPitchHz()
                        _uiState.update {
                            it.copy(
                                isProcessingVoiceCommand = false,
                                statusBanner = null,
                                errorBanner = "Voice Rejected (${verification.similarityPercent}% match · Pitch ${verification.estimatedPitchHz}Hz vs Owner ${ownerPitch}Hz). Only owner voice allowed."
                            )
                        }
                        speakMessageWithTts("Access denied. Voice signature does not match owner.")
                        return@launch
                    }
                }

                val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()
                val currentSkills = (skillsState.value as? DataState.Success)?.data.orEmpty()

                geminiService.processVoiceAudioCommand(
                    wavBytes = wavBytes,
                    vaultNotes = currentNotes,
                    skills = currentSkills,
                    preferredModelName = _uiState.value.engineMode.modelName
                ).onSuccess { resolution ->
                    // 3. Side-Conversation Filtering: Ignore speech not meant for Jarvis
                    if (!resolution.isAddressedToJarvis || resolution.actionType == "IGNORE_SIDE_TALK") {
                        _uiState.update {
                            it.copy(
                                isProcessingVoiceCommand = false,
                                statusBanner = "Side conversation ignored",
                                canUndoDelete = false
                            )
                        }
                        return@onSuccess
                    }

                    // 4. First check if the transcribed phrase matches a deterministic keyword trigger
                    if (resolution.transcript.isNotBlank() &&
                        executeKeywordTrigger(
                            rawPhrase = resolution.transcript,
                            onNavigateToVault = onNavigateToVault,
                            onNavigateToEngine = { onSkillTriggered?.invoke(resolution.transcript) }
                        )
                    ) {
                        _uiState.update { it.copy(isProcessingVoiceCommand = false) }
                        return@onSuccess
                    }

                    when (resolution.actionType) {
                        "SLEEP_STOP" -> {
                            _uiState.update { it.copy(isProcessingVoiceCommand = false) }
                            stopAllActiveWork()
                        }

                        "CONFIRM_ACTION" -> {
                            val pending = _uiState.value.pendingConfirmation
                            _uiState.update { it.copy(isProcessingVoiceCommand = false) }
                            if (pending != null) {
                                confirmPendingAction(pending.targetSummary, pending.payloadText)
                                speakMessageWithTts(resolution.spokenResponse.ifBlank { "Confirmed." })
                            }
                        }

                        "CANCEL_ACTION" -> {
                            _uiState.update { it.copy(isProcessingVoiceCommand = false) }
                            cancelPendingAction()
                            speakMessageWithTts(resolution.spokenResponse.ifBlank { "Cancelled." })
                        }

                        "OPEN_APP_OR_DEEP_ACTION" -> {
                            val appKey = resolution.targetApp.ifBlank { resolution.transcript }
                            val resultMsg = systemController?.openAppOrExecuteDeepAction(
                                appNameOrRawCommand = appKey,
                                subAction = resolution.appSubAction,
                                queryOrTarget = resolution.targetQuery,
                                messageText = resolution.messageText,
                                scope = viewModelScope
                            )?.getOrElse { it.localizedMessage ?: "App launch failed" }
                                ?: "System controller unavailable"

                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    statusBanner = resultMsg,
                                    canUndoDelete = false
                                )
                            }
                            speakMessageWithTts(resolution.spokenResponse.ifBlank { resultMsg })
                        }

                        "TAKE_SCREENSHOT" -> {
                            val msg = systemController?.takeSystemScreenshot()
                                ?.getOrElse { it.localizedMessage ?: "Screenshot unavailable" }
                                ?: "Taking screenshot"
                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    statusBanner = msg,
                                    canUndoDelete = false
                                )
                            }
                            speakMessageWithTts(resolution.spokenResponse.ifBlank { msg })
                        }

                        "WAKE_UNLOCK" -> {
                            val msg = systemController?.wakeScreenAndRequestStandardUnlock()
                                ?.getOrElse { it.localizedMessage ?: "Wake/Unlock requested" }
                                ?: "Waking device"
                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    statusBanner = msg,
                                    canUndoDelete = false
                                )
                            }
                            logVoiceCommandToRoomCache(
                                spokenOrTypedCommand = resolution.transcript.ifBlank { "wake unlock" },
                                actionCategory = "WAKE_UNLOCK",
                                resultSummary = msg
                            )
                            speakMessageWithTts(resolution.spokenResponse.ifBlank { msg })
                        }

                        "REPORT_BATTERY_OR_POWER_SAVER" -> {
                            val wantPowerSaver = resolution.appSubAction.equals("POWER_SAVER", ignoreCase = true) ||
                                resolution.transcript.contains("power sav", ignoreCase = true) ||
                                resolution.transcript.contains("battery sav", ignoreCase = true) ||
                                resolution.transcript.contains("save battery", ignoreCase = true)
                            _uiState.update { it.copy(isProcessingVoiceCommand = false) }
                            reportBatteryPowerStatusWithAi(enablePowerSaver = wantPowerSaver)
                        }

                        "OPTIMIZE_POWER_AND_APPS" -> {
                            _uiState.update { it.copy(isProcessingVoiceCommand = false) }
                            optimizePowerAndCloseHighDrainApps(resolution.targetApp.takeIf { it.isNotBlank() })
                        }

                        "CREATE_NEW_NOTE" -> {
                            if (resolution.noteContent.isBlank() ||
                                resolution.noteContent.equals(resolution.transcript, ignoreCase = true)
                            ) {
                                _uiState.update {
                                    it.copy(
                                        isProcessingVoiceCommand = false,
                                        requestOpenNewNoteDialog = true,
                                        lastKeywordTriggerLabel = "Keyword: Create New Note",
                                        statusBanner = "Voice Trigger: Create New Note",
                                        canUndoDelete = false
                                    )
                                }
                                onNavigateToVault?.invoke()
                                speakMessageWithTts(resolution.spokenResponse.ifBlank { "Opening new note editor." })
                            } else {
                                repository.saveVaultNote(
                                    fileName = resolution.noteFileName,
                                    title = resolution.noteTitle,
                                    category = resolution.noteCategory,
                                    content = resolution.noteContent
                                )
                                _uiState.update {
                                    it.copy(
                                        isProcessingVoiceCommand = false,
                                        vaultTaskResult = "Created Note (${resolution.noteFileName}):\n${resolution.noteContent}",
                                        statusBanner = "Voice created ${resolution.noteFileName}",
                                        canUndoDelete = false
                                    )
                                }
                                onNavigateToVault?.invoke()
                                speakMessageWithTts(resolution.spokenResponse)
                            }
                        }

                        "SEARCH_VAULT" -> {
                            val q = resolution.searchQuery.ifBlank {
                                resolution.transcript
                                    .replace("search vault", "", ignoreCase = true)
                                    .replace("for", "", ignoreCase = true)
                                    .trim()
                            }
                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    vaultSearchQuery = q,
                                    lastKeywordTriggerLabel = "Keyword: Search Vault '$q'",
                                    statusBanner = "Filtered Vault by '$q'",
                                    canUndoDelete = false
                                )
                            }
                            onNavigateToVault?.invoke()
                            speakMessageWithTts(resolution.spokenResponse.ifBlank { "Searching Vault for $q." })
                        }

                        "SAVE_NOTE" -> {
                            val existing = currentNotes.firstOrNull {
                                it.fileName.equals(resolution.noteFileName, ignoreCase = true)
                            }
                            repository.saveVaultNote(
                                fileName = resolution.noteFileName,
                                title = resolution.noteTitle,
                                category = resolution.noteCategory,
                                content = resolution.noteContent,
                                existingNoteId = existing?.id?.ifBlank { null }
                            )
                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    vaultTaskResult = "Saved Note (${resolution.noteFileName}):\n${resolution.noteContent}",
                                    statusBanner = "Voice saved ${resolution.noteFileName}",
                                    canUndoDelete = false
                                )
                            }
                            speakMessageWithTts(resolution.spokenResponse)
                        }

                        "TRIGGER_SKILL" -> {
                            val cmd = resolution.skillCommand.ifBlank { resolution.transcript }
                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    statusBanner = "Voice triggered $cmd",
                                    canUndoDelete = false
                                )
                            }
                            if (resolution.spokenResponse.isNotBlank()) {
                                speakMessageWithTts(resolution.spokenResponse)
                            }
                            onSkillTriggered?.invoke(cmd)
                            sendPromptOrSkill(cmd, onNavigateToVault = onNavigateToVault)
                        }

                        else -> {
                            val outputText = resolution.spokenResponse.ifBlank { resolution.transcript }
                            _uiState.update {
                                it.copy(
                                    isProcessingVoiceCommand = false,
                                    vaultTaskResult = outputText,
                                    statusBanner = "Voice task complete",
                                    canUndoDelete = false
                                )
                            }
                            if (resolution.transcript.isNotBlank()) {
                                repository.addChatMessage(
                                    role = "user",
                                    content = resolution.transcript,
                                    modelUsed = _uiState.value.activeModelUsedLabel
                                )
                                repository.addChatMessage(
                                    role = "model",
                                    content = outputText,
                                    modelUsed = _uiState.value.activeModelUsedLabel
                                )
                                logVoiceCommandToRoomCache(
                                    spokenOrTypedCommand = resolution.transcript,
                                    actionCategory = resolution.actionType.ifBlank { "VOICE_AI" },
                                    resultSummary = outputText.take(240)
                                )
                            }
                            speakMessageWithTts(outputText)
                        }
                    }
                }.onFailure { err ->
                    com.example.data.voice.JarvisVoiceStateMachine.releaseForegroundMic("FOREGROUND_MIC")
                    _uiState.update {
                        it.copy(
                            isProcessingVoiceCommand = false,
                            statusBanner = null,
                            errorBanner = err.localizedMessage ?: "Voice command processing failed"
                        )
                    }
                }
                com.example.data.voice.JarvisVoiceStateMachine.releaseForegroundMic("FOREGROUND_MIC")
            }
        } else {
            engine.startRecording(
                scope = viewModelScope,
                enableAutoSilenceStop = true,
                onAutoSilenceDetected = {
                    if (_uiState.value.isRecordingAudio) {
                        toggleAudioRecordVoiceCapture(
                            onNavigateToVault = onNavigateToVault,
                            onSkillTriggered = onSkillTriggered
                        )
                    }
                }
            )
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isRecordingAudio = true,
                            errorBanner = null,
                            statusBanner = if (it.isEnrollingOwnerVoice)
                                "Speak 'Hey Jarvis, unlock and execute my commands'…"
                            else
                                "Listening (Auto-stops when you finish speaking)…"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isRecordingAudio = false,
                            isEnrollingOwnerVoice = false,
                            errorBanner = err.localizedMessage ?: "Microphone permission required"
                        )
                    }
                }
        }
    }

    /**
     * Summarizes a [VaultNote] via [GeminiService] and reads it aloud using the Android [android.speech.tts.TextToSpeech] engine.
     */
    fun readNoteSummaryAloud(note: VaultNote) {
        if (_uiState.value.speakingNoteId == note.id && _uiState.value.isSpeakingTts) {
            stopTts()
            return
        }
        refreshHardwareTelemetry()
        val state = _uiState.value
        if (state.privacyMode == PrivacyMode.PUBLIC_SAFE) {
            _uiState.update { it.copy(statusBanner = "Public Mute active — voice output suppressed") }
            return
        }
        if (state.privacyMode == PrivacyMode.HEADPHONES_ONLY && !state.hardwareTelemetry.isHeadsetConnected) {
            _uiState.update { it.copy(statusBanner = "Connect headphones for voice output in Headphones-Only mode") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSpeakingTts = true,
                    speakingNoteId = note.id,
                    ttsStatusMessage = "Reading ${note.fileName}…"
                )
            }
            val summaryText = geminiService.summarizeNoteForSpeech(note).getOrElse {
                "${note.title}. ${note.content.take(350)}"
            }
            speakTextViaAndroidTtsEngine(summaryText, noteId = note.id)
        }
    }

    fun speakMessageWithTts(text: String) {
        refreshHardwareTelemetry()
        val state = _uiState.value
        if (state.privacyMode == PrivacyMode.PUBLIC_SAFE) {
            _uiState.update { it.copy(statusBanner = "Public Mute active — voice output suppressed") }
            return
        }
        if (state.privacyMode == PrivacyMode.HEADPHONES_ONLY && !state.hardwareTelemetry.isHeadsetConnected) {
            _uiState.update { it.copy(statusBanner = "Connect headphones for voice output in Headphones-Only mode") }
            return
        }
        speakTextViaAndroidTtsEngine(text, noteId = null)
    }

    private fun speakTextViaAndroidTtsEngine(text: String, noteId: String?) {
        val engine = voiceEngine
        if (engine != null) {
            engine.speakWithAndroidTts(text) { speaking ->
                _uiState.update {
                    it.copy(
                        isSpeakingTts = speaking,
                        speakingNoteId = if (speaking) noteId else null,
                        ttsStatusMessage = if (speaking) "Reading aloud…" else null
                    )
                }
            }
        } else {
            viewModelScope.launch {
                aiService.speakWithGeminiTts(text) { speaking, errorMsg ->
                    _uiState.update {
                        it.copy(
                            isSpeakingTts = speaking,
                            speakingNoteId = if (speaking) noteId else null,
                            ttsStatusMessage = if (speaking) "Voice Active" else null,
                            errorBanner = errorMsg ?: it.errorBanner
                        )
                    }
                }
            }
        }
    }

    fun stopTts() {
        voiceEngine?.stopSpeaking()
        aiService.stopAudioPlayback()
        _uiState.update {
            it.copy(
                isSpeakingTts = false,
                speakingNoteId = null,
                ttsStatusMessage = null
            )
        }
    }

    @OptIn(PublicPreviewAPI::class)
    fun connectLiveSession(startAudioMic: Boolean) {
        if (_uiState.value.isLiveConnecting || _uiState.value.isLiveConnected) return
        val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()
        val currentSkills = (skillsState.value as? DataState.Success)?.data.orEmpty()

        // Ensure foreground AudioRecord and TTS are stopped and acquire exclusive Live Voice state
        voiceEngine?.cancelRecording()
        stopTts()
        if (startAudioMic) {
            com.example.data.voice.JarvisVoiceStateMachine.acquireForegroundMic(
                ownerTag = "LIVE_VOICE",
                isLiveDuplex = true
            )
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLiveConnecting = true,
                    liveStatusText = "Connecting…",
                    errorBanner = null
                )
            }
            try {
                val liveModel = aiService.createLiveModel(
                    vaultNotes = currentNotes,
                    skills = currentSkills,
                    audioModality = startAudioMic
                )
                val session = withTimeout(30_000L) {
                    liveModel.connect()
                }
                activeLiveSession = session

                if (startAudioMic) {
                    session.startAudioConversation(
                        functionCallHandler = null,
                        transcriptHandler = { inputTranscript, outputTranscript ->
                            val inText = inputTranscript?.text.orEmpty().trim()
                            val outText = outputTranscript?.text.orEmpty().trim()
                            if (inText.isNotEmpty() &&
                                com.example.data.voice.JarvisVoiceStateMachine.shouldProcessRecognizedCommand(inText)
                            ) {
                                appendLiveTranscript("YOU", inText)
                                // Execute phone actions (open Instagram, WhatsApp, Sentry, Beacon, Screenshot, Stop) during Live Voice
                                executeKeywordTrigger(inText)
                            }
                            if (outText.isNotEmpty()) {
                                appendLiveTranscript("J.A.R.V.I.S.", outText)
                            }
                        },
                        enableInterruptions = true
                    )
                    _uiState.update {
                        it.copy(
                            isLiveConnecting = false,
                            isLiveConnected = true,
                            isLiveMicActive = true,
                            liveStatusText = "Online · Listening (Echo Guard Active)"
                        )
                    }
                } else {
                    startReceivingLiveMessages(session)
                    _uiState.update {
                        it.copy(
                            isLiveConnecting = false,
                            isLiveConnected = true,
                            isLiveMicActive = false,
                            liveStatusText = "Online"
                        )
                    }
                }
            } catch (e: CancellationException) {
                com.example.data.voice.JarvisVoiceStateMachine.releaseForegroundMic("LIVE_VOICE")
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live connection failed", e)
                com.example.data.voice.JarvisVoiceStateMachine.releaseForegroundMic("LIVE_VOICE")
                _uiState.update {
                    it.copy(
                        isLiveConnecting = false,
                        isLiveConnected = false,
                        isLiveMicActive = false,
                        liveStatusText = "Standby",
                        errorBanner = e.localizedMessage ?: "Connection failed"
                    )
                }
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    private fun startReceivingLiveMessages(session: LiveSession) {
        liveReceiveJob?.cancel()
        liveReceiveJob = viewModelScope.launch {
            val buffer = StringBuilder()
            try {
                session.receive().collect { message ->
                    val (chunk, turnDone) = aiService.extractLiveMessageText(message)
                    if (chunk.isNotEmpty()) {
                        buffer.append(chunk)
                    }
                    if (turnDone && buffer.isNotEmpty()) {
                        appendLiveTranscript("J.A.R.V.I.S.", buffer.toString().trim())
                        buffer.clear()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Live receive stream ended: ${e.message}")
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    fun sendLiveTextPrompt(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        val session = activeLiveSession
        if (session == null || !_uiState.value.isLiveConnected) {
            _uiState.update { it.copy(errorBanner = "Start Live Voice first.") }
            return
        }
        appendLiveTranscript("YOU", trimmed)
        viewModelScope.launch {
            try {
                session.send(trimmed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send message to LiveSession", e)
                _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to send message") }
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    fun disconnectLiveSession() {
        liveReceiveJob?.cancel()
        liveReceiveJob = null
        val session = activeLiveSession
        activeLiveSession = null
        com.example.data.voice.JarvisVoiceStateMachine.releaseForegroundMic("LIVE_VOICE")
        viewModelScope.launch {
            try {
                session?.stopAudioConversation()
                session?.close()
            } catch (ignored: Exception) {
            } finally {
                _uiState.update {
                    it.copy(
                        isLiveConnected = false,
                        isLiveConnecting = false,
                        isLiveMicActive = false,
                        liveStatusText = "Standby"
                    )
                }
            }
        }
    }

    private fun appendLiveTranscript(speaker: String, text: String) {
        _uiState.update { state ->
            state.copy(
                liveTranscripts = (state.liveTranscripts + LiveTranscriptItem(speaker = speaker, text = text)).takeLast(40)
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceEngine?.release()
        aiService.stopAudioPlayback()
        systemController?.stopAllSystemJobs()
        disconnectLiveSession()
    }
}
