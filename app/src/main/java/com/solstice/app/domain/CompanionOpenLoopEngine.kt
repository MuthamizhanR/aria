package com.solstice.app.domain

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
data class CompanionOpenLoop(
    val id: String,
    val summary: String,
    val topicKeywords: List<String>,
    val createdAtMs: Long,
    val followUpAfterMs: Long,
    val expiresAtMs: Long,
    val followUpAsked: Boolean = false,
    val resolved: Boolean = false
)

/**
 * Open-Loop Emotional Continuity Engine (Zeigarnik Callback System) for Aria, Luna, and Nora.
 *
 * Captures unresolved or upcoming personal moments from user messages and live voice calls
 * (presentations, exams, interviews, tough bugs, workouts, headaches, travel, promises to update)
 * and surfaces ONE genuinely due callback later in chat, proactive pings, or voice calls —
 * then retires it cleanly so she feels genuinely thoughtful without ever nagging or repeating.
 */
object CompanionOpenLoopEngine {

    private const val PREFS_NAME = "companion_open_loops_prefs"
    private const val MAX_ACTIVE_LOOPS = 6
    private const val MIN_FOLLOW_UP_DELAY_MS = 2L * 60L * 60L * 1000L // 2 hours
    private const val LONG_FOLLOW_UP_DELAY_MS = 8L * 60L * 60L * 1000L // 8 hours (e.g., "tomorrow")
    private const val DEFAULT_EXPIRY_MS = 48L * 60L * 60L * 1000L // 48 hours

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val UPCOMING_OR_UNRESOLVED_PATTERNS = listOf(
        Regex("""\b(have|got|heading to|going to|preparing for|studying for)\s+(?:(?:a|an|my|the)\s+)?(?:[a-z0-9'-]+\s+){0,2}(exam|test|quiz|interview|presentation|meeting|demo|viva|shift|duty|surgery|appointment|class|workout|gym|run|flight|train|drive|date)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(gonna|going to|about to|need to|have to|trying to)\s+(fix|finish|submit|debug|build|ship|cook|clean|talk to|call|confront|pitch|present|study)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(headache|migraine|fever|sick|stomach hurts|neck hurts|back hurts|pain is bad|can't sleep|cant sleep|pulled an all[- ]nighter)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(wish me luck|fingers crossed|nervous about|anxious about|stressed about|big day tomorrow|tell you later|update you later|let you know how it goes)\b""", RegexOption.IGNORE_CASE)
    )

    private val RESOLUTION_SIGNALS = listOf(
        "it went", "went well", "went great", "went bad", "nailed it", "passed", "survived",
        "finished it", "finally fixed", "got it done", "submitted", "feeling better",
        "headache is gone", "all done", "wrapped up", "cancelled", "canceled"
    )

    private val STOP_WORDS = setOf(
        "this", "that", "with", "from", "have", "just", "about", "going", "gonna",
        "really", "today", "tonight", "tomorrow", "later", "will", "some", "into",
        "been", "very", "much", "more", "then", "than", "them", "they", "what", "when"
    )

    /**
     * Pure-Kotlin detector that checks whether a user message creates a new open loop.
     */
    fun extractOpenLoop(
        userMessage: String,
        nowMs: Long = System.currentTimeMillis()
    ): CompanionOpenLoop? {
        val clean = userMessage.replace(Regex("\\s+"), " ").trim()
        if (clean.length < 14 || clean.length > 420) return null
        val lower = clean.lowercase(Locale.US)
        if (RESOLUTION_SIGNALS.any { lower.contains(it) }) return null

        val matched = UPCOMING_OR_UNRESOLVED_PATTERNS.any { it.containsMatchIn(clean) }
        if (!matched) return null

        val isTomorrow = lower.contains("tomorrow") || lower.contains("naalai")
        val delayMs = if (isTomorrow) LONG_FOLLOW_UP_DELAY_MS else MIN_FOLLOW_UP_DELAY_MS
        val keywords = extractKeywords(clean)
        if (keywords.isEmpty()) return null

        return CompanionOpenLoop(
            id = "loop_${nowMs}_${keywords.first()}",
            summary = clean.take(110),
            topicKeywords = keywords.take(5),
            createdAtMs = nowMs,
            followUpAfterMs = nowMs + delayMs,
            expiresAtMs = nowMs + DEFAULT_EXPIRY_MS
        )
    }

    /**
     * Pure-Kotlin updater: resolves matching loops if the user just gave an update,
     * prunes expired loops, and appends any newly detected open loop without duplicates.
     */
    fun updateLoopsForMessage(
        existing: List<CompanionOpenLoop>,
        userMessage: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<CompanionOpenLoop> {
        val lower = userMessage.lowercase(Locale.US)
        val msgKeywords = extractKeywords(userMessage).toSet()
        val hasResolutionCue = RESOLUTION_SIGNALS.any { lower.contains(it) }

        val updated = existing
            .filter { !it.resolved && nowMs < it.expiresAtMs }
            .map { loop ->
                val overlap = loop.topicKeywords.count { it in msgKeywords }
                val shouldResolve = (overlap >= 2) || (overlap >= 1 && (hasResolutionCue || loop.followUpAsked))
                if (shouldResolve) loop.copy(resolved = true) else loop
            }
            .filter { !it.resolved }
            .toMutableList()

        val newlyDetected = extractOpenLoop(userMessage, nowMs)
        if (newlyDetected != null) {
            val isDuplicate = updated.any { existingLoop ->
                existingLoop.topicKeywords.intersect(newlyDetected.topicKeywords.toSet()).size >= 2
            }
            if (!isDuplicate) {
                updated.add(newlyDetected)
            }
        }

        return updated
            .sortedByDescending { it.createdAtMs }
            .take(MAX_ACTIVE_LOOPS)
    }

    /**
     * Picks at most ONE genuinely due, not-yet-asked open loop to naturally circle back on.
     */
    fun pickDueOpenLoop(
        loops: List<CompanionOpenLoop>,
        nowMs: Long = System.currentTimeMillis()
    ): CompanionOpenLoop? {
        return loops
            .filter { !it.resolved && !it.followUpAsked && nowMs >= it.followUpAfterMs && nowMs < it.expiresAtMs }
            .maxByOrNull { it.createdAtMs }
    }

    fun formatPromptHint(loop: CompanionOpenLoop?): String {
        if (loop == null) return ""
        return "THOUGHTFUL OPEN-LOOP CALLBACK (optional — ONLY if it fits the flow right now; ask naturally in 1 casual beat and do NOT sound scripted): Earlier he mentioned \"${loop.summary}\". Checking in gently on how that went/feels will make him feel genuinely remembered."
    }

    fun loadLoops(context: Context, profileId: String): List<CompanionOpenLoop> {
        val key = "loops_${profileId.trim().lowercase(Locale.US).ifBlank { "aria" }}"
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<CompanionOpenLoop>>(raw) }
            .getOrDefault(emptyList())
    }

    fun saveLoops(context: Context, profileId: String, loops: List<CompanionOpenLoop>) {
        val key = "loops_${profileId.trim().lowercase(Locale.US).ifBlank { "aria" }}"
        val encoded = runCatching { json.encodeToString(loops.take(MAX_ACTIVE_LOOPS)) }.getOrNull() ?: return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, encoded)
            .apply()
    }

    fun recordUserText(
        context: Context,
        profileId: String,
        userMessage: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<CompanionOpenLoop> {
        val existing = loadLoops(context, profileId)
        val next = updateLoopsForMessage(existing, userMessage, nowMs)
        saveLoops(context, profileId, next)
        return next
    }

    fun markLoopAsked(
        context: Context,
        profileId: String,
        loopId: String
    ) {
        val existing = loadLoops(context, profileId)
        val next = existing.map { if (it.id == loopId) it.copy(followUpAsked = true) else it }
        saveLoops(context, profileId, next)
    }

    private fun extractKeywords(text: String): List<String> {
        return text.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 4 && it !in STOP_WORDS }
            .distinct()
    }
}
