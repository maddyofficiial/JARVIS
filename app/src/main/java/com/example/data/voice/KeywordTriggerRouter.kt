package com.example.data.voice

/**
 * Typed execution outcome for every phone/system action per architecture discipline:
 * never claim SUCCESS without verification.
 */
enum class ActionExecutionStatus(val badge: String) {
    SUCCESS("SUCCESS"),
    NEEDS_USER("NEEDS_USER"),
    NOT_SUPPORTED("NOT_SUPPORTED"),
    FAILED("FAILED")
}

sealed interface KeywordTriggerAction {
    data object StopAll : KeywordTriggerAction
    data class CreateNewNote(
        val fileName: String,
        val title: String,
        val content: String,
        val openEditor: Boolean
    ) : KeywordTriggerAction
    data class SearchVault(val query: String) : KeywordTriggerAction
    data object ClearVaultSearch : KeywordTriggerAction
    data object GenerateExecutiveBrief : KeywordTriggerAction
    data class ToggleTorch(val enable: Boolean) : KeywordTriggerAction
    data class RunProtocol(val protocolName: String) : KeywordTriggerAction
    data class TriggerSkill(val command: String) : KeywordTriggerAction
}

/**
 * Deterministic keyword-trigger router for English, Hindi, and Hinglish voice and text input.
 * Immediately detects phrases like "Create new note", "Search vault ...", "Stop / Ruko / Cancel",
 * and common hardware/skill triggers both online and offline.
 */
object KeywordTriggerRouter {

    private val stopPhrases = setOf(
        "stop", "/stop", "jarvis stop", "ruko", "ruk jao", "bas ruk ja", "cancel", "abort", "chup"
    )

    fun matchKeywordTrigger(rawPhrase: String): KeywordTriggerAction? {
        val cleaned = rawPhrase.trim()
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase()

        // 1. Universal immediate STOP / RUKO / CANCEL interrupt
        if (lower in stopPhrases ||
            lower.startsWith("jarvis stop") ||
            lower.startsWith("stop ") && (lower.contains("speaking") || lower.contains("all") || lower.contains("listening"))
        ) {
            return KeywordTriggerAction.StopAll
        }

        // 2. "Create new note" / "New note" / "Naya note banao" / "Create a note"
        val createNotePrefixes = listOf(
            "create new note",
            "create a new note",
            "create note",
            "new note",
            "add new note",
            "make a note",
            "save a note",
            "naya note banao",
            "naya note",
            "note banao",
            "note likho"
        )
        for (prefix in createNotePrefixes) {
            if (lower == prefix || lower.startsWith("$prefix ") || lower.startsWith("$prefix:")) {
                val remainder = cleaned.substring(prefix.length)
                    .trimStart(' ', ':', '-', ',')
                    .trim()
                return if (remainder.isBlank()) {
                    KeywordTriggerAction.CreateNewNote(
                        fileName = "voice_note.md",
                        title = "Voice Note",
                        content = "",
                        openEditor = true
                    )
                } else {
                    val shortTitle = remainder.split(" ").take(4).joinToString(" ").ifBlank { "Voice Note" }
                    val slug = shortTitle.lowercase()
                        .replace(Regex("[^a-z0-9]+"), "_")
                        .trim('_')
                        .take(20)
                        .ifBlank { "voice_note" }
                    KeywordTriggerAction.CreateNewNote(
                        fileName = "$slug.md",
                        title = shortTitle,
                        content = "# $shortTitle\n\n$remainder",
                        openEditor = false
                    )
                }
            }
        }

        // 3. "Search vault <query>" / "Find in vault <query>" / "Vault search <query>" / "Filter vault <query>"
        val searchVaultPrefixes = listOf(
            "search vault for",
            "search vault",
            "search the vault for",
            "search the vault",
            "find in vault",
            "filter vault by",
            "filter vault",
            "vault search",
            "vault mein search karo",
            "vault mein dhoondo",
            "search notes for",
            "search notes"
        )
        for (prefix in searchVaultPrefixes) {
            if (lower == prefix || lower.startsWith("$prefix ") || lower.startsWith("$prefix:")) {
                val query = cleaned.substring(prefix.length)
                    .trimStart(' ', ':', '-', ',')
                    .trim()
                return KeywordTriggerAction.SearchVault(query)
            }
        }

        // 4. "Clear search" / "Show all notes"
        if (lower == "clear search" || lower == "clear vault search" || lower == "show all notes" || lower == "reset search") {
            return KeywordTriggerAction.ClearVaultSearch
        }

        // 5. "Executive brief" / "Generate brief"
        if (lower == "executive brief" || lower == "generate executive brief" || lower == "vault brief" || lower == "brief sunao") {
            return KeywordTriggerAction.GenerateExecutiveBrief
        }

        // 6. Torch / Flashlight keywords (English + Hinglish)
        if (lower.contains("torch") || lower.contains("flashlight")) {
            if (lower.contains("off") || lower.contains("band")) {
                return KeywordTriggerAction.ToggleTorch(false)
            }
            if (lower.contains("on") || lower.contains("chalu") || lower.contains("jala")) {
                return KeywordTriggerAction.ToggleTorch(true)
            }
        }

        // 7. Quick Skill & Protocol triggers
        if (lower == "plan my day" || lower == "plan day" || lower == "aaj ka plan") {
            return KeywordTriggerAction.TriggerSkill("/plan-day")
        }
        if (lower == "check numbers" || lower == "weekly numbers" || lower == "analyze numbers") {
            return KeywordTriggerAction.TriggerSkill("/numbers")
        }
        if (lower == "check inbox" || lower == "draft replies") {
            return KeywordTriggerAction.TriggerSkill("/inbox")
        }
        if (lower == "work mode" || lower == "activate work mode") {
            return KeywordTriggerAction.RunProtocol("Work Mode")
        }
        if (lower == "sleep mode" || lower == "sleep protocol") {
            return KeywordTriggerAction.RunProtocol("Sleep Protocol")
        }
        if (lower == "driving mode" || lower == "driving protocol") {
            return KeywordTriggerAction.RunProtocol("Driving Protocol")
        }

        return null
    }
}
