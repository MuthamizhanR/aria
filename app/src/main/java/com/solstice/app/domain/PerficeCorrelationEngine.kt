package com.solstice.app.domain

import com.solstice.app.data.db.BodyMeasurementEntity
import com.solstice.app.data.db.CustomTrackerEntity
import com.solstice.app.data.db.CustomTrackerEntryEntity
import com.solstice.app.data.db.MealLogEntity
import com.solstice.app.data.db.MedicationLogEntity
import com.solstice.app.data.db.MoodDiaryEntryEntity
import com.solstice.app.data.db.SleepLogEntity
import com.solstice.app.data.db.WorkoutLogEntity
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Automatic Cross-Metric Correlation Engine inspired by p0lloc/perfice.
 * Aligns daily measurements across Sleep, Moodiary, Nutrition, Workouts, Body Scale,
 * Dosezy Medications, and user-created Custom Trackers, then computes Pearson r
 * correlations to surface actionable personal insights on-device.
 */
data class CorrelationInsight(
    val id: String,
    val metricA: String,
    val metricB: String,
    val coefficient: Float, // -1.0 .. +1.0
    val sampleDays: Int,
    val headline: String,
    val detail: String,
    val isPositive: Boolean
) {
    val strengthLabel: String
        get() = when {
            abs(coefficient) >= 0.72f -> "Strong"
            abs(coefficient) >= 0.45f -> "Moderate"
            else -> "Emerging"
        }
}

object PerficeCorrelationEngine {

    fun discoverInsights(
        sleepLogs: List<SleepLogEntity>,
        moodEntries: List<MoodDiaryEntryEntity>,
        meals: List<MealLogEntity>,
        workouts: List<WorkoutLogEntity>,
        measurements: List<BodyMeasurementEntity>,
        medicationLogs: List<MedicationLogEntity>,
        customTrackers: List<CustomTrackerEntity>,
        customEntries: List<CustomTrackerEntryEntity>
    ): List<CorrelationInsight> {
        // Build daily numeric maps: MetricName -> Map<dateKey, Double>
        val series = linkedMapOf<String, Map<String, Double>>()

        val sleepByDay = sleepLogs.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.map { it.hoursSlept.toDouble() }.average() }
        if (sleepByDay.size >= 3) series["Sleep Duration"] = sleepByDay

        val isLegacyFiveScale = moodEntries.isNotEmpty() && moodEntries.all { it.moodScore <= 5 }
        val moodByDay = moodEntries.groupBy { it.dateKey }
            .mapValues { (_, list) ->
                list.map { entry ->
                    if (isLegacyFiveScale) entry.moodScore * 2.0 else entry.moodScore.toDouble()
                }.average()
            }
        if (moodByDay.size >= 3) series["Mood Score"] = moodByDay

        val energyByDay = moodEntries.filter { it.energyScore > 0 }.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.map { it.energyScore.toDouble() }.average() }
        if (energyByDay.size >= 3) series["Daily Energy"] = energyByDay

        val caloriesByDay = meals.filter { it.calories > 0 }.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.sumOf { it.calories }.toDouble() }
        if (caloriesByDay.size >= 3) series["Daily Calories"] = caloriesByDay

        val proteinByDay = meals.filter { it.proteinG > 0 }.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.sumOf { it.proteinG }.toDouble() }
        if (proteinByDay.size >= 3) series["Protein Intake"] = proteinByDay

        val waterByDay = meals.filter { it.waterMl > 0 }.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.sumOf { it.waterMl }.toDouble() }
        if (waterByDay.size >= 3) series["Hydration"] = waterByDay

        val workoutByDay = workouts.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.sumOf { it.durationMinutes }.toDouble() }
        if (workoutByDay.size >= 3) series["Active Exercise"] = workoutByDay

        val weightByDay = measurements.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.map { it.weightKg.toDouble() }.average() }
        if (weightByDay.size >= 3) series["Body Weight"] = weightByDay

        val medTakenByDay = medicationLogs.filter { it.status == "TAKEN" }.groupBy { it.dateKey }
            .mapValues { (_, list) -> list.size.toDouble() }
        if (medTakenByDay.size >= 3) series["Med Adherence"] = medTakenByDay

        // Add each user-created Perfice custom tracker
        val entriesByTracker = customEntries.groupBy { it.trackerId }
        for (tracker in customTrackers) {
            val byDay = entriesByTracker[tracker.id]
                ?.groupBy { it.dateKey }
                ?.mapValues { (_, list) -> list.map { it.numericValue.toDouble() }.average() }
                .orEmpty()
            if (byDay.size >= 3) {
                series[tracker.name] = byDay
            }
        }

        val names = series.keys.toList()
        val insights = mutableListOf<CorrelationInsight>()

        for (i in names.indices) {
            for (j in i + 1 until names.size) {
                val nameA = names[i]
                val nameB = names[j]
                val mapA = series[nameA] ?: continue
                val mapB = series[nameB] ?: continue

                val sharedDates = mapA.keys.intersect(mapB.keys)
                if (sharedDates.size < 3) continue

                val xs = sharedDates.map { mapA.getValue(it) }
                val ys = sharedDates.map { mapB.getValue(it) }
                val r = pearsonCorrelation(xs, ys) ?: continue
                if (abs(r) < 0.35) continue

                val positive = r >= 0.0
                val pct = (abs(r) * 100).roundToInt()
                val headline = if (positive) {
                    "$nameB tends to rise with $nameA"
                } else {
                    "Higher $nameA links with lower $nameB"
                }
                val detail = "Across ${sharedDates.size} matched days, $nameA and $nameB move ${if (positive) "together" else "in opposite directions"} (r = ${"%.2f".format(r)}, $pct% correlation strength)."

                insights.add(
                    CorrelationInsight(
                        id = "${nameA}_${nameB}",
                        metricA = nameA,
                        metricB = nameB,
                        coefficient = r.toFloat(),
                        sampleDays = sharedDates.size,
                        headline = headline,
                        detail = detail,
                        isPositive = positive
                    )
                )
            }
        }

        return insights.sortedByDescending { abs(it.coefficient) }.take(8)
    }

    fun pearsonCorrelation(xs: List<Double>, ys: List<Double>): Double? {
        if (xs.size != ys.size || xs.size < 3) return null
        val meanX = xs.average()
        val meanY = ys.average()
        var num = 0.0
        var denX = 0.0
        var denY = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - meanX
            val dy = ys[i] - meanY
            num += dx * dy
            denX += dx * dx
            denY += dy * dy
        }
        val denom = sqrt(denX * denY)
        if (denom <= 1e-9) return null
        return (num / denom).coerceIn(-1.0, 1.0)
    }
}
