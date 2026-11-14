package com.example.data.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@IgnoreExtraProperties
data class VaultNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fileName: String = "",
    val title: String = "",
    val category: String = "memory", // "memory", "index", "data"
    val content: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class Skill(
    @DocumentId val id: String = "",
    val userId: String = "",
    val command: String = "",
    val name: String = "",
    val description: String = "",
    val instructions: String = "",
    val requiredFiles: String = "",
    val runCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user", // "user", "model", "system"
    val content: String = "",
    val modelUsed: String = "gemini-3.8-flash",
    val skillCommand: String = "",
    val groundingSummary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * Supported, active Gemini 3.x & 4 engine modes for J.A.R.V.I.S. via Firebase AI Logic.
 * Strictly avoids retired/unavailable 2.5 or 2.0 models so new and existing users
 * experience zero model-availability errors.
 */
enum class JarvisEngineMode(
    val modelName: String,
    val label: String,
    val badge: String,
    val description: String
) {
    STANDARD(
        modelName = "gemini-3.8-flash",
        label = "Gemini 3.8 Flash",
        badge = "3.8 FLASH",
        description = "Primary frontier intelligence for all J.A.R.V.I.S. operations (No billing required)"
    ),
    FAST(
        modelName = "gemini-3.5-flash-lite",
        label = "Gemini 3.5 Flash-Lite",
        badge = "3.5 LITE",
        description = "Ultra-low latency high-speed workhorse for instant voice & OS control"
    ),
    HIGH_THINKING(
        modelName = "gemini-3.8-flash",
        label = "Gemini 3.8 Deep Think",
        badge = "DEEP THINK",
        description = "Deep strategic reasoning & multi-step MCP autonomous planning (ThinkingLevel.HIGH)"
    ),
    INTERACTIVE(
        modelName = "gemini-4-argon",
        label = "Gemini 4 Argon",
        badge = "4 ARGON",
        description = "Maximum reasoning power for complex coding, STEM & autonomous workflows"
    );

    companion object {
        /**
         * Returns an ordered multi-model fallback chain starting with [preferredModelName]
         * using only supported Gemini 3.8 / 3.5 / 4 models so that if any model experiences
         * rate-limiting or plan restrictions, Jarvis shifts immediately to `gemini-3.8-flash`
         * and `gemini-3.5-flash-lite`.
         */
        fun buildFallbackChain(preferredModelName: String): List<String> {
            val sanitizedPrimary = when {
                preferredModelName.contains("3.5-flash-lite", ignoreCase = true) -> "gemini-3.5-flash-lite"
                preferredModelName.contains("4-argon", ignoreCase = true) -> "gemini-4-argon"
                else -> "gemini-3.8-flash"
            }
            return listOf(
                sanitizedPrimary,
                "gemini-3.8-flash",
                "gemini-3.5-flash-lite",
                "gemini-4-argon"
            ).distinct()
        }
    }
}
