package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.local.ChatMessageEntity
import com.example.data.local.JarvisLocalDatabase
import com.example.data.local.JarvisVaultLocalDao
import com.example.data.local.VaultNoteEntity
import com.example.data.model.ChatMessage
import com.example.data.model.Skill
import com.example.data.model.VaultNote
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

typealias VaultRepository = JarvisVaultRepository
typealias FirestoreVaultRepository = JarvisVaultRepository

class JarvisVaultRepository(
    private val db: FirebaseFirestore,
    private val localDao: JarvisVaultLocalDao? = null
) {

    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        localDao = JarvisLocalDatabase.getInstance(context).vaultLocalDao()
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun sanitizeDocId(raw: String): String {
        return raw.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_\\-]"), "_")
            .trim('_')
            .ifBlank { "item_${System.currentTimeMillis()}" }
            .take(100)
    }

    // --- VAULT NOTES ---

    fun observeVaultNotes(userId: String = requireUserId()): Flow<List<VaultNote>> = flow {
        val path = "users/$userId/vault_notes"
        emitAll(
            db.collection("users").document(userId).collection("vault_notes")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(VaultNote::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.fileName }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getVaultNoteById(noteId: String, userId: String = requireUserId()): Result<VaultNote?> = runCatching {
        val docRef = db.collection("users").document(userId).collection("vault_notes").document(noteId)
        try {
            val snapshot = docRef.get().await()
            snapshot.toObject(VaultNote::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            throw e
        }
    }

    suspend fun saveVaultNote(
        fileName: String,
        title: String,
        category: String,
        content: String,
        existingNoteId: String? = null
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val noteId = existingNoteId?.takeIf { it.isNotBlank() } ?: sanitizeDocId(fileName)
        val docRef = db.collection("users").document(uid).collection("vault_notes").document(noteId)
        try {
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val updatePayload = mapOf(
                    "fileName" to fileName.take(100),
                    "title" to title.take(120),
                    "category" to category,
                    "content" to content.take(20000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            } else {
                val createPayload = mapOf(
                    "userId" to uid,
                    "fileName" to fileName.take(100),
                    "title" to title.take(120),
                    "category" to category,
                    "content" to content.take(20000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            }
            runCatching {
                localDao?.upsertNote(
                    VaultNoteEntity(
                        id = noteId,
                        userId = uid,
                        fileName = fileName.take(100),
                        title = title.take(120),
                        category = category,
                        content = content.take(20000),
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
            noteId
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw e
        }
    }

    suspend fun deleteVaultNote(noteId: String): Result<Unit> = runCatching {
        val uid = requireUserId()
        val docRef = db.collection("users").document(uid).collection("vault_notes").document(noteId)
        try {
            docRef.delete().await()
            runCatching { localDao?.deleteNoteById(noteId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
    }

    // --- SKILLS ---

    fun observeSkills(userId: String = requireUserId()): Flow<List<Skill>> = flow {
        val path = "users/$userId/skills"
        emitAll(
            db.collection("users").document(userId).collection("skills")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(Skill::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.command }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveSkill(
        command: String,
        name: String,
        description: String,
        instructions: String,
        requiredFiles: String,
        existingSkillId: String? = null
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val normalizedCmd = if (command.startsWith("/")) command.trim() else "/${command.trim()}"
        val skillId = existingSkillId?.takeIf { it.isNotBlank() } ?: sanitizeDocId(normalizedCmd)
        val docRef = db.collection("users").document(uid).collection("skills").document(skillId)
        try {
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val currentRunCount = existingSnap.getLong("runCount") ?: 0L
                val updatePayload = mapOf(
                    "command" to normalizedCmd.take(60),
                    "name" to name.take(100),
                    "description" to description.take(500),
                    "instructions" to instructions.take(10000),
                    "requiredFiles" to requiredFiles.take(500),
                    "runCount" to currentRunCount,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            } else {
                val createPayload = mapOf(
                    "userId" to uid,
                    "command" to normalizedCmd.take(60),
                    "name" to name.take(100),
                    "description" to description.take(500),
                    "instructions" to instructions.take(10000),
                    "requiredFiles" to requiredFiles.take(500),
                    "runCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            }
            skillId
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw e
        }
    }

    suspend fun incrementSkillRunCount(skillId: String): Result<Unit> = runCatching {
        val uid = requireUserId()
        val docRef = db.collection("users").document(uid).collection("skills").document(skillId)
        try {
            val snap = docRef.get().await()
            if (snap.exists()) {
                val nextCount = (snap.getLong("runCount") ?: 0L) + 1L
                docRef.update(
                    mapOf(
                        "runCount" to nextCount,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            throw e
        }
    }

    suspend fun deleteSkill(skillId: String): Result<Unit> = runCatching {
        val uid = requireUserId()
        val docRef = db.collection("users").document(uid).collection("skills").document(skillId)
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
    }

    // --- CHAT MESSAGES ---

    fun observeChatMessages(userId: String = requireUserId()): Flow<List<ChatMessage>> = flow {
        val path = "users/$userId/chat_messages"
        emitAll(
            db.collection("users").document(userId).collection("chat_messages")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addChatMessage(
        role: String,
        content: String,
        modelUsed: String,
        skillCommand: String = "",
        groundingSummary: String = ""
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val docRef = db.collection("users").document(uid).collection("chat_messages").document()
        val payload = mapOf(
            "userId" to uid,
            "role" to role,
            "content" to content.take(30000).ifBlank { "..." },
            "modelUsed" to modelUsed.take(80),
            "skillCommand" to skillCommand.take(60),
            "groundingSummary" to groundingSummary.take(5000),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            docRef.set(payload).await()
            runCatching {
                localDao?.upsertChatMessage(
                    ChatMessageEntity(
                        id = docRef.id,
                        userId = uid,
                        role = role,
                        content = content.take(30000).ifBlank { "..." },
                        modelUsed = modelUsed.take(80),
                        skillCommand = skillCommand.take(60),
                        groundingSummary = groundingSummary.take(5000),
                        createdAtMs = System.currentTimeMillis()
                    )
                )
            }
            docRef.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            throw e
        }
    }

    suspend fun clearChatHistory(): Result<Unit> = runCatching {
        val uid = requireUserId()
        runCatching { localDao?.clearChatHistoryForUser(uid) }
        val colRef = db.collection("users").document(uid).collection("chat_messages")
        try {
            val snap = colRef.get().await()
            for (doc in snap.documents) {
                doc.reference.delete().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, colRef.path)
            throw e
        }
    }

    // --- SEED FRESH J.A.R.V.I.S. OS VAULT & PURGE LEGACY BUSINESS STUBS ---

    private val freshJarvisOsNotes = listOf(
        Triple(
            "jarvis_os_core.md",
            "J.A.R.V.I.S. Autonomous OS Core Directives",
            "index" to """
                # J.A.R.V.I.S. Android OS — Core Autonomous Directives
                - Identity: J.A.R.V.I.S. (Just A Rather Very Intelligent System), an autonomous voice-first Android Personal OS Assistant.
                - Languages: Fluent in English, Hindi, and Hinglish.
                - Hardware Mastery: Full voice control over Flashlight/Torch, Strobe, Media & Ring Volume, Silent/Vibrate/DND, Alarms, Battery Telemetry, Emergency Siren, Sentry Motion Anti-Theft Mode, and Audio Locator Beacon.
                - App & Social Mastery: Instant launch and deep-link automation for WhatsApp (Messages, Status, Calls), Instagram (Search, Story, Reels, DMs), Facebook, YouTube, Spotify, Gmail, Maps, Chrome, Camera, Settings, and any installed phone app.
                - System Services: Accessibility Command Router, Floating Arc-Reactor Overlay HUD, Live Notification Reader & Voice Reply, and Always-On 'Jarvis' Wake Word with Owner Voiceprint Lock.
            """.trimIndent()
        ),
        Triple(
            "device_protocols.md",
            "Hardware & System Automation Protocols",
            "protocol" to """
                # Active Hardware & OS Protocols
                - **Work Mode**: Sets media volume to 35%, enables focus profile, and prepares daily schedule.
                - **Cinema Mode**: Disables Torch, sets media volume to 85%, and launches media controls.
                - **Sleep / Night Protocol**: Sets phone to Silent/Vibrate, turns off Torch, lowers volume to 10%, and arms morning alarm.
                - **Driving Mode**: Enables speakerphone routing, sets volume to 90%, and activates hands-free WhatsApp/SMS voice reply.
                - **Sentry Mode**: Arms accelerometer anti-theft motion detector with 10Hz LED strobe and max-volume security siren.
            """.trimIndent()
        ),
        Triple(
            "contacts_shortcuts.md",
            "Voice Contact & Comms Routing",
            "comms" to """
                # Voice Comms & Contact Resolution
                - Resolves spoken names and Hindi/English family nicknames ("Papa"/"Dad", "Mummy"/"Mom", "Bhai", "Didi") directly against Android ContactsContract.
                - Supports hands-free WhatsApp message drafting & sending ("WhatsApp Rahul saying I am reaching in 10 minutes") and speakerphone dialer handoff ("Call Papa").
                - Supports zero-screen inline voice reply to incoming WhatsApp and SMS notifications.
            """.trimIndent()
        ),
        Triple(
            "voice_persona.md",
            "J.A.R.V.I.S. Bilingual Voice Persona",
            "memory" to """
                # Voice & Response Style
                - Address the owner respectfully as "Sir" or "Commander".
                - Keep spoken responses crisp, natural, and under 2 sentences for fast TextToSpeech playback.
                - Match the owner's language automatically (English, Hindi, or natural Hinglish).
                - Execute hardware toggles, app launches, and system commands immediately without unnecessary disclaimers.
            """.trimIndent()
        ),
        Triple(
            "security_telemetry.md",
            "Voice Biometrics & Privacy Guard",
            "security" to """
                # Security & Privacy Architecture
                - Owner Voiceprint Lock: Verifies 12-D acoustic voice signature before executing sensitive or lockscreen commands.
                - Side-Conversation Filter: Ignores background room chatter not addressed to Jarvis.
                - Banking & Password Guard: Accessibility automation automatically pauses on banking/UPI apps and password/PIN/OTP fields.
            """.trimIndent()
        )
    )

    /**
     * Wipes all existing Vault notes and chat history and seeds a 100% fresh J.A.R.V.I.S. OS memory.
     */
    suspend fun resetToFreshJarvisOsMemory(): Result<Unit> = runCatching {
        val uid = requireUserId()
        val notesCol = db.collection("users").document(uid).collection("vault_notes")
        val existingNotes = notesCol.get().await()
        for (doc in existingNotes.documents) {
            doc.reference.delete().await()
        }
        clearChatHistory()
        for ((fileName, title, catAndContent) in freshJarvisOsNotes) {
            saveVaultNote(
                fileName = fileName,
                title = title,
                category = catAndContent.first,
                content = catAndContent.second
            ).getOrThrow()
        }
    }

    suspend fun ensureStarterFoundationSeeded(): Result<Unit> = runCatching {
        val uid = requireUserId()
        val notesCol = db.collection("users").document(uid).collection("vault_notes")
        val existingNotes = try {
            notesCol.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, notesCol.path)
            throw e
        }

        val legacyBusinessFileNames = setOf(
            "offers.md", "customers.md", "numbers.csv", "claude.md", "voice.md", "goals.md"
        )
        var purgedLegacyBusinessData = false
        for (doc in existingNotes.documents) {
            val fName = doc.getString("fileName")?.lowercase().orEmpty()
            val content = doc.getString("content").orEmpty()
            if (fName in legacyBusinessFileNames ||
                content.contains("Fractional AI Growth Retainer", ignoreCase = true) ||
                content.contains("Ideal Customer Profile", ignoreCase = true) ||
                content.contains("Jarvis Business OS", ignoreCase = true) ||
                content.contains("Revenue_USD", ignoreCase = true)
            ) {
                doc.reference.delete().await()
                purgedLegacyBusinessData = true
            }
        }

        if (purgedLegacyBusinessData) {
            runCatching { clearChatHistory() }
        }

        val remainingNotes = notesCol.get().await()
        if (remainingNotes.isEmpty) {
            for ((fileName, title, catAndContent) in freshJarvisOsNotes) {
                saveVaultNote(
                    fileName = fileName,
                    title = title,
                    category = catAndContent.first,
                    content = catAndContent.second
                ).getOrThrow()
            }
        }

        val skillsCol = db.collection("users").document(uid).collection("skills")
        val existingSkills = try {
            skillsCol.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, skillsCol.path)
            throw e
        }

        val existingCommands = existingSkills.documents.mapNotNull { it.getString("command")?.lowercase() }.toSet()
        val blueprintSkills = com.example.data.system.JarvisSystemController.buildBlueprint18Skills()
        for (skill in blueprintSkills) {
            if (skill.command.lowercase() !in existingCommands) {
                saveSkill(
                    command = skill.command,
                    name = skill.name,
                    description = skill.description,
                    instructions = skill.instructions,
                    requiredFiles = skill.requiredFiles
                ).getOrThrow()
            }
        }
    }
}
