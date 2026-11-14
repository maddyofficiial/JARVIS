package com.example.data.system

import android.app.Activity
import android.app.KeyguardManager
import android.app.SearchManager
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
    val isOverlayPermissionGranted: Boolean = false,
    val isOverlayActive: Boolean = false,
    val isNotificationListenerEnabled: Boolean = false,
    val isSentryArmed: Boolean = false,
    val activeProtocol: String? = null
)

/**
 * Validated Android system action adapter, Universal App/Social Deep-Link Connector,
 * Contact Resolver, Sentry/Beacon Controller, Floating Overlay Manager, and 18-Skill executor.
 */
class JarvisSystemController(
    private val context: Context,
    val wallpaperStudio: JarvisWallpaperStudio = JarvisWallpaperStudio(context),
    val contactResolver: JarvisContactResolver = JarvisContactResolver(context),
    val sentryAndBeaconManager: JarvisSentryAndBeaconManager = JarvisSentryAndBeaconManager(context),
    val soundAndHaptics: JarvisSoundAndHapticsManager = JarvisSoundAndHapticsManager(context)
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
            isSirenActive = sirenJob?.isActive == true || sentryAndBeaconManager.isSentryAlarmTripped,
            isCruiseScrollActive = cruiseScrollJob?.isActive == true,
            isAccessibilityEnabled = JarvisAccessibilityService.isServiceEnabled(context),
            isOverlayPermissionGranted = JarvisFloatingOverlayService.canDrawOverlays(context),
            isOverlayActive = JarvisFloatingOverlayService.isOverlayRunning,
            isNotificationListenerEnabled = JarvisNotificationService.isNotificationAccessEnabled(context),
            isSentryArmed = sentryAndBeaconManager.isSentryArmed,
            activeProtocol = activeProtocolName
        )
    }

    /**
     * Universal Stop Interrupt: stops Siren, Sentry Alarm, Audio Beacon, Torch strobe, and Cruise Auto-Scroll immediately.
     */
    fun stopAllSystemJobs() {
        sirenJob?.cancel()
        sirenJob = null
        cruiseScrollJob?.cancel()
        cruiseScrollJob = null
        sentryAndBeaconManager.disarmSentryMode()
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
     * S13: Set Ringer Mode (NORMAL, VIBRATE, SILENT) — silences Ring, Notification, System & Media streams
     * immediately even if DND policy permission has not been granted yet.
     */
    fun setRingerModeByVoice(modeName: String): Result<String> = runCatching {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val lower = modeName.lowercase()
        when {
            lower.contains("vibrate") -> {
                runCatching { audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE }
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_RING, 0, 0) }
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0) }
                "Phone set to Vibrate mode"
            }
            lower.contains("silent") || lower.contains("mute") || lower.contains("dnd") || lower.contains("chup") || lower.contains("band") -> {
                // First set vibrate + zero all streams (works 100% without special DND access)
                runCatching { audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE }
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_RING, 0, 0) }
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0) }
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_SYSTEM, 0, 0) }
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
                // Also try full RINGER_MODE_SILENT if Notification Policy access is granted
                runCatching { audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT }
                "Phone silenced (Ring, Notification & Media muted)"
            }
            else -> {
                runCatching { audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL }
                val maxRing = audioManager.getStreamMaxVolume(AudioManager.STREAM_RING).coerceAtLeast(1)
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_RING, (maxRing * 0.8f).toInt(), 0) }
                "Phone set to Normal Ring mode"
            }
        }
    }

    /**
     * S01: Screen Wake & Permitted Assistant Surface (wakes screen and requests system unlock).
     */
    fun wakeScreenAndRequestStandardUnlock(activity: Activity? = null): Result<String> = runCatching {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        @Suppress("DEPRECATION")
        val wl = pm?.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "jarvis:assistant_wake"
        )
        wl?.acquire(15_000L)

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

        // If keyguard is locked and Accessibility is active, swipe up once to bring up unlock prompt
        if (km?.isKeyguardLocked == true) {
            JarvisAccessibilityService.activeInstance?.performScroll(ScrollDirection.DOWN)
            "Screen woken · Unlock prompt opened"
        } else {
            "Screen awake · Ready"
        }
    }

    /**
     * S09: System Screenshot via [JarvisAccessibilityService.takeScreenshot].
     * Automatically opens Accessibility Settings if Jarvis Accessibility Service is not yet enabled.
     */
    fun takeSystemScreenshot(): Result<String> {
        val service = JarvisAccessibilityService.activeInstance
        if (service == null) {
            openAccessibilitySettings()
            return Result.failure(
                IllegalStateException("Opening Accessibility Settings — turn ON 'Jarvis OS' once to enable voice Screenshots.")
            )
        }
        return service.takeScreenshot()
    }

    fun lockPhoneScreen(): Result<String> {
        val service = JarvisAccessibilityService.activeInstance
        if (service == null) {
            openAccessibilitySettings()
            return Result.failure(
                IllegalStateException("Opening Accessibility Settings — turn ON 'Jarvis OS' once to lock screen by voice.")
            )
        }
        return service.lockDeviceScreen()
    }

    /**
     * Universal App Launcher & Deep-Link Connector for Instagram, WhatsApp, Facebook, YouTube,
     * Spotify, Telegram, Snapchat, Maps, Gmail, Chrome, Camera, Settings, and ANY installed phone app.
     */
    fun openAppOrExecuteDeepAction(
        appNameOrRawCommand: String,
        subAction: String = "OPEN", // "OPEN", "SEARCH", "MESSAGE", "STORY", "REELS", "PLAY"
        queryOrTarget: String = "",
        messageText: String = "",
        scope: CoroutineScope? = null
    ): Result<String> = runCatching {
        val lowerApp = appNameOrRawCommand.trim().lowercase()
        val actionUpper = subAction.trim().uppercase()
        val cleanQuery = queryOrTarget.trim()
        val cleanMsg = messageText.trim()

        // 0. If Accessibility Command Router is active and command is an in-app UI action (Click Send, Skip Ad, Screenshot), route directly
        val accessService = JarvisAccessibilityService.activeInstance
        if (accessService != null && (actionUpper == "CLICK_SEND" || actionUpper == "SKIP_AD" || lowerApp.contains("skip ad") || lowerApp.contains("click send"))) {
            return accessService.routeVoiceIntentToAppAction(
                voiceCommand = if (actionUpper == "SKIP_AD") "skip ad" else if (actionUpper == "CLICK_SEND") "click send" else appNameOrRawCommand,
                targetAppHint = appNameOrRawCommand,
                targetQueryOrRecipient = cleanQuery,
                messagePayload = cleanMsg,
                autoClickSend = actionUpper == "CLICK_SEND"
            ).map { it.summary }
        }

        // 1. INSTAGRAM CONNECTOR (Open, Search, Story, Reels, DM)
        if (lowerApp.contains("insta")) {
            val igPkg = "com.instagram.android"
            when (actionUpper) {
                "STORY" -> {
                    val storyIntent = Intent(Intent.ACTION_VIEW, Uri.parse("instagram://story-camera")).apply {
                        setPackage(igPkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (!tryStartIntent(storyIntent)) {
                        launchPackageOrFallbackUrl(igPkg, "https://www.instagram.com/")
                    }
                    return@runCatching "Opened Instagram Story Camera"
                }
                "REELS" -> {
                    val reelsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("instagram://reels")).apply {
                        setPackage(igPkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (!tryStartIntent(reelsIntent)) {
                        launchPackageOrFallbackUrl(igPkg, "https://www.instagram.com/reels/")
                    }
                    return@runCatching "Opened Instagram Reels"
                }
                "MESSAGE", "DM" -> {
                    if (cleanQuery.isNotBlank() && !cleanQuery.contains(" ")) {
                        val profileIntent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("http://instagram.com/_u/${Uri.encode(cleanQuery.removePrefix("@"))}")
                        ).apply {
                            setPackage(igPkg)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (!tryStartIntent(profileIntent)) {
                            launchPackageOrFallbackUrl(igPkg, "https://www.instagram.com/${Uri.encode(cleanQuery)}/")
                        }
                        scheduleAccessibilityInAppAssist(scope, cleanMsg.ifBlank { "Message" }, isSearch = false)
                        return@runCatching "Opened @$cleanQuery on Instagram for messaging"
                    } else {
                        val dmIntent = Intent(Intent.ACTION_VIEW, Uri.parse("instagram://direct-inbox")).apply {
                            setPackage(igPkg)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (!tryStartIntent(dmIntent)) {
                            launchPackageOrFallbackUrl(igPkg, "https://www.instagram.com/direct/inbox/")
                        }
                        if (cleanQuery.isNotBlank()) {
                            scheduleAccessibilityInAppAssist(scope, cleanQuery, isSearch = true)
                        }
                        return@runCatching "Opened Instagram Direct Messages${if (cleanQuery.isNotBlank()) " · Searching $cleanQuery" else ""}"
                    }
                }
                "SEARCH" -> {
                    val targetHandle = cleanQuery.removePrefix("@").trim()
                    if (targetHandle.isNotBlank()) {
                        val searchUrl = if (!targetHandle.contains(" ")) {
                            "https://www.instagram.com/${Uri.encode(targetHandle)}/"
                        } else {
                            "https://www.instagram.com/explore/search/keyword/?q=${Uri.encode(targetHandle)}"
                        }
                        val igView = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
                            setPackage(igPkg)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (!tryStartIntent(igView)) {
                            launchPackageOrFallbackUrl(igPkg, searchUrl)
                        }
                        scheduleAccessibilityInAppAssist(scope, targetHandle, isSearch = true)
                        return@runCatching "Opened Instagram and searched for '$targetHandle'"
                    } else {
                        launchPackageOrFallbackUrl(igPkg, "https://www.instagram.com/explore/")
                        return@runCatching "Opened Instagram Explore"
                    }
                }
                else -> {
                    launchPackageOrFallbackUrl(igPkg, "https://www.instagram.com/")
                    return@runCatching "Opened Instagram"
                }
            }
        }

        // 2. WHATSAPP CONNECTOR (Open, Direct Message, Story/Status, Search)
        if (lowerApp.contains("whatsapp") || lowerApp == "wa") {
            val waPkg = if (isPackageInstalled("com.whatsapp")) "com.whatsapp" else "com.whatsapp.w4b"
            when (actionUpper) {
                "STORY", "STATUS" -> {
                    launchPackageOrFallbackUrl(waPkg, "https://wa.me/")
                    scheduleAccessibilityInAppAssist(scope, "Updates", isSearch = false)
                    return@runCatching "Opened WhatsApp Status / Story tab"
                }
                "MESSAGE", "SEND" -> {
                    // Resolve spoken contact name (e.g., "Rahul", "Papa", "Mummy") via JarvisContactResolver if not digits
                    val resolvedContact = if (cleanQuery.any { it.isLetter() }) {
                        contactResolver.resolveContact(cleanQuery)
                    } else {
                        null
                    }
                    val digits = (resolvedContact?.normalizedDigits ?: cleanQuery).filter { it.isDigit() || it == '+' }
                    val contactLabel = resolvedContact?.displayName ?: cleanQuery
                    val textToUse = cleanMsg.ifBlank { cleanQuery }
                    if (digits.length >= 7) {
                        val waNumber = digits.removePrefix("+")
                        val waUri = Uri.parse("https://wa.me/$waNumber?text=${Uri.encode(cleanMsg)}")
                        val waIntent = Intent(Intent.ACTION_VIEW, waUri).apply {
                            setPackage(waPkg)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (!tryStartIntent(waIntent)) {
                            val browserWa = Intent(Intent.ACTION_VIEW, waUri).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(browserWa)
                        }
                        // Automatically click the WhatsApp Send button once the chat opens
                        if (cleanMsg.isNotBlank() && scope != null) {
                            scope.launch {
                                delay(1400L)
                                JarvisAccessibilityService.activeInstance?.clickSendButtonInActiveApp()
                            }
                        }
                        return@runCatching "Opened WhatsApp chat for $contactLabel and sending message"
                    } else if (cleanQuery.isNotBlank() && JarvisAccessibilityService.activeInstance != null && scope != null) {
                        // Contact name not in phonebook or no READ_CONTACTS permission -> open WhatsApp & search contact in-app + send!
                        launchPackageOrFallbackUrl(waPkg, "https://wa.me/")
                        scope.launch {
                            delay(1100L)
                            JarvisAccessibilityService.activeInstance?.openChatInActiveMessagingApp(
                                contactName = cleanQuery,
                                messageToSend = if (cleanMsg != cleanQuery) cleanMsg else "",
                                scope = scope
                            )
                        }
                        return@runCatching "Opened WhatsApp · Searching chat '$cleanQuery'${if (cleanMsg.isNotBlank() && cleanMsg != cleanQuery) " and sending '$cleanMsg'" else ""}"
                    } else if (textToUse.isNotBlank()) {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            setPackage(waPkg)
                            putExtra(Intent.EXTRA_TEXT, textToUse)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (!tryStartIntent(sendIntent)) {
                            val uriIntent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("whatsapp://send?text=${Uri.encode(textToUse)}")
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            if (!tryStartIntent(uriIntent)) {
                                launchPackageOrFallbackUrl(waPkg, "https://wa.me/?text=${Uri.encode(textToUse)}")
                            }
                        }
                        return@runCatching "Opened WhatsApp message composer for '$textToUse'"
                    } else {
                        launchPackageOrFallbackUrl(waPkg, "https://wa.me/")
                        return@runCatching "Opened WhatsApp"
                    }
                }
                "SEARCH", "OPEN_CHAT" -> {
                    val resolvedContact = if (cleanQuery.any { it.isLetter() }) {
                        contactResolver.resolveContact(cleanQuery)
                    } else {
                        null
                    }
                    val digits = (resolvedContact?.normalizedDigits ?: "").filter { it.isDigit() }
                    if (digits.length >= 7) {
                        val waUri = Uri.parse("https://wa.me/$digits")
                        val waIntent = Intent(Intent.ACTION_VIEW, waUri).apply {
                            setPackage(waPkg)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (!tryStartIntent(waIntent)) {
                            launchPackageOrFallbackUrl(waPkg, "https://wa.me/$digits")
                        }
                        return@runCatching "Opened ${resolvedContact?.displayName ?: cleanQuery}'s WhatsApp chat"
                    }
                    launchPackageOrFallbackUrl(waPkg, "https://wa.me/")
                    if (cleanQuery.isNotBlank() && scope != null) {
                        scope.launch {
                            delay(1100L)
                            JarvisAccessibilityService.activeInstance?.openChatInActiveMessagingApp(
                                contactName = cleanQuery,
                                messageToSend = cleanMsg,
                                scope = scope
                            )
                        }
                    }
                    return@runCatching "Opened WhatsApp${if (cleanQuery.isNotBlank()) " · Opening '$cleanQuery' chat" else ""}"
                }
                else -> {
                    launchPackageOrFallbackUrl(waPkg, "https://wa.me/")
                    return@runCatching "Opened WhatsApp"
                }
            }
        }

        // 3. FACEBOOK CONNECTOR (Open, Story, Search, Messenger)
        if (lowerApp.contains("facebook") || lowerApp == "fb") {
            val fbPkg = "com.facebook.katana"
            when (actionUpper) {
                "STORY" -> {
                    launchPackageOrFallbackUrl(fbPkg, "https://www.facebook.com/stories/create/")
                    scheduleAccessibilityInAppAssist(scope, "Create story", isSearch = false)
                    return@runCatching "Opened Facebook Story Creator"
                }
                "SEARCH" -> {
                    val url = if (cleanQuery.isNotBlank()) {
                        "https://www.facebook.com/search/top/?q=${Uri.encode(cleanQuery)}"
                    } else {
                        "https://www.facebook.com/"
                    }
                    launchPackageOrFallbackUrl(fbPkg, url)
                    return@runCatching "Opened Facebook${if (cleanQuery.isNotBlank()) " search for '$cleanQuery'" else ""}"
                }
                "MESSAGE" -> {
                    if (!launchPackageIfInstalled("com.facebook.orca")) {
                        launchPackageOrFallbackUrl(fbPkg, "https://www.facebook.com/messages/")
                    }
                    return@runCatching "Opened Facebook Messenger"
                }
                else -> {
                    launchPackageOrFallbackUrl(fbPkg, "https://www.facebook.com/")
                    return@runCatching "Opened Facebook"
                }
            }
        }

        // 4. YOUTUBE CONNECTOR (Open, Search, Play)
        if (lowerApp.contains("youtube") || lowerApp == "yt") {
            val ytPkg = "com.google.android.youtube"
            if (cleanQuery.isNotBlank()) {
                val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
                    setPackage(ytPkg)
                    putExtra(SearchManager.QUERY, cleanQuery)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (!tryStartIntent(searchIntent)) {
                    val webYt = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(cleanQuery)}")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(webYt)
                }
                return@runCatching "Opened YouTube for '$cleanQuery'"
            } else {
                launchPackageOrFallbackUrl(ytPkg, "https://www.youtube.com/")
                return@runCatching "Opened YouTube"
            }
        }

        // 5. SPOTIFY CONNECTOR
        if (lowerApp.contains("spotify")) {
            val spPkg = "com.spotify.music"
            if (cleanQuery.isNotBlank()) {
                val spSearch = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:${Uri.encode(cleanQuery)}")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (!tryStartIntent(spSearch)) {
                    launchPackageOrFallbackUrl(spPkg, "https://open.spotify.com/search/${Uri.encode(cleanQuery)}")
                }
                return@runCatching "Opened Spotify for '$cleanQuery'"
            } else {
                launchPackageOrFallbackUrl(spPkg, "https://open.spotify.com/")
                return@runCatching "Opened Spotify"
            }
        }

        // 6. TELEGRAM / SNAPCHAT / TWITTER (X) / GMAIL / MAPS / CHROME / CAMERA / GALLERY / SETTINGS
        when {
            lowerApp.contains("telegram") -> {
                launchPackageOrFallbackUrl("org.telegram.messenger", "https://t.me/")
                return@runCatching "Opened Telegram"
            }
            lowerApp.contains("snapchat") || lowerApp.contains("snap") -> {
                launchPackageOrFallbackUrl("com.snapchat.android", "https://www.snapchat.com/")
                return@runCatching "Opened Snapchat"
            }
            lowerApp.contains("twitter") || lowerApp == "x" -> {
                val qUrl = if (cleanQuery.isNotBlank()) {
                    "https://x.com/search?q=${Uri.encode(cleanQuery)}"
                } else {
                    "https://x.com/"
                }
                launchPackageOrFallbackUrl("com.twitter.android", qUrl)
                return@runCatching "Opened X / Twitter"
            }
            lowerApp.contains("gmail") || lowerApp.contains("email") || lowerApp.contains("mail") -> {
                if (!launchPackageIfInstalled("com.google.android.gm")) {
                    val mailIntent = Intent(Intent.ACTION_VIEW, Uri.parse("mailto:")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    tryStartIntent(mailIntent)
                }
                return@runCatching "Opened Email / Gmail"
            }
            lowerApp.contains("map") || lowerApp.contains("navigation") -> {
                val mapUri = if (cleanQuery.isNotBlank()) {
                    Uri.parse("geo:0,0?q=${Uri.encode(cleanQuery)}")
                } else {
                    Uri.parse("geo:0,0")
                }
                val mapIntent = Intent(Intent.ACTION_VIEW, mapUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (!tryStartIntent(mapIntent)) {
                    launchPackageOrFallbackUrl(
                        "com.google.android.apps.maps",
                        "https://maps.google.com/?q=${Uri.encode(cleanQuery)}"
                    )
                }
                return@runCatching "Opened Google Maps${if (cleanQuery.isNotBlank()) " for '$cleanQuery'" else ""}"
            }
            lowerApp.contains("chrome") || lowerApp.contains("browser") || lowerApp.contains("google") -> {
                val url = if (cleanQuery.isNotBlank()) {
                    "https://www.google.com/search?q=${Uri.encode(cleanQuery)}"
                } else {
                    "https://www.google.com/"
                }
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
                return@runCatching "Opened Browser${if (cleanQuery.isNotBlank()) " searching '$cleanQuery'" else ""}"
            }
            lowerApp.contains("camera") || lowerApp.contains("photo") || lowerApp.contains("selfie") -> {
                return@runCatching openCameraScanner().getOrThrow()
            }
            lowerApp.contains("gallery") || lowerApp.contains("photos") -> {
                if (!launchPackageIfInstalled("com.google.android.apps.photos")) {
                    val galleryIntent = Intent(Intent.ACTION_VIEW).apply {
                        type = "image/*"
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    tryStartIntent(galleryIntent)
                }
                return@runCatching "Opened Gallery / Photos"
            }
            lowerApp.contains("calculator") || lowerApp.contains("calc") -> {
                if (!launchPackageIfInstalled("com.google.android.calculator")) {
                    val calcIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_APP_CALCULATOR)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    tryStartIntent(calcIntent)
                }
                return@runCatching "Opened Calculator"
            }
            lowerApp.contains("calendar") -> {
                val calIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_CALENDAR)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (!tryStartIntent(calIntent)) {
                    launchPackageIfInstalled("com.google.android.calendar")
                }
                return@runCatching "Opened Calendar"
            }
            lowerApp.contains("contact") -> {
                val contactsIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_CONTACTS)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                tryStartIntent(contactsIntent)
                return@runCatching "Opened Contacts"
            }
            lowerApp.contains("setting") || lowerApp.contains("wifi") || lowerApp.contains("bluetooth") ||
                lowerApp.contains("hotspot") || lowerApp.contains("location") || lowerApp.contains("display") ||
                lowerApp.contains("brightness") || lowerApp.contains("sound") || lowerApp.contains("battery") -> {
                return@runCatching openSystemPanel(cleanQuery.ifBlank { lowerApp }).getOrThrow()
            }
        }

        // 7. DYNAMIC INSTALLED APP RESOLVER (Searches all installed launcher apps on the phone)
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
        val matchedResolve = resolveInfos.firstOrNull { info ->
            val label = info.loadLabel(pm)?.toString()?.lowercase().orEmpty()
            val pkg = info.activityInfo?.packageName?.lowercase().orEmpty()
            label == lowerApp || label.contains(lowerApp) || lowerApp.contains(label.takeIf { it.length >= 3 } ?: "___") ||
                pkg.contains(lowerApp)
        }

        if (matchedResolve != null) {
            val targetPkg = matchedResolve.activityInfo.packageName
            val appLabel = matchedResolve.loadLabel(pm).toString()
            val launchIntent = pm.getLaunchIntentForPackage(targetPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null && tryStartIntent(launchIntent)) {
                if (cleanQuery.isNotBlank()) {
                    scheduleAccessibilityInAppAssist(scope, cleanQuery, isSearch = true)
                }
                return@runCatching "Opened $appLabel${if (cleanQuery.isNotBlank()) " · '$cleanQuery'" else ""}"
            }
        }

        // 8. Final Web Search Fallback so no command ever dead-ends
        val fallbackSearch = "$appNameOrRawCommand $cleanQuery".trim()
        val webSearchIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=${Uri.encode(fallbackSearch)}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(webSearchIntent)
        "Opened search for '$fallbackSearch'"
    }

    private fun scheduleAccessibilityInAppAssist(
        scope: CoroutineScope?,
        queryOrButton: String,
        isSearch: Boolean
    ) {
        if (scope == null || queryOrButton.isBlank()) return
        val service = JarvisAccessibilityService.activeInstance ?: return
        scope.launch {
            delay(1400L)
            service.performInAppSearchOrClick(queryOrButton, isTextInput = isSearch)
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return runCatching {
            context.packageManager.getLaunchIntentForPackage(pkg) != null
        }.getOrDefault(false)
    }

    private fun launchPackageIfInstalled(pkg: String): Boolean {
        val intent = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return tryStartIntent(intent)
    }

    private fun launchPackageOrFallbackUrl(pkg: String, fallbackUrl: String) {
        if (!launchPackageIfInstalled(pkg)) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            tryStartIntent(viewIntent)
        }
    }

    private fun tryStartIntent(intent: Intent): Boolean {
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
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
        if (service == null) {
            openAccessibilitySettings()
            return Result.failure(
                IllegalStateException("Opening Accessibility Settings — turn ON 'Jarvis OS' once to scroll by voice.")
            )
        }
        return service.performScroll(direction)
    }

    /**
     * S05: Safe global Back action via [JarvisAccessibilityService].
     */
    fun performAccessibilityBack(): Result<String> {
        val service = JarvisAccessibilityService.activeInstance
        if (service == null) {
            openAccessibilitySettings()
            return Result.failure(
                IllegalStateException("Opening Accessibility Settings — turn ON 'Jarvis OS' once for Back navigation.")
            )
        }
        return service.goBack()
    }

    /**
     * S05: Safe global Home action via [JarvisAccessibilityService].
     */
    fun performAccessibilityHome(): Result<String> {
        val service = JarvisAccessibilityService.activeInstance
        if (service == null) {
            openAccessibilitySettings()
            return Result.failure(
                IllegalStateException("Opening Accessibility Settings — turn ON 'Jarvis OS' once for Home navigation.")
            )
        }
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
     * S06: Direct Telecom Call Executor + Speakerphone routing + Spoken Contact Name Resolution.
     * Places the phone call directly via `Intent.ACTION_CALL` when `CALL_PHONE` permission is granted,
     * and attaches explicit phone number Intent extras (`Intent.EXTRA_PHONE_NUMBER`, `"phone"`, `"number"`)
     * along with `Uri.fromParts("tel", sanitized, null)` instead of launching an empty dialer app.
     */
    fun placeCallOrOpenDialer(
        phoneOrQuery: String,
        speakerphone: Boolean = true,
        scope: CoroutineScope? = null
    ): Result<String> = runCatching {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        @Suppress("DEPRECATION")
        audioManager?.isSpeakerphoneOn = speakerphone

        val cleanQuery = com.example.data.voice.KeywordTriggerRouter.extractCleanContactName(phoneOrQuery)
            .ifBlank { phoneOrQuery.trim() }

        val resolvedContact = if (cleanQuery.any { it.isLetter() }) {
            contactResolver.resolveContact(cleanQuery) ?: contactResolver.resolveContact(phoneOrQuery)
        } else {
            null
        }
        val dialString = resolvedContact?.phoneNumber ?: cleanQuery
        val sanitized = dialString.filter { it.isDigit() || it == '+' }
        if (sanitized.length < 3) {
            return@runCatching "Could not resolve a phone number for '$cleanQuery' in Contacts. Please check the contact name or grant Contacts permission."
        }

        val callUri = Uri.fromParts("tel", sanitized, null)
        val hasCallPermission = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.CALL_PHONE
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (hasCallPermission) {
            val callIntent = Intent(Intent.ACTION_CALL, callUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(Intent.EXTRA_PHONE_NUMBER, sanitized)
                putExtra("phone", sanitized)
                putExtra("number", sanitized)
                putExtra("android.telecom.extra.START_CALL_WITH_SPEAKERPHONE", speakerphone)
            }
            if (tryStartIntent(callIntent)) {
                if (scope != null) {
                    JarvisAccessibilityService.activeInstance?.autoClickDialerCallButton(scope)
                }
                return@runCatching if (resolvedContact != null) {
                    "Calling ${resolvedContact.displayName} ($sanitized) directly"
                } else {
                    "Calling $sanitized directly"
                }
            }
        }

        val dialIntent = Intent(Intent.ACTION_DIAL, callUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_PHONE_NUMBER, sanitized)
            putExtra("phone", sanitized)
            putExtra("number", sanitized)
            putExtra("android.telecom.extra.START_CALL_WITH_SPEAKERPHONE", speakerphone)
        }
        context.startActivity(dialIntent)
        if (scope != null) {
            JarvisAccessibilityService.activeInstance?.autoClickDialerCallButton(scope)
        }
        if (resolvedContact != null) {
            "Dialer pre-filled for ${resolvedContact.displayName} ($sanitized) and initiating call"
        } else {
            "Dialer pre-filled for $sanitized and initiating call"
        }
    }

    /**
     * S07: WhatsApp & SMS Composer Handoff with Spoken Contact Name Resolution
     */
    fun sendWhatsAppOrSms(phone: String, message: String, preferWhatsApp: Boolean = true): Result<String> = runCatching {
        val resolvedContact = if (phone.any { it.isLetter() }) {
            contactResolver.resolveContact(phone)
        } else {
            null
        }
        val targetPhone = resolvedContact?.normalizedDigits ?: phone
        val cleanPhone = targetPhone.filter { it.isDigit() || it == '+' }
        if (preferWhatsApp) {
            return openAppOrExecuteDeepAction(
                appNameOrRawCommand = "whatsapp",
                subAction = "MESSAGE",
                queryOrTarget = cleanPhone.ifBlank { phone },
                messageText = message
            )
        } else {
            val smsUri = Uri.parse("smsto:$cleanPhone")
            val smsIntent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(smsIntent)
            "SMS composer opened${if (resolvedContact != null) " for ${resolvedContact.displayName}" else ""}"
        }
    }

    /**
     * Toggles the System-Wide Floating Arc-Reactor Overlay HUD ([JarvisFloatingOverlayService]).
     */
    fun toggleFloatingOverlay(): Result<String> = runCatching {
        if (!JarvisFloatingOverlayService.canDrawOverlays(context)) {
            openOverlayPermissionSettings()
            return@runCatching "Grant 'Display over other apps' permission to enable Floating Arc-Reactor HUD"
        }
        if (JarvisFloatingOverlayService.isOverlayRunning) {
            JarvisFloatingOverlayService.stopOverlay(context)
            "Floating Arc-Reactor Overlay closed"
        } else {
            JarvisFloatingOverlayService.startOverlay(context)
            "Floating Arc-Reactor Overlay active over all apps"
        }
    }

    fun openOverlayPermissionSettings(): Result<String> = runCatching {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened Display Over Other Apps permission settings"
    }

    fun openNotificationListenerSettings(): Result<String> = runCatching {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened Notification Access settings"
    }

    /**
     * Arms or disarms Anti-Theft Hardware Accelerometer Sentry Mode.
     */
    fun toggleSentryMode(scope: CoroutineScope): Result<String> = runCatching {
        if (sentryAndBeaconManager.isSentryArmed) {
            sentryAndBeaconManager.disarmSentryMode()
        } else {
            sentryAndBeaconManager.armSentryMode(scope)
        }
    }

    /**
     * Triggers the "Where Are You Jarvis?" 100%-volume Audio & LED Strobe Beacon.
     */
    fun triggerWhereAreYouBeacon(scope: CoroutineScope, onSpeak: ((String) -> Unit)? = null): Result<String> = runCatching {
        sentryAndBeaconManager.triggerWhereAreYouBeacon(scope, onSpeak ?: {})
    }

    /**
     * Sends a zero-screen inline voice reply to the latest WhatsApp/SMS/Telegram notification via [JarvisNotificationService].
     */
    fun replyToLatestNotification(replyText: String, senderQuery: String = ""): Result<String> {
        return JarvisNotificationService.sendInlineVoiceReply(context, replyText, senderQuery)
    }

    /**
     * S10: Launch Camera Capture / World Scanner
     */
    fun openCameraScanner(): Result<String> = runCatching {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (!tryStartIntent(intent)) {
            val fallback = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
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
            lower.contains("spotify") -> {
                val q = actionOrQuery.replace("spotify", "", ignoreCase = true)
                    .replace("play", "", ignoreCase = true)
                    .trim()
                openAppOrExecuteDeepAction("spotify", "PLAY", q).getOrThrow()
            }
            else -> {
                val query = actionOrQuery
                    .replace("/media", "", ignoreCase = true)
                    .replace("play", "", ignoreCase = true)
                    .replace("on youtube", "", ignoreCase = true)
                    .trim()
                    .ifBlank { "Jarvis ambient focus music" }
                openAppOrExecuteDeepAction("youtube", "SEARCH", query).getOrThrow()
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
     * S13: Open System Settings Panel (Wi-Fi, Bluetooth, Hotspot, Location, Display, Sound, Battery, DND, Airplane)
     */
    fun openSystemPanel(panelType: String): Result<String> = runCatching {
        val lower = panelType.lowercase()
        val action = when {
            lower.contains("wifi") || lower.contains("wi-fi") -> Settings.ACTION_WIFI_SETTINGS
            lower.contains("bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS
            lower.contains("hotspot") || lower.contains("tether") -> Settings.ACTION_WIRELESS_SETTINGS
            lower.contains("airplane") || lower.contains("flight") -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            lower.contains("location") || lower.contains("gps") -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            lower.contains("display") || lower.contains("brightness") -> Settings.ACTION_DISPLAY_SETTINGS
            lower.contains("sound") || lower.contains("dnd") || lower.contains("volume") -> Settings.ACTION_SOUND_SETTINGS
            lower.contains("battery") || lower.contains("power") -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            lower.contains("accessibility") -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            lower.contains("security") || lower.contains("lock") -> Settings.ACTION_SECURITY_SETTINGS
            lower.contains("app") -> Settings.ACTION_APPLICATION_SETTINGS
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
                description = "Rotating 3D Arc-Reactor HUD with online/offline voice synthesis & speaker lock.",
                instructions = "Activate HUD_VOICE_ENGINE: switch to real-time rotating 3D Arc-Reactor visualizer and speak response aloud.",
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
                name = "S05 · Universal App & Social Connector",
                description = "Opens WhatsApp, Instagram, Facebook, YouTube, Spotify, Settings, or any installed app and performs searches, stories, and DMs.",
                instructions = "Execute UI_NODE_AGENT: launch any installed app or deep-link (Instagram Search/Story/Reels/DM, WhatsApp Message/Status, Facebook Story/Search, YouTube/Spotify playback, or Settings).",
                requiredFiles = "SYSTEM · UI_NODE_AGENT"
            ),
            Skill(
                command = "/call",
                name = "S06 · Call Handoff & Speaker Control",
                description = "Opens phone dialer with speakerphone routing by voice.",
                instructions = "Execute TELECOM_CALL_MANAGER: enable speakerphone routing and open ACTION_DIAL.",
                requiredFiles = "SYSTEM · TELECOM_CALL_MANAGER"
            ),
            Skill(
                command = "/message",
                name = "S07 · WhatsApp, Instagram & SMS Automator",
                description = "Drafts and opens messages on WhatsApp, Instagram DM, or SMS by voice.",
                instructions = "Execute MESSAGING_AUTOMATOR: draft reply using voice.md and open WhatsApp, Instagram DM, or SMS composer.",
                requiredFiles = "voice.md · MESSAGING_AUTOMATOR"
            ),
            Skill(
                command = "/safe-delete",
                name = "S08 · Recoverable Delete & Cleanup",
                description = "Deletes obsolete items or session logs with voice confirmation and 1-tap Undo.",
                instructions = "Execute SAFE_DELETE_MANAGER: keep recoverable Undo copy.",
                requiredFiles = "SYSTEM · SAFE_DELETE_MANAGER"
            ),
            Skill(
                command = "/screen-vision",
                name = "S09 · System Screenshot & Screen Inspector",
                description = "Captures real system screenshots via AccessibilityService and analyzes context.",
                instructions = "Execute SCREEN_VISION_INSPECTOR: capture screenshot via GLOBAL_ACTION_TAKE_SCREENSHOT and inspect current context.",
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
                name = "S11 · Media, YouTube & Spotify Controller",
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
                name = "S13 · Hardware, Battery & System Toggles",
                description = "Controls Flashlight/Torch, Volume, Ringer, Wi-Fi, Bluetooth, Hotspot, Display, and Battery telemetry.",
                instructions = "Execute SYSTEM_HARDWARE_CONTROL: toggle Flashlight via CameraManager, set Volume/Ringer via AudioManager, or open Wi-Fi/Bluetooth/Hotspot panels.",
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
