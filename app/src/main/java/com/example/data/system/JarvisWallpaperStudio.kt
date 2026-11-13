package com.example.data.system

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class WallpaperTarget(val label: String) {
    HOME("Home Screen"),
    LOCK("Lock Screen"),
    BOTH("Home & Lock")
}

data class GeneratedWallpaperItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val prompt: String,
    val target: WallpaperTarget,
    val primaryHex: Int,
    val secondaryHex: Int,
    val bitmap: Bitmap,
    val timestampMs: Long = System.currentTimeMillis()
)

class JarvisWallpaperStudio(private val context: Context) {

    private val history = ArrayDeque<GeneratedWallpaperItem>()

    fun getHistory(): List<GeneratedWallpaperItem> = history.toList()

    /**
     * Detects target screen (HOME, LOCK, or BOTH) from natural Hindi/Hinglish/English command.
     */
    fun detectTargetFromCommand(command: String): WallpaperTarget {
        val lower = command.lowercase()
        val hasLock = lower.contains("lock") || lower.contains("lockscreen")
        val hasHome = lower.contains("home") || lower.contains("homescreen")
        val hasBoth = lower.contains("both") || lower.contains("dono") || (hasLock && hasHome)
        return when {
            hasBoth -> WallpaperTarget.BOTH
            hasLock -> WallpaperTarget.LOCK
            hasHome -> WallpaperTarget.HOME
            else -> WallpaperTarget.BOTH
        }
    }

    /**
     * Generates a 9:16 high-contrast AMOLED cyber/futuristic wallpaper Bitmap with explicit sRGB
     * ColorSpace (preventing W/HWUI: Unknown dataspace 0) and applies it via WallpaperManager.
     */
    suspend fun generateAndApplyWallpaper(
        rawPrompt: String,
        target: WallpaperTarget = detectTargetFromCommand(rawPrompt)
    ): Result<GeneratedWallpaperItem> = withContext(Dispatchers.Default) {
        runCatching {
            val metrics = context.resources.displayMetrics
            val width = metrics.widthPixels.coerceIn(720, 1440)
            val height = metrics.heightPixels.coerceIn(1280, 2880)

            val (primaryColor, secondaryColor, accentColor) = resolvePalette(rawPrompt)
            val bmp = createSrgbBitmap(width, height)
            drawAmולדArcReactorArtwork(
                bitmap = bmp,
                prompt = rawPrompt,
                primaryColor = primaryColor,
                secondaryColor = secondaryColor,
                accentColor = accentColor
            )

            applyBitmapToSystemWallpaper(bmp, target)

            val item = GeneratedWallpaperItem(
                prompt = rawPrompt.ifBlank { "Arc Reactor Cyber HUD" },
                target = target,
                primaryHex = primaryColor,
                secondaryHex = secondaryColor,
                bitmap = bmp
            )
            history.addFirst(item)
            while (history.size > 6) {
                history.removeLast()
            }
            item
        }
    }

    suspend fun restorePreviousWallpaper(): Result<GeneratedWallpaperItem> = withContext(Dispatchers.Default) {
        runCatching {
            if (history.size < 2) {
                val single = history.firstOrNull()
                    ?: throw IllegalStateException("No previous wallpaper in history")
                applyBitmapToSystemWallpaper(single.bitmap, single.target)
                return@runCatching single
            }
            history.removeFirst()
            val previous = history.first()
            applyBitmapToSystemWallpaper(previous.bitmap, previous.target)
            previous
        }
    }

    private fun applyBitmapToSystemWallpaper(bitmap: Bitmap, target: WallpaperTarget) {
        val wallpaperManager = WallpaperManager.getInstance(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val flags = when (target) {
                WallpaperTarget.HOME -> WallpaperManager.FLAG_SYSTEM
                WallpaperTarget.LOCK -> WallpaperManager.FLAG_LOCK
                WallpaperTarget.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            }
            wallpaperManager.setBitmap(bitmap, null, true, flags)
        } else {
            wallpaperManager.setBitmap(bitmap)
        }
    }

    private fun createSrgbBitmap(width: Int, height: Int): Bitmap {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Bitmap.createBitmap(
                width,
                height,
                Bitmap.Config.ARGB_8888,
                false,
                ColorSpace.get(ColorSpace.Named.SRGB)
            )
        } else {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
    }

    private fun resolvePalette(prompt: String): Triple<Int, Int, Int> {
        val lower = prompt.lowercase()
        return when {
            lower.contains("gold") || lower.contains("rudra") || lower.contains("mahakal") || lower.contains("amber") -> {
                Triple(
                    Color.rgb(255, 184, 0),
                    Color.rgb(255, 94, 0),
                    Color.rgb(255, 232, 140)
                )
            }
            lower.contains("crimson") || lower.contains("red") || lower.contains("iron") || lower.contains("combat") -> {
                Triple(
                    Color.rgb(255, 45, 85),
                    Color.rgb(255, 170, 0),
                    Color.rgb(0, 229, 255)
                )
            }
            lower.contains("emerald") || lower.contains("matrix") || lower.contains("green") || lower.contains("stealth") -> {
                Triple(
                    Color.rgb(0, 230, 118),
                    Color.rgb(0, 176, 255),
                    Color.rgb(167, 255, 235)
                )
            }
            lower.contains("purple") || lower.contains("neon") || lower.contains("cyberpunk") -> {
                Triple(
                    Color.rgb(187, 134, 252),
                    Color.rgb(0, 229, 255),
                    Color.rgb(255, 64, 129)
                )
            }
            else -> {
                // Signature J.A.R.V.I.S. Arc-Reactor Cyan + Electric Blue
                Triple(
                    Color.rgb(0, 229, 255),
                    Color.rgb(14, 116, 240),
                    Color.rgb(128, 244, 255)
                )
            }
        }
    }

    private fun drawAmולדArcReactorArtwork(
        bitmap: Bitmap,
        prompt: String,
        primaryColor: Int,
        secondaryColor: Int,
        accentColor: Int
    ) {
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val cx = w / 2f
        val cy = h * 0.44f

        // 1. Deep AMOLED Background Gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.rgb(3, 7, 15),
                    Color.rgb(7, 14, 28),
                    Color.rgb(2, 4, 10)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // 2. Subtle Cyber Grid Lines
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryColor
            alpha = 20
            strokeWidth = 1.5f
        }
        val step = w / 12f
        var x = 0f
        while (x <= w) {
            canvas.drawLine(x, 0f, x, h, gridPaint)
            x += step
        }
        var y = 0f
        while (y <= h) {
            canvas.drawLine(0f, y, w, y, gridPaint)
            y += step
        }

        // 3. Radial Energy Glow Behind Core
        val glowRadius = w * 0.62f
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, glowRadius,
                intArrayOf(
                    Color.argb(135, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                    Color.argb(55, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, glowRadius, glowPaint)

        // 4. Concentric Arc-Reactor Rings
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = primaryColor
        }

        val outerR = w * 0.36f
        ringPaint.strokeWidth = 4f
        ringPaint.alpha = 180
        canvas.drawCircle(cx, cy, outerR, ringPaint)

        //Segmented outer turbine ticks
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = accentColor
            strokeWidth = 6f
            alpha = 210
        }
        for (i in 0 until 36) {
            val angleRad = Math.toRadians((i * 10).toDouble())
            val r1 = outerR * 0.90f
            val r2 = outerR * 0.98f
            val sx = cx + (r1 * cos(angleRad)).toFloat()
            val sy = cy + (r1 * sin(angleRad)).toFloat()
            val ex = cx + (r2 * cos(angleRad)).toFloat()
            val ey = cy + (r2 * sin(angleRad)).toFloat()
            canvas.drawLine(sx, sy, ex, ey, tickPaint)
        }

        // Dashed middle telemetry ring
        val midR = w * 0.26f
        val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = secondaryColor
            strokeWidth = 8f
            alpha = 220
            pathEffect = DashPathEffect(floatArrayOf(28f, 18f), 0f)
        }
        canvas.drawCircle(cx, cy, midR, dashedPaint)

        // Segmented Arcs
        val arcRect = RectF(cx - outerR * 1.12f, cy - outerR * 1.12f, cx + outerR * 1.12f, cy + outerR * 1.12f)
        val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = primaryColor
            strokeWidth = 10f
            strokeCap = Paint.Cap.ROUND
            alpha = 200
        }
        canvas.drawArc(arcRect, -35f, 70f, false, arcPaint)
        canvas.drawArc(arcRect, 145f, 70f, false, arcPaint)

        // Inner hexagonal reactor core
        val hexPath = Path()
        val hexR = w * 0.14f
        for (i in 0..5) {
            val angle = Math.toRadians((60 * i - 30).toDouble())
            val px = cx + (hexR * cos(angle)).toFloat()
            val py = cy + (hexR * sin(angle)).toFloat()
            if (i == 0) hexPath.moveTo(px, py) else hexPath.lineTo(px, py)
        }
        hexPath.close()
        val hexPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = accentColor
            strokeWidth = 6f
        }
        canvas.drawPath(hexPath, hexPaint)

        // Bright Center Singularity
        val centerCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, hexR * 0.75f,
                intArrayOf(Color.WHITE, accentColor, Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, hexR * 0.75f, centerCorePaint)

        // Deterministic starfield particles based on prompt hash
        val rng = Random(prompt.hashCode())
        val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentColor
        }
        for (i in 0 until 45) {
            particlePaint.alpha = rng.nextInt(60, 190)
            val px = rng.nextFloat() * w
            val py = rng.nextFloat() * h
            val pr = rng.nextFloat() * 4.5f + 1.5f
            canvas.drawCircle(px, py, pr, particlePaint)
        }
    }
}
