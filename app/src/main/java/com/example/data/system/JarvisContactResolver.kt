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
        "didi" to listOf("didi", "sis", "sister", "behen")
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
        val cleaned = queryNameOrNumber.trim()
        if (cleaned.isEmpty()) return null

        val directDigits = cleaned.filter { it.isDigit() || it == '+' }
        if (directDigits.count { it.isDigit() } >= 7) {
            return ResolvedContact(
                displayName = cleaned,
                phoneNumber = directDigits,
                normalizedDigits = directDigits.filter { it.isDigit() },
                matchConfidence = 1.0f
            )
        }

        if (!hasContactsPermission()) return null

        val queryLower = cleaned.lowercase()
        val candidateTerms = (nicknameAliases[queryLower] ?: listOf(queryLower)).distinct()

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

        for (term in candidateTerms) {
            val score = when {
                contactNameLower == term -> 1.0f
                nameTokens.any { it == term } -> 0.95f
                contactNameLower.startsWith(term) -> 0.88f
                nameTokens.any { it.startsWith(term) } -> 0.82f
                contactNameLower.contains(term) -> 0.72f
                term.length >= 3 && nameTokens.any { levenshteinDistance(it, term) <= 1 } -> 0.65f
                else -> 0f
            }
            if (score > maxScore) maxScore = score
        }
        return maxScore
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
