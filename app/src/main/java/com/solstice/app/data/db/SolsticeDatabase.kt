package com.solstice.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 6,
    exportSchema = false
)
abstract class SolsticeDatabase : RoomDatabase() {
    abstract fun dao(): SolsticeDao

    companion object {
        @Volatile
        private var INSTANCE: SolsticeDatabase? = null

        /** Non-destructive v4 -> v5 migration preserving 100% of existing messages, voice notes, and memories. */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE companion_messages ADD COLUMN replyToId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE companion_messages ADD COLUMN replyPreviewText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE companion_messages ADD COLUMN replySenderName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE companion_messages ADD COLUMN reactionsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE companion_messages ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE companion_messages ADD COLUMN isStarred INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Non-destructive v5 -> v6 migration isolating every companion's messages & memories cleanly by companionProfileId. */
        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE companion_messages ADD COLUMN companionProfileId TEXT NOT NULL DEFAULT 'aria'")
                db.execSQL("ALTER TABLE memory_nodes ADD COLUMN companionProfileId TEXT NOT NULL DEFAULT 'aria'")
            }
        }

        fun getInstance(context: Context): SolsticeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SolsticeDatabase::class.java,
                    "solstice_local.db"
                )
                    .addMigrations(MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
