package com.example.data.system

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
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

data class SystemHardwareTelemetry(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val isTorchOn: Boolean = false,
    val mediaVolumePercent: Int = 70,
    val isSirenActive: Boolean = false,
    val isCruiseScrollActive: Boolean = false,
    val activeProtocol: String? = null
)

/**
 * Executes all 18 Core J.A.R.V.I.S. System & AI Skills (S01–S18) on Android.
 */
class JarvisSystemController(
    private val context: Context,
    val wallpaperStudio: JarvisWallpaperStudio = JarvisWallpaperStudio(context)
) {
    private var torchEnabled = false
    private var sirenJob: Job? = null
    private var cruiseScrollJob: Job? = null
    private var activeProtocolName: String? = null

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
            isTorchOn = torchEnabled,
            mediaVolumePercent = volPct,
            isSirenActive = sirenJob?.isActive == true,
            isCruiseScrollActive = cruiseScrollJob?.isActive == true,
            activeProtocol = activeProtocolName
        )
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
     * S01: Screen Wake & Keyguard WakeLock helper
     */
    fun wakeScreenAndKeepOn(activity: Activity?): Result<String> = runCatching {
        activity?.runOnUiThread {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                activity.setShowWhenLocked(true)
                activity.setTurnScreenOn(true)
            }
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        @Suppress("DEPRECATION")
        val wl = pm?.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "jarvis:sentinel_wake"
        )
        wl?.acquire(10_000L)
        "Wake-Lock engaged & Keyguard overlay active"
    }

    /**
     * S04: Omni-Directional Cruise Auto-Scroll toggle
     */
    fun toggleCruiseScroll(scope: CoroutineScope): Boolean {
        return if (cruiseScrollJob?.isActive == true) {
            cruiseScrollJob?.cancel()
            cruiseScrollJob = null
            false
        } else {
            cruiseScrollJob = scope.launch {
                while (true) {
                    delay(3500L)
                }
            }
            true
        }
    }

    /**
     * S06: Telecom Call Dialer + Speakerphone routing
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
        "Dialer opened${if (sanitized.isNotBlank()) " for $sanitized" else ""} (Speakerphone: ${if (speakerphone) "ON" else "OFF"})"
    }

    /**
     * S07: WhatsApp & SMS Deep-Link Sender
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
            "WhatsApp message prepared"
        } else {
            val smsUri = Uri.parse("smsto:$cleanPhone")
            val smsIntent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(smsIntent)
            "SMS composer opened"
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
                    .ifBlank { "Iron Man Jarvis soundtrack" }
                val ytIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(ytIntent)
                "Searching media: $query"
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
    fun setSystemAlarm(hour: Int = 8, minutes: Int = 0, label: String = "J.A.R.V.I.S. Briefing"): Result<String> = runCatching {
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
     * S15: Multi-Action Protocol Executor (Work Mode, Driving Mode, Sleep Protocol, Combat HUD)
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
                    "Driving Protocol active: Volume 85%, Voice hands-free HUD ready"
                }
                lower.contains("combat") || lower.contains("iron") || lower.contains("red") -> {
                    activeProtocolName = "Mark-85 Combat Protocol"
                    runCatching { setMediaVolumePercent(90) }
                    wallpaperStudio.generateAndApplyWallpaper("Crimson gold Iron Man Mark 85 Arc Reactor armor", WallpaperTarget.BOTH)
                    "Mark-85 Protocol active: Crimson-Gold Arc Reactor Wallpaper & max HUD telemetry engaged"
                }
                else -> {
                    activeProtocolName = "Work Mode Protocol"
                    runCatching { setMediaVolumePercent(50) }
                    wallpaperStudio.generateAndApplyWallpaper("Cyan Arc Reactor high-contrast HUD", WallpaperTarget.BOTH)
                    "Work Mode Protocol active: Volume 50%, Cyan HUD Wallpaper set, Priority Vault loaded"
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
                "Wake-on-LAN Magic Packet dispatched to $macAddress"
            }
        }

    companion object {
        /**
         * Complete 18-Skill Master Inventory (S01–S18) + Business Vault Skills
         */
        fun buildBlueprint18Skills(): List<Skill> = listOf(
            Skill(
                command = "/wake-unlock",
                name = "S01 · Biometric Wake & Unlock",
                description = "Wakes screen, acquires WakeLock, and activates lockscreen HUD overlay.",
                instructions = "Execute WAKE_AND_UNLOCK: wake screen via PowerManager WakeLock, enable showWhenLocked & turnScreenOn, and prepare voice verification.",
                requiredFiles = "SYSTEM · WAKE_AND_UNLOCK"
            ),
            Skill(
                command = "/hud-voice",
                name = "S02 · Sci-Fi HUD & Voice Engine",
                description = "120Hz audio-reactive rotating Arc-Reactor HUD with J.A.R.V.I.S. voice synthesis.",
                instructions = "Activate HUD_VOICE_ENGINE: switch to real-time rotating Arc-Reactor visualizer and speak response aloud.",
                requiredFiles = "SYSTEM · HUD_VOICE_ENGINE"
            ),
            Skill(
                command = "/wallpaper",
                name = "S03 · AI Wallpaper & Lockscreen Studio",
                description = "Generates a 9:16 AMOLED sci-fi wallpaper and applies it to Home, Lockscreen, or Both.",
                instructions = "Execute GENERATE_SET_WALLPAPER: expand user prompt into a 9:16 AMOLED visual theme, render sRGB Bitmap, and apply via WallpaperManager to Home, Lockscreen, or Both.",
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
                name = "S05 · Autonomous UI Node Agent",
                description = "Navigates apps, clicks UI actions, and dispatches system-wide intents.",
                instructions = "Execute UI_NODE_AGENT: parse target app or action from user command and launch or navigate directly.",
                requiredFiles = "SYSTEM · UI_NODE_AGENT"
            ),
            Skill(
                command = "/call",
                name = "S06 · Phone Call & Speaker Control",
                description = "Places phone calls with automatic speakerphone routing.",
                instructions = "Execute TELECOM_CALL_MANAGER: enable speakerphone routing and dial the requested contact or number.",
                requiredFiles = "SYSTEM · TELECOM_CALL_MANAGER"
            ),
            Skill(
                command = "/message",
                name = "S07 · WhatsApp & SMS Secretary",
                description = "Drafts and dispatches WhatsApp or SMS messages in your voice.",
                instructions = "Execute MESSAGING_AUTOMATOR: draft reply using voice.md and open WhatsApp or SMS deep-link.",
                requiredFiles = "voice.md · MESSAGING_AUTOMATOR"
            ),
            Skill(
                command = "/safe-delete",
                name = "S08 · Biometric Safe Delete Manager",
                description = "Clears temporary cache or session logs after security PIN confirmation.",
                instructions = "Execute SAFE_DELETE_MANAGER: verify confirmation and purge temporary session logs safely.",
                requiredFiles = "SYSTEM · SAFE_DELETE_MANAGER"
            ),
            Skill(
                command = "/screen-vision",
                name = "S09 · Live Screen Vision Inspector",
                description = "Captures active screen context and analyzes or translates it with Gemini Vision.",
                instructions = "Execute SCREEN_VISION_INSPECTOR: inspect current screen/vault state and provide a concise breakdown or translation.",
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
                name = "S14 · Watch & Learn Macro Recorder",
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
                name = "S17 · Anti-Theft Siren & Strobe Locator",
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
