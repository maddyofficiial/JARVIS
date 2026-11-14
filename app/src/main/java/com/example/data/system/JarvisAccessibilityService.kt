package com.example.data.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "JarvisAccessService"

enum class ScrollDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT
}

/**
 * Structured representation of a voice intent mapped by the Accessibility Command Router.
 */
data class AccessibilityRoutedAction(
    val actionType: String,
    val targetPackage: String?,
    val summary: String
)

/**
 * Opt-in Android [AccessibilityService] for J.A.R.V.I.S. that implements:
 * 1. **Accessibility Command Router (`routeVoiceIntentToAppAction`)**: Maps natural voice intents
 *    (e.g., "Open Instagram", "Send message on WhatsApp", "Open Instagram Reels", "Play on YouTube",
 *    "Click Send", "Skip Ad") to specific app-launch actions using [PackageManager] and [Intent] creation,
 *    combined with safe in-app UI node automation.
 * 2. **Safe Gesture & Global Navigation**: `performScroll`, `goBack`, `goHome`, `takeScreenshot`,
 *    `openNotificationsShade`, `openQuickSettingsShade`, `openRecentApps`, `lockDeviceScreen`.
 * 3. **Strict Privacy & Security Guards (`checkPrivacyAndSecurityGuard`)**: Explicitly ignores and
 *    refuses to inspect or interact with banking/UPI/wallet apps, password/PIN/OTP fields,
 *    permission controller dialogs, and secure system windows.
 */
class JarvisAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var activeInstance: JarvisAccessibilityService? = null
            private set

        /**
         * Explicit blocklist of banking, UPI, wallet, payment, password manager, and system credential packages.
         */
        private val BLOCKED_EXACT_PACKAGES = setOf(
            "com.google.android.apps.nbu.paisa.user", // Google Pay
            "net.one97.paytm",                        // Paytm
            "com.phonepe.app",                        // PhonePe
            "in.org.npci.upiapp",                     // BHIM UPI
            "in.amazon.mShop.android.shopping",       // Amazon Pay / Shopping
            "com.paypal.android.p2pmobile",           // PayPal
            "com.sbi.lotusintouch",                   // YONO SBI
            "com.snapwork.hdfc",                      // HDFC Bank
            "com.csam.icici.bank.imobile",            // iMobile ICICI
            "com.axis.mobile",                        // Axis Mobile
            "com.x8bit.bitwarden",                    // Bitwarden
            "com.agilebits.onepassword",              // 1Password
            "com.lastpass.lpandroid",                 // LastPass
            "com.google.android.apps.authenticator2", // Google Authenticator
            "com.azure.authenticator",                // Microsoft Authenticator
            "com.android.permissioncontroller",       // System Permission Controller
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.systemui.biometrics"
        )

        private val BLOCKED_PACKAGE_KEYWORDS = listOf(
            "bank",
            "upi",
            "wallet",
            "paytm",
            "phonepe",
            "gpay",
            "razorpay",
            "cashfree",
            "netbanking",
            "passbook",
            "keyguard",
            "biometric",
            "credential",
            "authenticator",
            "password",
            "vaultkeeper"
        )

        private val SENSITIVE_FIELD_KEYWORDS = listOf(
            "password",
            "passcode",
            "pin_entry",
            "keyguard",
            "otp",
            "one time password",
            "verification code",
            "cvv",
            "card number",
            "upi pin",
            "mpin",
            "biometric"
        )

        private val KNOWN_APP_PACKAGES = mapOf(
            "instagram" to "com.instagram.android",
            "insta" to "com.instagram.android",
            "whatsapp" to "com.whatsapp",
            "facebook" to "com.facebook.katana",
            "fb" to "com.facebook.katana",
            "messenger" to "com.facebook.orca",
            "youtube" to "com.google.android.youtube",
            "yt" to "com.google.android.youtube",
            "spotify" to "com.spotify.music",
            "telegram" to "org.telegram.messenger",
            "snapchat" to "com.snapchat.android",
            "twitter" to "com.twitter.android",
            "x" to "com.twitter.android",
            "gmail" to "com.google.android.gm",
            "chrome" to "com.android.chrome",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps"
        )

        fun isServiceEnabled(context: Context): Boolean {
            if (activeInstance != null) return true
            val expectedComponent = ComponentName(context, JarvisAccessibilityService::class.java)
                .flattenToString()
            val enabledServices = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty()
            }.getOrDefault("")
            return enabledServices.split(':').any { it.equals(expectedComponent, ignoreCase = true) }
        }

        /**
         * Pure helper for unit/safety verification of package-level privacy blocking.
         */
        fun isPackageBlockedForPrivacy(packageName: String?): Boolean {
            val pkg = packageName?.trim()?.lowercase().orEmpty()
            if (pkg.isEmpty()) return true
            if (BLOCKED_EXACT_PACKAGES.any { it.equals(pkg, ignoreCase = true) }) return true
            return BLOCKED_PACKAGE_KEYWORDS.any { keyword -> pkg.contains(keyword) }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        Log.i(TAG, "JarvisAccessibilityService connected (safe opt-in mode)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive event listener: JarvisAccessibilityService never scrapes or logs screen text,
        // notifications, OTPs, or password fields. Actions are only executed on explicit user command.
    }

    override fun onInterrupt() {
        Log.i(TAG, "JarvisAccessibilityService interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (activeInstance === this) {
            activeInstance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onDestroy()
    }

    /**
     * Explicitly verifies that the active window is NOT a banking/payment app, system security dialog,
     * lockscreen keyguard, or screen containing a password/PIN/OTP input field.
     */
    fun checkPrivacyAndSecurityGuard(): Result<AccessibilityNodeInfo> {
        val rootNode = rootInActiveWindow
            ?: return Result.failure(
                SecurityException("Blocked for privacy: Secure window or unavailable screen content.")
            )

        val activePackage = rootNode.packageName?.toString().orEmpty()
        if (isPackageBlockedForPrivacy(activePackage)) {
            return Result.failure(
                SecurityException("Blocked for privacy: Banking, payment, or security package ($activePackage) is protected.")
            )
        }

        if (containsSensitiveOrPasswordNode(rootNode, depth = 0)) {
            return Result.failure(
                SecurityException("Blocked for privacy: Password, PIN, or OTP field detected on screen.")
            )
        }

        return Result.success(rootNode)
    }

    /**
     * Returns true if the currently visible screen is a sensitive banking/payment/credential screen
     * where automated UI actions must be suppressed.
     */
    fun isCurrentWindowSensitive(): Boolean {
        val rootNode = rootInActiveWindow ?: return false
        val activePackage = rootNode.packageName?.toString().orEmpty()
        if (activePackage.isNotEmpty() && isPackageBlockedForPrivacy(activePackage)) return true
        return containsSensitiveOrPasswordNode(rootNode, depth = 0)
    }

    /**
     * Accessibility Command Router: Maps natural voice intents (e.g., "Open Instagram",
     * "Send message on WhatsApp to Rahul saying hello", "Search on YouTube", "Skip Ad", "Click Send")
     * to specific app-launch actions using [PackageManager] and [Intent] creation, with safety checks
     * to ignore secure system screens.
     */
    fun routeVoiceIntentToAppAction(
        voiceCommand: String,
        targetAppHint: String = "",
        targetQueryOrRecipient: String = "",
        messagePayload: String = "",
        autoClickSend: Boolean = false
    ): Result<AccessibilityRoutedAction> = runCatching {
        if (isCurrentWindowSensitive()) {
            throw SecurityException("Blocked for privacy: Active screen is a secure banking or credential window.")
        }

        val lower = voiceCommand.trim().lowercase()
        val pm = packageManager

        // 1. In-App UI Node Actions ("Skip Ad", "Click Send", "Scroll Down/Up")
        when {
            lower.contains("skip ad") || lower.contains("ad skip") -> {
                val msg = clickYouTubeSkipAd().getOrThrow()
                return@runCatching AccessibilityRoutedAction("SKIP_AD", "com.google.android.youtube", msg)
            }
            lower == "send" || lower == "click send" || lower == "bhej de" -> {
                val msg = clickSendButtonInActiveApp().getOrThrow()
                return@runCatching AccessibilityRoutedAction("CLICK_SEND", rootInActiveWindow?.packageName?.toString(), msg)
            }
            lower.contains("screenshot") || lower.contains("ss le") -> {
                val msg = takeScreenshot().getOrThrow()
                return@runCatching AccessibilityRoutedAction("SCREENSHOT", null, msg)
            }
        }

        // 2. WhatsApp Message & Launch Routing
        if (targetAppHint.equals("whatsapp", ignoreCase = true) ||
            lower.contains("whatsapp") ||
            lower.contains("व्हाट्सएप")
        ) {
            val resolvedContact = if (targetQueryOrRecipient.isNotBlank()) {
                JarvisContactResolver(applicationContext).resolveContact(targetQueryOrRecipient)
            } else {
                null
            }
            val phoneDigits = resolvedContact?.normalizedDigits.orEmpty()

            if (messagePayload.isNotBlank()) {
                val waIntent = if (phoneDigits.isNotBlank()) {
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://api.whatsapp.com/send?phone=$phoneDigits&text=${Uri.encode(messagePayload)}")
                    ).apply {
                        setPackage("com.whatsapp")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                } else {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        setPackage("com.whatsapp")
                        putExtra(Intent.EXTRA_TEXT, messagePayload)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                startActivityWithFallback(pm, waIntent, "com.whatsapp")
                if (autoClickSend && phoneDigits.isNotBlank()) {
                    mainHandler.postDelayed({
                        if (!isCurrentWindowSensitive()) {
                            clickSendButtonInActiveApp()
                        }
                    }, 1600L)
                }
                val recipientLabel = resolvedContact?.displayName ?: targetQueryOrRecipient.ifBlank { "WhatsApp" }
                return@runCatching AccessibilityRoutedAction(
                    actionType = "WHATSAPP_MESSAGE",
                    targetPackage = "com.whatsapp",
                    summary = "Routed WhatsApp message to $recipientLabel"
                )
            }

            launchPackageViaPackageManager(pm, "com.whatsapp", "https://www.whatsapp.com")
            return@runCatching AccessibilityRoutedAction(
                actionType = "OPEN_APP",
                targetPackage = "com.whatsapp",
                summary = "Launched WhatsApp via PackageManager"
            )
        }

        // 3. Instagram Launch, Search, Story, and Reels Routing
        if (targetAppHint.equals("instagram", ignoreCase = true) ||
            lower.contains("instagram") ||
            lower.contains("insta") ||
            lower.contains("इंस्टाग्राम")
        ) {
            val pkg = "com.instagram.android"
            when {
                lower.contains("story") || lower.contains("स्टोरी") -> {
                    val storyIntent = Intent("com.instagram.share.ADD_TO_STORY").apply {
                        setPackage(pkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivityWithFallback(pm, storyIntent, pkg, "https://www.instagram.com/create/story/")
                    return@runCatching AccessibilityRoutedAction("INSTAGRAM_STORY", pkg, "Opened Instagram Story camera")
                }
                lower.contains("reel") || lower.contains("रील्स") -> {
                    val reelsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("instagram://reels")).apply {
                        setPackage(pkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivityWithFallback(pm, reelsIntent, pkg, "https://www.instagram.com/reels/")
                    return@runCatching AccessibilityRoutedAction("INSTAGRAM_REELS", pkg, "Opened Instagram Reels")
                }
                targetQueryOrRecipient.isNotBlank() || lower.contains("search") -> {
                    val handle = targetQueryOrRecipient.trim().removePrefix("@")
                    val uri = if (handle.isNotBlank() && !handle.contains(" ")) {
                        "http://instagram.com/_u/$handle"
                    } else {
                        "instagram://explore"
                    }
                    val searchIntent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                        setPackage(pkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivityWithFallback(pm, searchIntent, pkg, "https://www.instagram.com/explore/")
                    if (handle.isNotBlank()) {
                        mainHandler.postDelayed({
                            if (!isCurrentWindowSensitive()) {
                                performInAppSearchOrClick(handle, isTextInput = true)
                            }
                        }, 1500L)
                    }
                    return@runCatching AccessibilityRoutedAction("INSTAGRAM_SEARCH", pkg, "Opened Instagram search for '$handle'")
                }
                else -> {
                    launchPackageViaPackageManager(pm, pkg, "https://www.instagram.com")
                    return@runCatching AccessibilityRoutedAction("OPEN_APP", pkg, "Launched Instagram via PackageManager")
                }
            }
        }

        // 4. General App Resolution via PackageManager
        val appKey = targetAppHint.ifBlank {
            lower.replace(Regex("^(open|launch|start|kholo|khol|chala|chalao)\\s+"), "").trim()
        }
        val knownPkg = KNOWN_APP_PACKAGES[appKey.lowercase()]
        if (knownPkg != null && !isPackageBlockedForPrivacy(knownPkg)) {
            launchPackageViaPackageManager(pm, knownPkg, null)
            return@runCatching AccessibilityRoutedAction("OPEN_APP", knownPkg, "Launched $appKey")
        }

        // Query installed launcher activities dynamically via PackageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
        val matchedInfo = resolveInfos.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase()
            val pkg = info.activityInfo.packageName.lowercase()
            !isPackageBlockedForPrivacy(pkg) && (label.contains(appKey.lowercase()) || appKey.lowercase().contains(label))
        }
        if (matchedInfo != null) {
            val targetPkg = matchedInfo.activityInfo.packageName
            val launchIntent = pm.getLaunchIntentForPackage(targetPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            if (launchIntent != null) {
                startActivity(launchIntent)
                return@runCatching AccessibilityRoutedAction(
                    actionType = "OPEN_APP",
                    targetPackage = targetPkg,
                    summary = "Launched ${matchedInfo.loadLabel(pm)}"
                )
            }
        }

        throw IllegalStateException("App '$appKey' not found or is restricted on this device.")
    }

    private fun startActivityWithFallback(
        pm: PackageManager,
        primaryIntent: Intent,
        packageName: String,
        fallbackWebUrl: String? = null
    ) {
        val startedPrimary = runCatching {
            startActivity(primaryIntent)
            true
        }.getOrDefault(false)
        if (startedPrimary) return

        launchPackageViaPackageManager(pm, packageName, fallbackWebUrl)
    }

    private fun launchPackageViaPackageManager(
        pm: PackageManager,
        packageName: String,
        fallbackWebUrl: String?
    ) {
        if (isPackageBlockedForPrivacy(packageName)) {
            throw SecurityException("Blocked for privacy: Cannot automate security/banking package $packageName")
        }
        val launchIntent = pm.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        if (launchIntent != null) {
            startActivity(launchIntent)
            return
        }
        if (!fallbackWebUrl.isNullOrBlank()) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackWebUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(webIntent)
        } else {
            throw IllegalStateException("Package $packageName is not installed.")
        }
    }

    /**
     * Clicks the "Send" button in messaging apps (WhatsApp, Instagram DM, SMS) after passing the privacy guard.
     */
    fun clickSendButtonInActiveApp(): Result<String> {
        val rootNode = checkPrivacyAndSecurityGuard().getOrElse { err ->
            return Result.failure(err)
        }
        val sendNode = findNodeByTextOrDescription(
            rootNode,
            listOf("send", "com.whatsapp:id/send", "row_thread_composer_button_send"),
            depth = 0
        )
        if (sendNode != null && clickNodeOrParent(sendNode)) {
            return Result.success("Clicked Send button")
        }
        return Result.failure(IllegalStateException("Send button not visible on active screen"))
    }

    /**
     * Clicks the YouTube "Skip Ad" button if visible on screen.
     */
    fun clickYouTubeSkipAd(): Result<String> {
        val rootNode = checkPrivacyAndSecurityGuard().getOrElse { err ->
            return Result.failure(err)
        }
        val skipNode = findNodeByTextOrDescription(
            rootNode,
            listOf("skip ad", "skip ads", "skip_ad_button"),
            depth = 0
        )
        if (skipNode != null && clickNodeOrParent(skipNode)) {
            return Result.success("Skipped YouTube Ad")
        }
        return Result.failure(IllegalStateException("No Skip Ad button visible"))
    }

    /**
     * Safely scrolls the current screen in the requested [direction] using semantic Accessibility
     * scroll actions first, with a fallback to a safe viewport gesture on API 24+.
     * Refuses to execute on secure windows, password fields, or banking apps.
     */
    fun performScroll(direction: ScrollDirection = ScrollDirection.DOWN): Result<String> {
        if (isCurrentWindowSensitive()) {
            return Result.failure(SecurityException("Blocked for privacy: Banking or password screen is protected."))
        }

        val nodeAction = when (direction) {
            ScrollDirection.DOWN, ScrollDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            ScrollDirection.UP, ScrollDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }

        var gestureDispatched = false

        // 1. Primary: Always dispatch a real physical finger swipe gesture on API 24+ so Reels, Shorts, WhatsApp, Chrome, and feeds physically scroll
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val metrics = resources.displayMetrics
            val width = metrics.widthPixels.toFloat().coerceAtLeast(720f)
            val height = metrics.heightPixels.toFloat().coerceAtLeast(1280f)
            val cx = width * 0.50f
            val cy = height * 0.52f

            val path = Path().apply {
                when (direction) {
                    ScrollDirection.DOWN -> {
                        // Finger swipes UP from 78% height to 20% height to scroll content DOWN
                        moveTo(cx, height * 0.78f)
                        lineTo(cx, height * 0.20f)
                    }
                    ScrollDirection.UP -> {
                        // Finger swipes DOWN from 22% height to 78% height to scroll content UP
                        moveTo(cx, height * 0.22f)
                        lineTo(cx, height * 0.78f)
                    }
                    ScrollDirection.LEFT -> {
                        moveTo(width * 0.18f, cy)
                        lineTo(width * 0.82f, cy)
                    }
                    ScrollDirection.RIGHT -> {
                        moveTo(width * 0.82f, cy)
                        lineTo(width * 0.18f, cy)
                    }
                }
            }

            val stroke = GestureDescription.StrokeDescription(path, 0L, 290L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            gestureDispatched = dispatchGesture(gesture, null, null)
        }

        // 2. Backup: If gesture could not be dispatched, perform semantic scroll on the deepest vertical scrollable node
        var nodeScrolled = false
        if (!gestureDispatched) {
            val rootNode = rootInActiveWindow
            if (rootNode != null) {
                val scrollableTarget = findFirstScrollableNode(rootNode, depth = 0)
                if (scrollableTarget != null) {
                    nodeScrolled = scrollableTarget.performAction(nodeAction)
                }
            }
        }

        return if (gestureDispatched || nodeScrolled) {
            Result.success("Scrolled ${direction.name.lowercase()}")
        } else {
            Result.failure(IllegalStateException("No scrollable container found on current screen."))
        }
    }

    /**
     * Automatically clicks the Dial / Call / SIM 1 button if the system Dialer or dual-SIM dialog is shown.
     */
    fun autoClickDialerCallButton(scope: CoroutineScope) {
        scope.launch {
            delay(750L)
            if (isCurrentWindowSensitive()) return@launch
            val root = rootInActiveWindow ?: return@launch
            val pkg = root.packageName?.toString()?.lowercase().orEmpty()
            if (pkg.contains("dialer") || pkg.contains("contacts") || pkg.contains("telecom") || pkg.contains("phone") || pkg.contains("incallui")) {
                val callBtn = findNodeByTextOrDescription(
                    root,
                    listOf(
                        "dialpad_floating_action_button",
                        "call_button",
                        "sim 1",
                        "sim1",
                        "make call",
                        "dial"
                    ),
                    depth = 0
                )
                if (callBtn != null) {
                    clickNodeOrParent(callBtn)
                }
            }
        }
    }

    /**
     * Performs the global Back navigation action after verifying the privacy & security guard.
     */
    fun goBack(): Result<String> {
        if (isCurrentWindowSensitive()) {
            return Result.failure(SecurityException("Blocked for privacy on banking/password screen"))
        }
        val ok = performGlobalAction(GLOBAL_ACTION_BACK)
        return if (ok) {
            Result.success("Navigated Back")
        } else {
            Result.failure(IllegalStateException("Global Back action failed"))
        }
    }

    /**
     * Performs the global Home navigation action after verifying the privacy & security guard.
     */
    fun goHome(): Result<String> {
        if (isCurrentWindowSensitive()) {
            return Result.failure(SecurityException("Blocked for privacy on banking/password screen"))
        }
        val ok = performGlobalAction(GLOBAL_ACTION_HOME)
        return if (ok) {
            Result.success("Navigated Home")
        } else {
            Result.failure(IllegalStateException("Global Home action failed"))
        }
    }

    /**
     * Takes a system screenshot via [GLOBAL_ACTION_TAKE_SCREENSHOT] (API 28+) after passing the privacy guard.
     */
    fun takeScreenshot(): Result<String> {
        val root = rootInActiveWindow
        if (root != null) {
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg.isNotEmpty() && isPackageBlockedForPrivacy(pkg)) {
                return Result.failure(SecurityException("Blocked for privacy: Cannot screenshot banking or security screen."))
            }
            if (containsSensitiveOrPasswordNode(root, depth = 0)) {
                return Result.failure(SecurityException("Blocked for privacy: Cannot screenshot screen with password/PIN field."))
            }
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val ok = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            if (ok) {
                Result.success("System screenshot captured")
            } else {
                Result.failure(IllegalStateException("Screenshot action was rejected by system"))
            }
        } else {
            Result.failure(IllegalStateException("System screenshot requires Android 9 (API 28) or higher"))
        }
    }

    fun openNotificationsShade(): Result<String> {
        val ok = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        return if (ok) Result.success("Opened Notifications") else Result.failure(IllegalStateException("Failed to open Notifications"))
    }

    fun openQuickSettingsShade(): Result<String> {
        val ok = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        return if (ok) Result.success("Opened Quick Settings") else Result.failure(IllegalStateException("Failed to open Quick Settings"))
    }

    fun openRecentApps(): Result<String> {
        val ok = performGlobalAction(GLOBAL_ACTION_RECENTS)
        return if (ok) Result.success("Opened Recent Apps") else Result.failure(IllegalStateException("Failed to open Recent Apps"))
    }

    fun lockDeviceScreen(): Result<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val ok = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            if (ok) Result.success("Screen locked") else Result.failure(IllegalStateException("Failed to lock screen"))
        } else {
            Result.failure(IllegalStateException("Lock screen requires Android 9+"))
        }
    }

    /**
     * Safely types a search query or clicks a non-sensitive button (e.g., Search tab in Instagram/YouTube)
     * in the active non-blocked app. Never runs on banking apps or password/PIN/OTP fields.
     */
    fun performInAppSearchOrClick(queryOrButtonText: String, isTextInput: Boolean = true): Result<String> {
        val rootNode = checkPrivacyAndSecurityGuard().getOrElse { err ->
            return Result.failure(err)
        }

        if (isTextInput) {
            val editableNode = findFirstEditableNonSensitiveNode(rootNode, depth = 0)
            if (editableNode != null) {
                editableNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                editableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        queryOrButtonText
                    )
                }
                val setOk = editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                if (setOk) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        editableNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    }
                    return Result.success("Entered '$queryOrButtonText' in active field")
                }
            }

            val searchTabNode = findNodeByTextOrDescription(rootNode, listOf("search", "explore", "find"), depth = 0)
            if (searchTabNode != null) {
                clickNodeOrParent(searchTabNode)
                return Result.success("Tapped Search in app for '$queryOrButtonText'")
            }
        } else {
            val targetNode = findNodeByTextOrDescription(
                rootNode,
                listOf(queryOrButtonText.lowercase()),
                depth = 0
            )
            if (targetNode != null && clickNodeOrParent(targetNode)) {
                return Result.success("Tapped '$queryOrButtonText'")
            }
        }

        return Result.failure(IllegalStateException("Target UI element '$queryOrButtonText' not found on current screen"))
    }

    /**
     * Types [messageText] into the active WhatsApp/Instagram/SMS chat input field and automatically
     * clicks the Send button if [autoSend] is true.
     * Supports commands like "isko msg bhej ki main 5 min mein aa raha hu" while inside a chat.
     */
    fun typeAndSendInCurrentChat(messageText: String, autoSend: Boolean = true): Result<String> {
        val rootNode = checkPrivacyAndSecurityGuard().getOrElse { err ->
            return Result.failure(err)
        }
        val cleanText = messageText.trim()
        if (cleanText.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message text is empty"))
        }

        // Prefer WhatsApp/Instagram composer EditText IDs first, then fall back to any editable field
        val composerNode = findNodeByTextOrDescription(
            rootNode,
            listOf("com.whatsapp:id/entry", "row_thread_composer_edittext", "compose_message_text"),
            depth = 0
        )?.takeIf { it.isEditable && !it.isPassword }
            ?: findFirstEditableNonSensitiveNode(rootNode, depth = 0)
            ?: return Result.failure(IllegalStateException("No chat message input box found on current screen"))

        composerNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        composerNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cleanText)
        }
        val typed = composerNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!typed) {
            return Result.failure(IllegalStateException("Could not enter text into chat box"))
        }

        if (autoSend) {
            mainHandler.postDelayed({
                runCatching { clickSendButtonInActiveApp() }
            }, 350L)
            return Result.success("Sent message: \"$cleanText\"")
        }
        return Result.success("Typed message: \"$cleanText\"")
    }

    /**
     * Opens [contactName]'s chat inside WhatsApp / Instagram / Telegram and optionally sends [messageToSend].
     * 1. Cleans [contactName] via [com.example.data.voice.KeywordTriggerRouter.extractCleanContactName]
     *    so phrases like "ek kaam kr sonu bhaiya ki chat khol" become exact "sonu bhaiya".
     * 2. First checks Android Contacts via [JarvisContactResolver]: if the contact has a phone number
     *    and WhatsApp is target/active, opens their chat directly via `https://wa.me/<digits>` in 0.2s!
     * 3. Otherwise searches the clean contact name in the app's search bar and clicks the top matching contact row.
     */
    fun openChatInActiveMessagingApp(
        contactName: String,
        messageToSend: String = "",
        scope: CoroutineScope
    ) {
        val cleanName = com.example.data.voice.KeywordTriggerRouter.extractCleanContactName(contactName)
            .ifBlank { contactName.trim() }
        if (cleanName.isEmpty()) return

        scope.launch {
            if (isCurrentWindowSensitive()) return@launch

            val activePkg = rootInActiveWindow?.packageName?.toString()?.lowercase().orEmpty()
            val isOtherSocialApp = activePkg.contains("instagram") || activePkg.contains("telegram") || activePkg.contains("facebook")

            // Fast-path: If contact is in Android Contacts and we're targeting WhatsApp, jump straight into their chat via wa.me!
            if (!isOtherSocialApp) {
                val resolved = runCatching { JarvisContactResolver(this@JarvisAccessibilityService).resolveContact(cleanName) }.getOrNull()
                if (resolved != null && resolved.normalizedDigits.length >= 10) {
                    val encodedMsg = if (messageToSend.isNotBlank()) "?text=${android.net.Uri.encode(messageToSend)}" else ""
                    val waUri = android.net.Uri.parse("https://wa.me/${resolved.normalizedDigits}$encodedMsg")
                    val directOpened = runCatching {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, waUri).apply {
                            setPackage("com.whatsapp")
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(intent)
                        true
                    }.getOrDefault(false)

                    if (directOpened) {
                        if (messageToSend.isNotBlank()) {
                            delay(1100L)
                            runCatching { clickSendButtonInActiveApp() }
                        }
                        return@launch
                    }
                }
            }

            // Step 1: Tap the Search icon or search bar in WhatsApp / Instagram
            val root1 = rootInActiveWindow
            if (root1 != null) {
                val searchBtn = findNodeByTextOrDescription(
                    root1,
                    listOf("com.whatsapp:id/menuitem_search", "search", "search_bar", "row_search_edit_text"),
                    depth = 0
                )
                if (searchBtn != null) {
                    clickNodeOrParent(searchBtn)
                }
            }

            delay(600L)

            // Step 2: Type ONLY the clean contactName into the focused search EditText
            val root2 = rootInActiveWindow
            if (root2 != null && !isCurrentWindowSensitive()) {
                val searchEdit = findFirstEditableNonSensitiveNode(root2, depth = 0)
                if (searchEdit != null) {
                    searchEdit.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cleanName)
                    }
                    searchEdit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                }
            }

            delay(900L)

            // Step 3: Find the first non-editable result item matching cleanName (or its primary first name token) and click it
            val root3 = rootInActiveWindow
            if (root3 != null && !isCurrentWindowSensitive()) {
                val firstToken = cleanName.lowercase().split(Regex("\\s+")).firstOrNull { it.length >= 2 }.orEmpty()
                val resultNode = findContactResultNode(root3, cleanName.lowercase(), depth = 0)
                    ?: (if (firstToken.isNotBlank()) findContactResultNode(root3, firstToken, depth = 0) else null)
                if (resultNode != null) {
                    clickNodeOrParent(resultNode)
                }
            }

            // Step 4: If messageToSend is provided, wait for chat to open and type + click Send
            if (messageToSend.isNotBlank()) {
                delay(900L)
                typeAndSendInCurrentChat(messageToSend, autoSend = true)
            }
        }
    }

    private fun findContactResultNode(
        node: AccessibilityNodeInfo?,
        targetNameLower: String,
        depth: Int
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        if (!node.isEditable) {
            val text = node.text?.toString()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            if ((text.contains(targetNameLower) || desc.contains(targetNameLower)) &&
                !viewId.contains("search_src_text") &&
                !viewId.contains("search_input")
            ) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val found = findContactResultNode(node.getChild(i), targetNameLower, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo?): Boolean {
        var current = node
        var hops = 0
        while (current != null && hops < 5) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
            hops++
        }
        return false
    }

    private fun findFirstEditableNonSensitiveNode(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        if (node.isEditable && !node.isPassword) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditableNonSensitiveNode(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun findNodeByTextOrDescription(
        node: AccessibilityNodeInfo?,
        keywords: List<String>,
        depth: Int
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
        if (keywords.any { kw -> text.contains(kw) || desc.contains(kw) || viewId.contains(kw) }) {
            return node
        }
        for (i in 0 until node.childCount) {
            val found = findNodeByTextOrDescription(node.getChild(i), keywords, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun containsSensitiveOrPasswordNode(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 14) return false

        if (node.isPassword) return true

        val inputType = node.inputType
        if (inputType != 0) {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            ) {
                return true
            }
        }

        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()?.lowercase().orEmpty()
        } else {
            ""
        }

        if (node.isEditable || node.isFocused) {
            val combinedMeta = "$viewId $desc $hint"
            if (SENSITIVE_FIELD_KEYWORDS.any { combinedMeta.contains(it) }) {
                return true
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            if (containsSensitiveOrPasswordNode(child, depth + 1)) {
                return true
            }
        }
        return false
    }

    private fun findFirstScrollableNode(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        if (node.isScrollable) return node
        val childCount = node.childCount
        for (i in 0 until childCount) {
            val found = findFirstScrollableNode(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }
}
