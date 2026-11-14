package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.voice.VoiceCalibrationProfileSummary
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisCyan
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisRose
import kotlin.math.sin

private val calibrationScriptPrompts = listOf(
    "Stage 1/5 (0s–6s) · Wake & Activation:\n\"Hey Jarvis, wake up and initialize my personal command system.\"",
    "Stage 2/5 (6s–12s) · Apps & Messaging:\n\"Jarvis, open WhatsApp, check my messages, and search my Vault notes.\"",
    "Stage 3/5 (12s–18s) · Hindi & Hinglish Commands:\n\"Jarvis, mera phone unlock karo aur full system diagnostic report sunao.\"",
    "Stage 4/5 (18s–24s) · Hardware & Security:\n\"Activate Sentry Mode, set brightness to maximum, and start focus timer.\"",
    "Stage 5/5 (24s–30s) · Biometric Voice Lock:\n\"Only respond to my voice signature and reject all unauthorized commands.\""
)

/**
 * Interactive 30-Second Voice Calibration Utility & BiometricPrompt Verification Modal.
 * Captures a continuous 30-second audio sample across 5 phonetic stages to build a multi-window
 * 24D MFCC + Formant + Glottal Pitch speaker verification profile.
 */
@Composable
fun VoiceCalibrationDialog(
    isCalibrating30Sec: Boolean,
    calibrationElapsedSeconds: Int,
    calibrationRemainingSeconds: Int,
    liveAudioLevel: Float,
    isBiometricIdentityVerified: Boolean,
    biometricStatusMessage: String,
    calibrationSummary: VoiceCalibrationProfileSummary,
    onAuthenticateBiometric: () -> Unit,
    onStart30SecCalibration: () -> Unit,
    onFinishAndSaveCalibration: () -> Unit,
    onCancelCalibration: () -> Unit,
    onDismiss: () -> Unit
) {
    val progressFraction by animateFloatAsState(
        targetValue = (calibrationElapsedSeconds / 30f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "calibration_progress"
    )
    val currentStageIndex = (calibrationElapsedSeconds / 6).coerceIn(0, calibrationScriptPrompts.lastIndex)

    AlertDialog(
        onDismissRequest = {
            if (!isCalibrating30Sec) {
                onDismiss()
            }
        },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = JarvisCyan,
                    modifier = Modifier.size(24.dp)
                )
                Column {
                    Text(
                        text = "30-SECOND VOICE CALIBRATION",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "24D MFCC + Formant + BiometricPrompt Profile",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. Android BiometricPrompt Hardware Identity Verification Row
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isBiometricIdentityVerified)
                        JarvisEmerald.copy(alpha = 0.16f)
                    else
                        JarvisAmber.copy(alpha = 0.18f),
                    border = BorderStroke(
                        1.dp,
                        if (isBiometricIdentityVerified) JarvisEmerald else JarvisAmber
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onAuthenticateBiometric() }
                        .testTag("biometric_prompt_verify_btn")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = null,
                                tint = if (isBiometricIdentityVerified) JarvisEmerald else JarvisAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = if (isBiometricIdentityVerified)
                                        "BiometricPrompt Identity: VERIFIED"
                                    else
                                        "Verify Identity via BiometricPrompt",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isBiometricIdentityVerified) JarvisEmerald else JarvisAmber,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = biometricStatusMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = if (isBiometricIdentityVerified) "READY" else "VERIFY",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isBiometricIdentityVerified) JarvisEmerald else JarvisAmber,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // 2. 30-Second Circular Arc Progress & Live Acoustic Spectrum Visualizer
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(150.dp)
                        .padding(4.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeWidth = 10.dp.toPx()
                        val diameter = size.minDimension - strokeWidth
                        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)

                        // Background track ring
                        drawArc(
                            color = JarvisCyan.copy(alpha = 0.18f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(diameter, diameter),
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )

                        // Active 30s progress arc
                        drawArc(
                            color = if (isCalibrating30Sec) JarvisEmerald else JarvisCyan,
                            startAngle = -90f,
                            sweepAngle = 360f * if (isCalibrating30Sec) progressFraction else if (calibrationSummary.isThirtySecondCalibrated) 1f else 0f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(diameter, diameter),
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )

                        // Inner acoustic waveform bars
                        val barCount = 12
                        val totalWidth = diameter * 0.56f
                        val startX = (size.width - totalWidth) / 2f
                        val stepX = totalWidth / (barCount - 1).coerceAtLeast(1)
                        val centerY = size.height / 2f + 18.dp.toPx()
                        for (i in 0 until barCount) {
                            val phase = (calibrationElapsedSeconds * 1.9f) + i * 0.65f
                            val wave = (0.35f + 0.65f * kotlin.math.abs(sin(phase)))
                            val levelFactor = if (isCalibrating30Sec) {
                                (liveAudioLevel * 1.5f).coerceIn(0.15f, 1f) * wave
                            } else {
                                0.18f
                            }
                            val barHeight = (28.dp.toPx() * levelFactor).coerceAtLeast(4.dp.toPx())
                            drawLine(
                                color = if (isCalibrating30Sec) JarvisEmerald else JarvisCyan.copy(alpha = 0.6f),
                                start = Offset(startX + i * stepX, centerY - barHeight / 2f),
                                end = Offset(startX + i * stepX, centerY + barHeight / 2f),
                                strokeWidth = 3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (isCalibrating30Sec) {
                                "${calibrationElapsedSeconds}s / 30s"
                            } else if (calibrationSummary.isThirtySecondCalibrated) {
                                "30s LOCKED"
                            } else {
                                "0s / 30s"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isCalibrating30Sec) JarvisEmerald else MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isCalibrating30Sec) {
                                "${calibrationRemainingSeconds}s remaining"
                            } else if (calibrationSummary.enrolledPitchHz > 0) {
                                "Pitch ${calibrationSummary.enrolledPitchHz}Hz"
                            } else {
                                "Ready to record"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 3. Guided Reading Script Box (Rotates every 6 seconds during 30s capture)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isCalibrating30Sec)
                                "READ ALOUD CLEARLY (AUTO-ROTATES EVERY 6s):"
                            else
                                "30-SECOND CALIBRATION SCRIPT PREVIEW:",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = calibrationScriptPrompts[currentStageIndex],
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                        if (isCalibrating30Sec) {
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = JarvisEmerald
                            )
                        }
                    }
                }

                // 4. Enrolled Speaker Profile Telemetry Summary
                if (calibrationSummary.enrolledPitchHz > 0) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, JarvisEmerald.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = JarvisEmerald,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (calibrationSummary.isThirtySecondCalibrated)
                                        "30-Second Speaker Profile Active"
                                    else
                                        "Speaker Profile Active (Upgrade to 30s below)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = JarvisEmerald,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "Fundamental Pitch: ${calibrationSummary.enrolledPitchHz}Hz (Range ${calibrationSummary.pitchMinHz}–${calibrationSummary.pitchMaxHz}Hz) · Formant F2/F1: ${"%.2f".format(calibrationSummary.formantF2ToF1Ratio)} · Windows: ${calibrationSummary.analyzedWindowsCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isCalibrating30Sec) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = onCancelCalibration,
                        modifier = Modifier.testTag("cancel_30s_calibration_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = null,
                            tint = JarvisRose,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Abort", color = JarvisRose)
                    }
                    Button(
                        onClick = onFinishAndSaveCalibration,
                        enabled = calibrationElapsedSeconds >= 3,
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisEmerald),
                        modifier = Modifier.testTag("finish_save_30s_calibration_btn")
                    ) {
                        Text(
                            text = if (calibrationElapsedSeconds >= 30)
                                "Save 30s Profile"
                            else
                                "Lock Profile Now (${calibrationElapsedSeconds}s)"
                        )
                    }
                }
            } else {
                Button(
                    onClick = onStart30SecCalibration,
                    modifier = Modifier.testTag("start_30s_calibration_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Start 30s Voice Calibration")
                }
            }
        },
        dismissButton = {
            if (!isCalibrating30Sec) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_calibration_dialog_btn")
                ) {
                    Text("Close")
                }
            }
        }
    )
}

/**
 * Hardware Biometric Gate Card displayed on the Vault Dashboard when the user enables
 * Biometric Vault Lock and the current session has not yet been authenticated via [android.hardware.biometrics.BiometricPrompt].
 */
@Composable
fun VaultBiometricLockGateCard(
    statusMessage: String,
    isThirtySecondVoiceCalibrated: Boolean,
    enrolledPitchHz: Int,
    onAuthenticateWithBiometricPrompt: () -> Unit,
    onOpenVoiceCalibration: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
        ),
        border = BorderStroke(1.5.dp, JarvisCyan)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = JarvisCyan.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, JarvisCyan),
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Fingerprint,
                        contentDescription = "Biometric Lock",
                        tint = JarvisCyan,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }

            Text(
                text = "J.A.R.V.I.S. BIOMETRIC VAULT SHIELD",
                style = MaterialTheme.typography.titleMedium,
                color = JarvisCyan,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Text(
                text = "Your Vault notes, business intelligence, and personal commands are protected by Android BiometricPrompt & 24D Speaker Verification.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = JarvisEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = buildString {
                            append(statusMessage)
                            if (enrolledPitchHz > 0) {
                                append(" · Voice Lock ${enrolledPitchHz}Hz")
                            }
                            if (isThirtySecondVoiceCalibrated) {
                                append(" (30s Calibrated)")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Button(
                onClick = onAuthenticateWithBiometricPrompt,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("unlock_vault_biometric_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Unlock Vault with BiometricPrompt")
            }

            TextButton(
                onClick = onOpenVoiceCalibration,
                modifier = Modifier.testTag("open_voice_calibration_from_vault_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Open 30-Second Voice Calibration Utility")
            }
        }
    }
}
