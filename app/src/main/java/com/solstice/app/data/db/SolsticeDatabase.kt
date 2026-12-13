package com.solstice.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BodyScanEntity::class,
        MedicationEntity::class,
        MedicationLogEntity::class,
        RehabSessionEntity::class,
        SleepLogEntity::class,
        FocusSessionEntity::class,
        MoodDiaryEntryEntity::class,
        CompanionMessageEntity::class,
        DailyHabitEntity::class,
        MemoryNodeEntity::class,
        MusicTrackEntity::class,
        FeedPostEntity::class,
        MealLogEntity::class,
        WorkoutLogEntity::class,
        BodyMeasurementEntity::class,
        CustomTrackerEntity::class,
        CustomTrackerEntryEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class SolsticeDatabase : RoomDatabase() {
    abstract fun dao(): SolsticeDao

    companion object {
        @Volatile
        private var INSTANCE: SolsticeDatabase? = null

        fun getInstance(context: Context): SolsticeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SolsticeDatabase::class.java,
                    "solstice_local.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { INSTANCE = it }
            }
        }
    }
}
