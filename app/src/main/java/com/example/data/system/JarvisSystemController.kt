package com.example.data.system

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import com.example.data.model.Skill
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

enum class PrivacyMode(val label: String) {
    PRIVATE("Standard"),
    PUBLIC_SAFE("Public Mute"),
    HEADPHONES_ONLY("Headphones Only")
}

enum class ActionRiskLevel(val label: String) {
    READ_ONLY("Read-Only"),
    REVERSIBLE("Reversible"),
    EXTERNAL_SIDE_EFFECT("External Action"),
    DESTRUCTIVE("Security / Destructive")
}

data class PendingActionConfirmation(
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String,
    val targetSummary: String,
    val payloadText: String = "",
    val riskLevel: ActionRiskLevel,
    val actionType: String // "CALL", "WHATSAPP", "SMS", "SAFE_DELETE", "SIREN"
)

data class SystemHardwareTelemetry(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val isOnline: Boolean = true,
    val isHeadsetConnected: Boolean = false,
    val isTorchOn: Boolean = false,
    val mediaVolumePercent: Int = 70,
    val isSirenActive: Boolean = false,
    val isCruiseScrollActive: Boolean = false,
    val isAccessibilityEnabled: Boolean = false,
    val activeProtocol: String? = null
)

/**
 * Validated Android system action adapter & 18-Skill executor following the
 * J.A.R.V.I.S. Blueprint + Gap Analysis Addendum safety architecture.
 */
class JarvisSystemController(
    private val context: Context,
    val wallpaperStudio: JarvisWallpaperStudio = JarvisWallpaperStudio(context)
) {
    private var torchEnabled = false
    private var sirenJob: Job? = null
    private var cruiseScrollJob: Job? = null
    private var activeProtocolName: String? = null

    fun isNetworkOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    }

    fun isHeadphonesConnected(): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
        } else {
            false
        }
    }

    fun readTelemetry(): SystemHardwareTelemetry {
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 } ?: 100
        val isCharging = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            batteryManager?.isCharging == true
        } else {
            false
        }

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val maxVol = (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
        val curVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 10
        val volPct = ((curVol * 100f) / maxVol).toInt().coerceIn(0, 100)

        return SystemHardwareTelemetry(
            batteryPercent = level,
            isCharging = isCharging,
            isOnline = isNetworkOnline(),
            isHeadsetConnected = isHeadphonesConnected(),
            isTorchOn = torchEnabled,
            mediaVolumePercent = volPct,
            isSirenActive = sirenJob?.isActive == true,
            isCruiseScrollActive = cruiseScrollJob?.isActive == true,
            isAccessibilityEnabled = JarvisAccessibilityService.isServiceEnabled(context),
            activeProtocol = activeProtocolName
        )
    }

    /**
     * Universal Stop Interrupt: stops Siren, Torch strobe, and Cruise Auto-Scroll immediately.
     */
    fun stopAllSystemJobs() {
        sirenJob?.cancel()
        sirenJob = null
        cruiseScrollJob?.cancel()
        cruiseScrollJob = null
        runCatching { toggleTorch(false) }
    }

    /**
     * S13: Hardware Torch / Flashlight Toggle via CameraManager
     */
    fun toggleTorch(enable: Boolean = !torchEnabled): Result<Boolean> = runCatching {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cameraManager.cameraIdList.firstOrNull()
            ?: throw IllegalStateException("No camera flash unit found")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            cameraManager.setTorchMode(cameraId, enable)
        }
        torchEnabled = enable
        torchEnabled
    }

    /**
     * S13: Adjust System Media Volume (0..100%)
     */
    fun setMediaVolumePercent(percent: Int): Result<Int> = runCatching {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = ((percent.coerceIn(0, 100) / 100f) * max).toInt()
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        percent.coerceIn(0, 100)
    }

    /**
     * S01: Screen Wake & Permitted Assistant Surface (requests standard system credential unlock if locked;
     * never stores or auto-taps PIN/passwords).
     */
    fun wakeScreenAndRequestStandardUnlock(activity: Activity?): Result<String> = runCatching {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        activity?.runOnUiThread {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                activity.setShowWhenLocked(true)
                activity.setTurnScreenOn(true)
            }
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && km?.isKeyguardLocked == true) {
                km.requestDismissKeyguard(activity, null)
            }
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        @Suppress("DEPRECATION")
        val wl = pm?.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "jarvis:assistant_wake"
        )
        wl?.acquire(10_000L)
        if (km?.isKeyguardLocked == true) {
            "Screen awake · System unlock requested"
        } else {
            "Screen awake · Keep-Screen-On active"
        }
    }

    /**
     * S04: Omni-Directional Cruise Auto-Scroll toggle via [JarvisAccessibilityService].
     * Automatically halts if a banking app, password field, or secure window is encountered.
     */
    fun toggleCruiseScroll(
        scope: CoroutineScope,
        direction: ScrollDirection = ScrollDirection.DOWN
    ): Boolean {
        return if (cruiseScrollJob?.isActive == true) {
            cruiseScrollJob?.cancel()
            cruiseScrollJob = null
            false
        } else {
            cruiseScrollJob = scope.launch {
                while (true) {
                    val service = JarvisAccessibilityService.activeInstance
                    if (service != null) {
                        val scrollRes = service.performScroll(direction)
                        if (scrollRes.isFailure) {
                            // Stop auto-scroll immediately if blocked by privacy guard
                            cruiseScrollJob?.cancel()
                            cruiseScrollJob = null
                            break
                        }
                    }
                    delay(2800L)
                }
            }
            true
        }
    }

    /**
     * S04 / S05: Single safe scroll via [JarvisAccessibilityService].
     */
    fun performAccessibilityScroll(direction: ScrollDirection = ScrollDirection.DOWN): Result<String> {
        val service = JarvisAccessibilityService.activeInstance
            ?: return Result.failure(
                IllegalStateException("[NEEDS_USER] Enable Jarvis OS in Android Accessibility Settings to scroll.")
            )
        return service.performScroll(direction)
    }

    /**
     * S05: Safe global Back action via [JarvisAccessibilityService].
     */
    fun performAccessibilityBack(): Result<String> {
        val service = JarvisAccessibilityService.activeInstance
            ?: return Result.failure(
                IllegalStateException("[NEEDS_USER] Enable Jarvis OS in Android Accessibility Settings for Back navigation.")
            )
        return service.goBack()
    }

    /**
     * S05: Safe global Home action via [JarvisAccessibilityService].
     */
    fun performAccessibilityHome(): Result<String> {
        val service = JarvisAccessibilityService.activeInstance
            ?: return Result.failure(
                IllegalStateException("[NEEDS_USER] Enable Jarvis OS in Android Accessibility Settings for Home navigation.")
            )
        return service.goHome()
    }

    /**
     * Opens Android's system Accessibility Settings so the user can opt in or opt out of [JarvisAccessibilityService].
     */
    fun openAccessibilitySettings(): Result<String> = runCatching {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened Android Accessibility Settings"
    }

    /**
     * S06: Telecom Call Dialer + Speakerphone routing (invoked after user confirmation)
     */
    fun placeCallOrOpenDialer(phoneOrQuery: String, speakerphone: Boolean = true): Result<String> = runCatching {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        @Suppress("DEPRECATION")
        audioManager?.isSpeakerphoneOn = speakerphone

        val sanitized = phoneOrQuery.filter { it.isDigit() || it == '+' }
        val uri = if (sanitized.isNotBlank()) Uri.parse("tel:$sanitized") else Uri.parse("tel:")
        val intent = Intent(Intent.ACTION_DIAL, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Dialer opened${if (sanitized.isNotBlank()) " for $sanitized" else ""}"
    }

    /**
     * S07: WhatsApp & SMS Composer Handoff (invoked after user confirmation)
     */
    fun sendWhatsAppOrSms(phone: String, message: String, preferWhatsApp: Boolean = true): Result<String> = runCatching {
        val cleanPhone = phone.filter { it.isDigit() || it == '+' }
        if (preferWhatsApp) {
            val encoded = Uri.encode(message)
            val waUri = Uri.parse("https://wa.me/$cleanPhone?text=$encoded")
            val waIntent = Intent(Intent.ACTION_VIEW, waUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(waIntent)
            "WhatsApp draft opened"
        } else {
            val smsUri = Uri.parse("smsto:$cleanPhone")
            val smsIntent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(smsIntent)
            "SMS draft opened"
        }
    }

    /**
     * S10: Launch Camera Capture / World Scanner
     */
    fun openCameraScanner(): Result<String> = runCatching {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Camera scanner launched"
    }

    /**
     * S11: Media Playback Controller (Play/Pause/Next/Prev + YouTube/Spotify Deep-Link)
     */
    fun controlMediaPlayback(actionOrQuery: String): Result<String> = runCatching {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val lower = actionOrQuery.lowercase()
        when {
            lower.contains("next") || lower.contains("skip") -> {
                dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_NEXT)
                "Skipped to next track"
            }
            lower.contains("prev") || lower.contains("back") -> {
                dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                "Returned to previous track"
            }
            lower.contains("pause") || lower.contains("stop") || lower == "play" -> {
                dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                "Toggled media playback"
            }
            else -> {
                val query = actionOrQuery
                    .replace("/media", "", ignoreCase = true)
                    .replace("play", "", ignoreCase = true)
                    .trim()
                    .ifBlank { "Jarvis ambient focus music" }
                val ytIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(ytIntent)
                "Media search: $query"
            }
        }
    }

    private fun dispatchMediaKey(audioManager: AudioManager, keyCode: Int) {
        val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
        audioManager.dispatchMediaKeyEvent(down)
        audioManager.dispatchMediaKeyEvent(up)
    }

    /**
     * S12: Schedule Guardian (System Alarm & Timer Intents)
     */
    fun setSystemAlarm(hour: Int = 8, minutes: Int = 0, label: String = "J.A.R.V.I.S."): Result<String> = runCatching {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minutes.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        val formattedMin = minutes.toString().padStart(2, '0')
        "Alarm set for $hour:$formattedMin ($label)"
    }

    /**
     * S13: Open System Settings Panel (Wi-Fi, Bluetooth, Display, Sound)
     */
    fun openSystemPanel(panelType: String): Result<String> = runCatching {
        val action = when (panelType.lowercase()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "dnd" -> Settings.ACTION_SOUND_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened $panelType settings"
    }

    /**
     * S15: Multi-Action Protocol Executor (Work Mode, Driving Mode, Sleep Protocol, Mark-85)
     */
    suspend fun executeProtocol(protocolName: String): Result<String> {
        return runCatching {
            val lower = protocolName.lowercase()
            when {
                lower.contains("sleep") || lower.contains("night") -> {
                    activeProtocolName = "Sleep Protocol"
                    runCatching { toggleTorch(false) }
                    runCatching { setMediaVolumePercent(15) }
                    wallpaperStudio.generateAndApplyWallpaper("Stealth dark emerald minimal cyber matrix", WallpaperTarget.BOTH)
                    "Sleep Protocol active: Torch OFF, Volume 15%, Dark AMOLED Wallpaper applied"
                }
                lower.contains("drive") || lower.contains("driving") -> {
                    activeProtocolName = "Driving Protocol"
                    runCatching { setMediaVolumePercent(85) }
                    "Driving Protocol active: Volume 85%, Hands-free HUD ready"
                }
                lower.contains("combat") || lower.contains("iron") || lower.contains("red") || lower.contains("85") -> {
                    activeProtocolName = "Mark-85 Protocol"
                    runCatching { setMediaVolumePercent(90) }
                    wallpaperStudio.generateAndApplyWallpaper("Crimson gold Iron Man Mark 85 Arc Reactor armor", WallpaperTarget.BOTH)
                    "Mark-85 Protocol active: Crimson-Gold Wallpaper & HUD engaged"
                }
                else -> {
                    activeProtocolName = "Work Mode"
                    runCatching { setMediaVolumePercent(50) }
                    wallpaperStudio.generateAndApplyWallpaper("Cyan Arc Reactor high-contrast HUD", WallpaperTarget.BOTH)
                    "Work Mode active: Volume 50%, Cyan HUD Wallpaper set"
                }
            }
        }
    }

    /**
     * S17: Anti-Theft & Find Phone Siren + Torch Strobe
     */
    fun toggleEmergencySiren(scope: CoroutineScope): Boolean {
        if (sirenJob?.isActive == true) {
            sirenJob?.cancel()
            sirenJob = null
            runCatching { toggleTorch(false) }
            return false
        }
        sirenJob = scope.launch(Dispatchers.Default) {
            runCatching { setMediaVolumePercent(100) }
            val toneGen = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()
            try {
                repeat(12) { idx ->
                    runCatching { toggleTorch(idx % 2 == 0) }
                    toneGen?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 350)
                    delay(450L)
                }
            } finally {
                runCatching { toggleTorch(false) }
                toneGen?.release()
            }
        }
        return true
    }

    /**
     * S18: PC & Smart Home Wake-on-LAN UDP Magic Packet Sender
     */
    suspend fun sendWakeOnLanPacket(macAddress: String = "AA:BB:CC:DD:EE:FF", broadcastIp: String = "255.255.255.255"): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val hex = macAddress.split(":", "-").filter { it.length == 2 }
                val macBytes = if (hex.size == 6) {
                    ByteArray(6) { i -> hex[i].toInt(16).toByte() }
                } else {
                    byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte())
                }
                val packetBytes = ByteArray(6 + 16 * macBytes.size)
                for (i in 0 until 6) packetBytes[i] = 0xFF.toByte()
                for (i in 6 until packetBytes.size step macBytes.size) {
                    System.arraycopy(macBytes, 0, packetBytes, i, macBytes.size)
                }
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    val address = InetAddress.getByName(broadcastIp)
                    val packet = DatagramPacket(packetBytes, packetBytes.size, address, 9)
                    socket.send(packet)
                }
                "Wake-on-LAN Magic Packet sent to $macAddress"
            }
        }

    companion object {
        fun buildBlueprint18Skills(): List<Skill> = listOf(
            Skill(
                command = "/wake-unlock",
                name = "S01 · Screen Wake & Assistant Surface",
                description = "Wakes screen, enables assistant overlay, and requests standard system credential unlock.",
                instructions = "Execute WAKE_ASSISTANT_SURFACE: wake screen via PowerManager, show permitted assistant surface, and use KeyguardManager.requestDismissKeyguard for standard credential unlock.",
                requiredFiles = "SYSTEM · WAKE_ASSISTANT_SURFACE"
            ),
            Skill(
                command = "/hud-voice",
                name = "S02 · Sci-Fi HUD & Voice Engine",
                description = "Rotating Arc-Reactor HUD with online/offline voice synthesis.",
                instructions = "Activate HUD_VOICE_ENGINE: switch to real-time rotating Arc-Reactor visualizer and speak response aloud.",
                requiredFiles = "SYSTEM · HUD_VOICE_ENGINE"
            ),
            Skill(
                command = "/wallpaper",
                name = "S03 · AI Wallpaper & Lockscreen Studio",
                description = "Generates a 9:16 AMOLED sci-fi wallpaper and applies it to Home, Lockscreen, or Both.",
                instructions = "Execute GENERATE_SET_WALLPAPER: expand user prompt into a 9:16 AMOLED visual theme, render sRGB Bitmap, and apply via WallpaperManager to Home, Lockscreen, or Both with undo support.",
                requiredFiles = "SYSTEM · GENERATE_SET_WALLPAPER"
            ),
            Skill(
                command = "/scroll-pilot",
                name = "S04 · Omni-Directional Scroll Pilot",
                description = "Hands-free directional swipe & continuous Cruise Auto-Scroll loop.",
                instructions = "Execute UI_SCROLL_PILOT: toggle continuous hands-free Cruise Auto-Scroll or directional swipe.",
                requiredFiles = "SYSTEM · UI_SCROLL_PILOT"
            ),
            Skill(
                command = "/ui-agent",
                name = "S05 · App & System Navigation Agent",
                description = "Opens apps, system settings panels, and navigates supported screens.",
                instructions = "Execute UI_NODE_AGENT: parse target app or system panel from user command and launch directly.",
                requiredFiles = "SYSTEM · UI_NODE_AGENT"
            ),
            Skill(
                command = "/call",
                name = "S06 · Call Handoff & Speaker Control",
                description = "Confirms recipient and opens phone dialer with speakerphone routing.",
                instructions = "Execute TELECOM_CALL_MANAGER: confirm target number/contact, enable speakerphone routing, and open ACTION_DIAL.",
                requiredFiles = "SYSTEM · TELECOM_CALL_MANAGER"
            ),
            Skill(
                command = "/message",
                name = "S07 · WhatsApp & SMS Draft Secretary",
                description = "Drafts messages in your voice and opens WhatsApp or SMS after confirmation.",
                instructions = "Execute MESSAGING_AUTOMATOR: draft reply using voice.md, read back recipient and text for confirmation, and open WhatsApp or SMS composer.",
                requiredFiles = "voice.md · MESSAGING_AUTOMATOR"
            ),
            Skill(
                command = "/safe-delete",
                name = "S08 · Recoverable Delete & Cleanup",
                description = "Deletes obsolete items or session logs with explicit confirmation and 1-tap Undo.",
                instructions = "Execute SAFE_DELETE_MANAGER: require explicit user confirmation before deletion and keep recoverable Undo copy.",
                requiredFiles = "SYSTEM · SAFE_DELETE_MANAGER"
            ),
            Skill(
                command = "/screen-vision",
                name = "S09 · Screen Vision Inspector",
                description = "Analyzes or translates user-selected screen context with Gemini Vision.",
                instructions = "Execute SCREEN_VISION_INSPECTOR: inspect current context and provide a concise breakdown or translation.",
                requiredFiles = "CLAUDE.md · SCREEN_VISION_INSPECTOR"
            ),
            Skill(
                command = "/camera-eye",
                name = "S10 · Real-World Camera Scanner",
                description = "Launches camera scanner to inspect real-world objects, parts, or invoices.",
                instructions = "Execute CAMERA_WORLD_SCANNER: launch camera scanner and analyze visual input.",
                requiredFiles = "SYSTEM · CAMERA_WORLD_SCANNER"
            ),
            Skill(
                command = "/media",
                name = "S11 · Media, YouTube & Music Controller",
                description = "Controls play/pause/next/prev or searches tracks on YouTube & Spotify.",
                instructions = "Execute MEDIA_PLAYBACK_CONTROLLER: dispatch media transport keys or launch YouTube/Spotify playback for the requested query.",
                requiredFiles = "SYSTEM · MEDIA_PLAYBACK_CONTROLLER"
            ),
            Skill(
                command = "/schedule",
                name = "S12 · Alarms, Timers & Schedule Guardian",
                description = "Sets system alarms, timers, and daily priority briefings.",
                instructions = "Execute SCHEDULE_GUARDIAN: set Android system alarm via AlarmClock intent and align with goals.md.",
                requiredFiles = "goals.md · SCHEDULE_GUARDIAN"
            ),
            Skill(
                command = "/hardware",
                name = "S13 · Hardware & System Toggles",
                description = "Controls Flashlight/Torch, Volume, Wi-Fi, Bluetooth, Display, and Battery telemetry.",
                instructions = "Execute SYSTEM_HARDWARE_CONTROL: toggle Flashlight via CameraManager, set Volume via AudioManager, or open Wi-Fi/Bluetooth panels.",
                requiredFiles = "SYSTEM · SYSTEM_HARDWARE_CONTROL"
            ),
            Skill(
                command = "/macro",
                name = "S14 · Custom Routine Macro Recorder",
                description = "Saves and replays multi-step custom command macros by voice.",
                instructions = "Execute MACRO_SKILL_RECORDER: record or replay custom multi-step action sequence.",
                requiredFiles = "SYSTEM · MACRO_SKILL_RECORDER"
            ),
            Skill(
                command = "/protocol",
                name = "S15 · Multi-Action Protocol Executor",
                description = "Runs chained system routines: Work Mode, Driving Mode, Sleep, or Mark-85 Protocol.",
                instructions = "Execute PROTOCOL_EXECUTOR: run multi-action system routine (set volume, torch, AMOLED wallpaper, and briefing).",
                requiredFiles = "CLAUDE.md, goals.md · PROTOCOL_EXECUTOR"
            ),
            Skill(
                command = "/memory-rag",
                name = "S16 · Long-Term Personal Memory Vault",
                description = "Stores and recalls personal facts, vehicle spots, GST/party notes, and business files.",
                instructions = "Execute MEMORY_VAULT_RAG: retrieve or store long-term personal and business facts in the Vault.",
                requiredFiles = "CLAUDE.md, offers.md, customers.md · MEMORY_VAULT_RAG"
            ),
            Skill(
                command = "/siren",
                name = "S17 · Security Siren & Strobe Locator",
                description = "Triggers max-volume emergency alarm siren and camera LED strobe.",
                instructions = "Execute SECURITY_LOCATOR_SIREN: activate max-volume alarm tone and flashlight strobe.",
                requiredFiles = "SYSTEM · SECURITY_LOCATOR_SIREN"
            ),
            Skill(
                command = "/iot-bridge",
                name = "S18 · PC Wake-on-LAN & Smart Home Bridge",
                description = "Dispatches UDP Wake-on-LAN magic packets to wake PC or trigger local webhooks.",
                instructions = "Execute IOT_PC_BRIDGE: broadcast UDP Wake-on-LAN magic packet on local network.",
                requiredFiles = "SYSTEM · IOT_PC_BRIDGE"
            ),
            Skill(
                command = "/plan-day",
                name = "Daily Priority Planner",
                description = "Ranks your top 3 revenue-moving tasks for today from goals.md.",
                instructions = "Read goals.md and CLAUDE.md. Rank my three most important tasks today in priority order with time blocks.",
                requiredFiles = "CLAUDE.md, goals.md, offers.md"
            ),
            Skill(
                command = "/numbers",
                name = "Weekly KPI Analyzer",
                description = "Analyzes numbers.csv and highlights week-over-week growth and bottlenecks.",
                instructions = "Read numbers.csv and goals.md. Compare the latest week against prior weeks and recommend one concrete action.",
                requiredFiles = "CLAUDE.md, numbers.csv, goals.md"
            ),
            Skill(
                command = "/inbox",
                name = "Executive Inbox Responder",
                description = "Drafts client replies in your exact tone from voice.md and offers.md.",
                instructions = "Read voice.md, offers.md, and customers.md. Draft concise, high-converting replies to incoming client messages.",
                requiredFiles = "CLAUDE.md, voice.md, offers.md, customers.md"
            )
        )
    }
}
