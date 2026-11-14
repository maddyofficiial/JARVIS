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
    data class DirectCall(val targetNameOrNumber: String) : KeywordTriggerAction
    data class InAppChatOrSend(
        val contactName: String = "",
        val messageText: String = ""
    ) : KeywordTriggerAction
    data object InstantWakeUp : KeywordTriggerAction
    data object RunSystemDiagnosticReport : KeywordTriggerAction
    data class StartCountdownTimer(val seconds: Int, val label: String = "J.A.R.V.I.S. Timer") : KeywordTriggerAction
    data class StartFocusPomodoro(val minutes: Int = 25) : KeywordTriggerAction
    data class SmartClipboardAction(val mode: String = "READ") : KeywordTriggerAction // "READ", "SAVE_TO_VAULT", "SUMMARIZE"
    data class AdjustBrightness(val percent: Int) : KeywordTriggerAction
    data object TriggerSosEmergency : KeywordTriggerAction
    data class DirectWhatsAppNumber(val phoneDigits: String, val messageText: String = "") : KeywordTriggerAction
    data class QueryBatteryOrPowerSaving(val enablePowerSaver: Boolean = false) : KeywordTriggerAction
    data class OptimizePowerAndCloseDrainApps(val targetAppName: String = "") : KeywordTriggerAction
    data class RunProtocol(val protocolName: String) : KeywordTriggerAction
    data class TriggerSkill(val command: String) : KeywordTriggerAction
}

/**
 * Deterministic keyword-trigger router for English, Hindi, and Hinglish voice and text input.
 * Immediately detects phrases for app launching & deep actions (WhatsApp, Instagram, Facebook,
 * YouTube, Spotify, Settings, any app), screenshots, phone wake/unlock, voice confirmations,
 * owner voice enrollment, notes, Vault search, power optimization, and Stop/Mute interrupts both online and offline.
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
        val rawLower = rawPhrase.trim().lowercase()
        val cleaned = rawPhrase
            .trim()
            .replace(Regex("(?i)^(hey|hi|ok|oye|hello|sun|suno|bhai|listen)?\\s*(jarvis|जार्विस)[,:\\s-]*"), "")
            .trim()
        val lower = cleaned.lowercase()

        // 0. Instant "Jarvis" Wake Activation ("Jarvis", "Hey Jarvis", "Jarvis chalu ho ja", "Jarvis online")
        if (cleaned.isEmpty() && (rawLower.contains("jarvis") || rawLower.contains("जार्विस"))) {
            return KeywordTriggerAction.InstantWakeUp
        }
        if (lower == "jarvis" ||
            lower == "chalu ho ja" ||
            lower == "system chalu kr" ||
            lower == "system on" ||
            lower == "online ho ja" ||
            lower == "activate system" ||
            lower == "are you there" ||
            lower == "sun raha hai"
        ) {
            return KeywordTriggerAction.InstantWakeUp
        }
        if (cleaned.isEmpty()) return null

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

        // 2a. Proactive Power Optimization & High-Drain Background App Killer
        if (lower.contains("optimize battery") ||
            lower.contains("optimize power") ||
            lower.contains("power optimization") ||
            lower.contains("close background app") ||
            lower.contains("kill background app") ||
            lower.contains("close high drain") ||
            lower.contains("high drain app") ||
            lower.contains("background apps band") ||
            lower.contains("background app band") ||
            lower.contains("extend session") ||
            lower.contains("extend battery") ||
            lower.contains("clean background")
        ) {
            return KeywordTriggerAction.OptimizePowerAndCloseDrainApps()
        }

        // 2b. Battery Health, Power Status & Power-Saving Mode AI Intent
        if (lower.contains("power saving") ||
            lower.contains("power saver") ||
            lower.contains("battery saver") ||
            lower.contains("save battery") ||
            lower.contains("save power") ||
            lower.contains("low battery mode") ||
            lower.contains("battery bacha") ||
            lower.contains("power save")
        ) {
            return KeywordTriggerAction.QueryBatteryOrPowerSaving(enablePowerSaver = true)
        }
        if (lower.contains("battery status") ||
            lower.contains("battery health") ||
            lower.contains("power status") ||
            lower.contains("battery report") ||
            lower.contains("battery usage") ||
            lower.contains("power usage") ||
            lower.contains("battery kitni") ||
            lower.contains("charge kitna") ||
            lower.contains("how much battery") ||
            lower.contains("check battery") ||
            lower == "battery" ||
            lower == "power"
        ) {
            return KeywordTriggerAction.QueryBatteryOrPowerSaving(enablePowerSaver = false)
        }

        // 2b. Advanced System Diagnostics, Thermal, RAM, Storage, Network Speed, Timer, Pomodoro, Clipboard, Brightness, SOS
        if (lower.contains("system report") ||
            lower.contains("diagnostic") ||
            lower.contains("battery temp") ||
            lower.contains("phone garam") ||
            lower.contains("thermal") ||
            lower.contains("ram status") ||
            lower.contains("ram check") ||
            lower.contains("storage check") ||
            lower.contains("kitni memory") ||
            lower.contains("network speed") ||
            lower.contains("internet speed") ||
            lower.contains("wifi speed")
        ) {
            return KeywordTriggerAction.RunSystemDiagnosticReport
        }

        if (lower.contains("timer")) {
            val minsMatch = Regex("(\\d+)\\s*(?:min|minute|minutes|mint)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val secsMatch = Regex("(\\d+)\\s*(?:sec|second|seconds)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val anyNum = Regex("(\\d+)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val totalSeconds = when {
                minsMatch != null -> minsMatch * 60 + (secsMatch ?: 0)
                secsMatch != null -> secsMatch
                anyNum != null -> anyNum * 60
                else -> 300
            }
            return KeywordTriggerAction.StartCountdownTimer(seconds = totalSeconds)
        }

        if (lower.contains("pomodoro") || lower.contains("focus mode") || lower.contains("deep work")) {
            val mins = Regex("(\\d+)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 25
            return KeywordTriggerAction.StartFocusPomodoro(minutes = mins.coerceIn(5, 120))
        }

        if (lower.contains("clipboard")) {
            val mode = when {
                lower.contains("save") || lower.contains("vault") -> "SAVE_TO_VAULT"
                lower.contains("summar") || lower.contains("explain") || lower.contains("translate") -> "SUMMARIZE"
                else -> "READ"
            }
            return KeywordTriggerAction.SmartClipboardAction(mode)
        }

        if (lower.contains("brightness") || lower.contains("chamk") || lower.contains("roshni")) {
            val num = Regex("(\\d{1,3})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val pct = when {
                num != null -> num.coerceIn(5, 100)
                lower.contains("full") || lower.contains("max") || lower.contains("badha") || lower.contains("tez") -> 100
                lower.contains("low") || lower.contains("dim") || lower.contains("kam") -> 20
                else -> 65
            }
            return KeywordTriggerAction.AdjustBrightness(pct)
        }

        if (lower == "sos" || lower.contains("sos protocol") || lower.contains("emergency help") || lower.contains("bachao")) {
            return KeywordTriggerAction.TriggerSosEmergency
        }

        // Direct WhatsApp to unsaved 10+ digit number
        val tenDigitMatch = Regex("(\\+?\\d[\\d\\s-]{9,13}\\d)").find(cleaned)?.groupValues?.getOrNull(1)
        if (tenDigitMatch != null && (lower.contains("whatsapp") || lower.contains("msg") || lower.contains("chat"))) {
            val digits = tenDigitMatch.filter { it.isDigit() }
            if (digits.length >= 10) {
                return KeywordTriggerAction.DirectWhatsAppNumber(phoneDigits = digits)
            }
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

        // 5. Owner Voice Biometrics, 30s Voice Calibration & Always-On Wake controls
        if (lower.contains("enroll my voice") ||
            lower.contains("voice calibration") ||
            lower.contains("calibrate my voice") ||
            lower.contains("calibrate voice") ||
            lower.contains("30 second voice") ||
            lower.contains("meri aawaz") ||
            lower.contains("meri awaaz") ||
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
        if ((lower.contains("lock screen") || lower.contains("phone lock") || lower.contains("lock phone") || lower.contains("screen lock") || lower == "lock kr" || lower == "lock karo") && !lower.contains("unlock")) {
            return KeywordTriggerAction.SystemNavigation("LOCK_SCREEN")
        }
        if (lower.contains("scroll") || lower.contains("swipe") || lower == "niche kr" || lower == "neeche kr" || lower == "upar kr") {
            val nav = when {
                lower.contains("auto") || lower.contains("cruise") -> "CRUISE_SCROLL"
                lower.contains("up") || lower.contains("upar") -> "SCROLL_UP"
                lower.contains("left") -> "SCROLL_LEFT"
                lower.contains("right") -> "SCROLL_RIGHT"
                else -> "SCROLL_DOWN"
            }
            return KeywordTriggerAction.SystemNavigation(nav)
        }

        // 11. Volume & Ringer Mode ("volume 80", "full volume", "phone silent kr", "silent kr", "mute", "vibrate mode")
        if (lower.contains("silent") || lower == "mute" || lower.contains("mute kr") || lower.contains("mute karo") || lower.contains("vibrate mode") || lower.contains("vibrate kr") || lower.contains("normal mode") || lower.contains("ring mode")) {
            return KeywordTriggerAction.SetVolumeOrRinger(ringerMode = lower)
        }
        if (lower.contains("volume") || lower.contains("aawaz")) {
            val num = Regex("(\\d{1,3})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val targetVol = when {
                num != null -> num.coerceIn(0, 100)
                lower.contains("full") || lower.contains("max") || lower.contains("badha") || lower.contains("tez") -> 100
                lower.contains("low") || lower.contains("kam") -> 25
                lower.contains("mute") || lower.contains("band") || lower.contains("zero") -> 0
                else -> 75
            }
            return KeywordTriggerAction.SetVolumeOrRinger(volumePercent = targetVol)
        }

        // 11b. In-App Chat Opening & Message Sending ("Sonu Bhaiya ki chat khol", "isko msg bhej ki...", "msg bhej...")
        if (lower.contains("chat khol") ||
            lower.contains("chat open") ||
            lower.contains("chat lagao") ||
            lower.contains("chat nikal") ||
            (lower.contains("open ") && lower.contains(" chat"))
        ) {
            val contact = extractCleanContactName(cleaned)
            if (contact.isNotBlank()) {
                return KeywordTriggerAction.InAppChatOrSend(contactName = contact, messageText = "")
            }
        }
        if (lower.startsWith("isko msg") ||
            lower.startsWith("isko message") ||
            lower.startsWith("msg bhej") ||
            lower.startsWith("message bhej") ||
            lower.startsWith("send message") ||
            lower.startsWith("send msg") ||
            lower.startsWith("type ") ||
            lower.contains("ye msg bhej") ||
            lower.contains("yeh msg bhej")
        ) {
            val msgBody = cleaned
                .replaceFirst(
                    Regex("(?i)^(ek kaam kr|bhai|tu|isko|usko|ye|yeh)?\\s*(msg|message|type)?\\s*(bhej de|bhejo|bhej|send kr|send karo|send|karo|kr|de)?\\s*(isko|usko)?\\s*(ki|saying|that)?\\s*[:,-]?\\s*"),
                    ""
                )
                .trim()
            if (msgBody.isNotBlank()) {
                return KeywordTriggerAction.InAppChatOrSend(contactName = "", messageText = msgBody)
            }
        }

        // 11c. Direct Call ("call Jassi", "Calling the Jassi", "Sonu ko call kr", "phone mila", "call mila", "call laga", "baat kara")
        if (lower.startsWith("call ") ||
            lower.startsWith("calling ") ||
            lower.contains(" ko call") ||
            lower.contains("call mila") ||
            lower.contains("call laga") ||
            lower.contains("phone mila") ||
            lower.contains("phone laga") ||
            lower.contains("number mila") ||
            lower.contains("se baat kara") ||
            lower.startsWith("dial ")
        ) {
            val target = extractCleanContactName(cleaned)
            if (target.isNotBlank()) {
                return KeywordTriggerAction.DirectCall(targetNameOrNumber = target)
            }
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
        if (lower.contains("chat khol") || lower.contains("chat open") || (lower.contains("open ") && lower.contains(" chat"))) {
            val contact = extractCleanContactName(cleaned)
            return KeywordTriggerAction.OpenAppOrDeepAction(
                appName = "whatsapp",
                subAction = if (contact.isNotBlank()) "SEARCH" else "OPEN",
                queryOrTarget = contact
            )
        }
        if (lower.contains("msg") || lower.contains("message") || lower.contains("bhej") || lower.contains("send") || lower.contains("bol")) {
            val stripped = cleaned
                .replace(Regex("(?i)\\b(ek|kaam|kr|kar|karo|tu|whatsapp|whats|app|khol|open|pr|par|pe|mein|on)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

            // Try to split recipient and message body (e.g., "Rahul ko msg kar ki main aa raha hu" or "to Mom saying I reached")
            val sayingMatch = Regex("(?i)^(?:send\\s+message\\s+to|message\\s+to|msg\\s+to|to)?\\s*([a-zA-Z0-9+\\s]{2,25}?)\\s+(?:saying|that|ki|bol ki|likh ki|msg kr|message kar|msg kar|bhej)\\s+(.+)$")
                .find(stripped)
            if (sayingMatch != null) {
                val recipient = extractCleanContactName(sayingMatch.groupValues[1])
                val body = sayingMatch.groupValues[2].trim()
                return KeywordTriggerAction.OpenAppOrDeepAction(
                    appName = "whatsapp",
                    subAction = "MESSAGE",
                    queryOrTarget = recipient.ifBlank { body },
                    messageText = body
                )
            }

            val koMatch = Regex("(?i)^([a-zA-Z0-9+\\s]{2,25}?)\\s+\\bko\\b\\s+(.+)$").find(stripped)
            if (koMatch != null) {
                val recipient = extractCleanContactName(koMatch.groupValues[1])
                val body = koMatch.groupValues[2]
                    .replace(Regex("(?i)^\\b(msg|message|bhej|bhejo|send|karo|kr|de|ki)\\b\\s*"), "")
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
                queryOrTarget = extractCleanContactName(payload).ifBlank { payload },
                messageText = payload
            )
        }
        if (lower.contains("search") || lower.contains("dhoond")) {
            val q = extractCleanContactName(cleaned)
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
            val q = extractCleanContactName(cleaned)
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
                .replace(Regex("(?i)\\b(ek|kaam|kr|kar|karo|tu|bhai|zara|app|khol|de|do|kholo|chala|chalao)\\b"), " ")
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

    /**
     * Canonical phonetic dictionary for frequent Hindi/English contact names so ASR variations
     * (like "shonu", "sonoo", "sonu iya", "sone" -> "Sonu", or "jassy", "jasi" -> "Jassi")
     * are normalized with fuzzy string matching before contact lookup or in-app search.
     */
    private val canonicalContactTokenMap = mapOf(
        "sonu" to "Sonu",
        "shonu" to "Sonu",
        "sonoo" to "Sonu",
        "soonu" to "Sonu",
        "sone" to "Sonu",
        "sona" to "Sonu",
        "monu" to "Monu",
        "mohnu" to "Monu",
        "jassi" to "Jassi",
        "jassy" to "Jassi",
        "jasi" to "Jassi",
        "jassie" to "Jassi",
        "bhaiya" to "Bhaiya",
        "bhaia" to "Bhaiya",
        "bhayia" to "Bhaiya",
        "bhaiyaa" to "Bhaiya",
        "iya" to "Bhaiya", // Repairs prior substring corruption ("sonu iya" -> "Sonu Bhaiya")
        "rohit" to "Rohit",
        "rahul" to "Rahul",
        "aman" to "Aman",
        "ankit" to "Ankit",
        "papa" to "Papa",
        "mummy" to "Mummy"
    )

    /**
     * Extracts ONLY the clean contact name (e.g., "Sonu Bhaiya", "Sonu", "Jassi", "Rahul") from a spoken
     * English/Hindi/Hinglish phrase like "ek kaam kr sonu bhaiya ki chat khol" or "calling the jassi".
     * Uses strict `\b` word boundaries so "bhaiya" is NEVER corrupted into "iya" by matching "bhai",
     * strips punctuation and filler tokens completely, and performs fuzzy token normalization so
     * variations of "Sonu" or "Jassi" are accurately resolved.
     */
    fun extractCleanContactName(rawPhrase: String): String {
        val withoutPunct = rawPhrase
            .replace(Regex("[.,!?;:\"'()\\[\\]\\-_]"), " ")
            .trim()
        val withoutLeadingGreeting = withoutPunct
            .replace(Regex("(?i)^\\b(hey|hi|hello|ok|oye|sun|suno|jarvis|jarves|jarviz|javis|bhai|yaar|bro|sir)\\b\\s+"), "")
            .trim()
        val stripped = withoutLeadingGreeting
            .replace(
                Regex(
                    "(?i)\\b(ek|kaam|kar|karo|kr|karde|karna|krna|tu|tum|aap|zara|please|plz|yaar|" +
                        "bnde|bande|banda|ki|ka|ke|ko|se|me|mein|par|pe|pr|on|in|with|of|for|the|a|an|to|" +
                        "chat|chats|khol|kholo|kholna|kholde|open|search|dhoond|dhoondo|nikal|nikalo|" +
                        "whatsapp|whats|app|insta|instagram|facebook|fb|call|calling|phone|dial|" +
                        "mila|milao|milana|laga|lagao|lagana|number|mobile|baat|kara|karao|msg|message|bhej|bhejo|send|" +
                        "aur|and|de|do|hai|h|wali|wala)\\b"
                ),
                " "
            )
            .replace(Regex("(?i)^\\bbhai\\b\\s+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (stripped.isBlank()) return ""

        // Fuzzy normalize each token against known contact tokens (e.g. "shonu" / "sonoo" -> "Sonu", "iya" -> "Bhaiya")
        val normalizedTokens = stripped.split(" ").mapNotNull { rawToken ->
            val lowerTok = rawToken.lowercase().trim()
            if (lowerTok.isBlank()) return@mapNotNull null
            canonicalContactTokenMap[lowerTok]?.let { return@mapNotNull it }

            // Check Jaro-Winkler / edit distance against canonical names like "sonu", "jassi", "bhaiya"
            var bestCanonical: String? = null
            var bestSim = 0f
            for ((variantKey, canonicalVal) in canonicalContactTokenMap) {
                if (variantKey.length >= 4 && lowerTok.length >= 3) {
                    val sim = jaroWinklerSimilarity(lowerTok, variantKey)
                    if (sim >= 0.88f && sim > bestSim) {
                        bestSim = sim
                        bestCanonical = canonicalVal
                    }
                }
            }
            bestCanonical ?: rawToken
        }

        return normalizedTokens.joinToString(" ").trim()
    }

    /**
     * Jaro-Winkler string similarity (0.0 to 1.0) for fuzzy contact name matching in natural language intents.
     */
    fun jaroWinklerSimilarity(s1: String, s2: String): Float {
        val a = s1.lowercase().trim()
        val b = s2.lowercase().trim()
        if (a == b) return 1.0f
        if (a.isEmpty() || b.isEmpty()) return 0.0f

        val matchDistance = (maxOf(a.length, b.length) / 2) - 1
        val aMatches = BooleanArray(a.length)
        val bMatches = BooleanArray(b.length)
        var matches = 0
        var transpositions = 0

        for (i in a.indices) {
            val start = maxOf(0, i - matchDistance)
            val end = minOf(i + matchDistance + 1, b.length)
            for (j in start until end) {
                if (bMatches[j]) continue
                if (a[i] != b[j]) continue
                aMatches[i] = true
                bMatches[j] = true
                matches++
                break
            }
        }
        if (matches == 0) return 0.0f

        var k = 0
        for (i in a.indices) {
            if (!aMatches[i]) continue
            while (!bMatches[k]) k++
            if (a[i] != b[k]) transpositions++
            k++
        }

        val m = matches.toFloat()
        val jaro = ((m / a.length) + (m / b.length) + ((m - transpositions / 2f) / m)) / 3f
        var prefix = 0
        val maxPrefix = minOf(4, minOf(a.length, b.length))
        for (i in 0 until maxPrefix) {
            if (a[i] == b[i]) prefix++ else break
        }
        return (jaro + prefix * 0.1f * (1f - jaro)).coerceIn(0f, 1f)
    }
}
