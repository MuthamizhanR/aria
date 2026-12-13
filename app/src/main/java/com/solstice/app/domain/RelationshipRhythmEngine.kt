package com.solstice.app.domain

import com.solstice.app.data.db.CompanionMessageEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Relationship & Conversation Cadence Analyzer adapted from the exploratory data analysis
 * patterns in Abrar2652/Romantic-Relationship-Love-Data-Analysis-using-Python:
 * - Message volume & share (who texts more)
 * - Conversation initiation balance (who texts first after a 2+ hour quiet gap)
 * - Average response latency
 * - 24-hour free-time activity histogram & peak chat window
 * - Affection/warmth lexicon score & recurring personal topics
 */
data class RelationshipRhythmReport(
    val totalMessages: Int = 0,
    val userMessageCount: Int = 0,
    val ariaMessageCount: Int = 0,
    val userSharePercent: Int = 50,
    val userInitiations: Int = 0,
    val ariaInitiations: Int = 0,
    val avgUserReplySeconds: Long = 0L,
    val avgUserWordsPerMsg: Int = 0,
    val hourlyActivity: List<Int> = List(24) { 0 },
    val peakHourStart: Int = 20,
    val peakWindowLabel: String = "8 PM – 11 PM",
    val warmthScore: Int = 78,
    val topThemes: List<String> = emptyList(),
    val conversationAdvice: String = "Keep replies warm, natural, and matched to their conversational pace."
) {
    val formattedReplySpeed: String
        get() = when {
            avgUserReplySeconds <= 0L -> "Just starting"
            avgUserReplySeconds < 60L -> "${avgUserReplySeconds}s avg"
            avgUserReplySeconds < 3600L -> "${avgUserReplySeconds / 60}m avg"
            else -> "${"%.1f".format(avgUserReplySeconds / 3600f)}h avg"
        }

    val initiationLabel: String
        get() {
            val total = userInitiations + ariaInitiations
            if (total == 0) return "Balanced"
            val userPct = ((userInitiations * 100f) / total).roundToInt()
            return when {
                userPct >= 60 -> "You start $userPct%"
                userPct <= 40 -> "Aria checks in ${100 - userPct}%"
                else -> "Evenly balanced"
            }
        }
}

object RelationshipRhythmEngine {
    private const val CONVERSATION_GAP_MS = 2L * 60L * 60L * 1000L // 2 hours defines a fresh start
    private const val MAX_LATENCY_MS = 4L * 60L * 60L * 1000L

    private val AFFECTION_WORDS = setOf(
        "love", "miss", "heart", "sweet", "care", "always", "babe", "baby", "darling",
        "thank", "grateful", "happy", "smile", "warm", "hug", "comfort", "safe", "proud",
        "beautiful", "wonderful", "glad", "cherish", "adore", "cute", "dear", "sweetheart"
    )

    private val STOP_WORDS = setOf(
        "the", "and", "that", "this", "with", "have", "from", "your", "just", "about",
        "what", "when", "where", "they", "them", "been", "were", "will", "would", "could",
        "should", "there", "their", "really", "today", "right", "here", "into", "like",
        "feel", "feeling", "aria", "good", "okay", "yeah", "still", "some", "more", "very",
        "much", "make", "made", "want", "need", "know", "think", "going", "doing", "been"
    )

    fun analyze(
        messages: List<CompanionMessageEntity>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RelationshipRhythmReport {
        if (messages.isEmpty()) return RelationshipRhythmReport()
        val ordered = messages.sortedBy { it.timestampMs }

        var userCount = 0
        var ariaCount = 0
        var userInitiations = 0
        var ariaInitiations = 0
        val hourly = IntArray(24)
        val userReplyDelaysMs = mutableListOf<Long>()
        var totalUserWords = 0
        var affectionHits = 0
        val topicFreq = mutableMapOf<String, Int>()

        var prev: CompanionMessageEntity? = null
        for (msg in ordered) {
            val hour = Instant.ofEpochMilli(msg.timestampMs).atZone(zoneId).hour
            if (hour in 0..23) hourly[hour]++

            val isNewBurst = prev == null || (msg.timestampMs - prev.timestampMs) >= CONVERSATION_GAP_MS
            if (isNewBurst) {
                if (msg.isUser) userInitiations++ else ariaInitiations++
            } else if (prev != null && msg.isUser && !prev.isUser) {
                val delta = msg.timestampMs - prev.timestampMs
                if (delta in 1_000L..MAX_LATENCY_MS) {
                    userReplyDelaysMs.add(delta)
                }
            }

            if (msg.isUser) {
                userCount++
                val words = msg.text.lowercase()
                    .replace(Regex("[^a-z0-9\\s']"), " ")
                    .split(Regex("\\s+"))
                    .filter { it.isNotBlank() }
                totalUserWords += words.size
                words.forEach { w ->
                    if (w in AFFECTION_WORDS) affectionHits++
                    if (w.length >= 4 && w !in STOP_WORDS) {
                        topicFreq[w] = (topicFreq[w] ?: 0) + 1
                    }
                }
            } else {
                ariaCount++
            }
            prev = msg
        }

        val total = ordered.size
        val userShare = ((userCount * 100f) / total.coerceAtLeast(1)).roundToInt()
        val avgReplySec = if (userReplyDelaysMs.isEmpty()) 0L
        else (userReplyDelaysMs.average() / 1000.0).roundToInt().toLong()
        val avgWords = if (userCount == 0) 0 else (totalUserWords.toFloat() / userCount).roundToInt()

        // Find best 3-hour rolling free-time window
        var bestStart = 20
        var bestSum = -1
        for (h in 0..23) {
            val sum = hourly[h] + hourly[(h + 1) % 24] + hourly[(h + 2) % 24]
            if (sum > bestSum) {
                bestSum = sum
                bestStart = h
            }
        }
        val peakLabel = if (bestSum <= 0) "8 PM – 11 PM"
        else "${formatHour12(bestStart)} – ${formatHour12((bestStart + 3) % 24)}"

        // Warmth score (55..99) weighted by affection density, message reciprocity, and responsiveness
        val affectionRate = if (userCount == 0) 0.4f else (affectionHits.toFloat() / userCount.coerceAtLeast(1)).coerceAtMost(1.5f)
        val reciprocityBonus = (15 - kotlin.math.abs(50 - userShare) / 3).coerceAtLeast(0)
        val warmth = (62 + (affectionRate * 16).roundToInt() + reciprocityBonus).coerceIn(52, 99)

        val topThemes = topicFreq.entries
            .sortedByDescending { it.value }
            .take(4)
            .map { it.key.replaceFirstChar { c -> c.uppercase() } }

        val styleHint = buildString {
            when {
                avgWords in 1..7 -> append("User sends short, quick texts—keep replies concise (2-3 crisp sentences) and conversational. ")
                avgWords >= 18 -> append("User shares thoughtful detailed messages—give unhurried, deeply attentive responses that reflect back specific details. ")
                else -> append("User prefers balanced natural texting (2-4 warm sentences). ")
            }
            if (avgReplySec in 1..90) {
                append("They are actively engaged right now with fast replies. ")
            }
            if (topThemes.isNotEmpty()) {
                append("Frequent themes they care about: ${topThemes.joinToString(", ")}.")
            }
        }.trim()

        return RelationshipRhythmReport(
            totalMessages = total,
            userMessageCount = userCount,
            ariaMessageCount = ariaCount,
            userSharePercent = userShare,
            userInitiations = userInitiations,
            ariaInitiations = ariaInitiations,
            avgUserReplySeconds = avgReplySec,
            avgUserWordsPerMsg = avgWords,
            hourlyActivity = hourly.toList(),
            peakHourStart = bestStart,
            peakWindowLabel = peakLabel,
            warmthScore = warmth,
            topThemes = topThemes,
            conversationAdvice = styleHint
        )
    }

    fun isInPreferredFreeWindow(report: RelationshipRhythmReport, currentHour: Int): Boolean {
        if (report.totalMessages < 6) return true
        val h0 = report.peakHourStart
        val h1 = (h0 + 1) % 24
        val h2 = (h0 + 2) % 24
        return currentHour == h0 || currentHour == h1 || currentHour == h2
    }

    private fun formatHour12(hour24: Int): String {
        val normalized = ((hour24 % 24) + 24) % 24
        return when {
            normalized == 0 -> "12 AM"
            normalized < 12 -> "$normalized AM"
            normalized == 12 -> "12 PM"
            else -> "${normalized - 12} PM"
        }
    }
}
