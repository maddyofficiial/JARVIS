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
import com.example.ui.components.VisualEffectsMode
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisPurple
import com.example.ui.viewmodel.DataState
import com.example.ui.viewmodel.JarvisUiState
import androidx.compose.ui.platform.LocalView

@Composable
fun EngineScreen(
    uiState: JarvisUiState,
    chatState: DataState<List<ChatMessage>>,
    skillsState: DataState<List<Skill>>,
    vaultState: DataState<List<VaultNote>>,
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
    onSelectVisualEffectsMode: (VisualEffectsMode) -> Unit = {},
    onToggleAlwaysOnWake: (Boolean) -> Unit = {},
    onEnrollOwnerVoice: () -> Unit = {},
    onToggleOwnerVoiceLock: (Boolean) -> Unit = {}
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
        uiState.isRecordingAudio -> JarvisCoreState.LISTENING
        uiState.isGenerating || uiState.isProcessingVoiceCommand -> JarvisCoreState.THINKING
        uiState.isSpeakingTts || uiState.isLiveConnected -> JarvisCoreState.SPEAKING
        !uiState.hardwareTelemetry.isOnline || uiState.errorBanner != null -> JarvisCoreState.OFFLINE_OR_ERROR
        else -> JarvisCoreState.STANDBY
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
                    onOpenLiveVoice = onOpenLiveVoiceTab,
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

        // Bottom Command Input + Voice Button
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
                "Activate Sentry Mode" to "Anti-Theft Motion Sentry",
                "Where are you Jarvis" to "100% Audio & Strobe Beacon",
                "Floating overlay" to "System-Wide Arc-Reactor HUD",
                "Take screenshot" to "Capture System Screenshot",
                "Reset memory" to "Purge Legacy Notes · Fresh OS",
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
