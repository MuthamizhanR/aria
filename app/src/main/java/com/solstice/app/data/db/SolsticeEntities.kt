package com.solstice.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "body_scans")
data class BodyScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val photoPath: String,
    val focusArea: String,
    val skinClarity: Int,
    val periorbitalVitality: Int,
    val facialSymmetryPosture: Int,
    val groomingPresentation: Int,
    val colorVitality: Int,
    val expressionComposure: Int,
    val compositeScore: Int,
    val consistencyFlags: String,
    val aiInsight: String,
    val analyzedByModel: String
)

@Serializable
@Entity(tableName = "medications")
data class MedicationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val dosage: String,
    val scheduleTime: String,
    val withFood: Boolean,
    val notes: String,
    val active: Boolean = true,
    val takenToday: Boolean = false,
    val streakDays: Int = 0,
    val lastTakenDate: String = "",
    // Dosezy accessible extensions
    val doseWindow: String = "MORNING", // MORNING, AFTERNOON, EVENING, BEDTIME
    val remainingPills: Int = 30,
    val refillThreshold: Int = 7,
    val snoozedUntilMs: Long = 0L,
    val skippedToday: Boolean = false
)

@Serializable
@Entity(tableName = "medication_logs")
data class MedicationLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicationId: Long,
    val medicationName: String,
    val dateKey: String,
    val timestampMs: Long,
    val status: String = "TAKEN" // TAKEN, SNOOZED, SKIPPED
)

@Serializable
@Entity(tableName = "rehab_sessions")
data class RehabSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val phase: String,
    val fractureSite: String,
    val isMicroRehabFallback: Boolean,
    val painVasBefore: Int,
    val painVasAfter: Int,
    val romDegrees: Int = 0,
    val completedExercisesCount: Int,
    val totalExercisesCount: Int,
    val durationMinutes: Int,
    val notes: String
)

@Serializable
@Entity(tableName = "sleep_logs")
data class SleepLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateKey: String,
    val timestampMs: Long,
    val hoursSlept: Float,
    val isAllNighter: Boolean,
    val lastCaffeineHour: Int,
    val nsdrCompleted: Boolean,
    val sunsetLightMinutes: Int,
    val notes: String
)

@Serializable
@Entity(tableName = "focus_sessions")
data class FocusSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateKey: String,
    val timestampMs: Long,
    val focusMode: String,
    val durationMinutes: Int,
    val subject: String
)

@Serializable
@Entity(tableName = "mood_diary_entries")
data class MoodDiaryEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val dateKey: String,
    val sourceApp: String,
    val moodScore: Int, // Supports 1..5 or 1..10 seamlessly
    val moodLabel: String,
    val diaryText: String,
    val tags: String,
    // Moodiary rich extensions
    val photoPath: String = "",
    val energyScore: Int = 5,
    val weatherTag: String = ""
)

@Serializable
@Entity(tableName = "companion_messages")
data class CompanionMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val isUser: Boolean,
    val text: String,
    val modelUsed: String,
    val emotionTag: String,
    val councilNotes: String = "",
    val imagePath: String = "",
    val replyToId: Long = 0L,
    val replyPreviewText: String = "",
    val replySenderName: String = "",
    val reactionsCsv: String = "",
    val isPinned: Boolean = false,
    val isStarred: Boolean = false,
    val companionProfileId: String = "aria"
)

@Serializable
@Entity(tableName = "daily_habits")
data class DailyHabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val pillar: String,
    val subtitle: String,
    val durationMinutes: Int,
    val completedToday: Boolean = false,
    val energyTier: String,
    val lastCompletedDate: String = ""
)

@Serializable
@Entity(tableName = "memory_nodes")
data class MemoryNodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val category: String,
    val content: String,
    val tags: String,
    val importance: Int = 5,
    val embeddingCsv: String = "",
    val companionProfileId: String = "aria"
)

@Serializable
@Entity(tableName = "music_tracks")
data class MusicTrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val title: String,
    val artist: String,
    val album: String,
    val sourcePackage: String,
    val inferredVibe: String
)

@Serializable
@Entity(tableName = "feed_posts")
data class FeedPostEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val author: String,
    val caption: String,
    val imageUri: String,
    val moodTag: String,
    val ariaReflection: String,
    val liked: Boolean = false
)

// ── Chompass + FitBuddy: Nutrition & Fitness ──────────────────────────────────

@Serializable
@Entity(tableName = "nutrition_meals")
data class MealLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateKey: String,
    val timestampMs: Long,
    val mealType: String, // Breakfast, Lunch, Dinner, Snack, Water
    val foodName: String,
    val calories: Int,
    val proteinG: Int = 0,
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val waterMl: Int = 0,
    val photoPath: String = "",
    val notes: String = ""
)

@Serializable
@Entity(tableName = "fitness_workouts")
data class WorkoutLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateKey: String,
    val timestampMs: Long,
    val activityType: String, // Walking, Strength, Mobility, Cardio, Yoga, Cycling
    val durationMinutes: Int,
    val caloriesBurned: Int,
    val intensity: String = "Moderate", // Light, Moderate, Intense
    val notes: String = ""
)

// ── openScale: Body Weight & Composition Metrics ──────────────────────────────

@Serializable
@Entity(tableName = "body_measurements")
data class BodyMeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateKey: String,
    val timestampMs: Long,
    val weightKg: Float,
    val heightCm: Float = 172f,
    val bmi: Float = 0f,
    val bodyFatPercent: Float = 0f,
    val musclePercent: Float = 0f,
    val waterPercent: Float = 0f,
    val waistCm: Float = 0f,
    val source: String = "manual", // manual, ble_scale
    val notes: String = ""
)

// ── Perfice: Custom Self-Trackers & Entries ───────────────────────────────────

@Serializable
@Entity(tableName = "custom_trackers")
data class CustomTrackerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val unit: String = "",
    val valueType: String = "NUMBER", // NUMBER, SCALE_10, BOOLEAN
    val dailyGoal: Float = 0f,
    val active: Boolean = true
)

@Serializable
@Entity(tableName = "custom_tracker_entries")
data class CustomTrackerEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackerId: Long,
    val trackerName: String,
    val numericValue: Float,
    val note: String = "",
    val dateKey: String,
    val timestampMs: Long
)
