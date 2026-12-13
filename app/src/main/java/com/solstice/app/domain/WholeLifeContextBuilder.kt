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
}
