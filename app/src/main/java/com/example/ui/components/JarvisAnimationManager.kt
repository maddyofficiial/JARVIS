package com.example.ui.components

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisCyan
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisRose
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Manages procedural 3D/Canvas HUD animation states (Standby, Listening, Thinking, Speaking,
 * Confirmation, OfflineOrError) with smooth parameter & color transitions (`lerp`),
 * [HapticFeedbackConstants] tactile feedback when activating the microphone or confirming actions,
 * and automatic frame-rate throttling when the app is in the background, Battery Saver is active,
 * or system Reduced Motion is enabled.
 */
class JarvisAnimationManager {

    private data class HudPoint3D(val x: Float, val y: Float, val z: Float)

    private data class TargetHudProfile(
        val angularVelocity: Float,
        val baseScale: Float,
        val ringSpread: Float,
        val glowAlpha: Float,
        val waveSensitivity: Float,
        val primaryColor: Color,
        val secondaryColor: Color
    )

    var currentState by mutableStateOf(JarvisCoreState.STANDBY)
        private set

    var isForegroundActive by mutableStateOf(true)
        private set

    var isBatterySaverActive by mutableStateOf(false)
        private set

    var isReducedMotionEnabled by mutableStateOf(false)
        private set

    var visualEffectsMode by mutableStateOf(VisualEffectsMode.HIGH)
        private set

    // Smoothly interpolated animation parameters
    var phaseRadians by mutableFloatStateOf(0f)
        private set

    var smoothedAngularVelocity by mutableFloatStateOf(0.8f)
        private set

    var smoothedCoreScale by mutableFloatStateOf(1f)
        private set

    var smoothedRingSpread by mutableFloatStateOf(1f)
        private set

    var smoothedGlowAlpha by mutableFloatStateOf(0.55f)
        private set

    var smoothedWaveAmplitude by mutableFloatStateOf(0.05f)
        private set

    var smoothedLiveMicAmplitude by mutableFloatStateOf(0f)
        private set

    var pulseWavePhase by mutableFloatStateOf(0f)
        private set

    var smoothedTiltPitchDeg by mutableFloatStateOf(0f)
        private set

    var smoothedTiltRollDeg by mutableFloatStateOf(0f)
        private set

    var smoothedPrimaryColor by mutableStateOf(JarvisCyan)
        private set

    var smoothedSecondaryColor by mutableStateOf(JarvisAmber)
        private set

    var targetFps by mutableIntStateOf(60)
        private set

    var lastTriggeredHapticConstant by mutableIntStateOf(HapticFeedbackConstants.VIRTUAL_KEY)
        private set

    private val polyhedronVertices = listOf(
        HudPoint3D(0f, 1f, 0f),
        HudPoint3D(0f, -1f, 0f),
        HudPoint3D(1f, 0f, 0f),
        HudPoint3D(-1f, 0f, 0f),
        HudPoint3D(0f, 0f, 1f),
        HudPoint3D(0f, 0f, -1f),
        HudPoint3D(0.58f, 0.58f, 0.58f),
        HudPoint3D(-0.58f, 0.58f, 0.58f),
        HudPoint3D(0.58f, -0.58f, 0.58f),
        HudPoint3D(-0.58f, -0.58f, 0.58f),
        HudPoint3D(0.58f, 0.58f, -0.58f),
        HudPoint3D(-0.58f, 0.58f, -0.58f),
        HudPoint3D(0.58f, -0.58f, -0.58f),
        HudPoint3D(-0.58f, -0.58f, -0.58f),
        // Outer icosahedral cage vertices for 3D depth
        HudPoint3D(0f, 0.85f, 0.52f),
        HudPoint3D(0f, -0.85f, 0.52f),
        HudPoint3D(0f, 0.85f, -0.52f),
        HudPoint3D(0f, -0.85f, -0.52f),
        HudPoint3D(0.52f, 0f, 0.85f),
        HudPoint3D(-0.52f, 0f, 0.85f),
        HudPoint3D(0.52f, 0f, -0.85f),
        HudPoint3D(-0.52f, 0f, -0.85f)
    )

    private val polyhedronEdges = listOf(
        0 to 2, 0 to 3, 0 to 4, 0 to 5,
        1 to 2, 1 to 3, 1 to 4, 1 to 5,
        2 to 4, 4 to 3, 3 to 5, 5 to 2,
        6 to 7, 7 to 9, 9 to 8, 8 to 6,
        10 to 11, 11 to 13, 13 to 12, 12 to 10,
        6 to 10, 7 to 11, 8 to 12, 9 to 13,
        0 to 14, 0 to 16, 1 to 15, 1 to 17,
        4 to 18, 4 to 19, 5 to 20, 5 to 21,
        14 to 18, 14 to 19, 16 to 20, 16 to 21,
        15 to 18, 15 to 19, 17 to 20, 17 to 21
    )

    /**
     * Triggers subtle, satisfying haptic feedback via [HapticFeedbackConstants] when the user
     * activates or stops the microphone (HUD `LISTENING` state).
     */
    fun triggerMicrophoneHaptic(
        view: View?,
        activating: Boolean = true,
        context: Context? = view?.context
    ) {
        val constant = if (activating) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.VIRTUAL_KEY
            }
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        lastTriggeredHapticConstant = constant
        performHapticFeedbackSafe(view, constant, durationMs = if (activating) 24L else 14L, context = context)
    }

    /**
     * Triggers a crisp system haptic tick when Jarvis transitions to `THINKING` (processing a voice command).
     */
    fun triggerProcessingHaptic(
        view: View?,
        context: Context? = view?.context
    ) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            HapticFeedbackConstants.CONTEXT_CLICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        lastTriggeredHapticConstant = constant
        performHapticFeedbackSafe(view, constant, durationMs = 18L, context = context)
    }

    /**
     * Triggers a warm tactile pulse when Jarvis transitions to `SPEAKING` (vocalizing TTS output).
     */
    fun triggerSpeakingStartHaptic(
        view: View?,
        context: Context? = view?.context
    ) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.GESTURE_START
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        lastTriggeredHapticConstant = constant
        performHapticFeedbackSafe(view, constant, durationMs = 20L, context = context)
    }

    /**
     * Triggers tactile confirmation feedback via [HapticFeedbackConstants] when the user
     * confirms an action, executes a skill, or triggers a voice command.
     */
    fun triggerActionConfirmationHaptic(
        view: View?,
        context: Context? = view?.context
    ) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        lastTriggeredHapticConstant = constant
        performHapticFeedbackSafe(view, constant, durationMs = 28L, context = context)
    }

    /**
     * Triggers tactile rejection/stop feedback via [HapticFeedbackConstants] when cancelling or stopping.
     */
    fun triggerRejectOrStopHaptic(
        view: View?,
        context: Context? = view?.context
    ) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        lastTriggeredHapticConstant = constant
        performHapticFeedbackSafe(view, constant, durationMs = 32L, context = context)
    }

    private fun performHapticFeedbackSafe(
        view: View?,
        hapticConstant: Int,
        durationMs: Long,
        context: Context?
    ) {
        val performedByView = runCatching {
            view?.performHapticFeedback(hapticConstant) == true
        }.getOrDefault(false)

        if (!performedByView && context != null) {
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (vibrator?.hasVibrator() == true) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(
                            VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(durationMs)
                    }
                }
            }
        }
    }

    fun syncEnvironmentState(
        context: Context,
        inForeground: Boolean,
        requestedMode: VisualEffectsMode
    ) {
        isForegroundActive = inForeground
        visualEffectsMode = requestedMode

        isReducedMotionEnabled = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)

        isBatterySaverActive = runCatching {
            val pm = context.getSystemService(PowerManager::class.java)
            pm?.isPowerSaveMode == true
        }.getOrDefault(false)

        targetFps = when {
            !isForegroundActive || isReducedMotionEnabled -> 0
            isBatterySaverActive || visualEffectsMode == VisualEffectsMode.BATTERY_SAVER -> 15
            visualEffectsMode == VisualEffectsMode.BALANCED -> 30
            else -> 60
        }
    }

    /**
     * Updates the active HUD state and triggers physical haptic confirmation on state transitions
     * (`LISTENING`, `THINKING`/processing, `SPEAKING`, `CONFIRMATION`, `OFFLINE_OR_ERROR`, `STANDBY`).
     */
    fun setHudState(state: JarvisCoreState, view: View? = null) {
        val previous = currentState
        currentState = state
        if (previous != state && view != null) {
            when (state) {
                JarvisCoreState.LISTENING -> triggerMicrophoneHaptic(view, activating = true)
                JarvisCoreState.THINKING -> triggerProcessingHaptic(view)
                JarvisCoreState.SPEAKING -> triggerSpeakingStartHaptic(view)
                JarvisCoreState.CONFIRMATION -> triggerActionConfirmationHaptic(view)
                JarvisCoreState.OFFLINE_OR_ERROR -> triggerRejectOrStopHaptic(view)
                JarvisCoreState.STANDBY -> {
                    if (previous == JarvisCoreState.LISTENING) {
                        triggerMicrophoneHaptic(view, activating = false)
                    }
                }
            }
        }
    }

    /**
     * Runs the frame loop with automatic background suspension and Battery Saver frame-rate throttling.
     */
    suspend fun runAnimationLoop(audioLevelProvider: () -> Float) {
        // Snap once for static/reduced-motion state so colors and scale are accurate
        stepTransition(dtSeconds = 0.16f, liveAudioLevel = audioLevelProvider())

        if (!isForegroundActive || isReducedMotionEnabled) {
            return
        }

        val effectiveBatteryThrottle = isBatterySaverActive || visualEffectsMode == VisualEffectsMode.BATTERY_SAVER
        var lastFrameNanos = 0L

        while (coroutineContext.isActive && isForegroundActive) {
            when {
                effectiveBatteryThrottle -> {
                    // Throttled ~15 FPS loop during Battery Saver mode
                    delay(66L)
                    stepTransition(dtSeconds = 0.066f, liveAudioLevel = audioLevelProvider())
                }
                visualEffectsMode == VisualEffectsMode.BALANCED -> {
                    // Balanced ~30 FPS loop
                    delay(33L)
                    stepTransition(dtSeconds = 0.033f, liveAudioLevel = audioLevelProvider())
                }
                else -> {
                    // Smooth 60 FPS vsync loop
                    withFrameNanos { frameTimeNanos ->
                        val dt = if (lastFrameNanos == 0L) {
                            0.016f
                        } else {
                            ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                        }
                        lastFrameNanos = frameTimeNanos
                        stepTransition(dtSeconds = dt, liveAudioLevel = audioLevelProvider())
                    }
                }
            }
        }
    }

    /**
     * Smoothly interpolates all HUD state parameters (`lerp`) toward the active [JarvisCoreState] profile,
     * including 3D GPU-accelerated pitch/roll parallax angles.
     */
    fun stepTransition(dtSeconds: Float, liveAudioLevel: Float) {
        val clampedAudio = liveAudioLevel.coerceIn(0f, 1f)
        val target = resolveProfileForState(currentState, clampedAudio)
        val blend = (dtSeconds * 6.5f).coerceIn(0.05f, 1f)
        val fastAudioBlend = (dtSeconds * 16f).coerceIn(0.15f, 1f)

        smoothedAngularVelocity = lerpFloat(smoothedAngularVelocity, target.angularVelocity, blend)
        smoothedCoreScale = lerpFloat(smoothedCoreScale, target.baseScale, blend)
        smoothedRingSpread = lerpFloat(smoothedRingSpread, target.ringSpread, blend)
        smoothedGlowAlpha = lerpFloat(smoothedGlowAlpha, target.glowAlpha, blend)
        smoothedWaveAmplitude = lerpFloat(smoothedWaveAmplitude, target.waveSensitivity, blend)
        smoothedLiveMicAmplitude = lerpFloat(smoothedLiveMicAmplitude, clampedAudio, fastAudioBlend)
        smoothedPrimaryColor = lerp(smoothedPrimaryColor, target.primaryColor, blend)
        smoothedSecondaryColor = lerp(smoothedSecondaryColor, target.secondaryColor, blend)

        if (!isReducedMotionEnabled) {
            phaseRadians = (phaseRadians + smoothedAngularVelocity * dtSeconds) % (2f * PI.toFloat())
            val pulseSpeed = 0.85f + smoothedLiveMicAmplitude * 2.4f
            pulseWavePhase = (pulseWavePhase + dtSeconds * pulseSpeed) % 1f
            val targetPitch = sin(phaseRadians * 0.85f) * (if (currentState == JarvisCoreState.LISTENING || currentState == JarvisCoreState.SPEAKING) 9.5f else 5.5f)
            val targetRoll = cos(phaseRadians * 0.65f) * (if (currentState == JarvisCoreState.THINKING) 11f else 6.0f)
            smoothedTiltPitchDeg = lerpFloat(smoothedTiltPitchDeg, targetPitch, blend)
            smoothedTiltRollDeg = lerpFloat(smoothedTiltRollDeg, targetRoll, blend)
        } else {
            smoothedTiltPitchDeg = 0f
            smoothedTiltRollDeg = 0f
        }
    }

    private fun resolveProfileForState(state: JarvisCoreState, audioLevel: Float): TargetHudProfile {
        return when (state) {
            JarvisCoreState.STANDBY -> TargetHudProfile(
                angularVelocity = 1.05f + audioLevel * 0.8f,
                baseScale = 1.0f + 0.04f * sin(phaseRadians) + audioLevel * 0.14f,
                ringSpread = 1.0f + audioLevel * 0.10f,
                glowAlpha = (0.62f + audioLevel * 0.25f).coerceAtMost(0.95f),
                waveSensitivity = (0.035f + audioLevel * 0.14f).coerceIn(0.035f, 0.22f),
                primaryColor = JarvisCyan,
                secondaryColor = JarvisAmber
            )
            JarvisCoreState.LISTENING -> TargetHudProfile(
                angularVelocity = 2.6f + audioLevel * 1.8f,
                baseScale = 1.08f + audioLevel * 0.30f,
                ringSpread = 1.10f + audioLevel * 0.20f,
                glowAlpha = 0.92f,
                waveSensitivity = (0.09f + audioLevel * 0.20f).coerceIn(0.09f, 0.29f),
                primaryColor = JarvisCyan,
                secondaryColor = JarvisRose
            )
            JarvisCoreState.THINKING -> TargetHudProfile(
                angularVelocity = 3.4f,
                baseScale = 1.05f + 0.07f * cos(phaseRadians * 2f),
                ringSpread = 1.13f,
                glowAlpha = 0.92f,
                waveSensitivity = 0.08f,
                primaryColor = JarvisAmber,
                secondaryColor = JarvisCyan
            )
            JarvisCoreState.SPEAKING -> TargetHudProfile(
                angularVelocity = 2.25f,
                baseScale = 1.06f + 0.11f * sin(phaseRadians * 3f),
                ringSpread = 1.08f,
                glowAlpha = 0.86f,
                waveSensitivity = 0.13f + 0.05f * absSin(phaseRadians * 4f),
                primaryColor = JarvisEmerald,
                secondaryColor = JarvisCyan
            )
            JarvisCoreState.CONFIRMATION -> TargetHudProfile(
                angularVelocity = 1.6f,
                baseScale = 1.05f,
                ringSpread = 1.06f,
                glowAlpha = 0.80f,
                waveSensitivity = 0.06f,
                primaryColor = JarvisAmber,
                secondaryColor = JarvisRose
            )
            JarvisCoreState.OFFLINE_OR_ERROR -> TargetHudProfile(
                angularVelocity = 0.70f,
                baseScale = 0.96f,
                ringSpread = 0.96f,
                glowAlpha = 0.55f,
                waveSensitivity = 0.03f,
                primaryColor = JarvisRose,
                secondaryColor = JarvisAmber
            )
        }
    }

    /**
     * Renders the 3D perspective-projected holographic core, counter-rotating gyroscope rings,
     * depth-sorted vertices, and real-time microphone amplitude pulse rings onto a Compose [DrawScope].
     */
    fun drawProceduralHud(drawScope: DrawScope) = with(drawScope) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val minDim = size.minDimension
        val isLowPowerRender = isBatterySaverActive || visualEffectsMode == VisualEffectsMode.BATTERY_SAVER

        val outerRadius = (minDim * 0.44f) * smoothedRingSpread
        val coreScale = (minDim * 0.25f) * smoothedCoreScale

        // 1. Subtle Holographic HUD Scan Grid (skipped in Battery Saver to conserve GPU fill rate)
        if (!isLowPowerRender) {
            val gridStep = minDim / 6f
            for (i in 1..5) {
                val pos = i * gridStep
                drawLine(
                    color = smoothedPrimaryColor.copy(alpha = 0.07f),
                    start = Offset(pos, 0f),
                    end = Offset(pos, size.height),
                    strokeWidth = 1f
                )
                drawLine(
                    color = smoothedPrimaryColor.copy(alpha = 0.07f),
                    start = Offset(0f, pos),
                    end = Offset(size.width, pos),
                    strokeWidth = 1f
                )
            }
        }

        // 1b. Real-Time Microphone Amplitude Expanding Pulse Shockwave Rings (Canvas)
        val isActivelyListeningOrSpeaking =
            currentState == JarvisCoreState.LISTENING ||
                currentState == JarvisCoreState.SPEAKING ||
                smoothedLiveMicAmplitude > 0.03f
        if (isActivelyListeningOrSpeaking && !isLowPowerRender) {
            val activeAmp = smoothedLiveMicAmplitude.coerceAtLeast(
                if (currentState == JarvisCoreState.LISTENING) 0.18f else 0.12f
            )
            for (ringIndex in 0..2) {
                val ringProgress = (pulseWavePhase + ringIndex * 0.33f) % 1f
                val pulseRadius = coreScale * 0.85f + (outerRadius * (0.45f + activeAmp * 0.50f)) * ringProgress
                val pulseAlpha = ((1f - ringProgress) * (0.32f + activeAmp * 0.58f)).coerceIn(0f, 0.88f)
                drawCircle(
                    color = if (ringIndex % 2 == 0)
                        smoothedPrimaryColor.copy(alpha = pulseAlpha)
                    else
                        smoothedSecondaryColor.copy(alpha = pulseAlpha * 0.85f),
                    radius = pulseRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = (1.8f + activeAmp * 3.8f) * (1f - ringProgress * 0.4f))
                )
            }
        }

        // 2. Outer Segmented Holographic Telemetry Bezel
        val degPhase = (phaseRadians * 180f / PI.toFloat())
        rotate(degrees = degPhase * 0.55f, pivot = Offset(cx, cy)) {
            val bezelDiameter = outerRadius * 2.04f
            val topLeft = Offset(cx - bezelDiameter / 2f, cy - bezelDiameter / 2f)
            for (startAngle in listOf(0f, 90f, 180f, 270f)) {
                drawArc(
                    color = smoothedPrimaryColor.copy(alpha = 0.52f),
                    startAngle = startAngle + 8f,
                    sweepAngle = 54f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(bezelDiameter, bezelDiameter),
                    style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                )
            }
        }

        // Counter-rotating secondary telemetry ring for 3D depth parallax
        if (!isLowPowerRender) {
            rotate(degrees = -degPhase * 0.85f, pivot = Offset(cx, cy)) {
                val innerBezelDiameter = outerRadius * 1.76f
                val topLeft = Offset(cx - innerBezelDiameter / 2f, cy - innerBezelDiameter / 2f)
                for (startAngle in listOf(30f, 150f, 270f)) {
                    drawArc(
                        color = smoothedSecondaryColor.copy(alpha = 0.45f),
                        startAngle = startAngle,
                        sweepAngle = 42f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(innerBezelDiameter, innerBezelDiameter),
                        style = Stroke(width = 2.2f, cap = StrokeCap.Round)
                    )
                }
            }
        }

        drawCircle(
            color = smoothedPrimaryColor.copy(alpha = 0.36f),
            radius = outerRadius,
            center = Offset(cx, cy),
            style = Stroke(
                width = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), phaseRadians * 22f)
            )
        )

        // 3. Radial Audio / Vocal Waveform Spokes (Reacts dynamically to Listening & Speaking)
        val spokeCount = when {
            isLowPowerRender -> 10
            visualEffectsMode == VisualEffectsMode.BALANCED -> 18
            else -> 28
        }
        for (i in 0 until spokeCount) {
            val angle = (i.toFloat() / spokeCount) * 2f * PI.toFloat() + phaseRadians * 0.45f
            val harmonic = 0.5f + 0.5f * sin(angle * 3f + phaseRadians * 4f)
            val ampBoost = 1f + smoothedLiveMicAmplitude * 1.45f
            val waveOffset = minDim * smoothedWaveAmplitude * harmonic * ampBoost
            val rInner = outerRadius - waveOffset
            val rOuter = outerRadius + waveOffset * 0.65f
            drawLine(
                color = if (i % 3 == 0)
                    smoothedSecondaryColor.copy(alpha = 0.82f)
                else
                    smoothedPrimaryColor.copy(alpha = 0.62f),
                start = Offset(cx + rInner * cos(angle), cy + rInner * sin(angle)),
                end = Offset(cx + rOuter * cos(angle), cy + rOuter * sin(angle)),
                strokeWidth = 2.4f + smoothedLiveMicAmplitude * 1.5f,
                cap = StrokeCap.Round
            )
        }

        // 4. 3D Perspective-Projected Gyroscope Gimbal Rings
        val ringCount = if (isLowPowerRender) 1 else 3
        val ringSegments = if (isLowPowerRender) 18 else 32
        for (ringIdx in 0 until ringCount) {
            val tiltX = phaseRadians * (if (ringIdx % 2 == 0) 1.15f else -0.85f) + ringIdx * 1.05f
            val tiltY = phaseRadians * (if (ringIdx == 0) 0.75f else if (ringIdx == 1) 1.35f else -1.1f)
            val ringRadius = minDim * (0.36f - ringIdx * 0.045f) * smoothedRingSpread
            var prevPt: Offset? = null
            for (s in 0..ringSegments) {
                val theta = (s.toFloat() / ringSegments) * 2f * PI.toFloat()
                val vx = ringRadius * cos(theta)
                val vy = ringRadius * sin(theta) * cos(tiltX)
                val vz = ringRadius * sin(theta) * sin(tiltX)
                val rx = vx * cos(tiltY) + vz * sin(tiltY)
                val rz = -vx * sin(tiltY) + vz * cos(tiltY)
                val perspective = 2.6f / (2.6f - (rz / minDim))
                val pt = Offset(cx + rx * perspective, cy + vy * perspective)
                if (prevPt != null) {
                    drawLine(
                        color = when (ringIdx) {
                            0 -> smoothedPrimaryColor.copy(alpha = 0.68f)
                            1 -> smoothedSecondaryColor.copy(alpha = 0.52f)
                            else -> Color.White.copy(alpha = 0.35f)
                        },
                        start = prevPt,
                        end = pt,
                        strokeWidth = if (ringIdx == 0) 1.9f else 1.4f
                    )
                }
                prevPt = pt
            }
        }

        // 5. 3D Polyhedron & Icosahedral Wireframe Core + Depth-Sorted Glowing Vertex Nodes
        val cosX = cos(phaseRadians * 0.92f)
        val sinX = sin(phaseRadians * 0.92f)
        val cosY = cos(phaseRadians * 1.28f)
        val sinY = sin(phaseRadians * 1.28f)

        val projected = polyhedronVertices.map { v ->
            val y1 = v.y * cosX - v.z * sinX
            val z1 = v.y * sinX + v.z * cosX
            val x2 = v.x * cosY + z1 * sinY
            val z2 = -v.x * sinY + z1 * cosY
            val depth = 2.5f / (2.5f - z2 * 0.55f)
            Offset(
                x = cx + x2 * coreScale * depth,
                y = cy + y1 * coreScale * depth
            ) to z2
        }

        for ((a, b) in polyhedronEdges) {
            val (pA, zA) = projected[a]
            val (pB, zB) = projected[b]
            val avgZ = ((zA + zB) * 0.5f + 1.2f).coerceIn(0.25f, 1f)
            drawLine(
                color = smoothedPrimaryColor.copy(alpha = avgZ * smoothedGlowAlpha),
                start = pA,
                end = pB,
                strokeWidth = 1.9f * avgZ,
                cap = StrokeCap.Round
            )
        }

        if (!isLowPowerRender) {
            for ((pt, z) in projected) {
                val depthAlpha = ((z + 1.2f) * 0.55f).coerceIn(0.2f, 0.95f)
                drawCircle(
                    color = Color.White.copy(alpha = depthAlpha * 0.85f),
                    radius = (2.4f * depthAlpha).coerceAtLeast(1.2f),
                    center = pt
                )
            }

            // 5b. 3D Rotating Hexagonal Quantum Crown & Orbital Energy Particles
            val hexVertices = (0 until 6).map { idx ->
                val hexAngle = (idx * 60f * PI.toFloat() / 180f) - phaseRadians * 1.1f
                val hexR = coreScale * 1.18f
                Offset(
                    x = cx + hexR * cos(hexAngle),
                    y = cy + hexR * sin(hexAngle) * (0.78f + 0.22f * cos(phaseRadians * 0.7f))
                )
            }
            for (idx in hexVertices.indices) {
                val next = hexVertices[(idx + 1) % hexVertices.size]
                drawLine(
                    color = smoothedSecondaryColor.copy(alpha = 0.72f),
                    start = hexVertices[idx],
                    end = next,
                    strokeWidth = 2.1f,
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = smoothedSecondaryColor,
                    radius = 3.2f,
                    center = hexVertices[idx]
                )
            }

            // Orbital Plasma Particles
            for (orbIdx in 0 until 8) {
                val orbAngle = phaseRadians * (1.8f + (orbIdx % 3) * 0.4f) + orbIdx * (PI.toFloat() / 4f)
                val orbDist = outerRadius * (0.62f + 0.26f * sin(phaseRadians + orbIdx))
                val px = cx + orbDist * cos(orbAngle)
                val py = cy + orbDist * sin(orbAngle)
                drawCircle(
                    color = if (orbIdx % 2 == 0) smoothedSecondaryColor.copy(alpha = 0.88f) else smoothedPrimaryColor.copy(alpha = 0.88f),
                    radius = 2.6f + smoothedLiveMicAmplitude * 2.2f,
                    center = Offset(px, py)
                )
            }
        }

        // 6. Inner Volumetric Quantum Plasma Energy Nucleus
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.98f),
                    smoothedPrimaryColor.copy(alpha = smoothedGlowAlpha),
                    smoothedSecondaryColor.copy(alpha = smoothedGlowAlpha * 0.52f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = coreScale * 0.72f
            ),
            radius = coreScale * 0.72f,
            center = Offset(cx, cy)
        )
    }

    private fun absSin(radians: Float): Float {
        val v = sin(radians)
        return if (v < 0f) -v else v
    }

    private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float {
        return start + (stop - start) * fraction.coerceIn(0f, 1f)
    }
}
