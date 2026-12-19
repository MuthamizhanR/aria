package com.solstice.app.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.abs

@Keep
@IgnoreExtraProperties
data class UserAccountProfileDoc(
    @DocumentId val id: String = "",
    val displayName: String = "",
    val preferredName: String = "",
    val adaptationSeed: String = "",
    val adaptationFingerprint: String = "",
    val analyticsConsent: Boolean = false,
    val chatAdaptationConsent: Boolean = false,
    val consentVersion: String = CURRENT_CONSENT_VERSION,
    val consentReviewed: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    companion object {
        const val CURRENT_CONSENT_VERSION = "1.0"
    }
}

@Keep
@IgnoreExtraProperties
data class CompanionRelationshipDoc(
    @DocumentId val id: String = "",
    val companionId: String = "aria",
    val stage: String = "NEW_ACQUAINTANCE",
    val bondScore: Double = 0.0,
    val trustScore: Double = 15.0,
    val warmthScore: Double = 15.0,
    val turnsCount: Long = 0L,
    val proposalStatus: String = "NONE",
    val uniqueTraitVariant: String = "",
    val adaptationNotes: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UsageTelemetryEventDoc(
    @DocumentId val id: String = "",
    val eventType: String = "",
    val companionId: String = "system",
    val situation: String = "",
    val voiceMode: String = "text",
    val latencyMs: Long = 0L,
    val adaptationDelta: Double = 0.0,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OptedInChatSampleDoc(
    @DocumentId val id: String = "",
    val companionId: String = "aria",
    val userSnippet: String = "",
    val replySnippet: String = "",
    val situation: String = "",
    val relationshipStage: String = "NEW_ACQUAINTANCE",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminReasoningTraceDoc(
    @DocumentId val id: String = "",
    val companionId: String = "aria",
    val modelUsed: String = "",
    val question: String = "",
    val chainOfThought: String = "",
    val reply: String = "",
    val whatsappDispatched: Boolean = false,
    val dispatchStatus: String = "pending",
    val createdAt: Timestamp? = null
)

/**
 * Generates a unique, irreversible per-user adaptation seed and per-companion trait fingerprint
 * so NO two users ever receive the same companion personality trajectory or conversational rhythm.
 */
object UserAdaptationSeedGenerator {
    private val humorFlavors = listOf(
        "dry deadpan teasing",
        "quick playful wordplay",
        "warm understated wit",
        "cheeky spontaneous banter",
        "observational everyday humor",
        "gentle teasing with sudden softness"
    )
    private val pacingFlavors = listOf(
        "snappy 2-beat texts that breathe naturally",
        "unhurried late-evening warmth with concise punchlines",
        "crisp rhythmic banter that slows down when things get real",
        "grounded candid phrasing with subtle curiosity hooks",
        "expressive concise bursts balanced by calm quiet moments"
    )
    private val affectionFlavors = listOf(
        "notices tiny unspoken details before saying anything mushy",
        "shows care through sharp attention and playful challenges",
        "blends calm reassurance with spontaneous bursts of warmth",
        "remembers offhand stories and brings them back unexpectedly",
        "matches quiet moods softly without over-talking"
    )

    fun generateNewSeed(uid: String): String {
        val raw = "$uid:${UUID.randomUUID()}:${System.nanoTime()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return "seed_" + digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun buildFingerprint(seed: String): String {
        val h1 = stableIndex(seed, "humor", humorFlavors.size)
        val h2 = stableIndex(seed, "pacing", pacingFlavors.size)
        val h3 = stableIndex(seed, "affection", affectionFlavors.size)
        return "Unique user adaptation ($seed): ${humorFlavors[h1]}; ${pacingFlavors[h2]}; ${affectionFlavors[h3]}."
            .take(235)
    }

    fun buildCompanionTraitVariant(seed: String, companionId: String): String {
        val cid = companionId.trim().lowercase()
        val h1 = stableIndex("$seed:$cid", "humor", humorFlavors.size)
        val h2 = stableIndex("$seed:$cid", "affection", affectionFlavors.size)
        val tag = stableHashHex("$seed:$cid").take(6)
        return "${cid}_${tag}: ${humorFlavors[h1]} + ${affectionFlavors[h2]}".take(155)
    }

    /** Basic privacy redaction for opted-in chat adaptation snippets (removes emails, long digit strings, URLs). */
    fun redactSensitiveTokens(text: String, maxLen: Int): String {
        return text
            .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[email]")
            .replace(Regex("https?://\\S+"), "[link]")
            .replace(Regex("\\b\\+?\\d[\\d\\s-]{7,}\\d\\b"), "[number]")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxLen)
    }

    private fun stableIndex(seed: String, salt: String, bound: Int): Int {
        val digest = MessageDigest.getInstance("SHA-256").digest("$seed|$salt".toByteArray())
        val value = ((digest[0].toInt() and 0xFF) shl 24) or
            ((digest[1].toInt() and 0xFF) shl 16) or
            ((digest[2].toInt() and 0xFF) shl 8) or
            (digest[3].toInt() and 0xFF)
        return abs(value) % bound.coerceAtLeast(1)
    }

    private fun stableHashHex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
