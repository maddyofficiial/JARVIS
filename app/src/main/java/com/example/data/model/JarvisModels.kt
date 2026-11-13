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
        label = "Flash Lite (Instant)",
        badge = "FAST",
        description = "Ultra-low latency responses for quick business checks"
    ),
    STANDARD(
        modelName = "gemini-3.8-flash",
        label = "Gemini 3.8 Flash",
        badge = "CORE",
        description = "Balanced frontier intelligence for daily Jarvis operations"
    ),
    INTERACTIVE(
        modelName = "gemini-4-argon",
        label = "Gemini 4 Argon",
        badge = "PRO",
        description = "Complex interactive workflows, copywriting & systems"
    ),
    HIGH_THINKING(
        modelName = "gemini-4-carbon",
        label = "Gemini 4 Carbon (High Thinking)",
        badge = "DEEP THINK",
        description = "Deep strategic reasoning with ThinkingLevel.HIGH enabled"
    )
}
