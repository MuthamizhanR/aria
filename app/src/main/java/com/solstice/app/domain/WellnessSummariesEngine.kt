package com.solstice.app.domain

import com.solstice.app.data.db.BodyMeasurementEntity
import com.solstice.app.data.db.MealLogEntity
import com.solstice.app.data.db.MedicationEntity
import com.solstice.app.data.db.MedicationLogEntity
import com.solstice.app.data.db.WorkoutLogEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Chompass + FitBuddy nutrition/fitness daily summary & regional meal presets,
 * openScale body metrics trend summary, and Dosezy adherence analytics.
 */
data class QuickMealPreset(
    val name: String,
    val region: String,
    val mealType: String,
    val calories: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int
)

data class NutritionDailySummary(
    val caloriesConsumed: Int = 0,
    val caloriesBurned: Int = 0,
    val calorieGoal: Int = 2100,
    val proteinG: Int = 0,
    val proteinGoalG: Int = 110,
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val waterMl: Int = 0,
    val waterGoalMl: Int = 2500,
    val workoutMinutesToday: Int = 0,
    val mealsCountToday: Int = 0
) {
    val netCalories: Int get() = (caloriesConsumed - caloriesBurned).coerceAtLeast(0)
    val remainingCalories: Int get() = calorieGoal - netCalories
    val waterGlasses: Int get() = waterMl / 250
    val calorieProgress: Float get() = (netCalories.toFloat() / calorieGoal.coerceAtLeast(1)).coerceIn(0f, 1f)
    val proteinProgress: Float get() = (proteinG.toFloat() / proteinGoalG.coerceAtLeast(1)).coerceIn(0f, 1f)
    val waterProgress: Float get() = (waterMl.toFloat() / waterGoalMl.coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class ScaleTrendSummary(
    val latest: BodyMeasurementEntity? = null,
    val bmiCategory: String = "No weigh-in yet",
    val weightDelta7dKg: Float? = null,
    val goalDeltaKg: Float? = null,
    val totalMeasurements: Int = 0
)

data class DosezyAdherenceSummary(
    val takenToday: Int = 0,
    val totalActive: Int = 0,
    val skippedToday: Int = 0,
    val adherencePercent7d: Int = 100,
    val lowRefillMeds: List<MedicationEntity> = emptyList(),
    val nextDueWindow: String = "All done"
)

object WellnessSummariesEngine {
    private val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE

    val REGIONAL_MEAL_PRESETS = listOf(
        QuickMealPreset("Idli & Sambar (3 pcs)", "South Indian", "Breakfast", 320, 11, 58, 4),
        QuickMealPreset("Masala Dosa & Chutney", "South Indian", "Breakfast", 410, 9, 64, 13),
        QuickMealPreset("Dal, Rice & Curd Bowl", "Indian", "Lunch", 520, 18, 82, 11),
        QuickMealPreset("Grilled Chicken & Rice", "High Protein", "Lunch", 560, 44, 52, 14),
        QuickMealPreset("Paneer Bhurji & 2 Rotis", "Indian", "Dinner", 490, 26, 46, 21),
        QuickMealPreset("Overnight Oats & Berries", "Balanced", "Breakfast", 360, 16, 52, 9),
        QuickMealPreset("3 Boiled Eggs & Toast", "High Protein", "Breakfast", 350, 24, 24, 16),
        QuickMealPreset("Greek Yogurt & Nuts", "Snack", "Snack", 220, 16, 14, 11)
    )

    fun todayKey(): String = LocalDate.now().format(dateFmt)

    fun computeBmi(weightKg: Float, heightCm: Float): Float {
        if (weightKg <= 0f || heightCm <= 50f) return 0f
        val hm = heightCm / 100f
        return ((weightKg / (hm * hm)) * 10f).roundToInt() / 10f
    }

    fun bmiCategory(bmi: Float): String = when {
        bmi <= 0f -> "No weigh-in yet"
        bmi < 18.5f -> "Underweight"
        bmi < 25.0f -> "Healthy Range"
        bmi < 30.0f -> "Above Ideal"
        else -> "High BMI"
    }

    fun computeNutritionToday(
        meals: List<MealLogEntity>,
        workouts: List<WorkoutLogEntity>,
        calorieGoal: Int,
        proteinGoalG: Int,
        waterGoalMl: Int,
        dateKey: String = todayKey()
    ): NutritionDailySummary {
        val todayMeals = meals.filter { it.dateKey == dateKey }
        val todayWorkouts = workouts.filter { it.dateKey == dateKey }
        return NutritionDailySummary(
            caloriesConsumed = todayMeals.sumOf { it.calories },
            caloriesBurned = todayWorkouts.sumOf { it.caloriesBurned },
            calorieGoal = calorieGoal,
            proteinG = todayMeals.sumOf { it.proteinG },
            proteinGoalG = proteinGoalG,
            carbsG = todayMeals.sumOf { it.carbsG },
            fatG = todayMeals.sumOf { it.fatG },
            waterMl = todayMeals.sumOf { it.waterMl },
            waterGoalMl = waterGoalMl,
            workoutMinutesToday = todayWorkouts.sumOf { it.durationMinutes },
            mealsCountToday = todayMeals.count { it.calories > 0 }
        )
    }

    fun computeScaleSummary(
        measurements: List<BodyMeasurementEntity>,
        goalWeightKg: Float
    ): ScaleTrendSummary {
        if (measurements.isEmpty()) return ScaleTrendSummary()
        val sorted = measurements.sortedByDescending { it.timestampMs }
        val latest = sorted.first()
        val weekAgoMs = latest.timestampMs - 7L * 24L * 60L * 60L * 1000L
        val baseline = sorted.lastOrNull { it.timestampMs >= weekAgoMs } ?: sorted.last()
        val delta7d = if (sorted.size >= 2) {
            ((latest.weightKg - baseline.weightKg) * 10f).roundToInt() / 10f
        } else null
        val goalDelta = if (goalWeightKg > 0f) {
            ((latest.weightKg - goalWeightKg) * 10f).roundToInt() / 10f
        } else null
        return ScaleTrendSummary(
            latest = latest,
            bmiCategory = bmiCategory(latest.bmi),
            weightDelta7dKg = delta7d,
            goalDeltaKg = goalDelta,
            totalMeasurements = sorted.size
        )
    }

    fun computeDosezySummary(
        medications: List<MedicationEntity>,
        logs: List<MedicationLogEntity>
    ): DosezyAdherenceSummary {
        val active = medications.filter { it.active }
        val taken = active.count { it.takenToday }
        val skipped = active.count { it.skippedToday }
        val lowRefill = active.filter { it.remainingPills in 0..it.refillThreshold }
        val cutoff = System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L
        val recentLogs = logs.filter { it.timestampMs >= cutoff }
        val takenCount7d = recentLogs.count { it.status == "TAKEN" }
        val expected7d = (active.size * 7).coerceAtLeast(1)
        val pct = if (recentLogs.isEmpty()) {
            if (active.isEmpty()) 100 else ((taken * 100f) / active.size).roundToInt()
        } else {
            ((takenCount7d * 100f) / expected7d).roundToInt().coerceIn(0, 100)
        }
        val windowOrder = listOf("MORNING", "AFTERNOON", "EVENING", "BEDTIME")
        val nextDue = windowOrder.firstOrNull { w ->
            active.any { it.doseWindow.equals(w, ignoreCase = true) && !it.takenToday && !it.skippedToday }
        }?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "All doses done"

        return DosezyAdherenceSummary(
            takenToday = taken,
            totalActive = active.size,
            skippedToday = skipped,
            adherencePercent7d = pct,
            lowRefillMeds = lowRefill,
            nextDueWindow = nextDue
        )
    }
}
