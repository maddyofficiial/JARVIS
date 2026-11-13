package com.example.data.system

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "JarvisNotifService"

data class InterceptedNotificationItem(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val sender: String,
    val messageBody: String,
    val timestampMs: Long,
    val canInlineReply: Boolean
)

/**
 * Live Notification Interceptor & Zero-Screen Voice Reply Engine (`NotificationListenerService`).
 * Monitors incoming WhatsApp, SMS, and Telegram notifications, surfaces them to the HUD,
 * and allows replying directly via Android `RemoteInput` without opening the target app.
 */
class JarvisNotificationService : NotificationListenerService() {

    companion object {
        @Volatile
        var activeInstance: JarvisNotificationService? = null
            private set

        private val _recentNotifications = MutableStateFlow<List<InterceptedNotificationItem>>(emptyList())
        val recentNotifications: StateFlow<List<InterceptedNotificationItem>> = _recentNotifications.asStateFlow()

        private val replyActionsMap = LinkedHashMap<String, Notification.Action>()

        private val MONITORED_PACKAGES = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "com.instagram.android" to "Instagram",
            "org.telegram.messenger" to "Telegram",
            "com.google.android.apps.messaging" to "Messages",
            "com.samsung.android.messaging" to "Messages"
        )

        fun isNotificationAccessEnabled(context: Context): Boolean {
            if (activeInstance != null) return true
            val cn = ComponentName(context, JarvisNotificationService::class.java).flattenToString()
            val flat = runCatching {
                Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            }.getOrDefault("")
            return flat.split(':').any { it.equals(cn, ignoreCase = true) }
        }

        /**
         * Sends an inline reply to the latest notification (or matching sender) using Android's `RemoteInput`.
         */
        fun sendInlineVoiceReply(context: Context, replyText: String, targetSenderQuery: String = ""): Result<String> = runCatching {
            val cleanReply = replyText.trim()
            if (cleanReply.isEmpty()) throw IllegalArgumentException("Reply message cannot be empty.")

            val items = _recentNotifications.value
            val matchedItem = if (targetSenderQuery.isNotBlank()) {
                items.firstOrNull {
                    it.canInlineReply && (
                        it.sender.contains(targetSenderQuery, ignoreCase = true) ||
                            it.appLabel.contains(targetSenderQuery, ignoreCase = true)
                        )
                }
            } else {
                items.firstOrNull { it.canInlineReply }
            } ?: throw IllegalStateException("No recent replyable WhatsApp/SMS notification found.")

            val action = replyActionsMap[matchedItem.key]
                ?: throw IllegalStateException("Inline reply action expired for ${matchedItem.sender}.")
            val remoteInputs = action.remoteInputs
            if (remoteInputs.isNullOrEmpty()) {
                throw IllegalStateException("Notification from ${matchedItem.sender} does not support inline reply.")
            }

            val fillInIntent = Intent()
            val resultsBundle = Bundle()
            for (remoteInput in remoteInputs) {
                resultsBundle.putCharSequence(remoteInput.resultKey, cleanReply)
            }
            RemoteInput.addResultsToIntent(remoteInputs, fillInIntent, resultsBundle)
            action.actionIntent.send(context, 0, fillInIntent)
            "Replied to ${matchedItem.sender} (${matchedItem.appLabel}): \"$cleanReply\""
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeInstance = this
        Log.i(TAG, "JarvisNotificationService connected")
    }

    override fun onListenerDisconnected() {
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.isOngoing) return
        val pkg = sbn.packageName ?: return
        val appLabel = MONITORED_PACKAGES[pkg] ?: return

        val extras = sbn.notification?.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (sender.isBlank() || body.isBlank()) return

        // Find inline reply action if present
        val replyAction = sbn.notification?.actions?.firstOrNull { action ->
            !action.remoteInputs.isNullOrEmpty()
        }
        if (replyAction != null) {
            replyActionsMap[sbn.key] = replyAction
            while (replyActionsMap.size > 20) {
                val oldestKey = replyActionsMap.keys.firstOrNull() ?: break
                replyActionsMap.remove(oldestKey)
            }
        }

        val item = InterceptedNotificationItem(
            key = sbn.key,
            packageName = pkg,
            appLabel = appLabel,
            sender = sender,
            messageBody = body,
            timestampMs = sbn.postTime,
            canInlineReply = replyAction != null
        )

        _recentNotifications.value = (listOf(item) + _recentNotifications.value.filterNot { it.key == sbn.key }).take(15)
    }
}
