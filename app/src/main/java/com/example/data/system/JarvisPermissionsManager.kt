package com.example.data.system

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Represents a single J.A.R.V.I.S. system capability, its current authorization status,
 * and an instructional explanation of why it is required.
 */
data class JarvisPermissionRequirement(
    val id: String,
    val title: String,
    val rationale: String,
    val isGranted: Boolean,
    val isSpecialSystemSetting: Boolean = false,
    val actionLabel: String = if (isGranted) "ACTIVE" else "GRANT"
)

/**
 * Aggregated status across all runtime and special OS permissions required by J.A.R.V.I.S.
 */
data class JarvisPermissionsState(
    val isMicrophoneGranted: Boolean = false,
    val isDirectCallGranted: Boolean = false,
    val isContactsGranted: Boolean = false,
    val isCameraGranted: Boolean = false,
    val isNotificationsGranted: Boolean = true,
    val isScopedStorageReady: Boolean = true,
    val isAccessibilityEnabled: Boolean = false,
    val isOverlayGranted: Boolean = false,
    val isNotificationReplyEnabled: Boolean = false,
    val requirements: List<JarvisPermissionRequirement> = emptyList()
) {
    val allRuntimeGranted: Boolean
        get() = isMicrophoneGranted && isDirectCallGranted && isContactsGranted && isCameraGranted && isNotificationsGranted

    val grantedCount: Int
        get() = requirements.count { it.isGranted }

    val totalCount: Int
        get() = requirements.size
}

/**
 * Unified Permissions Manager for J.A.R.V.I.S.
 * Centralizes inspection, first-launch onboarding tracking, runtime permission lists,
 * and deep-link navigation to Android Accessibility, Overlay, and Notification Access settings.
 */
class JarvisPermissionsManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("jarvis_permissions_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_FIRST_LAUNCH_COMPLETED = "first_launch_permissions_onboarding_shown"
    }

    /**
     * Returns the list of standard Android runtime permissions to request via
     * `ActivityResultContracts.RequestMultiplePermissions()`.
     * Note: Uses Play-policy compliant scoped storage (`MediaStore`) for screenshots/wallpapers
     * without requesting deprecated broad storage permissions.
     */
    fun getRequiredRuntimePermissions(): Array<String> {
        return buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
    }

    fun getMissingRuntimePermissions(): Array<String> {
        return getRequiredRuntimePermissions().filter { perm ->
            ContextCompat.checkSelfPermission(appContext, perm) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
    }

    fun shouldShowFirstLaunchOnboarding(): Boolean {
        val state = inspectPermissionsState()
        val alreadyShown = prefs.getBoolean(KEY_FIRST_LAUNCH_COMPLETED, false)
        return !alreadyShown || !state.isMicrophoneGranted
    }

    fun markFirstLaunchOnboardingCompleted() {
        prefs.edit().putBoolean(KEY_FIRST_LAUNCH_COMPLETED, true).apply()
    }

    /**
     * Evaluates all runtime and special system permissions and builds the instructional
     * requirements list explaining why each is needed for J.A.R.V.I.S.
     */
    fun inspectPermissionsState(): JarvisPermissionsState {
        val mic = hasPermission(Manifest.permission.RECORD_AUDIO)
        val call = hasPermission(Manifest.permission.CALL_PHONE)
        val contacts = hasPermission(Manifest.permission.READ_CONTACTS)
        val camera = hasPermission(Manifest.permission.CAMERA)
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val storage = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            true // Android 10+ uses zero-permission Scoped MediaStore for screenshots & wallpapers
        }
        val accessibility = isAccessibilityServiceEnabled()
        val overlay = Settings.canDrawOverlays(appContext)
        val notifListener = isNotificationListenerEnabled()

        val items = listOf(
            JarvisPermissionRequirement(
                id = "MICROPHONE",
                title = "Microphone & Voice Biometrics",
                rationale = "Required to capture hands-free voice commands, run Gemini Live Voice sessions, and verify your owner voiceprint.",
                isGranted = mic,
                isSpecialSystemSetting = false,
                actionLabel = if (mic) "GRANTED" else "ALLOW MIC"
            ),
            JarvisPermissionRequirement(
                id = "ACCESSIBILITY",
                title = "Accessibility Service ('Jarvis OS')",
                rationale = "Required for cross-app actions: searching & sending messages inside WhatsApp/Instagram, taking system screenshots, scrolling, and locking the screen.",
                isGranted = accessibility,
                isSpecialSystemSetting = true,
                actionLabel = if (accessibility) "ACTIVE" else "ENABLE IN SETTINGS"
            ),
            JarvisPermissionRequirement(
                id = "PHONE_CONTACTS",
                title = "Direct Phone Calls & Contacts",
                rationale = "Required to resolve contact names ('Call Rahul', 'WhatsApp Aman') and place direct speakerphone calls without manual dialing.",
                isGranted = call && contacts,
                isSpecialSystemSetting = false,
                actionLabel = if (call && contacts) "GRANTED" else "ALLOW CALLS"
            ),
            JarvisPermissionRequirement(
                id = "STORAGE_MEDIA",
                title = "Scoped Media Storage & Notifications",
                rationale = "Required to save captured screenshots and AI AMOLED wallpapers to your Gallery and display active voice status notifications.",
                isGranted = storage && notifications,
                isSpecialSystemSetting = false,
                actionLabel = if (storage && notifications) "READY" else "ALLOW"
            ),
            JarvisPermissionRequirement(
                id = "CAMERA_VISION",
                title = "Camera Eye & Strobe Flash",
                rationale = "Required for visual camera scanning and emergency security strobe alerts.",
                isGranted = camera,
                isSpecialSystemSetting = false,
                actionLabel = if (camera) "GRANTED" else "ALLOW CAMERA"
            ),
            JarvisPermissionRequirement(
                id = "OVERLAY_HUD",
                title = "System Overlay ('Draw Over Apps')",
                rationale = "Required to render the floating Arc-Reactor HUD over WhatsApp, Instagram, and other apps.",
                isGranted = overlay,
                isSpecialSystemSetting = true,
                actionLabel = if (overlay) "ACTIVE" else "ALLOW OVERLAY"
            ),
            JarvisPermissionRequirement(
                id = "NOTIFICATION_REPLY",
                title = "Notification Reply Bridge",
                rationale = "Optional: Allows replying to incoming WhatsApp/SMS notifications in the background without leaving your current app.",
                isGranted = notifListener,
                isSpecialSystemSetting = true,
                actionLabel = if (notifListener) "ACTIVE" else "ENABLE"
            )
        )

        return JarvisPermissionsState(
            isMicrophoneGranted = mic,
            isDirectCallGranted = call,
            isContactsGranted = contacts,
            isCameraGranted = camera,
            isNotificationsGranted = notifications,
            isScopedStorageReady = storage,
            isAccessibilityEnabled = accessibility,
            isOverlayGranted = overlay,
            isNotificationReplyEnabled = notifListener,
            requirements = items
        )
    }

    fun openAccessibilitySettings() {
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }

    fun openOverlaySettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${appContext.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }

    fun openNotificationListenerSettings() {
        runCatching {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }

    fun openAppDetailsSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", appContext.packageName, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        if (JarvisAccessibilityService.activeInstance != null) return true
        return runCatching {
            val expectedComponent = ComponentName(appContext, JarvisAccessibilityService::class.java)
            val enabledServices = Settings.Secure.getString(
                appContext.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            enabledServices.split(':')
                .mapNotNull { ComponentName.unflattenFromString(it) }
                .any { it == expectedComponent }
        }.getOrDefault(false)
    }

    private fun isNotificationListenerEnabled(): Boolean {
        if (JarvisNotificationService.activeInstance != null) return true
        return runCatching {
            val expected = ComponentName(appContext, JarvisNotificationService::class.java)
            val flat = Settings.Secure.getString(
                appContext.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            flat.split(':')
                .mapNotNull { ComponentName.unflattenFromString(it) }
                .any { it == expected }
        }.getOrDefault(false)
    }
}
