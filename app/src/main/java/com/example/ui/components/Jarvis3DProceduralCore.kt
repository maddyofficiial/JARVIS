package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.voice.JarvisVoiceStateMachine
import com.example.ui.gl.JarvisOpenGLCoreView
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisCyan
import com.example.ui.theme.JarvisEmerald

enum class VisualEffectsMode(val label: String) {
    HIGH("High 3D"),
    BALANCED("Balanced"),
    BATTERY_SAVER("Battery Saver")
}

enum class JarvisCoreState(val statusTitle: String, val statusSubtitle: String) {
    STANDBY("STANDBY", "Online · Say 'Jarvis' or tap Voice Cmd"),
    LISTENING("LISTENING", "Capturing live microphone audio (Auto-VAD)"),
    THINKING("PROCESSING", "Executing multi-model fallback & system connectors"),
    SPEAKING("SPEAKING", "Android TextToSpeech vocalizing response"),
    CONFIRMATION("CONFIRMATION GATE", "Say 'Confirm' / 'Haan' or 'Cancel'"),
    OFFLINE_OR_ERROR("LOCAL DETERMINISTIC", "Offline command router & local Vault active")
}

/**
 * Standalone 3D Futuristic Holographic Logo powered by [JarvisAnimationManager] for the
 * Welcome / Authentication screen and Live Voice HUD.
 */
@Composable
fun Jarvis3DFuturisticLogo(
    modifier: Modifier = Modifier,
    coreState: JarvisCoreState = JarvisCoreState.STANDBY,
    audioLevel: Float = 0.12f,
    onClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val animationManager = remember { JarvisAnimationManager() }
    val currentAudioLevel by rememberUpdatedState(audioLevel)
    var isLifecycleStarted by remember { mutableStateOf(true) }
    var powerSaveEpoch by remember { mutableStateOf(0) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            isLifecycleStarted = event.targetState.isAtLeast(Lifecycle.State.STARTED)
        }
        val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                powerSaveEpoch++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        runCatching {
            context.registerReceiver(powerReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(powerReceiver) }
        }
    }

    LaunchedEffect(coreState, isLifecycleStarted, powerSaveEpoch) {
        animationManager.setHudState(coreState, view)
        animationManager.syncEnvironmentState(
            context = context,
            inForeground = isLifecycleStarted,
            requestedMode = VisualEffectsMode.HIGH
        )
        animationManager.runAnimationLoop { currentAudioLevel }
    }

    val primaryAccent = animationManager.smoothedPrimaryColor
    val secondaryAccent = animationManager.smoothedSecondaryColor

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        primaryAccent.copy(alpha = 0.28f),
                        secondaryAccent.copy(alpha = 0.10f),
                        Color(0xFF040811)
                    )
                )
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable {
                        animationManager.triggerMicrophoneHaptic(view, activating = true)
                        onClick()
                    }
                } else {
                    Modifier
                }
            )
            .testTag("jarvis_3d_futuristic_logo"),
        contentAlignment = Alignment.Center
    ) {
        if (isLifecycleStarted && !animationManager.isBatterySaverActive) {
            JarvisOpenGLCoreView(
                coreState = coreState,
                audioLevel = currentAudioLevel,
                isPowerSaveThrottled = animationManager.isBatterySaverActive,
                modifier = Modifier.fillMaxSize()
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationX = animationManager.smoothedTiltPitchDeg
                    rotationY = animationManager.smoothedTiltRollDeg
                    cameraDistance = 12f * density
                    compositingStrategy = CompositingStrategy.Offscreen
                }
        ) {
            animationManager.drawProceduralHud(this)
        }
    }
}

/**
 * Interactive 3D Procedural Geometric Core for J.A.R.V.I.S. powered by [JarvisAnimationManager].
 * Smoothly transitions between Standby, Listening, Thinking, and Speaking states with GPU-accelerated
 * [graphicsLayer] 3D transforms, throttles automatically when backgrounded or in Battery Saver mode,
 * and displays live [JarvisVoiceStateMachine] state telemetry.
 */
@Composable
fun Jarvis3DProceduralCore(
    coreState: JarvisCoreState,
    audioLevel: Float,
    visualEffectsMode: VisualEffectsMode,
    onSelectVisualEffectsMode: (VisualEffectsMode) -> Unit,
    onToggleMic: () -> Unit,
    onOpenLiveVoice: () -> Unit,
    modifier: Modifier = Modifier,
    isAlwaysOnWakeEnabled: Boolean = false,
    isWakeSleeping: Boolean = false,
    isOwnerVoiceEnrolled: Boolean = false,
    isOwnerVoiceOnlyLocked: Boolean = false,
    lastSpeakerMatchPercent: Int? = null,
    activeModelBadge: String = "gemini-3.8-flash",
    onToggleAlwaysOnWake: () -> Unit = {},
    onEnrollOwnerVoice: () -> Unit = {},
    onToggleOwnerVoiceLock: () -> Unit = {},
    animationManager: JarvisAnimationManager = remember { JarvisAnimationManager() }
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentAudioLevel by rememberUpdatedState(audioLevel)
    val voiceSessionSnapshot by JarvisVoiceStateMachine.snapshot.collectAsStateWithLifecycle()

    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var isLifecycleStarted by remember { mutableStateOf(true) }
    var powerSaveEpoch by remember { mutableStateOf(0) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            val started = event.targetState.isAtLeast(Lifecycle.State.STARTED)
            isLifecycleStarted = started
            JarvisVoiceStateMachine.setAppInForeground(started)
        }
        val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                powerSaveEpoch++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        runCatching {
            context.registerReceiver(powerReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(powerReceiver) }
        }
    }

    LaunchedEffect(coreState, isLifecycleStarted, visualEffectsMode, powerSaveEpoch) {
        animationManager.setHudState(coreState, view)
        animationManager.syncEnvironmentState(
            context = context,
            inForeground = isLifecycleStarted,
            requestedMode = visualEffectsMode
        )
        animationManager.runAnimationLoop { currentAudioLevel }
    }

    val primaryAccent = animationManager.smoothedPrimaryColor

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(20.dp))
            .clickable {
                animationManager.triggerActionConfirmationHaptic(view)
                isExpanded = !isExpanded
            }
            .semantics {
                contentDescription = "JARVIS 3D Core Status: ${coreState.statusTitle}. ${coreState.statusSubtitle}"
            }
            .testTag("jarvis_3d_core_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF070D17)
        ),
        border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // 3D Procedural Canvas Viewport driven by JarvisAnimationManager with GPU acceleration
                Box(
                    modifier = Modifier
                        .size(if (isExpanded) 142.dp else 94.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    primaryAccent.copy(alpha = 0.25f),
                                    Color(0xFF050A12)
                                )
                            )
                        )
                        .clickable {
                            animationManager.triggerMicrophoneHaptic(
                                view = view,
                                activating = coreState != JarvisCoreState.LISTENING
                            )
                            onToggleMic()
                        }
                        .testTag("jarvis_3d_core_canvas"),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLifecycleStarted &&
                        visualEffectsMode != VisualEffectsMode.BATTERY_SAVER &&
                        !animationManager.isBatterySaverActive
                    ) {
                        JarvisOpenGLCoreView(
                            coreState = coreState,
                            audioLevel = currentAudioLevel,
                            isPowerSaveThrottled = animationManager.isBatterySaverActive,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer {
                                rotationX = animationManager.smoothedTiltPitchDeg
                                rotationY = animationManager.smoothedTiltRollDeg
                                cameraDistance = 12f * density
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                    ) {
                        animationManager.drawProceduralHud(this)
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = primaryAccent.copy(alpha = 0.18f),
                                border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "${coreState.statusTitle} · ${voiceSessionSnapshot.state.badge}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = primaryAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            if (isOwnerVoiceOnlyLocked) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = JarvisEmerald.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, JarvisEmerald.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = if (lastSpeakerMatchPercent != null)
                                            "VOICE ${lastSpeakerMatchPercent}%"
                                        else
                                            "VOICE LOCK",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JarvisEmerald,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        // Unobtrusive HUD Battery Monitor status indicator
                        BatteryMonitor(compact = true)
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = coreState.statusSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                animationManager.triggerMicrophoneHaptic(
                                    view = view,
                                    activating = coreState != JarvisCoreState.LISTENING
                                )
                                onToggleMic()
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("core_quick_mic_button")
                        ) {
                            Icon(
                                imageVector = if (coreState == JarvisCoreState.LISTENING) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (coreState == JarvisCoreState.LISTENING) "Stop Mic" else "Voice Cmd",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                animationManager.triggerActionConfirmationHaptic(view)
                                onOpenLiveVoice()
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("core_open_live_voice_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Live", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse 3D Core Controls" else "Expand 3D Core Controls",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Quick Voice Wake & Owner Voice Biometric Strip
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = isAlwaysOnWakeEnabled,
                    onClick = {
                        animationManager.triggerActionConfirmationHaptic(view)
                        onToggleAlwaysOnWake()
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Hearing,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (isAlwaysOnWakeEnabled) "Wake 'Jarvis': ON" else "Wake 'Jarvis': OFF",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    modifier = Modifier.testTag("toggle_always_on_wake_chip")
                )

                FilterChip(
                    selected = isOwnerVoiceOnlyLocked,
                    onClick = {
                        animationManager.triggerActionConfirmationHaptic(view)
                        if (!isOwnerVoiceEnrolled) {
                            onEnrollOwnerVoice()
                        } else {
                            onToggleOwnerVoiceLock()
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isOwnerVoiceEnrolled) Icons.Default.VerifiedUser else Icons.Default.RecordVoiceOver,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (isOwnerVoiceOnlyLocked) JarvisEmerald else JarvisAmber
                        )
                    },
                    label = {
                        Text(
                            text = when {
                                !isOwnerVoiceEnrolled -> "Enroll My Voice"
                                isOwnerVoiceOnlyLocked -> "Only My Voice: ON"
                                else -> "Only My Voice: OFF"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    modifier = Modifier.testTag("toggle_owner_voice_lock_chip")
                )

                if (isOwnerVoiceEnrolled) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            animationManager.triggerMicrophoneHaptic(view, activating = true)
                            onEnrollOwnerVoice()
                        },
                        label = {
                            Text("Re-Train Voice", style = MaterialTheme.typography.labelSmall)
                        }
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = JarvisCyan.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, JarvisCyan.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = activeModelBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Visual Effects & Frame Rate",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (animationManager.targetFps == 0)
                                "Paused"
                            else
                                "${visualEffectsMode.label} · ${animationManager.targetFps}fps",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VisualEffectsMode.entries.forEach { mode ->
                            FilterChip(
                                selected = visualEffectsMode == mode,
                                onClick = {
                                    animationManager.triggerActionConfirmationHaptic(view)
                                    onSelectVisualEffectsMode(mode)
                                },
                                label = {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.testTag("vfx_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }
    }
}
