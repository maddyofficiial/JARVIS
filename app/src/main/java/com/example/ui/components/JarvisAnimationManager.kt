package com.example.ui.components

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
 * Confirmation, OfflineOrError) with smooth parameter & color transitions (`lerp`) and automatic
 * frame-rate throttling when the app is in the background, Battery Saver is active, or
 * system Reduced Motion is enabled.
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

    var smoothedPrimaryColor by mutableStateOf(JarvisCyan)
        private set

    var smoothedSecondaryColor by mutableStateOf(JarvisAmber)
        private set

    var targetFps by mutableIntStateOf(60)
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
        HudPoint3D(-0.58f, -0.58f, -0.58f)
    )

    private val polyhedronEdges = listOf(
        0 to 2, 0 to 3, 0 to 4, 0 to 5,
        1 to 2, 1 to 3, 1 to 4, 1 to 5,
        2 to 4, 4 to 3, 3 to 5, 5 to 2,
        6 to 7, 7 to 9, 9 to 8, 8 to 6,
        10 to 11, 11 to 13, 13 to 12, 12 to 10,
        6 to 10, 7 to 11, 8 to 12, 9 to 13
    )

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

    fun setHudState(state: JarvisCoreState) {
        currentState = state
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
     * Smoothly interpolates all HUD state parameters (`lerp`) toward the active [JarvisCoreState] profile.
     */
    fun stepTransition(dtSeconds: Float, liveAudioLevel: Float) {
        val target = resolveProfileForState(currentState, liveAudioLevel.coerceIn(0f, 1f))
        val blend = (dtSeconds * 6.5f).coerceIn(0.05f, 1f)

        smoothedAngularVelocity = lerpFloat(smoothedAngularVelocity, target.angularVelocity, blend)
        smoothedCoreScale = lerpFloat(smoothedCoreScale, target.baseScale, blend)
        smoothedRingSpread = lerpFloat(smoothedRingSpread, target.ringSpread, blend)
        smoothedGlowAlpha = lerpFloat(smoothedGlowAlpha, target.glowAlpha, blend)
        smoothedWaveAmplitude = lerpFloat(smoothedWaveAmplitude, target.waveSensitivity, blend)
        smoothedPrimaryColor = lerp(smoothedPrimaryColor, target.primaryColor, blend)
        smoothedSecondaryColor = lerp(smoothedSecondaryColor, target.secondaryColor, blend)

        if (!isReducedMotionEnabled) {
            phaseRadians = (phaseRadians + smoothedAngularVelocity * dtSeconds) % (2f * PI.toFloat())
        }
    }

    private fun resolveProfileForState(state: JarvisCoreState, audioLevel: Float): TargetHudProfile {
        return when (state) {
            JarvisCoreState.STANDBY -> TargetHudProfile(
                angularVelocity = 0.95f,
                baseScale = 1.0f + 0.03f * sin(phaseRadians),
                ringSpread = 1.0f,
                glowAlpha = 0.55f,
                waveSensitivity = 0.03f,
                primaryColor = JarvisCyan,
                secondaryColor = JarvisAmber
            )
            JarvisCoreState.LISTENING -> TargetHudProfile(
                angularVelocity = 2.4f + audioLevel * 1.4f,
                baseScale = 1.06f + audioLevel * 0.25f,
                ringSpread = 1.08f + audioLevel * 0.16f,
                glowAlpha = 0.85f,
                waveSensitivity = (0.08f + audioLevel * 0.16f).coerceIn(0.08f, 0.24f),
                primaryColor = JarvisCyan,
                secondaryColor = JarvisRose
            )
            JarvisCoreState.THINKING -> TargetHudProfile(
                angularVelocity = 3.2f,
                baseScale = 1.04f + 0.06f * cos(phaseRadians * 2f),
                ringSpread = 1.12f,
                glowAlpha = 0.88f,
                waveSensitivity = 0.07f,
                primaryColor = JarvisAmber,
                secondaryColor = JarvisCyan
            )
            JarvisCoreState.SPEAKING -> TargetHudProfile(
                angularVelocity = 2.1f,
                baseScale = 1.05f + 0.10f * sin(phaseRadians * 3f),
                ringSpread = 1.06f,
                glowAlpha = 0.82f,
                waveSensitivity = 0.11f,
                primaryColor = JarvisEmerald,
                secondaryColor = JarvisCyan
            )
            JarvisCoreState.CONFIRMATION -> TargetHudProfile(
                angularVelocity = 1.5f,
                baseScale = 1.04f,
                ringSpread = 1.05f,
                glowAlpha = 0.78f,
                waveSensitivity = 0.05f,
                primaryColor = JarvisAmber,
                secondaryColor = JarvisRose
            )
            JarvisCoreState.OFFLINE_OR_ERROR -> TargetHudProfile(
                angularVelocity = 0.65f,
                baseScale = 0.96f,
                ringSpread = 0.95f,
                glowAlpha = 0.50f,
                waveSensitivity = 0.025f,
                primaryColor = JarvisRose,
                secondaryColor = JarvisAmber
            )
        }
    }

    /**
     * Renders the 3D perspective-projected core, gimbal rings, and audio-reactive waveform onto a Compose [DrawScope].
     */
    fun drawProceduralHud(drawScope: DrawScope) = with(drawScope) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val minDim = size.minDimension
        val isLowPowerRender = isBatterySaverActive || visualEffectsMode == VisualEffectsMode.BATTERY_SAVER

        val outerRadius = (minDim * 0.43f) * smoothedRingSpread
        val coreScale = (minDim * 0.24f) * smoothedCoreScale

        // 1. Subtle HUD Scan Grid (skipped in Battery Saver to conserve GPU fill rate)
        if (!isLowPowerRender) {
            val gridStep = minDim / 6f
            for (i in 1..5) {
                val pos = i * gridStep
                drawLine(
                    color = smoothedPrimaryColor.copy(alpha = 0.06f),
                    start = Offset(pos, 0f),
                    end = Offset(pos, size.height),
                    strokeWidth = 1f
                )
                drawLine(
                    color = smoothedPrimaryColor.copy(alpha = 0.06f),
                    start = Offset(0f, pos),
                    end = Offset(size.width, pos),
                    strokeWidth = 1f
                )
            }
        }

        // 2. Outer Azimuth Ring
        drawCircle(
            color = smoothedPrimaryColor.copy(alpha = 0.38f),
            radius = outerRadius,
            center = Offset(cx, cy),
            style = Stroke(
                width = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), phaseRadians * 20f)
            )
        )

        // 3. Radial Audio / Vocal Waveform Spokes
        val spokeCount = when {
            isLowPowerRender -> 8
            visualEffectsMode == VisualEffectsMode.BALANCED -> 16
            else -> 24
        }
        for (i in 0 until spokeCount) {
            val angle = (i.toFloat() / spokeCount) * 2f * PI.toFloat() + phaseRadians * 0.45f
            val harmonic = 0.5f + 0.5f * sin(angle * 3f + phaseRadians * 4f)
            val waveOffset = minDim * smoothedWaveAmplitude * harmonic
            val rInner = outerRadius - waveOffset
            val rOuter = outerRadius + waveOffset * 0.55f
            drawLine(
                color = if (i % 3 == 0)
                    smoothedSecondaryColor.copy(alpha = 0.78f)
                else
                    smoothedPrimaryColor.copy(alpha = 0.58f),
                start = Offset(cx + rInner * cos(angle), cy + rInner * sin(angle)),
                end = Offset(cx + rOuter * cos(angle), cy + rOuter * sin(angle)),
                strokeWidth = 2.2f,
                cap = StrokeCap.Round
            )
        }

        // 4. 3D Perspective-Projected Gimbal Rings
        val ringCount = if (isLowPowerRender) 1 else 2
        val ringSegments = if (isLowPowerRender) 18 else 28
        for (ringIdx in 0 until ringCount) {
            val tiltX = phaseRadians * (if (ringIdx == 0) 1.1f else -0.8f) + ringIdx * 1.1f
            val tiltY = phaseRadians * (if (ringIdx == 0) 0.7f else 1.3f)
            val ringRadius = minDim * (0.34f - ringIdx * 0.05f) * smoothedRingSpread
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
                        color = if (ringIdx == 0)
                            smoothedPrimaryColor.copy(alpha = 0.62f)
                        else
                            smoothedSecondaryColor.copy(alpha = 0.46f),
                        start = prevPt,
                        end = pt,
                        strokeWidth = 1.6f
                    )
                }
                prevPt = pt
            }
        }

        // 5. 3D Polyhedron Wireframe Core
        val cosX = cos(phaseRadians * 0.9f)
        val sinX = sin(phaseRadians * 0.9f)
        val cosY = cos(phaseRadians * 1.25f)
        val sinY = sin(phaseRadians * 1.25f)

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
                strokeWidth = 1.8f * avgZ,
                cap = StrokeCap.Round
            )
        }

        // 6. Inner Energy Nucleus
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.92f),
                    smoothedPrimaryColor.copy(alpha = smoothedGlowAlpha),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = coreScale * 0.56f
            ),
            radius = coreScale * 0.56f,
            center = Offset(cx, cy)
        )
    }

    private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float {
        return start + (stop - start) * fraction.coerceIn(0f, 1f)
    }
}
