package com.example.data.system

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import com.example.data.voice.JarvisWakeEventBus
import com.example.data.voice.WakeCommandEvent
import kotlin.math.abs

/**
 * Floating Arc-Reactor Overlay Service (`SYSTEM_ALERT_WINDOW`) that displays an interactive,
 * draggable Stark HUD pill over any third-party app (Instagram, WhatsApp, YouTube, Chrome)
 * with 1-tap controls for Voice Command, Cruise Auto-Scroll (Down/Up/Stop), Screenshot, and HUD launch.
 */
class JarvisFloatingOverlayService : Service() {

    companion object {
        @Volatile
        var isOverlayRunning: Boolean = false
            private set

        fun canDrawOverlays(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true
            }
        }

        fun startOverlay(context: Context): Boolean {
            if (!canDrawOverlays(context)) return false
            return runCatching {
                context.startService(Intent(context, JarvisFloatingOverlayService::class.java))
                true
            }.getOrDefault(false)
        }

        fun stopOverlay(context: Context) {
            runCatching {
                context.stopService(Intent(context, JarvisFloatingOverlayService::class.java))
            }
            isOverlayRunning = false
        }
    }

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var controlsRow: LinearLayout? = null
    private var isExpanded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        createFloatingReactorView()
        isOverlayRunning = true
    }

    override fun onDestroy() {
        isOverlayRunning = false
        runCatching {
            if (rootView != null) {
                windowManager?.removeView(rootView)
                rootView = null
            }
        }
        super.onDestroy()
    }

    private fun createFloatingReactorView() {
        val wm = windowManager ?: return
        val density = resources.displayMetrics.density

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).toInt()
            y = (180 * density).toInt()
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 28f * density
                setColor(Color.parseColor("#E606101E"))
                setStroke((1.5f * density).toInt(), Color.parseColor("#00E5FF"))
            }
            background = bg
            setPadding(
                (10 * density).toInt(),
                (8 * density).toInt(),
                (10 * density).toInt(),
                (8 * density).toInt()
            )
        }

        val reactorOrb = TextView(this).apply {
            text = "◉ JARVIS"
            setTextColor(Color.parseColor("#00E5FF"))
            textSize = 12f
            setPadding((6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt(), (4 * density).toInt())
        }

        val actionsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        controlsRow = actionsLayout

        fun makeActionChip(label: String, hexColor: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(Color.parseColor(hexColor))
                textSize = 11f
                setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
                setOnClickListener { onClick() }
            }
        }

        actionsLayout.addView(
            makeActionChip("🎙️ Voice", "#00E676") {
                val launch = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(launch)
                JarvisWakeEventBus.emitWakeCommand(
                    WakeCommandEvent(
                        fullTranscript = "Jarvis listen",
                        strippedCommand = "wake",
                        isStopCommand = false,
                        isUnlockCommand = false
                    )
                )
            }
        )
        actionsLayout.addView(
            makeActionChip("⬇ Scroll", "#00E5FF") {
                JarvisAccessibilityService.activeInstance?.performScroll(ScrollDirection.DOWN)
            }
        )
        actionsLayout.addView(
            makeActionChip("⬆ Up", "#00E5FF") {
                JarvisAccessibilityService.activeInstance?.performScroll(ScrollDirection.UP)
            }
        )
        actionsLayout.addView(
            makeActionChip("📸 Shot", "#FFB300") {
                JarvisAccessibilityService.activeInstance?.takeScreenshot()
            }
        )
        actionsLayout.addView(
            makeActionChip("✕", "#FF5252") {
                stopSelf()
            }
        )

        container.addView(reactorOrb)
        container.addView(actionsLayout)

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f

        reactorOrb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = abs(event.rawX - touchX) > 12 || abs(event.rawY - touchY) > 12
                    if (!moved) {
                        isExpanded = !isExpanded
                        actionsLayout.visibility = if (isExpanded) View.VISIBLE else View.GONE
                        runCatching { wm.updateViewLayout(container, params) }
                    }
                    true
                }
                else -> false
            }
        }

        rootView = container
        runCatching { wm.addView(container, params) }
    }
}
