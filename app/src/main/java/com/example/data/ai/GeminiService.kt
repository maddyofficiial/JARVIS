package com.example.data.ai

import android.util.Log
import com.example.data.model.JarvisEngineMode
import com.example.data.model.Skill
import com.example.data.model.VaultNote
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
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

/**
 * Integrates with the Firebase AI Logic SDK (`Firebase.ai`) to power intelligent
 * content generation, structured executive briefings, and note enhancement for
 * Jarvis Business Vault tasks.
 */
class GeminiService {

    // Lazy initialization of default and structured Gemini models per Firebase AI Logic guidelines
    private val defaultBusinessModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                temperature = 0.4f
            }
        )
    }

    private val fastBusinessModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.1-flash-lite",
            generationConfig = generationConfig {
                temperature = 0.3f
            }
        )
    }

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

    private val executiveBriefModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = executiveBriefSchema
            }
        )
    }

    fun buildBusinessVaultContext(
        vaultNotes: List<VaultNote>,
        skills: List<Skill>
    ): String = buildString {
        appendLine("You are JARVIS, an AI Business Operating System.")
        appendLine("Always read the user's stored Business Vault notes and personal Skills below before generating content.")
        appendLine("Do not invent offers, prices, or facts not present in the Vault; mark missing details as TODO.")
        appendLine()
        appendLine("=== STORED BUSINESS VAULT NOTES ===")
        if (vaultNotes.isEmpty()) {
            appendLine("(No vault notes found)")
        } else {
            for (note in vaultNotes) {
                appendLine("--- FILE: ${note.fileName} (${note.title}) [Category: ${note.category}] ---")
                appendLine(note.content)
                appendLine()
            }
        }
        appendLine("=== STORED PERSONAL SKILLS ===")
        if (skills.isEmpty()) {
            appendLine("(No personal skills found)")
        } else {
            for (skill in skills) {
                appendLine("- ${skill.command} (${skill.name}): ${skill.description} | Reads: ${skill.requiredFiles}")
            }
        }
    }

    /**
     * Generates unary content for a business task grounded in the user's Firestore Vault and Skills.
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
            val model = buildConfiguredModel(
                mode = mode,
                enableSearchGrounding = enableSearchGrounding,
                enableMapsGrounding = enableMapsGrounding,
                systemInstruction = systemContext
            )

            val response = withTimeout(60_000L) {
                model.generateContent(taskPrompt)
            }
            val text = response.text?.trim().orEmpty()
            if (text.isNotEmpty()) {
                Result.success(text)
            } else {
                Result.failure(IllegalStateException("Gemini returned an empty response."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Business task generation timed out", e)
            Result.failure(IllegalStateException("Generation timed out after 60 seconds. Please try again.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Business task generation failed", e)
            Result.failure(e)
        }
    }

    /**
     * Streams content generation for a business task to minimize Time-to-First-Token (TTFT).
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
        val activeModel = when (mode) {
            JarvisEngineMode.FAST -> fastBusinessModel
            JarvisEngineMode.STANDARD -> defaultBusinessModel
            else -> buildConfiguredModel(
                mode = mode,
                enableSearchGrounding = false,
                enableMapsGrounding = false,
                systemInstruction = null
            )
        }

        val accumulated = StringBuilder()
        withTimeout(60_000L) {
            activeModel.generateContentStream(fullPrompt).collect { chunk ->
                val text = chunk.text.orEmpty()
                if (text.isNotEmpty()) {
                    accumulated.append(text)
                    emit(accumulated.toString())
                }
            }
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

            val response = withTimeout(60_000L) {
                executiveBriefModel.generateContent(prompt)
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
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Executive brief generation timed out", e)
            Result.failure(IllegalStateException("Executive brief timed out after 60 seconds.", e))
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
            val response = withTimeout(60_000L) {
                defaultBusinessModel.generateContent(prompt)
            }
            val updated = response.text?.trim().orEmpty()
            if (updated.isNotEmpty()) {
                Result.success(updated)
            } else {
                Result.failure(IllegalStateException("Model returned empty note update."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Vault note enhancement timed out", e)
            Result.failure(IllegalStateException("Enhancement timed out after 60 seconds.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Vault note enhancement failed", e)
            Result.failure(e)
        }
    }

    private fun buildConfiguredModel(
        mode: JarvisEngineMode,
        enableSearchGrounding: Boolean,
        enableMapsGrounding: Boolean,
        systemInstruction: Content?
    ): GenerativeModel {
        val tools = mutableListOf<Tool>()
        if (enableSearchGrounding) tools.add(Tool.googleSearch())
        if (enableMapsGrounding) tools.add(Tool.googleMaps())

        val modelName = when {
            mode == JarvisEngineMode.HIGH_THINKING -> "gemini-4-carbon"
            enableSearchGrounding || enableMapsGrounding -> "gemini-3.8-flash"
            else -> mode.modelName
        }

        val config = generationConfig {
            if (mode == JarvisEngineMode.HIGH_THINKING) {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.HIGH
                    includeThoughts = true
                }
                // Do not set maxOutputTokens when ThinkingLevel.HIGH is enabled
            } else {
                temperature = 0.4f
            }
        }

        return when {
            tools.isNotEmpty() && systemInstruction != null -> Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = config,
                tools = tools,
                systemInstruction = systemInstruction
            )
            systemInstruction != null -> Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = config,
                systemInstruction = systemInstruction
            )
            else -> Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = config
            )
        }
    }
}
