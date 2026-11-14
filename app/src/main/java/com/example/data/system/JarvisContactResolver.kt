package com.example.data.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

data class ResolvedContact(
    val displayName: String,
    val phoneNumber: String,
    val normalizedDigits: String,
    val matchConfidence: Float
)

/**
 * Queries Android [ContactsContract.CommonDataKinds.Phone] to resolve spoken contact names
 * (including Hindi/English family nicknames like "Papa"/"Dad", "Mummy"/"Mom", "Bhai")
 * into dialable phone numbers and WhatsApp E.164 numbers.
 */
class JarvisContactResolver(private val context: Context) {

    private val nicknameAliases = mapOf(
        "dad" to listOf("dad", "papa", "pitaji", "father", "abba", "baba"),
        "papa" to listOf("papa", "dad", "father", "pitaji"),
        "mom" to listOf("mom", "mummy", "maa", "mother", "ammi", "mata"),
        "mummy" to listOf("mummy", "mom", "maa", "mother"),
        "bhai" to listOf("bhai", "bhaiya", "bro", "brother"),
        "bro" to listOf("bro", "bhai", "bhaiya", "brother"),
        "sis" to listOf("sis", "didi", "sister", "behen"),
        "didi" to listOf("didi", "sis", "sister", "behen"),
        "sonu" to listOf("sonu", "shonu", "sonoo", "soonu", "sonu bhaiya", "sonu bhai", "sonu ji", "sone"),
        "shonu" to listOf("sonu", "shonu", "sonoo", "sonu bhaiya", "sonu bhai"),
        "sonoo" to listOf("sonu", "sonoo", "shonu", "sonu bhaiya"),
        "jassi" to listOf("jassi", "jassy", "jasi", "jaspreet", "jaspal", "jaswinder", "jassi bhai", "jassi paji"),
        "jassy" to listOf("jassi", "jassy", "jasi", "jaspreet")
    )

    fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Resolves a spoken name or phone string into a [ResolvedContact].
     * If the query already contains 7+ digits, returns it directly as a phone number.
     */
    fun resolveContact(queryNameOrNumber: String): ResolvedContact? {
        val rawTrimmed = queryNameOrNumber.trim()
        if (rawTrimmed.isEmpty()) return null

        val directDigits = rawTrimmed.filter { it.isDigit() || it == '+' }
        if (directDigits.count { it.isDigit() } >= 7) {
            return ResolvedContact(
                displayName = rawTrimmed,
                phoneNumber = directDigits,
                normalizedDigits = directDigits.filter { it.isDigit() },
                matchConfidence = 1.0f
            )
        }

        if (!hasContactsPermission()) return null

        val cleaned = com.example.data.voice.KeywordTriggerRouter.extractCleanContactName(rawTrimmed)
            .ifBlank { rawTrimmed }
        val queryLower = cleaned.lowercase()
        val honorificStripped = queryLower
            .replace(Regex("\\b(bhaiya|bhaia|bhai|ji|sir|didi|bhabhi|bro|jaan|paji|paaji)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val candidateTerms = buildList {
            add(queryLower)
            if (honorificStripped.isNotBlank() && honorificStripped != queryLower) {
                add(honorificStripped)
            }
            nicknameAliases[queryLower]?.let { addAll(it) }
            nicknameAliases[honorificStripped]?.let { addAll(it) }
            // Also check first token aliases (e.g. "sonu bhaiya" -> first token "sonu")
            val firstTok = honorificStripped.split(" ").firstOrNull().orEmpty()
            if (firstTok.isNotBlank()) {
                add(firstTok)
                nicknameAliases[firstTok]?.let { addAll(it) }
            }
        }.distinct()

        val contacts = loadAllPhoneContacts()
        if (contacts.isEmpty()) return null

        var bestContact: ResolvedContact? = null
        var bestScore = 0f

        for ((name, number) in contacts) {
            val nameLower = name.lowercase().trim()
            val score = computeMatchScore(nameLower, candidateTerms)
            if (score > bestScore) {
                bestScore = score
                val digitsOnly = number.filter { it.isDigit() }.let { d ->
                    if (d.length == 10) "91$d" else d
                }
                bestContact = ResolvedContact(
                    displayName = name,
                    phoneNumber = number,
                    normalizedDigits = digitsOnly,
                    matchConfidence = score
                )
            }
        }

        return if (bestScore >= 0.45f) bestContact else null
    }

    private fun computeMatchScore(contactNameLower: String, candidateTerms: List<String>): Float {
        var maxScore = 0f
        val nameTokens = contactNameLower.split(Regex("\\s+")).filter { it.isNotBlank() }
        val contactPhonetic = computePhoneticSkeleton(contactNameLower)
        val nameTokenPhonetics = nameTokens.map { computePhoneticSkeleton(it) }

        for (term in candidateTerms) {
            val termTokens = term.split(Regex("\\s+")).filter { it.isNotBlank() }
            val termPhonetic = computePhoneticSkeleton(term)

            val exactOrSubstringScore = when {
                contactNameLower == term -> 1.0f
                nameTokens.any { it == term } -> 0.97f
                termTokens.isNotEmpty() && termTokens.all { tt -> nameTokens.any { nt -> nt == tt } } -> 0.95f
                contactPhonetic.isNotBlank() && contactPhonetic == termPhonetic -> 0.93f
                termPhonetic.length >= 3 && nameTokenPhonetics.any { it == termPhonetic } -> 0.91f
                contactNameLower.startsWith(term) -> 0.90f
                termTokens.firstOrNull()?.let { firstTok ->
                    firstTok.length >= 3 && nameTokens.firstOrNull() == firstTok
                } == true -> 0.88f
                nameTokens.any { it.startsWith(term) } -> 0.84f
                term.length >= 3 && nameTokens.any { term.startsWith(it) && it.length >= 3 } -> 0.80f
                contactNameLower.contains(term) -> 0.74f
                term.length >= 3 && nameTokens.any { levenshteinDistance(it, term) <= 1 } -> 0.72f
                term.length >= 4 && nameTokens.any { levenshteinDistance(it, term) <= 2 } -> 0.60f
                else -> 0f
            }

            // Compute Jaro-Winkler fuzzy score across full contact name and individual tokens
            val fullJw = com.example.data.voice.KeywordTriggerRouter.jaroWinklerSimilarity(contactNameLower, term)
            val tokenJw = nameTokens.maxOfOrNull { nt ->
                com.example.data.voice.KeywordTriggerRouter.jaroWinklerSimilarity(nt, term)
            } ?: 0f
            val bestJw = maxOf(fullJw, tokenJw)
            val fuzzyScore = if (bestJw >= 0.82f) bestJw * 0.90f else 0f

            val score = maxOf(exactOrSubstringScore, fuzzyScore)
            if (score > maxScore) maxScore = score
        }
        return maxScore
    }

    /**
     * Normalizes Hindi/English transliterated names into a phonetic skeleton so variations like
     * "Sonu", "Shonu", "Sonoo", "Soonu" all map to "sunu" and "Jassi", "Jassy", "Jasi" map to "jasi".
     */
    private fun computePhoneticSkeleton(input: String): String {
        var s = input.lowercase().trim()
        s = s.replace("sh", "s")
            .replace("bh", "b")
            .replace("ph", "f")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("ch", "c")
            .replace("oo", "u")
            .replace("ee", "i")
            .replace("aa", "a")
            .replace("y", "i")
            .replace("z", "j")
            .replace("v", "w")
        val sb = StringBuilder()
        var prevChar = '\u0000'
        for (c in s) {
            if (c.isLetterOrDigit() && c != prevChar) {
                sb.append(c)
                prevChar = c
            }
        }
        return sb.toString()
    }

    private fun loadAllPhoneContacts(): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val number = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    if (name.isNotBlank() && number.isNotBlank()) {
                        list.add(name to number)
                    }
                }
            }
        }
        return list
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }
}
