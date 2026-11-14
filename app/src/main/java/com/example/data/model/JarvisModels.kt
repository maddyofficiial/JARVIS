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

enum class JarvisEngineMode(
    val modelName: String,
    val label: String,
    val badge: String,
    val description: String
) {
    FAST(
        modelName = "gemini-3.1-flash-lite",
        label = "Gemini 3.1 Flash Lite",
        badge = "FAST",
        description = "Ultra-low latency responses for instant voice & system checks"
    ),
    STANDARD(
        modelName = "gemini-3.8-flash",
        label = "Gemini 3.8 Flash",
        badge = "CORE 3.8",
        description = "Primary frontier intelligence for daily Jarvis operations"
    ),
    INTERACTIVE(
        modelName = "gemini-4-argon",
        label = "Gemini 4 Argon",
        badge = "PRO 4",
        description = "Complex interactive workflows, copywriting & agentic tasks"
    ),
    HIGH_THINKING(
        modelName = "gemini-4-carbon",
        label = "Gemini 4 Carbon",
        badge = "DEEP THINK",
        description = "Deep strategic reasoning with ThinkingLevel.HIGH enabled"
    ),
    FLASH_2_5(
        modelName = "gemini-2.5-flash",
        label = "Gemini 2.5 Flash",
        badge = "2.5 FLASH",
        description = "High-availability multimodal & voice fallback engine"
    ),
    PRO_2_5(
        modelName = "gemini-2.5-pro",
        label = "Gemini 2.5 Pro",
        badge = "2.5 PRO",
        description = "High-availability analytical & code reasoning fallback"
    ),
    FLASH_2_0(
        modelName = "gemini-2.0-flash",
        label = "Gemini 2.0 Flash",
        badge = "2.0 FLASH",
        description = "Resilient tertiary fallback engine for uninterrupted uptime"
    );

    companion object {
        /**
         * Returns an ordered multi-model fallback chain starting with [preferredModelName]
         * so that if one Gemini model experiences rate-limiting or transient errors,
         * Jarvis automatically shifts to the next model without interruption.
         */
        fun buildFallbackChain(preferredModelName: String): List<String> {
            val resolvedPrimary = when (preferredModelName) {
                "gemini-3.1-flash-lite", "gemini-3.8-flash", "gemini-2.5-flash" -> "gemini-2.5-flash"
                "gemini-4-argon", "gemini-4-carbon", "gemini-2.5-pro" -> "gemini-2.5-pro"
                "gemini-2.0-flash" -> "gemini-2.0-flash"
                else -> "gemini-2.5-flash"
            }
            return listOf(
                resolvedPrimary,
                "gemini-2.5-flash",
                "gemini-2.0-flash",
                "gemini-2.5-pro"
            ).distinct()
        }
    }
}
