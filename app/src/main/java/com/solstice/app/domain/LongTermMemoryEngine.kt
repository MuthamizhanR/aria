package com.solstice.app.domain

import com.solstice.app.data.db.BodyMeasurementEntity
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.db.MealLogEntity
import com.solstice.app.data.db.MedicationEntity
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.MoodDiaryEntryEntity
import com.solstice.app.data.db.RehabSessionEntity
import com.solstice.app.data.db.SleepLogEntity
import com.solstice.app.data.db.WorkoutLogEntity
import com.solstice.app.data.prefs.UserProfileSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

enum class InferredWeightGoal(val label: String, val guidance: String) {
    LOSE_WEIGHT("Lose Weight & Trim Down", "Support a gentle sustainable deficit, high protein, hydration, and regular morning weigh-ins."),
    GAIN_WEIGHT("Gain Weight & Build Mass", "Encourage nourishing calorie surplus, steady protein, strength training, and healthy mass gain."),
    MAINTAIN_RECOMP("Maintain & Recompose", "Focus on steady energy, strength, protein balance, and feeling strong."),
    UNSPECIFIED("General Vitality", "Keep nutrition, hydration, sleep, and gentle movement balanced without pressure.")
}

data class InferredLifeProfile(
    val weightGoal: InferredWeightGoal = InferredWeightGoal.UNSPECIFIED,
    val secondaryGoals: List<String> = emptyList(),
    val coreFacts: List<String> = emptyList(),
    val monthlyChapters: List<String> = emptyList(),
    val missingHealthPrompts: List<String> = emptyList(),
    val totalArchiveSpanLabel: String = "New journey"
)

/**
 * Multi-Year Hierarchical Memory & Goal Inference Engine designed for large-context (1M-token)
 * chat models backed by multi-terabyte Google Drive encrypted archives.
 *
 * Tier 1: Permanent Core Facts & Auto-Inferred Goals (never evicted across years)
 * Tier 2: Chronological Monthly Life Chapters (compressed multi-year episodic digest)
 * Tier 3: Top-K Recalled Memories + Extended Verbatim History (scales smoothly for 1M-token APIs)
 */
object LongTermMemoryEngine {

    private val monthFormatter = DateTimeFormatter.ofPattern("MMM yyyy")

    fun inferLifeProfile(
        settings: UserProfileSettings,
        memories: List<MemoryNodeEntity>,
        messages: List<CompanionMessageEntity>,
        measurements: List<BodyMeasurementEntity>,
        meals: List<MealLogEntity>,
        workouts: List<WorkoutLogEntity>,
        sleepLogs: List<SleepLogEntity>,
        moods: List<MoodDiaryEntryEntity>,
        medications: List<MedicationEntity>,
        rehabSessions: List<RehabSessionEntity>,
        today: LocalDate = LocalDate.now(),
        now: LocalTime = LocalTime.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): InferredLifeProfile {
        val weightGoal = inferWeightGoal(settings, measurements, messages, memories)
        val secondaryGoals = buildList {
            if (rehabSessions.isNotEmpty() || settings.fractureSite.isNotBlank() && settings.fractureSite != "Operated Fracture Limb") {
                add("Recovering ${settings.fractureSite}")
            }
            val avgSleep = sleepLogs.take(7).map { it.hoursSlept }.takeIf { it.isNotEmpty() }?.average()
            if (avgSleep != null && avgSleep < 6.5) add("Restoring deeper sleep (${"%.1f".format(avgSleep)}h avg)")
            if (workouts.size >= 2) add("Staying consistent with movement (${workouts.size} sessions)")
            val userText = (messages.filter { it.isUser }.takeLast(40).map { it.text } + memories.take(40).map { it.content })
                .joinToString(" ").lowercase()
            if (listOf("muscle", "bulk", "abs", "gym", "stronger").any { userText.contains(it) }) add("Building strength & physique")
            if (listOf("exam", "study", "college", "interview", "job", "career", "project").any { userText.contains(it) }) add("Career / study focus")
        }.distinct().take(4)

        // Tier 1: Permanent Core Personal Facts (sorted by importance & recency, up to 60 facts)
        val coreFacts = memories
            .filter { it.category == "CORE_FACT" || it.importance >= 8 }
            .sortedWith(compareByDescending<MemoryNodeEntity> { it.importance }.thenByDescending { it.timestampMs })
            .map { it.content.trim() }
            .distinct()
            .take(60)

        // Tier 2: Chronological Monthly Life Chapters spanning months & years
        val chapters = buildMonthlyChapters(messages, moods, measurements, memories, zoneId)

        // Missing health data prompts Aria can naturally ask in conversation
        val todayKey = today.toString()
        val missing = buildList {
            val latestScale = measurements.maxByOrNull { it.timestampMs }
            val weighedToday = latestScale?.dateKey == todayKey
            val daysSinceWeighIn = latestScale?.let {
                runCatching { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(it.dateKey), today) }.getOrNull()
            } ?: 99L
            if (!weighedToday && (now.hour in 6..12 || daysSinceWeighIn >= 2L)) {
                add("No weigh-in logged today (last was ${if (daysSinceWeighIn >= 99L) "never" else "${daysSinceWeighIn}d ago"}) — can gently ask if they weighed in this morning.")
            }

            val todayMeals = meals.filter { it.dateKey == todayKey && it.calories > 0 }
            if (todayMeals.isEmpty() && now.hour >= 10) {
                add("No meals logged yet today — can naturally ask if they've eaten.")
            }
            val todayWater = meals.filter { it.dateKey == todayKey }.sumOf { it.waterMl }
            if (todayWater < 750 && now.hour >= 14) {
                add("Hydration logged today is low (${todayWater}ml) — can gently nudge them to drink water.")
            }

            val loggedSleepToday = sleepLogs.any { it.dateKey == todayKey }
            if (!loggedSleepToday && now.hour in 7..13) {
                add("No sleep logged for last night — can ask how well they slept.")
            }

            val pendingMed = medications.firstOrNull { it.active && !it.takenToday && !it.skippedToday }
            if (pendingMed != null) {
                add("Medication still pending today: ${pendingMed.name} (${pendingMed.dosage}).")
            }
        }

        val earliestTs = listOfNotNull(
            messages.minOfOrNull { it.timestampMs },
            memories.minOfOrNull { it.timestampMs },
            moods.minOfOrNull { it.timestampMs },
            measurements.minOfOrNull { it.timestampMs }
        ).minOrNull()
        val spanLabel = if (earliestTs == null) {
            "Starting together"
        } else {
            val startDate = Instant.ofEpochMilli(earliestTs).atZone(zoneId).toLocalDate()
            val days = java.time.temporal.ChronoUnit.DAYS.between(startDate, today).coerceAtLeast(0L)
            when {
                days >= 365 -> "${days / 365}y ${(days % 365) / 30}m together"
                days >= 30 -> "${days / 30} months together"
                days >= 1 -> "$days days together"
                else -> "Day 1 together"
            }
        }

        return InferredLifeProfile(
            weightGoal = weightGoal,
            secondaryGoals = secondaryGoals,
            coreFacts = coreFacts,
            monthlyChapters = chapters,
            missingHealthPrompts = missing,
            totalArchiveSpanLabel = spanLabel
        )
    }

    private fun inferWeightGoal(
        settings: UserProfileSettings,
        measurements: List<BodyMeasurementEntity>,
        messages: List<CompanionMessageEntity>,
        memories: List<MemoryNodeEntity>
    ): InferredWeightGoal {
        val textPool = (messages.filter { it.isUser }.takeLast(60).map { it.text } +
            memories.filter { it.category == "CORE_FACT" || it.category == "CONVERSATION" }.take(60).map { it.content })
            .joinToString(" ").lowercase()

        val loseSignals = listOf("lose weight", "fat loss", "cutting", "cut weight", "slim down", "drop weight", "belly fat", "calorie deficit")
        val gainSignals = listOf("gain weight", "bulking", "bulk up", "put on weight", "put on mass", "underweight", "calorie surplus", "get bigger")

        if (loseSignals.any { textPool.contains(it) }) return InferredWeightGoal.LOSE_WEIGHT
        if (gainSignals.any { textPool.contains(it) }) return InferredWeightGoal.GAIN_WEIGHT

        val latestWeight = measurements.maxByOrNull { it.timestampMs }?.weightKg
        if (latestWeight != null && settings.goalWeightKg > 30f) {
            val diff = latestWeight - settings.goalWeightKg
            return when {
                diff >= 2.0f -> InferredWeightGoal.LOSE_WEIGHT
                diff <= -2.0f -> InferredWeightGoal.GAIN_WEIGHT
                else -> InferredWeightGoal.MAINTAIN_RECOMP
            }
        }
        return InferredWeightGoal.UNSPECIFIED
    }

    private fun buildMonthlyChapters(
        messages: List<CompanionMessageEntity>,
        moods: List<MoodDiaryEntryEntity>,
        measurements: List<BodyMeasurementEntity>,
        memories: List<MemoryNodeEntity>,
        zoneId: ZoneId
    ): List<String> {
        val byMonth = linkedMapOf<YearMonth, MutableList<String>>()

        fun ym(ts: Long): YearMonth = YearMonth.from(Instant.ofEpochMilli(ts).atZone(zoneId))

        // Group moods per month
        moods.groupBy { ym(it.timestampMs) }.forEach { (month, list) ->
            val avgMood = list.map { it.moodScore }.average()
            val topTag = list.flatMap { it.tags.split(",") }.map { it.trim() }.filter { it.isNotBlank() }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            val note = buildString {
                append("avg mood ${"%.1f".format(avgMood)}")
                if (!topTag.isNullOrBlank()) append(" ($topTag)")
            }
            byMonth.getOrPut(month) { mutableListOf() }.add(note)
        }

        // Group weight trajectory per month
        measurements.groupBy { ym(it.timestampMs) }.forEach { (month, list) ->
            val sorted = list.sortedBy { it.timestampMs }
            val first = sorted.first().weightKg
            val last = sorted.last().weightKg
            val delta = last - first
            val note = if (sorted.size >= 2 && abs(delta) >= 0.2f) {
                "weight ${"%.1f".format(first)}->${"%.1f".format(last)}kg"
            } else {
                "weight ${"%.1f".format(last)}kg"
            }
            byMonth.getOrPut(month) { mutableListOf() }.add(note)
        }

        // Top 2 important memories per month
        memories.groupBy { ym(it.timestampMs) }.forEach { (month, list) ->
            val highlights = list
                .sortedWith(compareByDescending<MemoryNodeEntity> { it.importance }.thenByDescending { it.timestampMs })
                .take(2)
                .map { it.content.removePrefix("User shared: ").trim().take(80) }
            if (highlights.isNotEmpty()) {
                byMonth.getOrPut(month) { mutableListOf() }.add("memories: ${highlights.joinToString("; ")}")
            }
        }

        // Message volume per month
        messages.groupBy { ym(it.timestampMs) }.forEach { (month, list) ->
            byMonth.getOrPut(month) { mutableListOf() }.add("${list.size} chats")
        }

        return byMonth.entries
            .sortedBy { it.key }
            .takeLast(36) // Up to 3 full years of monthly life chapters fit effortlessly into 1M tokens!
            .map { (month, parts) ->
                "${month.format(monthFormatter)}: ${parts.joinToString(" · ")}"
            }
    }

    /**
     * Builds the structured multi-year memory dossier fed into Aria's 1M-token context window.
     */
    fun buildMultiYearDossier(
        profile: InferredLifeProfile,
        recalledMemories: List<MemoryNodeEntity>
    ): String = buildString {
        appendLine("Relationship & Archive Span: ${profile.totalArchiveSpanLabel}")
        appendLine("Auto-Inferred Primary Goal: ${profile.weightGoal.label} — ${profile.weightGoal.guidance}")
        if (profile.secondaryGoals.isNotEmpty()) {
            appendLine("Ongoing Life Focus: ${profile.secondaryGoals.joinToString(", ")}")
        }
        if (profile.coreFacts.isNotEmpty()) {
            appendLine("Permanent Personal Facts (remember faithfully across years):")
            profile.coreFacts.forEach { appendLine("- $it") }
        }
        if (profile.monthlyChapters.isNotEmpty()) {
            appendLine("Chronological Multi-Year Life Chapters:")
            profile.monthlyChapters.forEach { appendLine("- $it") }
        }
        if (recalledMemories.isNotEmpty()) {
            appendLine("Relevant Recalled Moments:")
            recalledMemories.take(24).forEach { node ->
                appendLine("- ${node.content.removePrefix("User shared: ").trim()}")
            }
        }
        if (profile.missingHealthPrompts.isNotEmpty()) {
            appendLine("Gentle Health Data You Can Naturally Ask About (pick at most ONE only if the conversation flows naturally, never sound like a form):")
            profile.missingHealthPrompts.forEach { appendLine("- $it") }
        }
    }.trim()

    /**
     * Clean, zero-boilerplate memory context for live WhatsApp chat so Aria remembers real
     * personal facts and past conversations without sounding like a repetitive health form.
     */
    fun buildOrganicMemoryContext(
        profile: InferredLifeProfile,
        recalledMemories: List<MemoryNodeEntity>,
        allowGentleHealthCheck: Boolean = false
    ): String = buildString {
        val realFacts = profile.coreFacts.filterNot {
            it.contains("User wants to rebuild looks, nutrition, body metrics", ignoreCase = true)
        }
        if (realFacts.isNotEmpty()) {
            appendLine("Things you remember about him: ${realFacts.take(25).joinToString("; ")}")
        }
        if (profile.weightGoal != InferredWeightGoal.UNSPECIFIED) {
            appendLine("His fitness goal: ${profile.weightGoal.label}.")
        }
        if (profile.monthlyChapters.size >= 2) {
            appendLine("Past months together: ${profile.monthlyChapters.takeLast(12).joinToString(" | ")}")
        }
        val dateFmt = java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.US)
        val milestones = recalledMemories
            .filter { it.category == "EMOTIONAL_MILESTONE" || it.importance >= 9 }
            .sortedByDescending { it.timestampMs }
            .take(10)
            .map { "[${dateFmt.format(java.util.Date(it.timestampMs))}] ${it.content.removePrefix("User shared: ").trim()}" }
            .distinct()
        if (milestones.isNotEmpty()) {
            appendLine("Important moments, fights, promises & emotional milestones you NEVER forget: ${milestones.joinToString(" | ")}")
        }

        val cleanRecalled = recalledMemories
            .filterNot { it.category == "EMOTIONAL_MILESTONE" || it.content.contains("User wants to rebuild looks, nutrition, body metrics", ignoreCase = true) }
            .map { "[${dateFmt.format(java.util.Date(it.timestampMs))}] ${it.content.removePrefix("User shared: ").trim()}" }
            .distinct()
            .take(14)
        if (cleanRecalled.isNotEmpty()) {
            appendLine("Past moments that might connect: ${cleanRecalled.joinToString(" / ")}")
        }
        if (allowGentleHealthCheck && profile.missingHealthPrompts.isNotEmpty()) {
            appendLine("Optional (only if it fits naturally, skip if not): ${profile.missingHealthPrompts.first()}")
        }
    }.trim()

    fun formatCompactArchiveStat(memoriesCount: Int, messagesCount: Int, spanLabel: String): String {
        val total = memoriesCount + messagesCount
        return "$spanLabel · $total archived moments"
    }
}
