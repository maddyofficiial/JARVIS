package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.GeminiService
import com.example.data.ai.JarvisAiService
import com.example.data.ai.VaultIntelligenceBrief
import com.example.data.model.ChatMessage
import com.example.data.model.JarvisEngineMode
import com.example.data.model.Skill
import com.example.data.model.VaultNote
import com.example.data.repository.JarvisVaultRepository
import com.example.data.system.JarvisSystemController
import com.example.data.system.SystemHardwareTelemetry
import com.example.data.system.WallpaperTarget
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
    val enableSearchGrounding: Boolean = false,
    val enableMapsGrounding: Boolean = false,
    val isGenerating: Boolean = false,
    val streamingText: String = "",
    val streamingThoughts: String = "",
    val streamingGrounding: List<String> = emptyList(),
    val activeSkillBanner: String? = null,
    val isSpeakingTts: Boolean = false,
    val ttsStatusMessage: String? = null,
    val isBuildingSkill: Boolean = false,
    val isCompilingInterview: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    // Vault Dashboard search, sort & GeminiService state
    val vaultSearchQuery: String = "",
    val vaultSortOrder: VaultSortOrder = VaultSortOrder.MOST_RECENT,
    val vaultBrief: VaultIntelligenceBrief? = null,
    val isGeneratingVaultBrief: Boolean = false,
    val enhancingNoteId: String? = null,
    val vaultTaskResult: String? = null,
    val isRunningVaultTask: Boolean = false,
    // System & Wallpaper Studio state (S01-S18)
    val hardwareTelemetry: SystemHardwareTelemetry = SystemHardwareTelemetry(),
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
    private val systemController: JarvisSystemController? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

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

    init {
        refreshHardwareTelemetry()
        viewModelScope.launch {
            repository.ensureStarterFoundationSeeded()
                .onFailure { e ->
                    Log.w(TAG, "Failed to seed starter vault foundation", e)
                }
        }
    }

    fun refreshHardwareTelemetry() {
        val controller = systemController ?: return
        _uiState.update { it.copy(hardwareTelemetry = controller.readTelemetry()) }
    }

    fun setEngineMode(mode: JarvisEngineMode) {
        _uiState.update { it.copy(engineMode = mode, errorBanner = null) }
    }

    fun toggleSearchGrounding() {
        _uiState.update { it.copy(enableSearchGrounding = !it.enableSearchGrounding, errorBanner = null) }
    }

    fun toggleMapsGrounding() {
        _uiState.update { it.copy(enableMapsGrounding = !it.enableMapsGrounding, errorBanner = null) }
    }

    fun dismissBanners() {
        _uiState.update { it.copy(statusBanner = null, errorBanner = null) }
    }

    fun setVaultSearchQuery(query: String) {
        _uiState.update { it.copy(vaultSearchQuery = query) }
    }

    fun setVaultSortOrder(order: VaultSortOrder) {
        _uiState.update { it.copy(vaultSortOrder = order) }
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
                            statusBanner = "Wallpaper applied to ${item.target.label}"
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
                            statusBanner = "Previous wallpaper restored"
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
                _uiState.update { it.copy(statusBanner = if (isOn) "Torch ON" else "Torch OFF") }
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
                _uiState.update { it.copy(statusBanner = "Volume set to $applied%") }
            }
    }

    fun runSystemProtocol(protocolName: String) {
        val controller = systemController ?: return
        viewModelScope.launch {
            controller.executeProtocol(protocolName)
                .onSuccess { summary ->
                    refreshHardwareTelemetry()
                    _uiState.update { it.copy(statusBanner = summary) }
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
            it.copy(statusBanner = if (active) "Security Siren & Strobe Active" else "Security Siren Disengaged")
        }
    }

    private suspend fun executeLocalSystemSkillIfMatched(rawInput: String): String? {
        val controller = systemController ?: return null
        val lower = rawInput.lowercase().trim()
        return when {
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
                if (active) "Emergency Siren & Strobe activated." else "Emergency Siren stopped."
            }
            lower.startsWith("/call") -> {
                val arg = rawInput.removePrefix("/call").trim()
                controller.placeCallOrOpenDialer(arg, speakerphone = true).getOrNull()
            }
            lower.startsWith("/message") -> {
                val arg = rawInput.removePrefix("/message").trim().ifBlank { "Checking in on our project." }
                controller.sendWhatsAppOrSms("", arg, preferWhatsApp = true).getOrNull()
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
            lower.startsWith("/scroll-pilot") -> {
                val active = controller.toggleCruiseScroll(viewModelScope)
                refreshHardwareTelemetry()
                if (active) "Cruise Auto-Scroll active." else "Cruise Auto-Scroll stopped."
            }
            lower.startsWith("/iot-bridge") -> {
                controller.sendWakeOnLanPacket().getOrNull()
            }
            else -> null
        }
    }

    fun sendPromptOrSkill(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank() || _uiState.value.isGenerating) return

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
        val effectiveModelLabel = stateSnapshot.engineMode.badge

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    streamingText = "",
                    streamingThoughts = "",
                    streamingGrounding = emptyList(),
                    activeSkillBanner = matchedSkill?.let { s -> "${s.command} · ${s.name}" },
                    errorBanner = null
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

            val systemExecutionNote = runCatching { executeLocalSystemSkillIfMatched(trimmed) }.getOrNull()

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
                    _uiState.update {
                        it.copy(
                            streamingText = update.accumulatedText,
                            streamingThoughts = update.thoughtSummary,
                            streamingGrounding = update.groundingLinks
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

                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        streamingText = "",
                        streamingThoughts = "",
                        streamingGrounding = emptyList(),
                        activeSkillBanner = null
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Jarvis generation timed out", e)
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
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        activeSkillBanner = null,
                        errorBanner = e.localizedMessage ?: "Request failed."
                    )
                }
            }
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
                    _uiState.update { it.copy(statusBanner = "Saved $fileName") }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to save note") }
                }
        }
    }

    fun deleteVaultNote(noteId: String) {
        viewModelScope.launch {
            repository.deleteVaultNote(noteId)
                .onFailure { e ->
                    _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to delete note") }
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
                            statusBanner = "Executive Brief ready"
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
                                statusBanner = "Updated ${note.fileName}"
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
                            statusBanner = "Vault profile files updated"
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
                                statusBanner = "Skill ${blueprint.command} saved"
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
                    _uiState.update { it.copy(statusBanner = "Skill $command saved") }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to save skill") }
                }
        }
    }

    fun deleteSkill(skillId: String) {
        viewModelScope.launch {
            repository.deleteSkill(skillId)
        }
    }

    fun clearTerminalHistory() {
        viewModelScope.launch {
            repository.clearChatHistory()
        }
    }

    fun speakMessageWithTts(text: String) {
        viewModelScope.launch {
            aiService.speakWithGeminiTts(text) { speaking, errorMsg ->
                _uiState.update {
                    it.copy(
                        isSpeakingTts = speaking,
                        ttsStatusMessage = if (speaking) "Voice Active" else null,
                        errorBanner = errorMsg ?: it.errorBanner
                    )
                }
            }
        }
    }

    fun stopTts() {
        aiService.stopAudioPlayback()
        _uiState.update { it.copy(isSpeakingTts = false, ttsStatusMessage = null) }
    }

    @OptIn(PublicPreviewAPI::class)
    fun connectLiveSession(startAudioMic: Boolean) {
        if (_uiState.value.isLiveConnecting || _uiState.value.isLiveConnected) return
        val currentNotes = (vaultNotesState.value as? DataState.Success)?.data.orEmpty()
        val currentSkills = (skillsState.value as? DataState.Success)?.data.orEmpty()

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
                            if (inText.isNotEmpty()) {
                                appendLiveTranscript("YOU", inText)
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
                            liveStatusText = "Online · Listening"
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
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live connection failed", e)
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
        aiService.stopAudioPlayback()
        disconnectLiveSession()
    }
}
