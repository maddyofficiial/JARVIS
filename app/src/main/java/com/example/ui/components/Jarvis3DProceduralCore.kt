package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

enum class VisualEffectsMode(val label: String) {
    HIGH("High 3D"),
    BALANCED("Balanced"),
    BATTERY_SAVER("Battery Saver")
}

enum class JarvisCoreState(val statusTitle: String, val statusSubtitle: String) {
    STANDBY("STANDBY", "Online · Ready for voice or keyword command"),
    LISTENING("LISTENING", "Capturing live microphone audio (16kHz PCM)"),
    THINKING("PROCESSING", "Synthesizing grounded response & tool policy"),
    SPEAKING("SPEAKING", "Android TextToSpeech vocalizing response"),
    CONFIRMATION("CONFIRMATION GATE", "Awaiting user read-back approval"),
    OFFLINE_OR_ERROR("LOCAL DETERMINISTIC", "Offline command router & local Vault active")
}

/**
 * Interactive 3D Procedural Geometric Core for J.A.R.V.I.S. powered by [JarvisAnimationManager].
 * Smoothly transitions between Standby, Listening, Thinking, and Speaking states while
 * automatically throttling or pausing rendering in background, Battery Saver, and Reduced Motion modes.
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
    animationManager: JarvisAnimationManager = remember { JarvisAnimationManager() }
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentAudioLevel by rememberUpdatedState(audioLevel)

    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var isLifecycleStarted by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            isLifecycleStarted = event.targetState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(coreState, isLifecycleStarted, visualEffectsMode) {
        animationManager.setHudState(coreState)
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
            .clickable { isExpanded = !isExpanded }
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
                // 3D Procedural Canvas Viewport driven by JarvisAnimationManager
                Box(
                    modifier = Modifier
                        .size(if (isExpanded) 136.dp else 88.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    primaryAccent.copy(alpha = 0.22f),
                                    Color(0xFF050A12)
                                )
                            )
                        )
                        .clickable { onToggleMic() }
                        .testTag("jarvis_3d_core_canvas"),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        animationManager.drawProceduralHud(this)
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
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
                                text = coreState.statusTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = primaryAccent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = if (animationManager.targetFps == 0)
                                "Paused"
                            else
                                "${visualEffectsMode.label} · ${animationManager.targetFps}fps",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                            onClick = onToggleMic,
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
                            onClick = onOpenLiveVoice,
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

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    Text(
                        text = "Visual Effects & Frame Rate",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VisualEffectsMode.entries.forEach { mode ->
                            FilterChip(
                                selected = visualEffectsMode == mode,
                                onClick = { onSelectVisualEffectsMode(mode) },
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
