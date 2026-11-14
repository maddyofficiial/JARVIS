package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.ChatMessage
import com.example.data.model.JarvisEngineMode
import com.example.data.model.Skill
import com.example.data.model.VaultNote
import com.example.ui.components.BatteryMonitor
import com.example.ui.components.Jarvis3DProceduralCore
import com.example.ui.components.JarvisAnimationManager
import com.example.ui.components.JarvisCoreState
import com.example.ui.components.PowerOptimizationDashboardCard
import com.example.ui.components.VisualEffectsMode
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisPurple
import com.example.ui.viewmodel.DataState
import com.example.ui.viewmodel.JarvisUiState
import androidx.compose.ui.platform.LocalView

import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Bolt
import android.os.Build
import com.example.data.local.CachedVoiceCommandEntity
import com.example.data.local.TaskExecutionHistoryEntity

@Composable
fun EngineScreen(
    uiState: JarvisUiState,
    chatState: DataState<List<ChatMessage>>,
    skillsState: DataState<List<Skill>>,
    vaultState: DataState<List<VaultNote>>,
    cachedVoiceCommands: List<CachedVoiceCommandEntity> = emptyList(),
    recentTaskHistory: List<TaskExecutionHistoryEntity> = emptyList(),
    onSelectEngineMode: (JarvisEngineMode) -> Unit,
    onToggleSearchGrounding: () -> Unit,
    onToggleMapsGrounding: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onSpeakText: (String) -> Unit,
    onStopTts: () -> Unit,
    onClearHistory: () -> Unit,
    onNavigateToVault: () -> Unit,
    onToggleAudioRecordVoice: () -> Unit = {},
    onOpenLiveVoiceTab: () -> Unit = {},
    onStartLiveVoiceSession: () -> Unit = {},
    onSelectVisualEffectsMode: (VisualEffectsMode) -> Unit = {},
    onToggleAlwaysOnWake: (Boolean) -> Unit = {},
    onEnrollOwnerVoice: () -> Unit = {},
    onToggleOwnerVoiceLock: (Boolean) -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit = {},
    onToggleFloatingOverlay: () -> Unit = {},
    onToggleSentryMode: () -> Unit = {},
    onTriggerBeacon: () -> Unit = {},
    onOpenPermissionsGuide: () -> Unit = {},
    onCycleVoiceStrictness: () -> Unit = {},
    onRunSystemDiagnosticReport: () -> Unit = {},
    onStartQuickTimer: (Int) -> Unit = {},
    onStartFocusPomodoro: () -> Unit = {},
    onProcessClipboardWithAi: (String) -> Unit = {},
    onOpenDirectWhatsAppNumber: (String, String) -> Unit = { _, _ -> },
    onAdjustBrightness: (Int) -> Unit = {},
    onTriggerSosEmergency: () -> Unit = {},
    onAuthenticateBiometric: () -> Unit = {},
    onToggleVaultBiometricGate: () -> Unit = {},
    onReportBatteryPowerWithAi: () -> Unit = {},
    onOptimizeAndCloseHighDrainApps: (String?) -> Unit = {},
    onTogglePowerSavingMode: () -> Unit = {},
    onOpenSystemBatterySaverSettings: () -> Unit = {},
    onExecuteCachedCommand: (CachedVoiceCommandEntity) -> Unit = {},
    onClearTaskHistory: () -> Unit = {}
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val animationManager = remember { JarvisAnimationManager() }
    var promptInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val messages = (chatState as? DataState.Success)?.data.orEmpty()
    val skills = (skillsState as? DataState.Success)?.data.orEmpty()

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            animationManager.triggerMicrophoneHaptic(hostView, activating = true)
            onToggleAudioRecordVoice()
        }
    }

    val liveVoicePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            animationManager.triggerMicrophoneHaptic(hostView, activating = true)
            onStartLiveVoiceSession()
        }
    }

    val allPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onOpenPermissionsGuide()
    }

    val wakePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleAlwaysOnWake(!uiState.isAlwaysOnWakeEnabled)
        }
    }

    val handleMicClick = {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            animationManager.triggerMicrophoneHaptic(hostView, activating = !uiState.isRecordingAudio)
            onToggleAudioRecordVoice()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val handleLiveVoiceClick = {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            animationManager.triggerMicrophoneHaptic(hostView, activating = true)
            onStartLiveVoiceSession()
        } else {
            liveVoicePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val handleGrantAllPermissionsClick = {
        onOpenPermissionsGuide()
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        allPermissionsLauncher.launch(perms.toTypedArray())
    }

    val handleEnrollVoiceClick = {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            animationManager.triggerActionConfirmationHaptic(hostView)
            onEnrollOwnerVoice()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val activeCoreState = when {
        uiState.pendingConfirmation != null -> JarvisCoreState.CONFIRMATION
        uiState.isRecordingAudio || (uiState.recordingAudioLevel > 0.05f && !uiState.isSpeakingTts) ->
            JarvisCoreState.LISTENING
        uiState.isGenerating || uiState.isProcessingVoiceCommand -> JarvisCoreState.THINKING
        uiState.isSpeakingTts || uiState.isLiveConnected -> JarvisCoreState.SPEAKING
        !uiState.hardwareTelemetry.isOnline || uiState.errorBanner != null -> JarvisCoreState.OFFLINE_OR_ERROR
        else -> JarvisCoreState.STANDBY
    }

    LaunchedEffect(uiState.lastKeywordTriggerLabel) {
        if (!uiState.lastKeywordTriggerLabel.isNullOrBlank()) {
            animationManager.triggerActionConfirmationHaptic(hostView)
        }
    }

    LaunchedEffect(messages.size, uiState.streamingText) {
        if (messages.isNotEmpty() || uiState.isGenerating) {
            val targetIndex = (messages.size + if (uiState.isGenerating) 1 else 0).coerceAtLeast(1) - 1
            listState.animateScrollToItem(targetIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Control Header Bar with Unobtrusive BatteryMonitor Status Indicator
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "COMMAND CENTER",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BatteryMonitor(compact = true)

                        if (uiState.isSpeakingTts) {
                            IconButton(
                                onClick = onStopTts,
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("stop_tts_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = "Stop Voice",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        if (messages.isNotEmpty()) {
                            IconButton(
                                onClick = onClearHistory,
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("clear_terminal_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = "Clear",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    JarvisEngineMode.entries.forEach { mode ->
                        val selected = uiState.engineMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = {
                                animationManager.triggerActionConfirmationHaptic(hostView)
                                onSelectEngineMode(mode)
                            },
                            label = {
                                Text(
                                    text = mode.badge,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            leadingIcon = if (mode == JarvisEngineMode.HIGH_THINKING) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Psychology,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (mode == JarvisEngineMode.HIGH_THINKING)
                                    JarvisPurple.copy(alpha = 0.28f)
                                else
                                    MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("engine_mode_${mode.name.lowercase()}")
                        )
                    }

                    FilterChip(
                        selected = uiState.enableSearchGrounding,
                        onClick = onToggleSearchGrounding,
                        label = { Text("Search", style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = JarvisEmerald.copy(alpha = 0.22f),
                            selectedLabelColor = JarvisEmerald
                        ),
                        modifier = Modifier.testTag("toggle_search_grounding")
                    )

                    FilterChip(
                        selected = uiState.enableMapsGrounding,
                        onClick = onToggleMapsGrounding,
                        label = { Text("Maps", style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = JarvisAmber.copy(alpha = 0.22f),
                            selectedLabelColor = JarvisAmber
                        ),
                        modifier = Modifier.testTag("toggle_maps_grounding")
                    )
                }
            }
        }

        // Quick Slash Skills Row
        if (skills.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                skills.forEach { skill ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                animationManager.triggerActionConfirmationHaptic(hostView)
                                onSendPrompt(skill.command)
                            }
                            .testTag("quick_skill_${skill.command.removePrefix("/")}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = skill.command,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = uiState.activeSkillBanner != null || uiState.ttsStatusMessage != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
            ) {
                Text(
                    text = uiState.activeSkillBanner ?: uiState.ttsStatusMessage.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // Conversation Feed
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            item {
                Jarvis3DProceduralCore(
                    coreState = activeCoreState,
                    audioLevel = uiState.recordingAudioLevel,
                    visualEffectsMode = uiState.visualEffectsMode,
                    onSelectVisualEffectsMode = onSelectVisualEffectsMode,
                    onToggleMic = handleMicClick,
                    onOpenLiveVoice = handleLiveVoiceClick,
                    isAlwaysOnWakeEnabled = uiState.isAlwaysOnWakeEnabled,
                    isWakeSleeping = uiState.isWakeSleeping,
                    isOwnerVoiceEnrolled = uiState.isOwnerVoiceEnrolled,
                    isOwnerVoiceOnlyLocked = uiState.isOwnerVoiceOnlyLocked,
                    lastSpeakerMatchPercent = uiState.lastSpeakerMatchPercent,
                    activeModelBadge = uiState.activeModelUsedLabel.ifBlank { uiState.engineMode.badge },
                    onToggleAlwaysOnWake = {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) {
                            onToggleAlwaysOnWake(!uiState.isAlwaysOnWakeEnabled)
                        } else {
                            wakePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onEnrollOwnerVoice = handleEnrollVoiceClick,
                    onToggleOwnerVoiceLock = {
                        if (uiState.isOwnerVoiceEnrolled) {
                            onToggleOwnerVoiceLock(!uiState.isOwnerVoiceOnlyLocked)
                        } else {
                            handleEnrollVoiceClick()
                        }
                    }
                )
            }

            item {
                OsPowerAndPermissionsHubCard(
                    isAccessibilityEnabled = uiState.hardwareTelemetry.isAccessibilityEnabled,
                    isOverlayEnabled = uiState.hardwareTelemetry.isOverlayActive,
                    isSentryArmed = uiState.hardwareTelemetry.isSentryArmed,
                    isLiveConnected = uiState.isLiveConnected,
                    onStartLiveVoice = handleLiveVoiceClick,
                    onGrantAllPermissions = handleGrantAllPermissionsClick,
                    onOpenAccessibility = onOpenAccessibilitySettings,
                    onToggleFloatingOverlay = onToggleFloatingOverlay,
                    onToggleSentry = onToggleSentryMode,
                    onTriggerBeacon = onTriggerBeacon
                )
            }

            item {
                PowerOptimizationDashboardCard(
                    uiState = uiState,
                    cachedVoiceCommands = cachedVoiceCommands,
                    recentTaskHistory = recentTaskHistory,
                    onOptimizeAndCloseHighDrainApps = { pkg ->
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onOptimizeAndCloseHighDrainApps(pkg)
                    },
                    onReportBatteryPowerWithAi = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onReportBatteryPowerWithAi()
                    },
                    onTogglePowerSavingMode = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onTogglePowerSavingMode()
                    },
                    onOpenSystemBatterySaverSettings = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onOpenSystemBatterySaverSettings()
                    },
                    onExecuteCachedCommand = { cmd ->
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onExecuteCachedCommand(cmd)
                    },
                    onClearTaskHistory = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onClearTaskHistory()
                    }
                )
            }

            item {
                CyberneticTelemetryAndCommandDeckCard(
                    uiState = uiState,
                    onEnrollOwnerVoice = handleEnrollVoiceClick,
                    onToggleOwnerVoiceLock = {
                        if (uiState.isOwnerVoiceEnrolled) {
                            onToggleOwnerVoiceLock(!uiState.isOwnerVoiceOnlyLocked)
                        } else {
                            handleEnrollVoiceClick()
                        }
                    },
                    onCycleVoiceStrictness = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onCycleVoiceStrictness()
                    },
                    onRunSystemDiagnosticReport = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onRunSystemDiagnosticReport()
                    },
                    onStartQuickTimer = { secs ->
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onStartQuickTimer(secs)
                    },
                    onStartFocusPomodoro = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onStartFocusPomodoro()
                    },
                    onProcessClipboardWithAi = { mode ->
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onProcessClipboardWithAi(mode)
                    },
                    onOpenDirectWhatsAppNumber = { num, msg ->
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onOpenDirectWhatsAppNumber(num, msg)
                    },
                    onAdjustBrightness = { pct ->
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onAdjustBrightness(pct)
                    },
                    onTriggerSosEmergency = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onTriggerSosEmergency()
                    },
                    onQuickCommand = { cmd ->
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onSendPrompt(cmd)
                    },
                    onAuthenticateBiometric = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onAuthenticateBiometric()
                    },
                    onToggleVaultBiometricGate = {
                        animationManager.triggerActionConfirmationHaptic(hostView)
                        onToggleVaultBiometricGate()
                    }
                )
            }

            if (messages.isEmpty() && !uiState.isGenerating) {
                item {
                    QuickLaunchGridCard(
                        onQuickCommand = {
                            animationManager.triggerActionConfirmationHaptic(hostView)
                            onSendPrompt(it)
                        }
                    )
                }
            }

            items(messages, key = { it.id.ifBlank { it.hashCode().toString() } }) { message ->
                TerminalMessageCard(
                    message = message,
                    onSpeak = { onSpeakText(message.content) }
                )
            }

            if (uiState.isGenerating) {
                item {
                    StreamingTerminalCard(
                        streamingText = uiState.streamingText,
                        streamingThoughts = uiState.streamingThoughts,
                        streamingGrounding = uiState.streamingGrounding
                    )
                }
            }
        }

        // Bottom Command Input + Voice Button + Live Voice Button
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = handleMicClick,
                    enabled = !uiState.isProcessingVoiceCommand,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (uiState.isRecordingAudio)
                            MaterialTheme.colorScheme.error
                        else
                            MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (uiState.isRecordingAudio)
                            MaterialTheme.colorScheme.onError
                        else
                            MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("wispr_voice_dictate_button")
                ) {
                    if (uiState.isProcessingVoiceCommand) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (uiState.isRecordingAudio) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = if (uiState.isRecordingAudio) "Stop Recording" else "Voice Input"
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                IconButton(
                    onClick = handleLiveVoiceClick,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (uiState.isLiveConnected)
                            JarvisEmerald
                        else
                            MaterialTheme.colorScheme.primaryContainer,
                        contentColor = if (uiState.isLiveConnected)
                            MaterialTheme.colorScheme.onPrimary
                        else
                            MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("live_voice_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = "Live Voice"
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                OutlinedTextField(
                    value = promptInput,
                    onValueChange = { promptInput = it },
                    placeholder = {
                        Text(
                            text = "Say 'Jarvis' or speak any command…",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("terminal_prompt_input"),
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(14.dp)
                )

                Spacer(modifier = Modifier.width(8.dp))

                IconButton(
                    onClick = {
                        if (promptInput.isNotBlank() && !uiState.isGenerating) {
                            animationManager.triggerActionConfirmationHaptic(hostView)
                            val toSend = promptInput
                            promptInput = ""
                            onSendPrompt(toSend)
                        }
                    },
                    enabled = promptInput.isNotBlank() && !uiState.isGenerating,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("terminal_send_button")
                ) {
                    if (uiState.isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OsPowerAndPermissionsHubCard(
    isAccessibilityEnabled: Boolean,
    isOverlayEnabled: Boolean,
    isSentryArmed: Boolean,
    isLiveConnected: Boolean,
    onStartLiveVoice: () -> Unit,
    onGrantAllPermissions: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onToggleFloatingOverlay: () -> Unit,
    onToggleSentry: () -> Unit,
    onTriggerBeacon: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        ),
        border = BorderStroke(
            1.dp,
            if (isAccessibilityEnabled) JarvisEmerald.copy(alpha = 0.5f) else JarvisAmber.copy(alpha = 0.7f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = if (isAccessibilityEnabled) JarvisEmerald else JarvisAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "FULL-POWER OS & PERMISSIONS HUB",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onGrantAllPermissions() }
                        .testTag("grant_all_permissions_button")
                ) {
                    Text(
                        text = "Allow All Permissions",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Accessibility Status Banner (Required for Screenshot, Scroll, Lock Screen & WhatsApp Auto-Send)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenAccessibility() }
                    .testTag("accessibility_power_toggle"),
                color = if (isAccessibilityEnabled)
                    JarvisEmerald.copy(alpha = 0.16f)
                else
                    JarvisAmber.copy(alpha = 0.18f),
                border = BorderStroke(
                    1.dp,
                    if (isAccessibilityEnabled) JarvisEmerald else JarvisAmber
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isAccessibilityEnabled)
                                "Accessibility Control: ACTIVE (100% Access)"
                            else
                                "Enable 'Jarvis OS' Accessibility (Tap Here)",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isAccessibilityEnabled) JarvisEmerald else JarvisAmber,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Required for Screenshot, Scroll, Lock Screen & WhatsApp Chat Auto-Send",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (isAccessibilityEnabled) "READY" else "ENABLE",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isAccessibilityEnabled) JarvisEmerald else JarvisAmber,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Quick OS Power Chips Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = isLiveConnected,
                    onClick = onStartLiveVoice,
                    label = { Text(if (isLiveConnected) "Live Voice: ON" else "Live Voice AI") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("hub_live_voice_chip")
                )

                FilterChip(
                    selected = isOverlayEnabled,
                    onClick = onToggleFloatingOverlay,
                    label = { Text(if (isOverlayEnabled) "Floating HUD: ON" else "Floating HUD Overlay") },
                    modifier = Modifier.testTag("hub_floating_overlay_chip")
                )

                FilterChip(
                    selected = isSentryArmed,
                    onClick = onToggleSentry,
                    label = { Text(if (isSentryArmed) "Sentry Guard: ARMED" else "Arm Sentry Guard") },
                    modifier = Modifier.testTag("hub_sentry_chip")
                )

                FilterChip(
                    selected = false,
                    onClick = onTriggerBeacon,
                    label = { Text("100% Audio Beacon") },
                    modifier = Modifier.testTag("hub_beacon_chip")
                )
            }
        }
    }
}

@Composable
private fun QuickLaunchGridCard(
    onQuickCommand: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "VOICE & SYSTEM TRIGGERS",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))

            val starterCommands = listOf(
                "Open WhatsApp" to "Launch WhatsApp / Send Msg",
                "Open Instagram and search" to "Instagram Search / Story / Reels",
                "Jarvis system report" to "Full Spoken Hardware & Thermal Report",
                "5 minute ka timer laga" to "Start 5-Min Countdown Timer",
                "Focus mode start" to "25-Min Focus Pomodoro + Vibrate",
                "Clipboard summarize kr" to "AI Summarize Copied Clipboard",
                "Activate Sentry Mode" to "Anti-Theft Motion Sentry",
                "Where are you Jarvis" to "100% Audio & Strobe Beacon",
                "Floating overlay" to "System-Wide Arc-Reactor HUD",
                "Take screenshot" to "Capture System Screenshot",
                "/wallpaper Arc Reactor Cyan AMOLED HUD" to "Apply Arc Reactor Wallpaper"
            )

            starterCommands.forEach { (cmd, label) ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onQuickCommand(cmd) },
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = cmd,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CyberneticTelemetryAndCommandDeckCard(
    uiState: JarvisUiState,
    onEnrollOwnerVoice: () -> Unit,
    onToggleOwnerVoiceLock: () -> Unit,
    onCycleVoiceStrictness: () -> Unit,
    onRunSystemDiagnosticReport: () -> Unit,
    onStartQuickTimer: (Int) -> Unit,
    onStartFocusPomodoro: () -> Unit,
    onProcessClipboardWithAi: (String) -> Unit,
    onOpenDirectWhatsAppNumber: (String, String) -> Unit,
    onAdjustBrightness: (Int) -> Unit,
    onTriggerSosEmergency: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onAuthenticateBiometric: () -> Unit = {},
    onToggleVaultBiometricGate: () -> Unit = {}
) {
    val diag = uiState.deepDiagnostics
    var showDirectWhatsAppDialog by remember { mutableStateOf(false) }
    var directPhoneInput by remember { mutableStateOf("") }
    var directMsgInput by remember { mutableStateOf("") }

    if (showDirectWhatsAppDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDirectWhatsAppDialog = false },
            title = { Text("Direct WhatsApp (Unsaved Number)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Open a WhatsApp chat directly without saving the phone number to Contacts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = directPhoneInput,
                        onValueChange = { directPhoneInput = it },
                        label = { Text("10-Digit Mobile Number") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = directMsgInput,
                        onValueChange = { directMsgInput = it },
                        label = { Text("Optional Message") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(
                    onClick = {
                        if (directPhoneInput.isNotBlank()) {
                            onOpenDirectWhatsAppNumber(directPhoneInput, directMsgInput)
                            showDirectWhatsAppDialog = false
                        }
                    }
                ) {
                    Text("Open WhatsApp")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showDirectWhatsAppDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Strict 24D MFCC + Formant + Pitch Voice Biometric Security Header
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (uiState.isOwnerVoiceOnlyLocked)
                    JarvisEmerald.copy(alpha = 0.16f)
                else
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(
                    1.dp,
                    if (uiState.isOwnerVoiceOnlyLocked) JarvisEmerald else MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (uiState.isOwnerVoiceOnlyLocked)
                                    "OWNER VOICE LOCK: ACTIVE (${uiState.voiceStrictnessPercent}% STRICT)"
                                else
                                    "24D MFCC + PITCH VOICE BIOMETRIC SHIELD",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (uiState.isOwnerVoiceOnlyLocked) JarvisEmerald else MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (uiState.isOwnerVoiceEnrolled) {
                                    val pitchInfo = if (uiState.enrolledPitchHz > 0) "Pitch ${uiState.enrolledPitchHz}Hz · " else ""
                                    val matchInfo = uiState.lastSpeakerMatchPercent?.let { "Last Match $it% · " }.orEmpty()
                                    "${pitchInfo}${matchInfo}Rejects other people's voices"
                                } else {
                                    "Auto-calibrates on your first command or tap 'Train My Voice'"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onCycleVoiceStrictness() }
                                .testTag("voice_strictness_button")
                        ) {
                            Text(
                                text = "Strict: ${uiState.voiceStrictnessPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (uiState.isOwnerVoiceOnlyLocked)
                                JarvisEmerald.copy(alpha = 0.24f)
                            else
                                MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onToggleOwnerVoiceLock() }
                                .testTag("owner_voice_lock_card_btn")
                        ) {
                            Text(
                                text = if (uiState.isOwnerVoiceOnlyLocked) "Only My Voice: ON" else "Enable Only My Voice",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (uiState.isOwnerVoiceOnlyLocked) JarvisEmerald else MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onEnrollOwnerVoice() }
                                .testTag("retrain_owner_voice_btn")
                        ) {
                            Text(
                                text = if (uiState.calibrationSummary.isThirtySecondCalibrated)
                                    "30s Voice Calibrated"
                                else
                                    "30s Voice Calibration",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // BiometricPrompt Hardware Identity & Vault Security Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (uiState.biometricSecurityState.isVaultBiometricGateEnabled)
                                JarvisEmerald.copy(alpha = 0.22f)
                            else
                                MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (uiState.biometricSecurityState.isVaultBiometricGateEnabled)
                                    JarvisEmerald
                                else
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onToggleVaultBiometricGate() }
                                .testTag("vault_biometric_gate_toggle_btn")
                        ) {
                            Text(
                                text = if (uiState.biometricSecurityState.isVaultBiometricGateEnabled)
                                    "Biometric Vault Lock: ON"
                                else
                                    "Arm BiometricPrompt Vault Lock",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.biometricSecurityState.isVaultBiometricGateEnabled)
                                    JarvisEmerald
                                else
                                    MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onAuthenticateBiometric() }
                                .testTag("verify_biometric_identity_btn")
                        ) {
                            Text(
                                text = if (uiState.biometricSecurityState.isIdentityVerifiedSession)
                                    "Biometric Verified"
                                else
                                    "Verify Identity",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            // 2. Live Hardware, Thermal, RAM, Storage, Network & 3-Axis G-Force Telemetry Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIVE TELEMETRY & 12-FEATURE DECK",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${diag.batteryTempCelsius}°C · RAM ${diag.ramUsagePercent}% · ${diag.gForceMagnitude}G",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisEmerald,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryMetricBadge(
                    title = "THERMAL / VOLT",
                    value = "${diag.batteryTempCelsius}°C · ${diag.batteryVoltageMv}mV",
                    sub = diag.chargingSourceLabel
                )
                TelemetryMetricBadge(
                    title = "MEMORY (RAM)",
                    value = "${diag.ramUsedGb}/${diag.ramTotalGb} GB",
                    sub = "${diag.ramUsagePercent}% Used"
                )
                TelemetryMetricBadge(
                    title = "STORAGE",
                    value = "${diag.storageFreeGb} GB Free",
                    sub = "of ${diag.storageTotalGb} GB"
                )
                TelemetryMetricBadge(
                    title = "NETWORK / IP",
                    value = "${diag.networkTransportLabel} · ${diag.networkDownlinkMbps}Mbps",
                    sub = diag.localIpAddress
                )
                TelemetryMetricBadge(
                    title = "3-AXIS SENSOR",
                    value = "${diag.gForceMagnitude} G-Force",
                    sub = "${diag.deviceTiltDegrees}° Tilt"
                )
            }

            // 3. 12-Feature Interactive Cybernetic Command Deck Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DeckActionChip("1. System Report", onClick = onRunSystemDiagnosticReport)
                DeckActionChip("2. 5m Timer", onClick = { onStartQuickTimer(300) })
                DeckActionChip("3. 25m Focus Mode", onClick = onStartFocusPomodoro)
                DeckActionChip("4. AI Clipboard Summary", onClick = { onProcessClipboardWithAi("SUMMARIZE") })
                DeckActionChip("5. Save Clipboard to Vault", onClick = { onProcessClipboardWithAi("SAVE_VAULT") })
                DeckActionChip("6. Unsaved WhatsApp #", onClick = { showDirectWhatsAppDialog = true })
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DeckActionChip("7. Brightness 100%", onClick = { onAdjustBrightness(100) })
                DeckActionChip("8. Night Dim 20%", onClick = { onAdjustBrightness(20) })
                DeckActionChip("9. Screenshot", onClick = { onQuickCommand("Take screenshot") })
                DeckActionChip("10. Auto-Scroll Cruise", onClick = { onQuickCommand("Cruise scroll") })
                DeckActionChip("11. Lock Screen", onClick = { onQuickCommand("Lock screen") })
                DeckActionChip("12. SOS Emergency", isAlert = true, onClick = onTriggerSosEmergency)
            }
        }
    }
}

@Composable
private fun TelemetryMetricBadge(
    title: String,
    value: String,
    sub: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeckActionChip(
    label: String,
    isAlert: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isAlert)
            MaterialTheme.colorScheme.errorContainer
        else
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(
            1.dp,
            if (isAlert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isAlert) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun TerminalMessageCard(
    message: ChatMessage,
    onSpeak: () -> Unit
) {
    val isUser = message.role == "user"
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isUser)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else
                MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            1.dp,
            if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (isUser) MaterialTheme.colorScheme.primary else JarvisEmerald
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isUser) "YOU" else "J.A.R.V.I.S.",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isUser) MaterialTheme.colorScheme.primary else JarvisEmerald,
                        fontWeight = FontWeight.Bold
                    )
                    if (message.skillCommand.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = message.skillCommand,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (!isUser) {
                    IconButton(
                        onClick = onSpeak,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Speak",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = message.content,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (message.groundingSummary.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, JarvisEmerald.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "SOURCES",
                            style = MaterialTheme.typography.labelMedium,
                            color = JarvisEmerald
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = message.groundingSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingTerminalCard(
    streamingText: String,
    streamingThoughts: String,
    streamingGrounding: List<String>
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "J.A.R.V.I.S.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (streamingThoughts.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = JarvisPurple.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, JarvisPurple.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = streamingThoughts,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (streamingText.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = streamingText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (streamingGrounding.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = streamingGrounding.joinToString("\n"),
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisEmerald
                )
            }
        }
    }
}

@Composable
private fun BatteryHealthAndRoomCommandCacheCard(
    uiState: JarvisUiState,
    cachedVoiceCommands: List<CachedVoiceCommandEntity>,
    recentTaskHistory: List<TaskExecutionHistoryEntity>,
    onReportBatteryPowerWithAi: () -> Unit,
    onTogglePowerSavingMode: () -> Unit,
    onOpenSystemBatterySaverSettings: () -> Unit,
    onExecuteCachedCommand: (CachedVoiceCommandEntity) -> Unit,
    onClearTaskHistory: () -> Unit
) {
    val snap = uiState.batteryHealthSnapshot
    val isPowerSaveReduced = uiState.visualEffectsMode == VisualEffectsMode.BATTERY_SAVER ||
        snap.isJarvisPowerSaverActive ||
        snap.isSystemBatterySaverOn
    val statusColor = when {
        snap.isThermalWarning || snap.levelPercent <= 10 -> MaterialTheme.colorScheme.error
        snap.isLowBatteryAlert -> JarvisAmber
        snap.isCharging -> JarvisEmerald
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("battery_health_and_room_cache_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        ),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header: Battery Health & AI Power Advisor
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isPowerSaveReduced) Icons.Default.BatterySaver else Icons.Default.BatteryChargingFull,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "BATTERY HEALTH & AI POWER ADVISOR",
                            style = MaterialTheme.typography.labelLarge,
                            color = statusColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${snap.levelPercent}% · ${snap.statusLabel} · Health: ${snap.healthConditionLabel} (${snap.technology})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "${"%.1f".format(snap.temperatureCelsius)}°C · ${snap.voltageMillivolts}mV",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Telemetry metrics bar (Current mA, Capacity mAh, Drain Rate %/hr, Est Remaining)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Current: ${snap.currentNowMilliamps}mA (Avg ${snap.averageCurrentMilliamps}mA)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (snap.chargeCounterMah > 0) "Counter: ${snap.chargeCounterMah}mAh" else "Drain: ${"%.1f".format(snap.estimatedDrainPercentPerHour)}%/hr",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    val primarySuggestion = snap.powerSavingSuggestions.firstOrNull()
                        ?: "${snap.formattedRemainingTime} · Drain ~${"%.1f".format(snap.estimatedDrainPercentPerHour)}%/hr"
                    Text(
                        text = primarySuggestion,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (snap.isLowBatteryAlert) JarvisAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // AI Power Status & Power-Saving Action Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = false,
                    onClick = onReportBatteryPowerWithAi,
                    label = { Text("AI Power Status Report") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("ai_battery_report_button")
                )

                FilterChip(
                    selected = isPowerSaveReduced,
                    onClick = onTogglePowerSavingMode,
                    label = {
                        Text(
                            if (isPowerSaveReduced) "Jarvis Power-Saver: ON (30 FPS)" else "Enable Jarvis Power-Saver"
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.BatterySaver,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = JarvisEmerald.copy(alpha = 0.22f),
                        selectedLabelColor = JarvisEmerald
                    ),
                    modifier = Modifier.testTag("jarvis_power_saver_toggle_chip")
                )

                FilterChip(
                    selected = snap.isSystemBatterySaverOn,
                    onClick = onOpenSystemBatterySaverSettings,
                    label = { Text(if (snap.isSystemBatterySaverOn) "OS Battery Saver: ON" else "OS Battery Saver Settings") },
                    modifier = Modifier.testTag("os_battery_saver_settings_chip")
                )
            }

            // Room Cached Critical Voice Commands (Instant Recall & Offline Execution)
            if (cachedVoiceCommands.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ROOM CACHED VOICE COMMANDS (INSTANT OFFLINE RECALL)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${cachedVoiceCommands.size} cached",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisEmerald
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    cachedVoiceCommands.take(10).forEach { cachedCmd ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (cachedCmd.isPinnedCritical) JarvisEmerald.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onExecuteCachedCommand(cachedCmd) }
                                .testTag("cached_voice_cmd_${cachedCmd.normalizedCommandKey.replace(" ", "_")}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = cachedCmd.displayPhrase,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (cachedCmd.isPinnedCritical)
                                        JarvisEmerald.copy(alpha = 0.18f)
                                    else
                                        MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = if (cachedCmd.isPinnedCritical) "OFFLINE · ${cachedCmd.hitCount}x" else "${cachedCmd.hitCount}x",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (cachedCmd.isPinnedCritical) JarvisEmerald else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Room Recent Task Execution History
            if (recentTaskHistory.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "ROOM TASK EXECUTION HISTORY (${recentTaskHistory.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onClearTaskHistory() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("clear_room_task_history_button")
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    recentTaskHistory.take(4).forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.spokenOrTypedCommand,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = entry.resultSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (entry.executedOffline)
                                        JarvisAmber.copy(alpha = 0.2f)
                                    else
                                        JarvisEmerald.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = buildString {
                                            append(if (entry.executedOffline) "OFFLINE" else entry.actionCategory.take(10))
                                            if (entry.batteryLevelAtRun in 0..100) {
                                                append(" · ${entry.batteryLevelAtRun}%")
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.executedOffline) JarvisAmber else JarvisEmerald,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

