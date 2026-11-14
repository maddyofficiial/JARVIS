package com.example.data.ai

import android.util.Log
import com.example.data.model.JarvisEngineMode
import com.example.data.model.Skill
import com.example.data.model.VaultNote
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiService"

data class VaultIntelligenceBrief(
    val headline: String,
    val topPriorities: List<String>,
    val kpiInsight: String,
    val recommendedSkillCommand: String
)

data class VoiceActionResolution(
    val transcript: String,
    val isAddressedToJarvis: Boolean = true,
    val actionType: String,
    val targetApp: String = "",
    val appSubAction: String = "OPEN",
    val targetQuery: String = "",
    val messageText: String = "",
    val noteFileName: String = "",
    val noteTitle: String = "",
    val noteCategory: String = "memory",
    val noteContent: String = "",
    val searchQuery: String = "",
    val skillCommand: String = "",
    val spokenResponse: String = "",
    val modelUsed: String = "gemini-3.8-flash"
)

/**
 * Integrates with the Firebase AI Logic SDK (`Firebase.ai`) to power intelligent
 * content generation, structured executive briefings, note enhancement, and
 * multimodal hands-free voice command processing (`AudioRecord` WAV -> App Launch / Deep Action /
 * Screenshot / Unlock / Note / Skill / Search) with automatic multi-model fallback across
 * `gemini-3.8-flash`, `gemini-3.5-flash-lite`, and `gemini-4-argon`.
 */
class GeminiService {

    private val executiveBriefSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "headline" to Schema.string(description = "1-sentence executive summary of current business focus"),
                "topPriorities" to Schema.array(
                    items = Schema.string(),
                    description = "Top 3 actionable tasks derived from goals.md and offers.md"
                ),
                "kpiInsight" to Schema.string(description = "Key metric takeaway from numbers.csv or current pipeline"),
                "recommendedSkillCommand" to Schema.string(description = "Which saved skill command to run next, e.g. /plan-day, /numbers, or /inbox")
            )
        )
    }

    private val voiceActionSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "transcript" to Schema.string(description = "Exact transcription of what the user said in the audio recording"),
                "isAddressedToJarvis" to Schema.boolean(description = "True if the user is speaking to Jarvis or giving a command/question; False if the user is clearly talking to another person in the room (side chatter)"),
                "actionType" to Schema.enumeration(
                    values = listOf(
                        "OPEN_APP_OR_DEEP_ACTION",
                        "REPORT_BATTERY_OR_POWER_SAVER",
                        "OPTIMIZE_POWER_AND_APPS",
                        "TAKE_SCREENSHOT",
                        "WAKE_UNLOCK",
                        "SLEEP_STOP",
                        "CONFIRM_ACTION",
                        "CANCEL_ACTION",
                        "SAVE_NOTE",
                        "CREATE_NEW_NOTE",
                        "SEARCH_VAULT",
                        "TRIGGER_SKILL",
                        "TASK_RESPONSE",
                        "IGNORE_SIDE_TALK"
                    ),
                    description = "OPEN_APP_OR_DEEP_ACTION for opening apps or performing actions inside WhatsApp, Instagram, Facebook, YouTube, Spotify, Settings, or any phone app; REPORT_BATTERY_OR_POWER_SAVER for reporting device battery health, power status, current draw, or suggesting/enabling power-saving modes when battery is low; OPTIMIZE_POWER_AND_APPS for closing high-drain background apps and optimizing battery longevity; TAKE_SCREENSHOT for taking a screenshot; WAKE_UNLOCK for waking or unlocking phone; SLEEP_STOP for 'Jarvis stop' or 'chup'; CONFIRM_ACTION for confirming; CANCEL_ACTION for cancelling; CREATE_NEW_NOTE, SEARCH_VAULT, SAVE_NOTE, TRIGGER_SKILL, TASK_RESPONSE, or IGNORE_SIDE_TALK when user is talking to someone else"
                ),
                "targetApp" to Schema.string(description = "App name when actionType is OPEN_APP_OR_DEEP_ACTION (e.g. instagram, whatsapp, facebook, youtube, spotify, camera, settings, chrome, maps)"),
                "appSubAction" to Schema.string(description = "Sub-action inside the app: OPEN, SEARCH, MESSAGE, STORY, REELS, or PLAY"),
                "targetQuery" to Schema.string(description = "Search query, username, or recipient name/phone for OPEN_APP_OR_DEEP_ACTION"),
                "messageText" to Schema.string(description = "Message body to send when appSubAction is MESSAGE"),
                "noteFileName" to Schema.string(description = "Target Vault file name when actionType is SAVE_NOTE or CREATE_NEW_NOTE (e.g. voice_note.md, goals.md, offers.md)"),
                "noteTitle" to Schema.string(description = "Human-readable title for the note"),
                "noteCategory" to Schema.string(description = "Category for the note: memory, index, or data"),
                "noteContent" to Schema.string(description = "Structured Markdown content to save into the Vault note"),
                "searchQuery" to Schema.string(description = "Keyword query to filter the Vault when actionType is SEARCH_VAULT"),
                "skillCommand" to Schema.string(description = "Slash command with any arguments when actionType is TRIGGER_SKILL (e.g. /plan-day, /numbers, /inbox, /wallpaper, /hardware torch on, /protocol Work Mode)"),
                "spokenResponse" to Schema.string(description = "Concise, natural response (1 to 2 sentences) for Jarvis to speak aloud via Android TextToSpeech")
            ),
            optionalProperties = listOf(
                "targetApp",
                "appSubAction",
                "targetQuery",
                "messageText",
                "noteFileName",
                "noteTitle",
                "noteCategory",
                "noteContent",
                "searchQuery",
                "skillCommand"
            )
        )
    }

    /**
     * Executes a unary generation call across the multi-model fallback chain so that if the
     * primary model fails or times out, the next Gemini model takes over automatically.
     */
    private suspend fun generateWithModelFallbackChain(
        preferredModelName: String,
        schema: Schema? = null,
        systemInstruction: Content? = null,
        enableSearchGrounding: Boolean = false,
        enableMapsGrounding: Boolean = false,
        highThinking: Boolean = false,
        timeoutMs: Long = 35_000L,
        callBlock: suspend (GenerativeModel) -> GenerateContentResponse
    ): Pair<GenerateContentResponse, String> {
        val chain = JarvisEngineMode.buildFallbackChain(preferredModelName)
        var lastException: Exception? = null

        for ((index, candidateModelName) in chain.withIndex()) {
            try {
                val useThinking = highThinking && index == 0 && (candidateModelName == "gemini-3.8-flash" || candidateModelName == "gemini-4-argon")
                val config = generationConfig {
                    if (schema != null) {
                        responseMimeType = "application/json"
                        responseSchema = schema
                    } else if (useThinking) {
                        thinkingConfig = thinkingConfig {
                            thinkingLevel = ThinkingLevel.HIGH
                            includeThoughts = true
                        }
                    } else {
                        temperature = 0.35f
                    }
                }

                val tools = mutableListOf<Tool>()
                if (schema == null && index == 0) {
                    if (enableSearchGrounding) tools.add(Tool.googleSearch())
                    if (enableMapsGrounding) tools.add(Tool.googleMaps())
                }

                val model = when {
                    tools.isNotEmpty() && systemInstruction != null -> Firebase.ai.generativeModel(
                        modelName = candidateModelName,
                        generationConfig = config,
                        tools = tools,
                        systemInstruction = systemInstruction
                    )
                    systemInstruction != null -> Firebase.ai.generativeModel(
                        modelName = candidateModelName,
                        generationConfig = config,
                        systemInstruction = systemInstruction
                    )
                    else -> Firebase.ai.generativeModel(
                        modelName = candidateModelName,
                        generationConfig = config
                    )
                }

                val response = withTimeout(timeoutMs) {
                    callBlock(model)
                }
                return response to candidateModelName
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                lastException = e
                Log.w(TAG, "Model $candidateModelName timed out; shifting to next fallback model")
            } catch (e: Exception) {
                lastException = e
                Log.w(TAG, "Model $candidateModelName failed (${e.message}); shifting to next fallback model")
            }
        }
        throw lastException ?: IllegalStateException("All Gemini fallback models failed.")
    }

    fun buildBusinessVaultContext(
        vaultNotes: List<VaultNote>,
        skills: List<Skill>
    ): String = buildString {
        appendLine("You are J.A.R.V.I.S. (Just A Rather Very Intelligent System), an autonomous Android Personal OS & Voice Assistant.")
        appendLine("You are NOT a business/CRM app. You have full voice control over the user's Android phone hardware, installed apps (WhatsApp, Instagram, Facebook, YouTube, Spotify, Gmail, Maps, Settings), contacts, messages, calls, auto-scroll, screenshots, Sentry anti-theft mode, and Memory Vault.")
        appendLine("Respond naturally in English, Hindi, or Hinglish and address the user as Sir.")
        appendLine()
        appendLine("=== STORED J.A.R.V.I.S. MEMORY VAULT ===")
        if (vaultNotes.isEmpty()) {
            appendLine("(Memory Vault ready)")
        } else {
            for (note in vaultNotes) {
                appendLine("--- FILE: ${note.fileName} (${note.title}) [Category: ${note.category}] ---")
                appendLine(note.content)
                appendLine()
            }
        }
        appendLine("=== STORED OS & PERSONAL SKILLS ===")
        if (skills.isEmpty()) {
            appendLine("(Default OS skills active)")
        } else {
            for (skill in skills) {
                appendLine("- ${skill.command} (${skill.name}): ${skill.description} | Reads: ${skill.requiredFiles}")
            }
        }
    }

    /**
     * Generates unary content for a business task grounded in the user's Firestore Vault and Skills,
     * with automatic multi-model fallback.
     */
    suspend fun generateBusinessTaskContent(
        taskPrompt: String,
        vaultNotes: List<VaultNote>,
        skills: List<Skill>,
        mode: JarvisEngineMode = JarvisEngineMode.STANDARD,
        enableSearchGrounding: Boolean = false,
        enableMapsGrounding: Boolean = false
    ): Result<String> {
        return try {
            val systemContext = content("system") {
                text(buildBusinessVaultContext(vaultNotes, skills))
            }
            val (response, _) = generateWithModelFallbackChain(
                preferredModelName = mode.modelName,
                systemInstruction = systemContext,
                enableSearchGrounding = enableSearchGrounding,
                enableMapsGrounding = enableMapsGrounding,
                highThinking = mode == JarvisEngineMode.HIGH_THINKING
            ) { model ->
                model.generateContent(taskPrompt)
            }

            val text = response.text?.trim().orEmpty()
            if (text.isNotEmpty()) {
                Result.success(text)
            } else {
                Result.failure(IllegalStateException("Gemini returned an empty response."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Business task generation failed across fallback chain", e)
            Result.failure(e)
        }
    }

    /**
     * Streams content generation for a business task with automatic fallback across Gemini models.
     */
    fun streamBusinessTaskContent(
        taskPrompt: String,
        vaultNotes: List<VaultNote>,
        skills: List<Skill>,
        mode: JarvisEngineMode = JarvisEngineMode.STANDARD
    ): Flow<String> = flow {
        val fullPrompt = buildString {
            appendLine(buildBusinessVaultContext(vaultNotes, skills))
            appendLine()
            appendLine("=== BUSINESS TASK REQUEST ===")
            appendLine(taskPrompt)
        }

        val chain = JarvisEngineMode.buildFallbackChain(mode.modelName)
        var succeeded = false
        var lastErr: Exception? = null

        for (candidateModel in chain) {
            try {
                val model = Firebase.ai.generativeModel(
                    modelName = candidateModel,
                    generationConfig = generationConfig { temperature = 0.35f }
                )
                val accumulated = StringBuilder()
                withTimeout(45_000L) {
                    model.generateContentStream(fullPrompt).collect { chunk ->
                        val text = chunk.text.orEmpty()
                        if (text.isNotEmpty()) {
                            accumulated.append(text)
                            emit(accumulated.toString())
                        }
                    }
                }
                if (accumulated.isNotEmpty()) {
                    succeeded = true
                    break
                }
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                lastErr = e
            } catch (e: Exception) {
                lastErr = e
                Log.w(TAG, "Stream fallback shifting from $candidateModel: ${e.message}")
            }
        }
        if (!succeeded && lastErr != null) {
            throw lastErr
        }
    }

    /**
     * Synthesizes a structured JSON VaultIntelligenceBrief from the user's stored Vault notes and Skills.
     */
    suspend fun generateVaultExecutiveBrief(
        vaultNotes: List<VaultNote>,
        skills: List<Skill>
    ): Result<VaultIntelligenceBrief> {
        return try {
            val prompt = buildString {
                appendLine(buildBusinessVaultContext(vaultNotes, skills))
                appendLine()
                appendLine("Analyze the Business Vault notes and stored Skills above and generate a structured executive intelligence brief for the founder right now.")
            }

            val (response, _) = generateWithModelFallbackChain(
                preferredModelName = "gemini-3.8-flash",
                schema = executiveBriefSchema
            ) { model ->
                model.generateContent(prompt)
            }

            val rawJson = response.text ?: throw IllegalStateException("Model returned empty brief JSON.")
            val json = JSONObject(rawJson)
            val prioritiesJson = json.optJSONArray("topPriorities")
            val priorities = mutableListOf<String>()
            if (prioritiesJson != null) {
                for (i in 0 until prioritiesJson.length()) {
                    priorities.add(prioritiesJson.getString(i))
                }
            }

            Result.success(
                VaultIntelligenceBrief(
                    headline = json.optString("headline", "Business Vault Mounted & Active"),
                    topPriorities = priorities.ifEmpty { listOf("Run /plan-day to prioritize today's tasks") },
                    kpiInsight = json.optString("kpiInsight", "Review numbers.csv for weekly conversion trends."),
                    recommendedSkillCommand = json.optString("recommendedSkillCommand", "/plan-day")
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate Vault executive brief", e)
            Result.failure(e)
        }
    }

    /**
     * Uses Gemini to audit, sharpen, or expand a specific business note in the Vault while preserving
     * strict alignment with CLAUDE.md and voice.md.
     */
    suspend fun enhanceVaultNote(
        targetNote: VaultNote,
        allNotes: List<VaultNote>
    ): Result<String> {
        val prompt = buildString {
            appendLine(buildBusinessVaultContext(allNotes, emptyList()))
            appendLine()
            appendLine("Improve, structure, and sharpen the following Vault file (`${targetNote.fileName}` - ${targetNote.title}) while keeping all existing facts, numbers, and pricing 100% intact.")
            appendLine("Do NOT invent new offers or prices; add clear Markdown headings, action-oriented bullet points, and mark any obvious gaps with `TODO:`.")
            appendLine("Return ONLY the updated file contents for `${targetNote.fileName}`:")
            appendLine()
            appendLine(targetNote.content)
        }

        return try {
            val (response, _) = generateWithModelFallbackChain(
                preferredModelName = "gemini-3.8-flash"
            ) { model ->
                model.generateContent(prompt)
            }
            val updated = response.text?.trim().orEmpty()
            if (updated.isNotEmpty()) {
                Result.success(updated)
            } else {
                Result.failure(IllegalStateException("Model returned empty note update."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Vault note enhancement failed", e)
            Result.failure(e)
        }
    }

    /**
     * Processes raw WAV audio captured via the Android [android.media.AudioRecord] API
     * using the multi-model fallback chain and resolves whether the user is addressing Jarvis,
     * opening an app / executing a deep action (WhatsApp, Instagram, Facebook, YouTube, Spotify, Settings),
     * taking a screenshot, unlocking the phone, saving a note, searching the Vault, or running a skill.
     */
    suspend fun processVoiceAudioCommand(
        wavBytes: ByteArray,
        vaultNotes: List<VaultNote>,
        skills: List<Skill>,
        preferredModelName: String = "gemini-3.8-flash"
    ): Result<VoiceActionResolution> {
        return try {
            val compactVaultSummary = vaultNotes.take(6).joinToString(" | ") { "${it.fileName}: ${it.title}" }
            val compactSkillsSummary = skills.joinToString(", ") { it.command }
            val promptText = buildString {
                appendLine("You are J.A.R.V.I.S., an Android Voice OS Assistant fluent in Hindi, Hinglish, and English.")
                appendLine("Listen carefully to the attached user voice recording (`audio/wav`).")
                appendLine("1. Transcribe the exact spoken words into `transcript` in clean Roman/Latin script (Hinglish/English).")
                appendLine("   - CRITICAL FOR INDIAN NAMES: Preserve Indian names and family honorifics intact (e.g., 'Sonu Bhaiya', 'Jassi', 'Rahul', 'Aman', 'Mummy', 'Papa', 'Didi', 'Bhabhi'). NEVER split 'bhaiya' into 'iya' or insert periods inside names (write 'sonu bhaiya ki chat khol', NEVER 'sonu iya. ki chat').")
                appendLine("   - Common Hinglish phrases to recognize accurately: 'jarvis', 'hey jarvis', 'ek kaam kr <name> ki chat khol', '<name> ko call laga', 'call <name>', 'scroll down', 'niche scroll kr', 'ss le', 'screenshot le', 'whatsapp khol', 'insta khol', 'isko msg bhej ki <text>'.")
                appendLine("2. Set `isAddressedToJarvis`: true (unless clearly background noise with no speech).")
                appendLine("3. Determine `actionType`:")
                appendLine("   - `OPEN_APP_OR_DEEP_ACTION`: opening any app (WhatsApp, Instagram, Facebook, YouTube, Spotify, Settings, etc.), opening a contact's chat ('<name> ki chat khol' -> targetApp='whatsapp', appSubAction='SEARCH', targetQuery='<clean contact name ONLY, e.g. Sonu Bhaiya>'), sending a message ('<name> ko msg kr ki <text>' -> targetApp='whatsapp', appSubAction='MESSAGE', targetQuery='<clean contact name>', messageText='<text>'), or scrolling ('scroll down'/'scroll up').")
                appendLine("   - `REPORT_BATTERY_OR_POWER_SAVER`: if user asks about battery status, battery health, power usage, charge percentage, remaining battery time, or asks to enable power saving / battery saver mode (set appSubAction='POWER_SAVER' if enabling power saver, or 'STATUS' if reporting status).")
                appendLine("   - `OPTIMIZE_POWER_AND_APPS`: if user asks to optimize battery/power, close high-drain background apps, boost battery longevity, or kill background apps.")
                appendLine("   - `TAKE_SCREENSHOT`: if user says 'screenshot le', 'ss le', 'take screenshot', 'screen capture'.")
                appendLine("   - `WAKE_UNLOCK`: if user asks to wake or unlock the phone.")
                appendLine("   - `SLEEP_STOP`: if user says 'Jarvis stop', 'ruko', 'chup ho jao'.")
                appendLine("   - `CONFIRM_ACTION`: if user says 'confirm', 'haan', 'yes', 'bhej de'.")
                appendLine("   - `CANCEL_ACTION`: if user says 'cancel', 'mat kar', 'rehne de'.")
                appendLine("   - `CREATE_NEW_NOTE` / `SAVE_NOTE` / `SEARCH_VAULT` / `TRIGGER_SKILL` ($compactSkillsSummary) / `TASK_RESPONSE`.")
                appendLine("4. IMPORTANT: In `targetQuery`, put ONLY the clean person name or search term (e.g. 'Sonu Bhaiya' or 'Jassi'), stripping words like 'the', 'ek kaam kr', 'ki chat khol', 'ko call kr'.")
                appendLine("5. Provide a concise 1-sentence `spokenResponse` in natural Hinglish/English (Vault files: $compactVaultSummary).")
            }

            val multimodalInput = content {
                inlineData(wavBytes, "audio/wav")
                text(promptText)
            }

            val (response, usedModel) = generateWithModelFallbackChain(
                preferredModelName = preferredModelName,
                schema = voiceActionSchema,
                timeoutMs = 12_000L
            ) { model ->
                model.generateContent(multimodalInput)
            }

            val rawJson = response.text ?: throw IllegalStateException("Empty voice resolution JSON.")
            val json = JSONObject(rawJson)

            val transcript = json.optString("transcript", "").trim()
            val isAddressed = json.optBoolean("isAddressedToJarvis", true)
            val actionType = json.optString("actionType", "TASK_RESPONSE").trim()
            val targetApp = json.optString("targetApp", "").trim()
            val appSubAction = json.optString("appSubAction", "OPEN").trim().ifBlank { "OPEN" }
            val targetQuery = json.optString("targetQuery", "").trim()
            val messageText = json.optString("messageText", "").trim()
            val rawFileName = json.optString("noteFileName", "voice_note.md").trim().ifBlank { "voice_note.md" }
            val normalizedFileName = if (rawFileName.contains(".")) rawFileName else "$rawFileName.md"
            val noteTitle = json.optString("noteTitle", "Voice Note").trim().ifBlank { "Voice Note" }
            val noteCategory = json.optString("noteCategory", "memory").trim().ifBlank { "memory" }
            val noteContent = json.optString("noteContent", transcript).trim()
            val searchQuery = json.optString("searchQuery", "").trim()
            val rawSkillCmd = json.optString("skillCommand", "").trim()
            val normalizedSkillCmd = if (rawSkillCmd.isNotBlank() && !rawSkillCmd.startsWith("/")) {
                "/$rawSkillCmd"
            } else {
                rawSkillCmd
            }
            val spokenResponse = json.optString(
                "spokenResponse",
                when (actionType) {
                    "OPEN_APP_OR_DEEP_ACTION" -> "Opening $targetApp."
                    "REPORT_BATTERY_OR_POWER_SAVER" -> "Checking device power status and battery health."
                    "TAKE_SCREENSHOT" -> "Taking screenshot."
                    "WAKE_UNLOCK" -> "Waking screen."
                    "CREATE_NEW_NOTE", "SAVE_NOTE" -> "Saved note to $normalizedFileName."
                    "SEARCH_VAULT" -> "Searching Vault for $searchQuery."
                    else -> "Done."
                }
            ).trim()

            Result.success(
                VoiceActionResolution(
                    transcript = transcript,
                    isAddressedToJarvis = isAddressed,
                    actionType = actionType,
                    targetApp = targetApp,
                    appSubAction = appSubAction,
                    targetQuery = targetQuery,
                    messageText = messageText,
                    noteFileName = normalizedFileName,
                    noteTitle = noteTitle,
                    noteCategory = noteCategory,
                    noteContent = noteContent,
                    searchQuery = searchQuery,
                    skillCommand = normalizedSkillCmd,
                    spokenResponse = spokenResponse,
                    modelUsed = usedModel
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Voice audio command processing failed across fallback models", e)
            Result.failure(e)
        }
    }

    /**
     * Generates an AI-grounded device power status & battery health advisory using live
     * [com.example.data.system.BatteryHealthUsageSnapshot] telemetry, suggesting power-saving modes
     * when the battery is low or current draw is elevated.
     */
    suspend fun generateAiBatteryPowerAdvisory(
        snapshot: com.example.data.system.BatteryHealthUsageSnapshot
    ): Result<String> {
        val localSpokenFallback = com.example.data.system.JarvisBatteryHealthService.buildSpokenPowerStatusReport(snapshot)
        return try {
            val prompt = buildString {
                appendLine("You are J.A.R.V.I.S. Report the device's live battery health and power usage status in 2 concise, spoken-friendly sentences (English/Hinglish).")
                appendLine("Live Telemetry:")
                appendLine("- Battery Level: ${snapshot.levelPercent}% (${snapshot.statusLabel})")
                appendLine("- Health: ${snapshot.healthConditionLabel} (${snapshot.technology})")
                appendLine("- Power Source: ${snapshot.powerSourceLabel}")
                appendLine("- Temperature: ${snapshot.temperatureCelsius}°C | Voltage: ${snapshot.voltageMillivolts}mV")
                appendLine("- Current Draw: ${snapshot.currentNowMilliamps}mA | Est. Drain: ${snapshot.estimatedDrainPercentPerHour}%/hr | ${snapshot.formattedRemainingTime}")
                appendLine("- Low Battery Alert: ${snapshot.isLowBatteryAlert} | Power Saver Active: ${snapshot.isJarvisPowerSaverActive || snapshot.isSystemBatterySaverOn}")
                appendLine("If battery is <= 30% or not charging with high draw, explicitly suggest enabling Power-Saving Mode (30fps HUD throttling + 25% brightness + vibrate mode).")
            }
            val (response, _) = generateWithModelFallbackChain(
                preferredModelName = "gemini-3.8-flash",
                timeoutMs = 9_000L
            ) { model ->
                model.generateContent(prompt)
            }
            val text = response.text?.trim().orEmpty()
            Result.success(text.ifBlank { localSpokenFallback })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.success(localSpokenFallback)
        }
    }

    /**
     * Generates a concise 2-sentence spoken summary of a [VaultNote] for Android TextToSpeech readout.
     */
    suspend fun summarizeNoteForSpeech(note: VaultNote): Result<String> {
        return try {
            val prompt = buildString {
                appendLine("Summarize the following Business Vault note (`${note.fileName}` - ${note.title}) in 2 concise, natural spoken sentences so Jarvis can read it aloud to the user via TextToSpeech.")
                appendLine("Do not use Markdown symbols or bullet points:")
                appendLine()
                appendLine(note.content)
            }
            val (response, _) = generateWithModelFallbackChain(
                preferredModelName = "gemini-3.5-flash-lite",
                timeoutMs = 20_000L
            ) { model ->
                model.generateContent(prompt)
            }
            val text = response.text?.trim().orEmpty()
            if (text.isNotEmpty()) {
                Result.success(text)
            } else {
                Result.failure(IllegalStateException("Empty summary"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Falling back to local summary for speech: ${e.message}")
            val localFallback = "${note.title} (${note.fileName}). " +
                note.content
                    .lineSequence()
                    .map { it.trim().removePrefix("#").removePrefix("-").trim() }
                    .filter { it.isNotBlank() }
                    .take(3)
                    .joinToString(". ")
            Result.success(localFallback)
        }
    }
}
