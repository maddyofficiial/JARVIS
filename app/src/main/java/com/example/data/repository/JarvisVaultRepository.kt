package com.example.data.repository

import android.content.Context
import com.example.R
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

class JarvisVaultRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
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

    // --- SEED FOUNDATION VAULT & SKILLS (FROM JARVIS GUIDE PDF) ---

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

        if (existingNotes.isEmpty) {
            val starterNotes = listOf(
                Triple(
                    "CLAUDE.md",
                    "Jarvis Master Operating Manual",
                    "index" to """
                        # CLAUDE.md — Jarvis Business OS Context Index
                        Always read these vault files before answering or running any skill:
                        1. `offers.md` — Core offers, deliverables, pricing tiers, and turnaround times.
                        2. `customers.md` — Ideal Customer Profile (ICP), pain points, objections, and buying triggers.
                        3. `voice.md` — Brand tone, communication rules, formatting preferences, and signature sign-off.
                        4. `goals.md` — 90-day revenue targets, weekly KPIs, and current top priorities.
                        5. `numbers.csv` — Weekly business metrics (revenue, leads, calls booked, proposals sent).
                        
                        OPERATING RULES:
                        - Do not invent facts not in the vault; write TODO where information is missing.
                        - Match the exact tone in `voice.md` when drafting client messages or emails.
                        - Prioritize actions that move the needle on `goals.md`.
                    """.trimIndent()
                ),
                Triple(
                    "offers.md",
                    "Offers, Packages & Pricing",
                    "memory" to """
                        # My Offers & Pricing
                        
                        ## 1. AI Operations Foundation Sprint — $2,500 (One-Time, 14 Days)
                        - **Deliverables**: Complete Business Vault setup, 5 custom AI Skills (/plan-day, /numbers, /inbox, /proposal, /followup), and team voice workflow training.
                        - **Guarantee**: Save 8+ hours/week of repetitive prompting within 14 days.
                        
                        ## 2. Fractional AI Growth Retainer — $4,500/month
                        - **Deliverables**: Ongoing workflow automation, weekly KPI tracking, outbound pipeline agents, and bi-weekly strategy calls.
                        - **Ideal For**: B2B agencies and founders doing $30k–$150k/mo.
                        
                        ## 3. Custom Audit & Roadmap — $750
                        - **Deliverables**: 60-min deep-dive audit + 30-day automation blueprint (credited toward Sprint if upgraded within 7 days).
                    """.trimIndent()
                ),
                Triple(
                    "customers.md",
                    "Ideal Customers & Pain Points",
                    "memory" to """
                        # Ideal Customer Profile (ICP)
                        
                        ## Who They Are
                        - B2B service founders, agency owners, and solo consultants (5–25 person teams).
                        - Explaining the same offers, prices, and tone to chat windows every single day.
                        
                        ## Top Pain Points
                        - Context amnesia: re-explaining business context on every prompt.
                        - Inbox overload: 20+ client and lead emails waiting for replies daily.
                        - Scattered weekly numbers: no clear pulse on week-over-week pipeline conversion.
                        
                        ## Buying Triggers
                        - Missed a follow-up on a high-ticket proposal.
                        - Working 60+ hours/week on manual client admin and repetitive writing.
                    """.trimIndent()
                ),
                Triple(
                    "voice.md",
                    "Brand Voice & Writing Rules",
                    "memory" to """
                        # My Voice & Tone Guidelines
                        
                        ## Core Tone
                        - Direct, warm, peer-to-peer, and zero fluff.
                        - Write like a sharp founder texting a respected colleague—never sound like a corporate press release.
                        
                        ## Strict Rules
                        - Keep sentences punchy (under 20 words when possible).
                        - Never use buzzwords like "synergy", "delve", "tapestry", or "game-changer".
                        - Always end client emails with a clear single next step or question.
                        - Sign off with: "Best,\n[Your Name]"
                    """.trimIndent()
                ),
                Triple(
                    "goals.md",
                    "Quarterly & Weekly Goals",
                    "memory" to """
                        # Current Business Goals
                        
                        ## Q4 Main Objective
                        - Reach $35,000 MRR by closing 4 new Fractional AI Growth Retainers and 6 Foundation Sprints.
                        
                        ## This Week's Priorities
                        1. Follow up on 3 pending Foundation Sprint proposals ($7,500 total pipeline).
                        2. Ship the new case study video and send to warm newsletter subscribers.
                        3. Keep daily execution focused on the top 3 revenue-generating tasks first.
                    """.trimIndent()
                ),
                Triple(
                    "numbers.csv",
                    "Weekly Business Numbers (CSV)",
                    "data" to """
                        Week,Revenue_USD,New_Leads,Client_Calls,Proposals_Sent,Deals_Closed,Inbox_Zero_Days
                        2026-10-19,18500,24,7,4,2,3
                        2026-10-26,21000,31,9,5,2,4
                        2026-11-02,19750,28,8,6,1,3
                        2026-11-09,26500,39,12,8,3,5
                    """.trimIndent()
                )
            )

            for ((fileName, title, catAndContent) in starterNotes) {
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
