package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.voice.JarvisVoiceStateMachine
import com.example.ui.components.BatteryMonitor
import com.example.ui.components.Jarvis3DFuturisticLogo
import com.example.ui.components.JarvisAnimationManager
import com.example.ui.components.JarvisCoreState
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisCyan
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisRose
import com.example.ui.viewmodel.JarvisUiState
import androidx.compose.ui.platform.LocalView

@Composable
fun LiveVoiceScreen(
    uiState: JarvisUiState,
    onConnectLive: (Boolean) -> Unit,
    onDisconnectLive: () -> Unit,
    onSendLiveText: (String) -> Unit,
    onSpeakWithTts: (String) -> Unit
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val animationManager = remember { JarvisAnimationManager() }
    val voiceSessionSnapshot by JarvisVoiceStateMachine.snapshot.collectAsStateWithLifecycle()
    var liveInput by remember { mutableStateOf("") }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        animationManager.triggerMicrophoneHaptic(hostView, activating = true)
        onConnectLive(isGranted)
    }

    val activeLiveCoreState = when {
        uiState.hardwareTelemetry.isSirenActive -> JarvisCoreState.OFFLINE_OR_ERROR
        uiState.isSpeakingTts -> JarvisCoreState.SPEAKING
        uiState.isLiveConnecting -> JarvisCoreState.THINKING
        uiState.isLiveConnected -> JarvisCoreState.LISTENING
        else -> JarvisCoreState.STANDBY
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // 3D Procedural Holographic HUD Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "LIVE VOICE HUD",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = JarvisCyan.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, JarvisCyan.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = voiceSessionSnapshot.state.badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = JarvisCyan,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    BatteryMonitor(compact = true)
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(contentAlignment = Alignment.Center) {
                    Jarvis3DFuturisticLogo(
                        modifier = Modifier.size(148.dp),
                        coreState = activeLiveCoreState,
                        audioLevel = if (uiState.isLiveConnected || uiState.isSpeakingTts) 0.48f else 0.12f
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = uiState.liveStatusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (uiState.isLiveConnected) JarvisEmerald else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = voiceSessionSnapshot.state.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!uiState.isLiveConnected) {
                        Button(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    animationManager.triggerMicrophoneHaptic(hostView, activating = true)
                                    onConnectLive(true)
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            enabled = !uiState.isLiveConnecting,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("start_live_voice_button")
                        ) {
                            if (uiState.isLiveConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Start Live Voice")
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                animationManager.triggerRejectOrStopHaptic(hostView)
                                onDisconnectLive()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisRose,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("end_live_voice_button")
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Disconnect")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            animationManager.triggerActionConfirmationHaptic(hostView)
                            onSpeakWithTts(
                                "J.A.R.V.I.S. online. Voice wake, owner voice biometrics, multi-model fallback, and app control are active."
                            )
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Voice Briefing")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Live Session Transcript Feed
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(uiState.liveTranscripts, key = { it.id }) { item ->
                val isJarvis = item.speaker.contains("J.A.R.V.I.S") || item.speaker.contains("JARVIS")
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isJarvis)
                            MaterialTheme.colorScheme.surface
                        else
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (isJarvis) JarvisEmerald.copy(alpha = 0.5f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.speaker,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isJarvis) JarvisEmerald else MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            if (isJarvis) {
                                IconButton(
                                    onClick = { onSpeakWithTts(item.text) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = "Speak",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Voice / Live Text Input Bar
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = liveInput,
                    onValueChange = { liveInput = it },
                    placeholder = { Text("Voice / Live message…") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        if (liveInput.isNotBlank()) {
                            val msg = liveInput
                            liveInput = ""
                            if (uiState.isLiveConnected) {
                                onSendLiveText(msg)
                            } else {
                                onSpeakWithTts(msg)
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/**
 * S02 HUD_VOICE_ENGINE: 3-ring counter-rotating Arc-Reactor HUD Canvas
 * (Listening Cyan, Thinking Amber, Speaking Emerald, Security Crimson).
 */
@Composable
fun ArcReactorHudCanvas(
    isConnected: Boolean,
    isConnecting: Boolean,
    isSpeaking: Boolean,
    isAlert: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "arc_reactor_hud")
    val outerAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "outer_ring"
    )
    val innerAngle by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "inner_ring"
    )
    val corePulse by transition.animateFloat(
        initialValue = 0.86f,
        targetValue = if (isConnected || isSpeaking || isConnecting) 1.08f else 0.94f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "core_pulse"
    )

    val primaryHudColor = when {
        isAlert -> JarvisRose
        isSpeaking -> JarvisEmerald
        isConnecting -> JarvisAmber
        else -> JarvisCyan
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val diameter = size.minDimension
            val radius = diameter / 2f
            val centerOffset = Offset(size.width / 2f, size.height / 2f)

            // Outer ring
            drawCircle(
                color = primaryHudColor.copy(alpha = 0.25f),
                radius = radius * 0.95f,
                center = centerOffset,
                style = Stroke(width = 3.dp.toPx())
            )

            // Rotating segmented outer arcs
            rotate(degrees = outerAngle, pivot = centerOffset) {
                val arcSize = Size(radius * 1.75f, radius * 1.75f)
                val topLeft = Offset(centerOffset.x - arcSize.width / 2f, centerOffset.y - arcSize.height / 2f)
                for (start in listOf(0f, 120f, 240f)) {
                    drawArc(
                        color = primaryHudColor,
                        startAngle = start,
                        sweepAngle = 68f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            // Counter-rotating middle turbine ring
            rotate(degrees = innerAngle, pivot = centerOffset) {
                val midSize = Size(radius * 1.28f, radius * 1.28f)
                val topLeft = Offset(centerOffset.x - midSize.width / 2f, centerOffset.y - midSize.height / 2f)
                for (start in listOf(30f, 150f, 270f)) {
                    drawArc(
                        color = JarvisAmber.copy(alpha = 0.85f),
                        startAngle = start,
                        sweepAngle = 55f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = midSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            // Pulsing energy core
            drawCircle(
                color = primaryHudColor.copy(alpha = 0.30f),
                radius = radius * 0.42f * corePulse,
                center = centerOffset
            )
            drawCircle(
                color = primaryHudColor,
                radius = radius * 0.22f * corePulse,
                center = centerOffset
            )
        }
    }
}
