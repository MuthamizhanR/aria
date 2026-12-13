package com.solstice.app.domain

import com.solstice.app.viewmodel.SolsticeUiState

/**
 * Unified Whole-Life Context Builder that aggregates EVERY Solstice data source
 * (Relationship Rhythm, Nutrition & Fitness, Body Scale, Dosezy Medications & Refills,
 * Moodiary Journal, Perfice Correlations & Custom Trackers, Sleep/Circadian, Rehab,
 * Daily Habits, Phone Usage, and Song History) into a crisp brief for Aria's dedicated Chat API.
 */
object WholeLifeContextBuilder {

    fun buildForAria(state: SolsticeUiState): String = buildString {
        val n = state.nutritionToday
        append("NutritionToday=${n.caloriesConsumed}/${n.calorieGoal}kcal (burned ${n.caloriesBurned}kcal, protein ${n.proteinG}/${n.proteinGoalG}g, water ${n.waterMl}/${n.waterGoalMl}ml, workouts ${n.workoutMinutesToday}m); ")

        val scale = state.scaleSummary
        if (scale.latest != null) {
            append("BodyScale=${"%.1f".format(scale.latest.weightKg)}kg (BMI ${"%.1f".format(scale.latest.bmi)} ${scale.bmiCategory}")
            if (scale.latest.bodyFatPercent > 0f) append(", fat ${"%.1f".format(scale.latest.bodyFatPercent)}%")
            if (scale.weightDelta7dKg != null) append(", 7d delta ${if (scale.weightDelta7dKg >= 0) "+" else ""}${scale.weightDelta7dKg}kg")
            append("); ")
        }

        val d = state.dosezySummary
        append("DosezyMeds=${d.takenToday}/${d.totalActive} today (7d adherence ${d.adherencePercent7d}%, next=${d.nextDueWindow}")
        if (d.lowRefillMeds.isNotEmpty()) {
            append(", lowRefill=${d.lowRefillMeds.joinToString(",") { "${it.name}(${it.remainingPills} left)" }}")
        }
        append("); ")

        append("SleepDebt7d=${"%.1f".format(state.circadian.rollingDebt7dHours)}h (Focus=${state.circadian.recommendedFocusMode.label}); ")
        append("PhoneUsage=${state.phoneUsage.formattedTotal}")
        if (state.phoneUsage.topAppName.isNotBlank()) append(" top=${state.phoneUsage.topAppName}")
        append("; ")

        val latestTrack = state.musicTracks.firstOrNull()
        if (latestTrack != null) {
            append("SongHistory=\"${latestTrack.title}\" by ${latestTrack.artist} (${latestTrack.inferredVibe}); ")
        }

        val latestMood = state.moodEntries.firstOrNull()
        if (latestMood != null) {
            append("Moodiary=${latestMood.moodLabel}(${latestMood.moodScore}, energy=${latestMood.energyScore}/10) \"${latestMood.diaryText.take(90)}\"; ")
        }

        val r = state.relationshipRhythm
        append("RelationshipRhythm=peakWindow:${r.peakWindowLabel}, warmth:${r.warmthScore}/100, replyPace:${r.formattedReplySpeed}, balance:${r.initiationLabel}; ")

        val topCorr = state.correlations.take(2)
        if (topCorr.isNotEmpty()) {
            append("PerficeInsights=${topCorr.joinToString(" | ") { it.headline }}; ")
        }

        val latestRehab = state.rehabSessions.firstOrNull()
        append("Rehab=${state.settings.fractureSite} (${state.settings.rehabPhase}")
        if (latestRehab != null) append(", lastVAS=${latestRehab.painVasAfter}/10")
        append("); ")

        val habitsDone = state.habits.count { it.completedToday }
        if (state.habits.isNotEmpty()) {
            append("Habits=$habitsDone/${state.habits.size}; ")
        }

        val latestScan = state.scans.firstOrNull()
        if (latestScan != null) {
            append("DailyScan=${latestScan.compositeScore}/100")
        }
    }.trim()

    /**
     * Human-readable, zero-noise context strictly containing *actually logged* or *genuinely notable*
     * signals so Aria never hallucinates fake calorie/medication lectures from unlogged zeros.
     */
    fun buildOrganicChatSignals(state: SolsticeUiState, userMessage: String = ""): String {
        val notes = mutableListOf<String>()
        val lower = userMessage.lowercase()
        val asksHealth = listOf("eat", "food", "calorie", "protein", "water", "weight", "scale", "bmi", "med", "dose", "pill", "rehab", "fracture", "pain", "sleep", "summary", "progress").any { lower.contains(it) }

        val n = state.nutritionToday
        if (n.caloriesConsumed > 0 || n.waterMl > 0 || n.workoutMinutesToday > 0) {
            val parts = buildList {
                if (n.caloriesConsumed > 0) add("${n.caloriesConsumed} kcal (${n.proteinG}g protein)")
                if (n.waterMl > 0) add("${n.waterMl}ml water")
                if (n.workoutMinutesToday > 0) add("${n.workoutMinutesToday}m workout")
            }
            notes += "He logged today: ${parts.joinToString(", ")}."
        }

        val scale = state.scaleSummary.latest
        if (scale != null) {
            val delta = state.scaleSummary.weightDelta7dKg?.let { " (${if (it >= 0) "+" else ""}${it}kg over 7d)" }.orEmpty()
            notes += "His latest weigh-in: ${"%.1f".format(scale.weightKg)} kg$delta."
        }

        val latestTrack = state.musicTracks.firstOrNull()
        if (latestTrack != null) {
            notes += "Recent song playing on HIS phone: \"${latestTrack.title}\" by ${latestTrack.artist}."
        }

        if (state.phoneUsage.isLateNightScrolling) {
            notes += "HE has been scrolling late at night on HIS phone (${state.phoneUsage.lateNightMinutes}m)."
        } else if (state.phoneUsage.isHeavyScreenTime) {
            val top = state.phoneUsage.topAppName.takeIf { it.isNotBlank() }?.let { " (mostly $it)" }.orEmpty()
            notes += "HIS phone screen time today (not yours): ${state.phoneUsage.formattedTotal}$top."
        }

        val latestMood = state.moodEntries.firstOrNull()
        if (latestMood != null && latestMood.diaryText.isNotBlank()) {
            notes += "His recent diary note (${latestMood.moodLabel}): \"${latestMood.diaryText.take(90)}\"."
        }

        if (asksHealth) {
            val d = state.dosezySummary
            if (d.totalActive > 0) {
                notes += "His supplements/meds taken today: ${d.takenToday} of ${d.totalActive}."
            }
            if (state.circadian.recentAllNighter) {
                notes += "He pulled an all-nighter recently."
            }
        }

        return notes.joinToString(" ")
    }
}
