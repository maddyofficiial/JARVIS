package com.example.data.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.util.Log
import com.example.data.model.ChatMessage
import com.example.data.model.JarvisEngineMode
import com.example.data.model.Skill
import com.example.data.model.VaultNote
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.LiveGenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.liveGenerationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

private const val TAG = "JarvisAiService"

data class JarvisStreamUpdate(
    val accumulatedText: String,
    val thoughtSummary: String = "",
    val groundingLinks: List<String> = emptyList(),
    val isComplete: Boolean = false,
    val modelUsed: String = "gemini-3.8-flash"
)

data class GeneratedSkillBlueprint(
    val command: String,
    val name: String,
    val description: String,
    val instructions: String,
    val requiredFiles: String
)

data class GeneratedVaultFiles(
    val claudeMd: String,
    val offersMd: String,
    val customersMd: String,
    val voiceMd: String,
    val goalsMd: String
)

@OptIn(PublicPreviewAPI::class)
class JarvisAiService(private val appContext: Context) {

    // Lazy models per Firebase AI Logic best practices
    private val skillBuilderSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "command" to Schema.string(description = "Slash command starting with /, e.g. /plan-day or /proposal"),
                "name" to Schema.string(description = "Human-readable name of the skill"),
                "description" to Schema.string(description = "1-sentence description of what this job does"),
                "instructions" to Schema.string(description = "Detailed step-by-step system instructions for Jarvis to execute this skill using the Business Vault files"),
                "requiredFiles" to Schema.string(description = "Comma-separated list of vault files needed, e.g. CLAUDE.md, goals.md, offers.md")
            )
        )
    }

    private val skillBuilderModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = skillBuilderSchema
            }
        )
    }

    private val vaultCompilerSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "claudeMd" to Schema.string(description = "Content for CLAUDE.md explaining what each note is for and instructing Jarvis to read them before answering"),
                "offersMd" to Schema.string(description = "Markdown content for offers.md with offers, packages, deliverables, and pricing. Write TODO where missing."),
                "customersMd" to Schema.string(description = "Markdown content for customers.md with ideal customer profile, pain points, and buying triggers. Write TODO where missing."),
                "voiceMd" to Schema.string(description = "Markdown content for voice.md with tone, writing style rules, and sign-off. Write TODO where missing."),
                "goalsMd" to Schema.string(description = "Markdown content for goals.md with revenue goals, priorities, and weekly targets. Write TODO where missing.")
            )
        )
    }

    private val vaultCompilerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = vaultCompilerSchema
            }
        )
    }

    private var fallbackTts: TextToSpeech? = null
    private var activeAudioTrack: AudioTrack? = null

    fun buildVaultSystemInstruction(
        vaultNotes: List<VaultNote>,
        skills: List<Skill>,
        activeSkill: Skill? = null
    ): Content {
        val vaultBlock = buildString {
            appendLine("You are J.A.R.V.I.S. (Just A Rather Very Intelligent System) — an autonomous, voice-first Android Personal AI Operating System inspired by Tony Stark's J.A.R.V.I.S.")
            appendLine("CRITICAL DIRECTIVES:")
            appendLine("1. You are a full-featured Android Personal OS & Hardware Voice Assistant, NOT a business/agency/CRM app. Never say you are only a business assistant or that you cannot control the phone.")
            appendLine("2. You understand and respond naturally in English, Hindi, and Hinglish. Address the user respectfully as 'Sir' or 'Commander'.")
            appendLine("3. You have full integration with the user's Android device: launching any app (WhatsApp, Instagram, Facebook, YouTube, Spotify, Gmail, Maps, Settings, Camera, Chrome), sending WhatsApp/SMS messages, placing calls with contact resolution, controlling hardware (Flashlight/Torch, Strobe, Volume, Silent/Vibrate/DND, Alarms, Wallpaper, Siren, Sentry Mode, Audio Beacon), auto-scrolling feeds, and taking system screenshots.")
            appendLine("4. When a system action has been executed or is being executed, confirm it concisely in 1-2 crisp sentences suitable for voice output.")
            appendLine()
            appendLine("=== J.A.R.V.I.S. MEMORY VAULT ===")
            if (vaultNotes.isEmpty()) {
                appendLine("(Memory Vault ready)")
            } else {
                for (note in vaultNotes) {
                    appendLine("--- FILE: ${note.fileName} (${note.title}) ---")
                    appendLine(note.content)
                    appendLine()
                }
            }
            appendLine("=== INSTALLED OS & PERSONAL SKILLS ===")
            for (skill in skills) {
                appendLine("- ${skill.command} (${skill.name}): ${skill.description}")
            }
            if (activeSkill != null) {
                appendLine()
                appendLine("=== ACTIVE SKILL EXECUTION: ${activeSkill.command} (${activeSkill.name}) ===")
                appendLine("Execute this skill strictly according to its instruction profile:")
                appendLine(activeSkill.instructions)
            }
        }
        return content("system") { text(vaultBlock) }
    }

    private fun createConfiguredModelByName(
        modelName: String,
        useHighThinking: Boolean,
        enableSearchGrounding: Boolean,
        enableMapsGrounding: Boolean,
        systemInstruction: Content
    ): GenerativeModel {
        val tools = mutableListOf<Tool>()
        if (enableSearchGrounding) {
            tools.add(Tool.googleSearch())
        }
        if (enableMapsGrounding) {
            tools.add(Tool.googleMaps())
        }

        val config = generationConfig {
            if (useHighThinking && modelName == "gemini-4-carbon") {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.HIGH
                    includeThoughts = true
                }
            } else {
                temperature = 0.4f
            }
        }

        return if (tools.isEmpty()) {
            Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = config,
                systemInstruction = systemInstruction
            )
        } else {
            Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = config,
                tools = tools,
                systemInstruction = systemInstruction
            )
        }
    }

    fun streamJarvisChat(
        prompt: String,
        history: List<ChatMessage>,
        vaultNotes: List<VaultNote>,
        skills: List<Skill>,
        activeSkill: Skill?,
        mode: JarvisEngineMode,
        enableSearchGrounding: Boolean,
        enableMapsGrounding: Boolean
    ): Flow<JarvisStreamUpdate> = flow {
        val systemInstruction = buildVaultSystemInstruction(vaultNotes, skills, activeSkill)
        val chatHistory = history
            .takeLast(14)
            .filter { it.role == "user" || it.role == "model" }
            .map { msg ->
                content(msg.role) { text(msg.content) }
            }

        val preferredModel = when {
            mode == JarvisEngineMode.HIGH_THINKING -> "gemini-4-carbon"
            enableSearchGrounding || enableMapsGrounding -> "gemini-3.8-flash"
            else -> mode.modelName
        }
        val fallbackChain = JarvisEngineMode.buildFallbackChain(preferredModel)
        var lastError: Exception? = null
        var completedSuccessfully = false

        for ((index, candidateModel) in fallbackChain.withIndex()) {
            val accumulated = StringBuilder()
            val thoughts = StringBuilder()
            val groundingSet = linkedSetOf<String>()
            try {
                val model = createConfiguredModelByName(
                    modelName = candidateModel,
                    useHighThinking = mode == JarvisEngineMode.HIGH_THINKING && index == 0,
                    enableSearchGrounding = enableSearchGrounding && index == 0,
                    enableMapsGrounding = enableMapsGrounding && index == 0,
                    systemInstruction = systemInstruction
                )
                val chat = model.startChat(history = chatHistory)

                withTimeout(45_000L) {
                    chat.sendMessageStream(prompt).collect { chunk ->
                        val chunkText = chunk.text.orEmpty()
                        if (chunkText.isNotEmpty()) {
                            accumulated.append(chunkText)
                        }
                        val chunkThought = chunk.thoughtSummary.orEmpty()
                        if (chunkThought.isNotEmpty()) {
                            thoughts.append(chunkThought)
                        }
                        extractGroundingCitations(chunk, groundingSet)
                        emit(
                            JarvisStreamUpdate(
                                accumulatedText = accumulated.toString(),
                                thoughtSummary = thoughts.toString(),
                                groundingLinks = groundingSet.toList(),
                                isComplete = false,
                                modelUsed = candidateModel
                            )
                        )
                    }
                }

                emit(
                    JarvisStreamUpdate(
                        accumulatedText = accumulated.toString(),
                        thoughtSummary = thoughts.toString(),
                        groundingLinks = groundingSet.toList(),
                        isComplete = true,
                        modelUsed = candidateModel
                    )
                )
                completedSuccessfully = true
                break
            } catch (e: CancellationException) {
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                lastError = e
                Log.w(TAG, "Stream timed out on $candidateModel; shifting to next fallback model")
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Stream failed on $candidateModel (${e.message}); shifting to next fallback model")
            }
        }

        if (!completedSuccessfully && lastError != null) {
            throw lastError
        }
    }

    private fun extractGroundingCitations(
        response: GenerateContentResponse,
        target: MutableSet<String>
    ) {
        val candidates = response.candidates
        for (candidate in candidates) {
            val metadata = candidate.groundingMetadata ?: continue
            for (query in metadata.webSearchQueries) {
                if (query.isNotBlank()) {
                    target.add("Search: \"$query\"")
                }
            }
            for (chunk in metadata.groundingChunks) {
                val web = chunk.web
                if (web != null && !web.uri.isNullOrBlank()) {
                    val label = web.title?.takeIf { it.isNotBlank() } ?: web.domain ?: "Web Source"
                    target.add("$label — ${web.uri}")
                }
                val maps = chunk.maps
                if (maps != null) {
                    val placeTitle = maps.title?.takeIf { it.isNotBlank() } ?: "Google Maps Place"
                    val uri = maps.uri?.takeIf { it.isNotBlank() } ?: ""
                    target.add("📍 $placeTitle ${if (uri.isNotEmpty()) "— $uri" else ""}".trim())
                }
            }
        }
    }

    // Teach It One Job, Once: Generate structured Skill from plain-English job description
    suspend fun generateSkillFromDescription(
        jobDescription: String,
        vaultNotes: List<VaultNote>
    ): Result<GeneratedSkillBlueprint> = runCatching {
        val availableFiles = vaultNotes.joinToString(", ") { it.fileName }.ifBlank {
            "CLAUDE.md, offers.md, customers.md, voice.md, goals.md, numbers.csv"
        }
        val prompt = """
            The user wants to teach their Jarvis Business OS a new reusable personal skill.
            Available files in their 'My Business' Vault: $availableFiles
            
            User's description of the job:
            "$jobDescription"
            
            Create a structured personal skill definition with:
            - `command`: short slash command like `/plan-day`, `/numbers`, `/inbox`, `/proposal`, or `/weekly-review`
            - `name`: clean title
            - `description`: concise 1-sentence summary
            - `instructions`: rich, actionable instructions telling Jarvis which vault files to read, what questions to ask or data to analyze, and how to format the output
            - `requiredFiles`: comma-separated list of vault filenames this skill reads
        """.trimIndent()

        val response = withTimeout(60_000L) {
            skillBuilderModel.generateContent(prompt)
        }
        val jsonText = response.text ?: throw IllegalStateException("Model returned empty skill blueprint.")
        val json = JSONObject(jsonText)
        val rawCmd = json.getString("command").trim()
        GeneratedSkillBlueprint(
            command = if (rawCmd.startsWith("/")) rawCmd else "/$rawCmd",
            name = json.getString("name"),
            description = json.getString("description"),
            instructions = json.getString("instructions"),
            requiredFiles = json.getString("requiredFiles")
        )
    }

    // Step 2.4 of PDF Guide: Compile 10-Question Business Interview into offers.md, customers.md, voice.md, goals.md, and CLAUDE.md
    suspend fun compileInterviewIntoVaultFiles(
        qaPairs: List<Pair<String, String>>
    ): Result<GeneratedVaultFiles> = runCatching {
        val transcript = qaPairs.mapIndexed { idx, (q, a) ->
            "Q${idx + 1}: $q\nAnswer: ${a.ifBlank { "Not provided (write TODO)" }}"
        }.joinToString("\n\n")

        val prompt = """
            Based on the following business interview answers from the founder, create these 5 Business Vault files:
            1. `offers.md`
            2. `customers.md`
            3. `voice.md`
            4. `goals.md`
            5. `CLAUDE.md` (which explains what each note is for and instructs Jarvis to read them before answering).
            
            CRITICAL RULE FROM THE GUIDE:
            "Do not invent anything I did not say; write TODO where something is missing."
            
            INTERVIEW TRANSCRIPT:
            $transcript
        """.trimIndent()

        val response = withTimeout(60_000L) {
            vaultCompilerModel.generateContent(prompt)
        }
        val jsonText = response.text ?: throw IllegalStateException("Model returned empty vault files.")
        val json = JSONObject(jsonText)
        GeneratedVaultFiles(
            claudeMd = json.getString("claudeMd"),
            offersMd = json.getString("offersMd"),
            customersMd = json.getString("customersMd"),
            voiceMd = json.getString("voiceMd"),
            goalsMd = json.getString("goalsMd")
        )
    }

    // Convert text to speech using model gemini-3.8-flash-tts (with fallback to gemini-3.1-flash-tts-preview)
    suspend fun speakWithGeminiTts(
        textToSpeak: String,
        onStatusChange: (Boolean, String?) -> Unit
    ) {
        val cleanText = textToSpeak
            .replace(Regex("[#*`_~>]"), "")
            .trim()
            .take(1200)
        if (cleanText.isBlank()) return

        onStatusChange(true, null)
        try {
            val audioBytes = withContext(Dispatchers.IO) {
                withTimeout(45_000L) {
                    requestGeminiTtsAudioBytes(cleanText)
                }
            }
            if (audioBytes != null && audioBytes.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    playPcmOrWavAudio(audioBytes)
                }
                onStatusChange(false, null)
            } else {
                speakWithAndroidFallback(cleanText)
                onStatusChange(false, null)
            }
        } catch (e: CancellationException) {
            onStatusChange(false, null)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini TTS error", e)
            speakWithAndroidFallback(cleanText)
            onStatusChange(false, e.localizedMessage)
        }
    }

    private suspend fun requestGeminiTtsAudioBytes(text: String): ByteArray? {
        val ttsConfig = generationConfig {
            responseModalities = listOf(ResponseModality.AUDIO)
            speechConfig = SpeechConfig(Voice("Puck"))
        }
        return try {
            val primaryTtsModel = Firebase.ai.generativeModel(
                modelName = "gemini-3.8-flash-tts",
                generationConfig = ttsConfig
            )
            val response = primaryTtsModel.generateContent("Read this aloud clearly as Jarvis: $text")
            response.inlineDataParts.firstOrNull()?.inlineData
        } catch (primaryErr: Exception) {
            Log.w(TAG, "gemini-3.8-flash-tts fallback to gemini-3.1-flash-tts-preview: ${primaryErr.message}")
            val previewTtsModel = Firebase.ai.generativeModel(
                modelName = "gemini-3.1-flash-tts-preview",
                generationConfig = ttsConfig
            )
            val response = previewTtsModel.generateContent("Read this aloud clearly as Jarvis: $text")
            response.inlineDataParts.firstOrNull()?.inlineData
        }
    }

    private fun playPcmOrWavAudio(audioBytes: ByteArray) {
        stopAudioPlayback()
        // Skip 44-byte WAV header if present; Gemini inline audio is typically 24kHz 16-bit mono PCM
        val isWav = audioBytes.size > 44 &&
            audioBytes[0] == 'R'.code.toByte() &&
            audioBytes[1] == 'I'.code.toByte() &&
            audioBytes[2] == 'F'.code.toByte() &&
            audioBytes[3] == 'F'.code.toByte()

        val pcmOffset = if (isWav) 44 else 0
        val pcmLength = audioBytes.size - pcmOffset
        if (pcmLength <= 0) return

        val sampleRate = if (isWav) {
            ByteBuffer.wrap(audioBytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceIn(8000, 48000)
        } else {
            24000
        }

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(pcmLength)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        activeAudioTrack = track
        track.write(audioBytes, pcmOffset, pcmLength)
        track.play()
    }

    fun stopAudioPlayback() {
        try {
            activeAudioTrack?.stop()
            activeAudioTrack?.release()
        } catch ( ignored: Exception) {
        } finally {
            activeAudioTrack = null
        }
        try {
            fallbackTts?.stop()
        } catch (ignored: Exception) {
        }
    }

    private fun speakWithAndroidFallback(text: String) {
        if (fallbackTts == null) {
            fallbackTts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    fallbackTts?.language = Locale.UK
                    fallbackTts?.setPitch(0.82f)
                    fallbackTts?.setSpeechRate(1.05f)
                    fallbackTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_tts")
                }
            }
        } else {
            fallbackTts?.setPitch(0.82f)
            fallbackTts?.setSpeechRate(1.05f)
            fallbackTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_tts")
        }
    }

    // Gemini Live API (`gemini-3.8-live`) real-time voice & text conversation model
    @OptIn(PublicPreviewAPI::class)
    fun createLiveModel(
        vaultNotes: List<VaultNote>,
        skills: List<Skill>,
        audioModality: Boolean = true
    ): LiveGenerativeModel {
        val sysInstruction = buildVaultSystemInstruction(vaultNotes, skills)
        val liveConfig = liveGenerationConfig {
            responseModality = if (audioModality) ResponseModality.AUDIO else ResponseModality.TEXT
            speechConfig = SpeechConfig(Voice("Puck"))
        }
        return Firebase.ai.liveModel(
            modelName = "gemini-3.8-live",
            generationConfig = liveConfig,
            systemInstruction = sysInstruction
        )
    }

    @OptIn(PublicPreviewAPI::class)
    fun extractLiveMessageText(message: com.google.firebase.ai.type.LiveServerMessage): Pair<String, Boolean> {
        if (message is LiveServerContent) {
            val directText = message.content?.parts
                ?.mapNotNull { part ->
                    (part as? com.google.firebase.ai.type.TextPart)?.text
                }
                ?.joinToString("")
                .orEmpty()
            val outTranscript = message.outputTranscription?.text.orEmpty()
            val combined = when {
                directText.isNotBlank() -> directText
                outTranscript.isNotBlank() -> outTranscript
                else -> ""
            }
            return combined to message.turnComplete
        }
        return "" to false
    }
}
