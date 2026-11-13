package com.example.data.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

private const val TAG = "JarvisAccessService"

enum class ScrollDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT
}

/**
 * Opt-in Android [AccessibilityService] for J.A.R.V.I.S. that executes safe UI interactions
 * (`performScroll`, `goBack`, and `goHome`) while strictly enforcing privacy and security guards
 * to ignore secure windows, password/PIN/OTP fields, permission dialogs, and banking/payment apps.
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
            "com.WhatsApp.w4b",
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
            "com.google.android.packageinstaller"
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

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (activeInstance === this) {
            activeInstance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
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
     * Safely scrolls the current screen in the requested [direction] using semantic Accessibility
     * scroll actions first, with a fallback to a safe viewport gesture on API 24+.
     * Refuses to execute on secure windows, password fields, or banking apps.
     */
    fun performScroll(direction: ScrollDirection = ScrollDirection.DOWN): Result<String> {
        val guardResult = checkPrivacyAndSecurityGuard()
        val rootNode = guardResult.getOrElse { err ->
            return Result.failure(err)
        }

        val nodeAction = when (direction) {
            ScrollDirection.DOWN, ScrollDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            ScrollDirection.UP, ScrollDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }

        val scrollableTarget = findFirstScrollableNode(rootNode, depth = 0)
        if (scrollableTarget != null && scrollableTarget.performAction(nodeAction)) {
            return Result.success("Scrolled ${direction.name.lowercase()} via Accessibility node")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val metrics = resources.displayMetrics
            val cx = metrics.widthPixels * 0.5f
            val cy = metrics.heightPixels * 0.5f
            val deltaY = metrics.heightPixels * 0.28f
            val deltaX = metrics.widthPixels * 0.28f

            val path = Path().apply {
                when (direction) {
                    ScrollDirection.DOWN -> {
                        moveTo(cx, cy + deltaY)
                        lineTo(cx, cy - deltaY)
                    }
                    ScrollDirection.UP -> {
                        moveTo(cx, cy - deltaY)
                        lineTo(cx, cy + deltaY)
                    }
                    ScrollDirection.LEFT -> {
                        moveTo(cx - deltaX, cy)
                        lineTo(cx + deltaX, cy)
                    }
                    ScrollDirection.RIGHT -> {
                        moveTo(cx + deltaX, cy)
                        lineTo(cx - deltaX, cy)
                    }
                }
            }

            val stroke = GestureDescription.StrokeDescription(path, 0L, 260L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = dispatchGesture(gesture, null, null)
            if (dispatched) {
                return Result.success("Scrolled ${direction.name.lowercase()} via safe gesture")
            }
        }

        return Result.failure(IllegalStateException("No scrollable container found on current screen."))
    }

    /**
     * Performs the global Back navigation action after verifying the privacy & security guard.
     */
    fun goBack(): Result<String> {
        checkPrivacyAndSecurityGuard().getOrElse { err ->
            return Result.failure(err)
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
        checkPrivacyAndSecurityGuard().getOrElse { err ->
            return Result.failure(err)
        }
        val ok = performGlobalAction(GLOBAL_ACTION_HOME)
        return if (ok) {
            Result.success("Navigated Home")
        } else {
            Result.failure(IllegalStateException("Global Home action failed"))
        }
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
