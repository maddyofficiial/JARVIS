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
    data object ConfirmPendingAction : KeywordTriggerAction
    data object CancelPendingAction : KeywordTriggerAction
    data object TakeScreenshot : KeywordTriggerAction
    data object WakeAndUnlockPhone : KeywordTriggerAction
    data object EnrollOwnerVoice : KeywordTriggerAction
    data class ToggleOwnerVoiceLock(val enable: Boolean) : KeywordTriggerAction
    data class ToggleAlwaysOnWake(val enable: Boolean) : KeywordTriggerAction
    data class OpenAppOrDeepAction(
        val appName: String,
        val subAction: String = "OPEN", // "OPEN", "SEARCH", "MESSAGE", "STORY", "REELS", "PLAY"
        val queryOrTarget: String = "",
        val messageText: String = ""
    ) : KeywordTriggerAction
    data class SystemNavigation(
        val navAction: String // "BACK", "HOME", "NOTIFICATIONS", "QUICK_SETTINGS", "RECENTS", "LOCK_SCREEN", "SCROLL_DOWN", "SCROLL_UP", "SCROLL_LEFT", "SCROLL_RIGHT", "CRUISE_SCROLL"
    ) : KeywordTriggerAction
    data class SetVolumeOrRinger(
        val volumePercent: Int? = null,
        val ringerMode: String? = null
    ) : KeywordTriggerAction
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
    data class ToggleSentryMode(val enable: Boolean) : KeywordTriggerAction
    data object TriggerWhereAreYouBeacon : KeywordTriggerAction
    data object ToggleFloatingOverlay : KeywordTriggerAction
    data object ResetToFreshOsMemory : KeywordTriggerAction
    data class ReplyToNotification(
        val replyText: String,
        val senderQuery: String = ""
    ) : KeywordTriggerAction
    data class RunProtocol(val protocolName: String) : KeywordTriggerAction
    data class TriggerSkill(val command: String) : KeywordTriggerAction
}

/**
 * Deterministic keyword-trigger router for English, Hindi, and Hinglish voice and text input.
 * Immediately detects phrases for app launching & deep actions (WhatsApp, Instagram, Facebook,
 * YouTube, Spotify, Settings, any app), screenshots, phone wake/unlock, voice confirmations,
 * owner voice enrollment, notes, Vault search, and Stop/Mute interrupts both online and offline.
 */
object KeywordTriggerRouter {

    private val stopPhrases = setOf(
        "stop", "/stop", "jarvis stop", "ruko", "ruk jao", "bas ruk ja",
        "abort", "chup", "jarvis chup", "jarvis chup ho jao", "jarvis sleep", "go to sleep"
    )

    private val confirmPhrases = setOf(
        "confirm", "yes", "haan", "ha", "haa", "haan bhej de", "bhej de", "send it",
        "send", "kar de", "kr de", "ok confirm", "approve", "proceed"
    )

    private val cancelPhrases = setOf(
        "cancel", "no", "nahi", "mat kar", "mat bhej", "rehne de", "dismiss"
    )

    fun matchKeywordTrigger(rawPhrase: String): KeywordTriggerAction? {
        val cleaned = rawPhrase
            .trim()
            .replace(Regex("(?i)^(hey|hi|ok|oye|hello|sun|suno|bhai)?\\s*jarvis[,:\\s-]*"), "")
            .trim()
        val rawLower = rawPhrase.trim().lowercase()
        if (cleaned.isEmpty() && !rawLower.contains("jarvis")) return null
        val lower = cleaned.lowercase()

        // 1. Universal immediate STOP / RUKO / CHUP interrupt
        if (rawLower in stopPhrases ||
            lower in stopPhrases ||
            rawLower.startsWith("jarvis stop") ||
            rawLower.contains("jarvis chup") ||
            (lower.startsWith("stop ") && (lower.contains("speaking") || lower.contains("all") || lower.contains("listening")))
        ) {
            return KeywordTriggerAction.StopAll
        }

        // 2. Voice Confirmation / Cancellation ("Confirm" / "Haan" / "Bhej de" / "Cancel")
        if (lower in confirmPhrases) {
            return KeywordTriggerAction.ConfirmPendingAction
        }
        if (lower in cancelPhrases) {
            return KeywordTriggerAction.CancelPendingAction
        }

        // 3. Screenshot ("screenshot le", "ss le", "take screenshot", "screen capture")
        if (lower.contains("screenshot") ||
            lower == "ss le" ||
            lower.contains("ss le ") ||
            lower.endsWith(" ss le") ||
            lower.contains("ss lelo") ||
            lower.contains("screen capture")
        ) {
            return KeywordTriggerAction.TakeScreenshot
        }

        // 4. Phone Wake & Unlock ("phone unlock kr", "unlock phone", "screen on", "wake up")
        if (lower.contains("unlock") ||
            lower == "wake" ||
            lower == "wake up" ||
            lower.contains("phone khol") ||
            lower.contains("lock khol")
        ) {
            return KeywordTriggerAction.WakeAndUnlockPhone
        }

        // 5. Owner Voice Biometrics & Always-On Wake controls
        if (lower.contains("enroll my voice") ||
            lower.contains("meri aawaz") ||
            lower.contains("meri voice save") ||
            lower.contains("train my voice") ||
            lower.contains("voice recognition set")
        ) {
            return KeywordTriggerAction.EnrollOwnerVoice
        }
        if (lower.contains("only my voice") || lower.contains("lock to my voice") || lower.contains("sirf meri voice")) {
            val enable = !lower.contains("off") && !lower.contains("band") && !lower.contains("disable")
            return KeywordTriggerAction.ToggleOwnerVoiceLock(enable)
        }
        if (lower.contains("always on wake") || lower.contains("background wake")) {
            val enable = !lower.contains("off") && !lower.contains("band")
            return KeywordTriggerAction.ToggleAlwaysOnWake(enable)
        }

        // 5b. Sentry Mode, Audio Beacon, Floating Overlay HUD, Notification Reply & Fresh Memory Reset
        if (lower.contains("sentry mode") || lower.contains("guard my phone") || lower.contains("anti theft") || lower.contains("phone guard")) {
            val enable = !lower.contains("off") && !lower.contains("band") && !lower.contains("disarm")
            return KeywordTriggerAction.ToggleSentryMode(enable)
        }
        if (lower.contains("where are you") || lower.contains("kahan ho") || lower.contains("phone kahan hai") || lower.contains("find my phone") || lower == "beacon") {
            return KeywordTriggerAction.TriggerWhereAreYouBeacon
        }
        if (lower.contains("floating overlay") || lower.contains("arc reactor overlay") || lower.contains("overlay hud") || lower.contains("floating hud")) {
            return KeywordTriggerAction.ToggleFloatingOverlay
        }
        if (lower.contains("reset memory") || lower.contains("fresh memory") || lower.contains("purana sab bhool") || lower.contains("clear business notes")) {
            return KeywordTriggerAction.ResetToFreshOsMemory
        }
        if (lower.startsWith("reply ") || lower.startsWith("reply to ") || lower.contains("ko reply kr") || lower.contains("ko reply karo")) {
            val replyBody = cleaned
                .replaceFirst(Regex("(?i)^(reply to message|reply to whatsapp|reply to|reply)\\s*[:,-]?\\s*"), "")
                .trim()
            if (replyBody.isNotBlank()) {
                return KeywordTriggerAction.ReplyToNotification(replyText = replyBody)
            }
        }
        if (lower.contains("skip ad") || lower == "skip") {
            return KeywordTriggerAction.OpenAppOrDeepAction(appName = "youtube", subAction = "SKIP_AD")
        }
        if (lower == "click send" || lower == "tap send" || lower == "send button daba") {
            return KeywordTriggerAction.OpenAppOrDeepAction(appName = "whatsapp", subAction = "CLICK_SEND")
        }

        // 6. INSTAGRAM Deep Actions (Open, Search, Story, Reels, DM/Msg)
        if (lower.contains("insta") || lower.contains("instagram")) {
            return parseInstagramCommand(cleaned, lower)
        }

        // 7. WHATSAPP Deep Actions (Open, Story/Status, Direct Message, Search)
        if (lower.contains("whatsapp") || lower.contains("whats app")) {
            return parseWhatsAppCommand(cleaned, lower)
        }

        // 8. FACEBOOK Deep Actions (Open, Story, Search, Message)
        if (lower.contains("facebook") || Regex("\\bfb\\b").containsMatchIn(lower)) {
            return parseFacebookCommand(cleaned, lower)
        }

        // 9. YOUTUBE & SPOTIFY Deep Actions
        if (lower.contains("youtube") || Regex("\\byt\\b").containsMatchIn(lower)) {
            val query = cleaned
                .replace(Regex("(?i)(open|khol|kholo|chala|chalao|play|search|on|par|pr|mein|me|youtube|yt|karo|kr|de)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return KeywordTriggerAction.OpenAppOrDeepAction(
                appName = "youtube",
                subAction = if (query.isNotBlank()) "SEARCH" else "OPEN",
                queryOrTarget = query
            )
        }
        if (lower.contains("spotify")) {
            val query = cleaned
                .replace(Regex("(?i)(open|khol|kholo|chala|chalao|play|search|on|par|pr|mein|me|spotify|karo|kr|de)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return KeywordTriggerAction.OpenAppOrDeepAction(
                appName = "spotify",
                subAction = if (query.isNotBlank()) "PLAY" else "OPEN",
                queryOrTarget = query
            )
        }

        // 10. System Navigation & Accessibility Actions (Scroll, Back, Home, Notifications, Quick Settings, Lock Screen)
        if (lower == "go back" || lower == "back" || lower == "piche jao" || lower == "piche kr" || lower == "back karo") {
            return KeywordTriggerAction.SystemNavigation("BACK")
        }
        if (lower == "go home" || lower == "home screen" || lower == "home jao" || lower == "home chalo") {
            return KeywordTriggerAction.SystemNavigation("HOME")
        }
        if (lower.contains("notification") && (lower.contains("open") || lower.contains("show") || lower.contains("dikha") || lower.contains("khol"))) {
            return KeywordTriggerAction.SystemNavigation("NOTIFICATIONS")
        }
        if (lower.contains("quick setting") || lower.contains("control center")) {
            return KeywordTriggerAction.SystemNavigation("QUICK_SETTINGS")
        }
        if (lower.contains("recent app") || lower.contains("recents")) {
            return KeywordTriggerAction.SystemNavigation("RECENTS")
        }
        if ((lower.contains("lock screen") || lower.contains("phone lock kr") || lower.contains("screen lock")) && !lower.contains("unlock")) {
            return KeywordTriggerAction.SystemNavigation("LOCK_SCREEN")
        }
        if (lower.contains("scroll") || lower.contains("swipe")) {
            val nav = when {
                lower.contains("auto") || lower.contains("cruise") -> "CRUISE_SCROLL"
                lower.contains("up") || lower.contains("upar") -> "SCROLL_UP"
                lower.contains("left") -> "SCROLL_LEFT"
                lower.contains("right") -> "SCROLL_RIGHT"
                else -> "SCROLL_DOWN"
            }
            return KeywordTriggerAction.SystemNavigation(nav)
        }

        // 11. Volume & Ringer Mode ("volume 80", "full volume", "phone silent kr", "vibrate mode")
        if (lower.contains("volume") || lower.contains("aawaz")) {
            val num = Regex("(\\d{1,3})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val targetVol = when {
                num != null -> num.coerceIn(0, 100)
                lower.contains("full") || lower.contains("max") -> 100
                lower.contains("low") || lower.contains("kam") -> 25
                lower.contains("mute") || lower.contains("zero") -> 0
                else -> 75
            }
            return KeywordTriggerAction.SetVolumeOrRinger(volumePercent = targetVol)
        }
        if (lower.contains("silent mode") || lower.contains("phone silent") || lower.contains("vibrate mode") || lower.contains("normal mode")) {
            return KeywordTriggerAction.SetVolumeOrRinger(ringerMode = lower)
        }

        // 12. "Create new note" / "New note" / "Naya note banao"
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

        // 13. "Search vault <query>" / "Find in vault <query>"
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

        // 14. "Clear search" / "Show all notes"
        if (lower == "clear search" || lower == "clear vault search" || lower == "show all notes" || lower == "reset search") {
            return KeywordTriggerAction.ClearVaultSearch
        }

        // 15. "Executive brief" / "Generate brief"
        if (lower == "executive brief" || lower == "generate executive brief" || lower == "vault brief" || lower == "brief sunao") {
            return KeywordTriggerAction.GenerateExecutiveBrief
        }

        // 16. Torch / Flashlight keywords (English + Hinglish)
        if (lower.contains("torch") || lower.contains("flashlight")) {
            val enable = !lower.contains("off") && !lower.contains("band")
            return KeywordTriggerAction.ToggleTorch(enable)
        }

        // 17. Generic App Open / Settings Open ("open <app>", "<app> khol", "<app> khol de", "<app> chala")
        val openAppMatch = parseGenericAppOpenOrSettings(cleaned, lower)
        if (openAppMatch != null) {
            return openAppMatch
        }

        // 18. Direct Call / Message ("call <name/number>", "<name> ko call kr")
        if (lower.startsWith("call ") || lower.contains(" ko call ")) {
            val target = cleaned.replace(Regex("(?i)(call|ko|karo|kr|de|laga|lagao|milao)"), " ").trim()
            return KeywordTriggerAction.TriggerSkill("/call $target")
        }

        // 19. Quick Skill & Protocol triggers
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

    private fun parseInstagramCommand(cleaned: String, lower: String): KeywordTriggerAction.OpenAppOrDeepAction {
        if (lower.contains("story") || lower.contains("status")) {
            return KeywordTriggerAction.OpenAppOrDeepAction(appName = "instagram", subAction = "STORY")
        }
        if (lower.contains("reel")) {
            return KeywordTriggerAction.OpenAppOrDeepAction(appName = "instagram", subAction = "REELS")
        }
        if (lower.contains("msg") || lower.contains("message") || lower.contains("dm")) {
            val stripped = cleaned
                .replace(Regex("(?i)(ek kaam kr|tu|bhai|instagram|insta|khol k|khol ke|khol|open|pr|par|pe|mein|msg|message|dm|karo|kr|de|bhej|send|ko)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return KeywordTriggerAction.OpenAppOrDeepAction(
                appName = "instagram",
                subAction = "MESSAGE",
                queryOrTarget = stripped
            )
        }
        if (lower.contains("search") || lower.contains("dhoond") || lower.contains("maario") || lower.contains("maar")) {
            val query = cleaned
                .replace(Regex("(?i)(ek kaam kr|tu|bhai|instagram|insta|khol k|khol ke|khol|open|aur|ek|search|maario|maaro|maar|karo|kr|de|for|par|pr)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return KeywordTriggerAction.OpenAppOrDeepAction(
                appName = "instagram",
                subAction = "SEARCH",
                queryOrTarget = query
            )
        }
        return KeywordTriggerAction.OpenAppOrDeepAction(appName = "instagram", subAction = "OPEN")
    }

    private fun parseWhatsAppCommand(cleaned: String, lower: String): KeywordTriggerAction.OpenAppOrDeepAction {
        if (lower.contains("story") || lower.contains("status")) {
            return KeywordTriggerAction.OpenAppOrDeepAction(appName = "whatsapp", subAction = "STORY")
        }
        if (lower.contains("msg") || lower.contains("message") || lower.contains("bhej") || lower.contains("send") || lower.contains("bol")) {
            val stripped = cleaned
                .replace(Regex("(?i)(ek kaam kr|tu|bhai|whatsapp|whats app|khol k|khol ke|khol|open|pr|par|pe|mein|on)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

            // Try to split recipient and message body (e.g., "Rahul ko msg kar ki main aa raha hu" or "to Mom saying I reached")
            val sayingMatch = Regex("(?i)^(?:send\\s+message\\s+to|message\\s+to|msg\\s+to|to)?\\s*([a-zA-Z0-9+\\s]{2,25}?)\\s+(?:saying|that|ki|bol ki|likh ki|msg kr|message kar|msg kar|bhej)\\s+(.+)$")
                .find(stripped)
            if (sayingMatch != null) {
                val recipient = sayingMatch.groupValues[1]
                    .replace(Regex("(?i)\\b(ko|to|for|msg|message|send)\\b"), " ")
                    .trim()
                val body = sayingMatch.groupValues[2].trim()
                return KeywordTriggerAction.OpenAppOrDeepAction(
                    appName = "whatsapp",
                    subAction = "MESSAGE",
                    queryOrTarget = recipient.ifBlank { body },
                    messageText = body
                )
            }

            val koMatch = Regex("(?i)^([a-zA-Z0-9+]{2,20})\\s+ko\\s+(.+)$").find(stripped)
            if (koMatch != null) {
                val recipient = koMatch.groupValues[1].trim()
                val body = koMatch.groupValues[2]
                    .replace(Regex("(?i)^(msg|message|bhej|bhejo|send|karo|kr|de|ki)\\s*"), "")
                    .trim()
                return KeywordTriggerAction.OpenAppOrDeepAction(
                    appName = "whatsapp",
                    subAction = "MESSAGE",
                    queryOrTarget = recipient,
                    messageText = body
                )
            }

            val payload = stripped
                .replace(Regex("(?i)\\b(msg|message|bhej|bhejo|send|karo|kr|de)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return KeywordTriggerAction.OpenAppOrDeepAction(
                appName = "whatsapp",
                subAction = "MESSAGE",
                queryOrTarget = payload,
                messageText = payload
            )
        }
        if (lower.contains("search") || lower.contains("dhoond")) {
            val q = cleaned
                .replace(Regex("(?i)(whatsapp|whats app|khol|open|search|karo|kr|de|par|pr)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return KeywordTriggerAction.OpenAppOrDeepAction(
                appName = "whatsapp",
                subAction = "SEARCH",
                queryOrTarget = q
            )
        }
        return KeywordTriggerAction.OpenAppOrDeepAction(appName = "whatsapp", subAction = "OPEN")
    }

    private fun parseFacebookCommand(cleaned: String, lower: String): KeywordTriggerAction.OpenAppOrDeepAction {
        if (lower.contains("story") || lower.contains("status")) {
            return KeywordTriggerAction.OpenAppOrDeepAction(appName = "facebook", subAction = "STORY")
        }
        if (lower.contains("msg") || lower.contains("message")) {
            return KeywordTriggerAction.OpenAppOrDeepAction(appName = "facebook", subAction = "MESSAGE")
        }
        if (lower.contains("search")) {
            val q = cleaned
                .replace(Regex("(?i)(facebook|fb|khol|open|search|karo|kr|de|par|pr)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return KeywordTriggerAction.OpenAppOrDeepAction(
                appName = "facebook",
                subAction = "SEARCH",
                queryOrTarget = q
            )
        }
        return KeywordTriggerAction.OpenAppOrDeepAction(appName = "facebook", subAction = "OPEN")
    }

    private fun parseGenericAppOpenOrSettings(cleaned: String, lower: String): KeywordTriggerAction.OpenAppOrDeepAction? {
        if (lower.startsWith("open ") || lower.startsWith("launch ")) {
            val rest = cleaned.replaceFirst(Regex("(?i)^(open|launch)\\s+"), "").trim()
            if (rest.isNotBlank() && !rest.equals("vault", ignoreCase = true)) {
                return KeywordTriggerAction.OpenAppOrDeepAction(appName = rest, subAction = "OPEN")
            }
        }
        if (lower.contains(" khol") || lower.endsWith(" chala") || lower.endsWith(" chalao")) {
            val targetApp = cleaned
                .replace(Regex("(?i)(ek kaam kr|tu|bhai|ذرا|zara|app|khol de|khol do|kholo|khol|chala de|chalao|chala|karo|kr)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (targetApp.isNotBlank()) {
                return KeywordTriggerAction.OpenAppOrDeepAction(appName = targetApp, subAction = "OPEN")
            }
        }
        val settingsKeywords = listOf("wifi", "wi-fi", "bluetooth", "hotspot", "location", "brightness", "display settings", "sound settings")
        if (settingsKeywords.any { lower.contains(it) }) {
            return KeywordTriggerAction.OpenAppOrDeepAction(appName = "settings", subAction = "OPEN", queryOrTarget = lower)
        }
        return null
    }
}
