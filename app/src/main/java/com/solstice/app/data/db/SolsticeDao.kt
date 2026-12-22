package com.solstice.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SolsticeDao {
    // Body Scans
    @Query("SELECT * FROM body_scans ORDER BY timestampMs DESC")
    fun observeBodyScans(): Flow<List<BodyScanEntity>>

    @Query("SELECT * FROM body_scans ORDER BY timestampMs DESC")
    suspend fun getAllBodyScans(): List<BodyScanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBodyScan(scan: BodyScanEntity): Long

    @Delete
    suspend fun deleteBodyScan(scan: BodyScanEntity)

    // Medications & Dosezy Adherence Logs
    @Query("SELECT * FROM medications WHERE active = 1 ORDER BY scheduleTime ASC")
    fun observeMedications(): Flow<List<MedicationEntity>>

    @Query("SELECT * FROM medications")
    suspend fun getAllMedications(): List<MedicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedication(med: MedicationEntity): Long

    @Update
    suspend fun updateMedication(med: MedicationEntity)

    @Delete
    suspend fun deleteMedication(med: MedicationEntity)

    @Query("UPDATE medications SET takenToday = 0, skippedToday = 0, snoozedUntilMs = 0 WHERE lastTakenDate != :todayDate")
    suspend fun resetDailyMedications(todayDate: String)

    @Query("SELECT * FROM medication_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeMedicationLogs(): Flow<List<MedicationLogEntity>>

    @Query("SELECT * FROM medication_logs ORDER BY timestampMs DESC")
    suspend fun getAllMedicationLogs(): List<MedicationLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedicationLog(log: MedicationLogEntity): Long

    // Rehab Sessions
    @Query("SELECT * FROM rehab_sessions ORDER BY timestampMs DESC")
    fun observeRehabSessions(): Flow<List<RehabSessionEntity>>

    @Query("SELECT * FROM rehab_sessions ORDER BY timestampMs DESC")
    suspend fun getAllRehabSessions(): List<RehabSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRehabSession(session: RehabSessionEntity): Long

    // Sleep Logs
    @Query("SELECT * FROM sleep_logs ORDER BY timestampMs DESC LIMIT 30")
    fun observeRecentSleepLogs(): Flow<List<SleepLogEntity>>

    @Query("SELECT * FROM sleep_logs ORDER BY timestampMs DESC")
    suspend fun getAllSleepLogs(): List<SleepLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSleepLog(log: SleepLogEntity): Long

    // Focus Sessions
    @Query("SELECT * FROM focus_sessions ORDER BY timestampMs DESC LIMIT 50")
    fun observeFocusSessions(): Flow<List<FocusSessionEntity>>

    @Query("SELECT * FROM focus_sessions ORDER BY timestampMs DESC")
    suspend fun getAllFocusSessions(): List<FocusSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFocusSession(session: FocusSessionEntity): Long

    // Moodiary Journal Entries
    @Query("SELECT * FROM mood_diary_entries ORDER BY timestampMs DESC LIMIT 250")
    fun observeMoodEntries(): Flow<List<MoodDiaryEntryEntity>>

    @Query("SELECT * FROM mood_diary_entries ORDER BY timestampMs DESC")
    suspend fun getAllMoodEntries(): List<MoodDiaryEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMoodEntries(entries: List<MoodDiaryEntryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMoodEntry(entry: MoodDiaryEntryEntity): Long

    @Delete
    suspend fun deleteMoodEntry(entry: MoodDiaryEntryEntity)

    // Companion Chat
    @Query("SELECT * FROM companion_messages ORDER BY timestampMs ASC")
    fun observeCompanionMessages(): Flow<List<CompanionMessageEntity>>

    @Query("SELECT * FROM (SELECT * FROM companion_messages ORDER BY timestampMs DESC LIMIT :limit) ORDER BY timestampMs ASC")
    fun observeRecentCompanionMessages(limit: Int): Flow<List<CompanionMessageEntity>>

    @Query("SELECT * FROM (SELECT * FROM companion_messages WHERE companionProfileId = :profileId ORDER BY timestampMs DESC LIMIT :limit) ORDER BY timestampMs ASC")
    fun observeRecentCompanionMessagesForProfile(profileId: String, limit: Int): Flow<List<CompanionMessageEntity>>

    @Query("SELECT COUNT(*) FROM companion_messages")
    fun observeCompanionMessageCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM companion_messages WHERE companionProfileId = :profileId")
    fun observeCompanionMessageCountForProfile(profileId: String): Flow<Int>

    @Query("SELECT * FROM companion_messages ORDER BY timestampMs ASC")
    suspend fun getAllCompanionMessages(): List<CompanionMessageEntity>

    @Query("SELECT * FROM companion_messages WHERE companionProfileId = :profileId ORDER BY timestampMs ASC")
    suspend fun getAllCompanionMessagesForProfile(profileId: String): List<CompanionMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCompanionMessage(msg: CompanionMessageEntity): Long

    @Query("SELECT * FROM companion_messages WHERE id = :id LIMIT 1")
    suspend fun getCompanionMessageById(id: Long): CompanionMessageEntity?

    @Query("UPDATE companion_messages SET text = :text WHERE id = :id")
    suspend fun updateCompanionMessageText(id: Long, text: String)

    @Query("UPDATE companion_messages SET reactionsCsv = :reactionsCsv WHERE id = :id")
    suspend fun updateCompanionMessageReactions(id: Long, reactionsCsv: String)

    @Query("UPDATE companion_messages SET isPinned = :pinned WHERE id = :id")
    suspend fun updateCompanionMessagePinned(id: Long, pinned: Boolean)

    @Query("UPDATE companion_messages SET isStarred = :starred WHERE id = :id")
    suspend fun updateCompanionMessageStarred(id: Long, starred: Boolean)

    @Query("SELECT * FROM companion_messages WHERE isPinned = 1 ORDER BY timestampMs DESC")
    fun observePinnedCompanionMessages(): Flow<List<CompanionMessageEntity>>

    @Query("SELECT * FROM companion_messages WHERE companionProfileId = :profileId AND isPinned = 1 ORDER BY timestampMs DESC")
    fun observePinnedCompanionMessagesForProfile(profileId: String): Flow<List<CompanionMessageEntity>>

    @Query("SELECT * FROM companion_messages WHERE isStarred = 1 ORDER BY timestampMs DESC")
    fun observeStarredCompanionMessages(): Flow<List<CompanionMessageEntity>>

    @Query("SELECT * FROM companion_messages WHERE companionProfileId = :profileId AND isStarred = 1 ORDER BY timestampMs DESC")
    fun observeStarredCompanionMessagesForProfile(profileId: String): Flow<List<CompanionMessageEntity>>

    @Query("SELECT * FROM companion_messages WHERE text LIKE '%' || :query || '%' ORDER BY timestampMs DESC LIMIT 200")
    suspend fun searchCompanionMessages(query: String): List<CompanionMessageEntity>

    @Query("SELECT * FROM companion_messages WHERE companionProfileId = :profileId AND text LIKE '%' || :query || '%' ORDER BY timestampMs DESC LIMIT 200")
    suspend fun searchCompanionMessagesForProfile(profileId: String, query: String): List<CompanionMessageEntity>

    @Delete
    suspend fun deleteCompanionMessage(msg: CompanionMessageEntity)

    @Query("DELETE FROM companion_messages")
    suspend fun clearCompanionMessages()

    @Query("DELETE FROM companion_messages WHERE companionProfileId = :profileId")
    suspend fun clearCompanionMessagesForProfile(profileId: String)

    // Daily Habits
    @Query("SELECT * FROM daily_habits ORDER BY id ASC")
    fun observeDailyHabits(): Flow<List<DailyHabitEntity>>

    @Query("SELECT * FROM daily_habits ORDER BY id ASC")
    suspend fun getAllDailyHabits(): List<DailyHabitEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDailyHabit(habit: DailyHabitEntity): Long

    @Update
    suspend fun updateDailyHabit(habit: DailyHabitEntity)

    @Delete
    suspend fun deleteDailyHabit(habit: DailyHabitEntity)

    @Query("UPDATE daily_habits SET completedToday = 0 WHERE lastCompletedDate != :todayDate")
    suspend fun resetDailyHabits(todayDate: String)

    // Digital Mind Memory Vault
    @Query("SELECT * FROM memory_nodes ORDER BY timestampMs DESC LIMIT 250")
    fun observeMemoryNodes(): Flow<List<MemoryNodeEntity>>

    @Query("SELECT * FROM memory_nodes ORDER BY timestampMs DESC")
    fun observeAllMemoryNodes(): Flow<List<MemoryNodeEntity>>

    @Query("SELECT * FROM memory_nodes WHERE companionProfileId = :profileId ORDER BY timestampMs DESC")
    fun observeAllMemoryNodesForProfile(profileId: String): Flow<List<MemoryNodeEntity>>

    @Query("SELECT * FROM memory_nodes ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentMemoryNodes(limit: Int = 250): List<MemoryNodeEntity>

    @Query("SELECT * FROM memory_nodes WHERE companionProfileId = :profileId ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentMemoryNodesForProfile(profileId: String, limit: Int = 250): List<MemoryNodeEntity>

    @Query("SELECT * FROM memory_nodes ORDER BY timestampMs DESC")
    suspend fun getAllMemoryNodes(): List<MemoryNodeEntity>

    @Query("SELECT * FROM memory_nodes WHERE companionProfileId = :profileId ORDER BY timestampMs DESC")
    suspend fun getAllMemoryNodesForProfile(profileId: String): List<MemoryNodeEntity>

    @Query("SELECT * FROM memory_nodes WHERE companionProfileId = :profileId AND embeddingCsv = '' ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getUnembeddedMemoryNodes(profileId: String, limit: Int = 20): List<MemoryNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemoryNode(node: MemoryNodeEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemoryNodes(nodes: List<MemoryNodeEntity>)

    @Update
    suspend fun updateMemoryNode(node: MemoryNodeEntity)

    @Delete
    suspend fun deleteMemoryNode(node: MemoryNodeEntity)

    // Real-Time Music History
    @Query("SELECT * FROM music_tracks ORDER BY timestampMs DESC LIMIT 50")
    fun observeRecentTracks(): Flow<List<MusicTrackEntity>>

    @Query("SELECT * FROM music_tracks ORDER BY timestampMs DESC")
    suspend fun getAllMusicTracks(): List<MusicTrackEntity>

    @Query("SELECT * FROM music_tracks ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLatestTrack(): MusicTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMusicTrack(track: MusicTrackEntity): Long

    // Built-in Mindful Feed & Sanctuary
    @Query("SELECT * FROM feed_posts ORDER BY timestampMs DESC")
    fun observeFeedPosts(): Flow<List<FeedPostEntity>>

    @Query("SELECT * FROM feed_posts ORDER BY timestampMs DESC")
    suspend fun getAllFeedPosts(): List<FeedPostEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeedPost(post: FeedPostEntity): Long

    @Update
    suspend fun updateFeedPost(post: FeedPostEntity)

    @Delete
    suspend fun deleteFeedPost(post: FeedPostEntity)

    // Chompass + FitBuddy: Meals & Workouts
    @Query("SELECT * FROM nutrition_meals ORDER BY timestampMs DESC LIMIT 250")
    fun observeMealLogs(): Flow<List<MealLogEntity>>

    @Query("SELECT * FROM nutrition_meals ORDER BY timestampMs DESC")
    suspend fun getAllMealLogs(): List<MealLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMealLog(meal: MealLogEntity): Long

    @Delete
    suspend fun deleteMealLog(meal: MealLogEntity)

    @Query("SELECT * FROM fitness_workouts ORDER BY timestampMs DESC LIMIT 150")
    fun observeWorkoutLogs(): Flow<List<WorkoutLogEntity>>

    @Query("SELECT * FROM fitness_workouts ORDER BY timestampMs DESC")
    suspend fun getAllWorkoutLogs(): List<WorkoutLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkoutLog(workout: WorkoutLogEntity): Long

    @Delete
    suspend fun deleteWorkoutLog(workout: WorkoutLogEntity)

    // openScale: Body Measurements
    @Query("SELECT * FROM body_measurements ORDER BY timestampMs DESC LIMIT 200")
    fun observeBodyMeasurements(): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurements ORDER BY timestampMs DESC")
    suspend fun getAllBodyMeasurements(): List<BodyMeasurementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBodyMeasurement(measurement: BodyMeasurementEntity): Long

    @Delete
    suspend fun deleteBodyMeasurement(measurement: BodyMeasurementEntity)

    // Perfice: Custom Trackers & Entries
    @Query("SELECT * FROM custom_trackers WHERE active = 1 ORDER BY id ASC")
    fun observeCustomTrackers(): Flow<List<CustomTrackerEntity>>

    @Query("SELECT * FROM custom_trackers ORDER BY id ASC")
    suspend fun getAllCustomTrackers(): List<CustomTrackerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomTracker(tracker: CustomTrackerEntity): Long

    @Delete
    suspend fun deleteCustomTracker(tracker: CustomTrackerEntity)

    @Query("SELECT * FROM custom_tracker_entries ORDER BY timestampMs DESC LIMIT 400")
    fun observeCustomTrackerEntries(): Flow<List<CustomTrackerEntryEntity>>

    @Query("SELECT * FROM custom_tracker_entries ORDER BY timestampMs DESC")
    suspend fun getAllCustomTrackerEntries(): List<CustomTrackerEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomTrackerEntry(entry: CustomTrackerEntryEntity): Long

    @Delete
    suspend fun deleteCustomTrackerEntry(entry: CustomTrackerEntryEntity)

    @Query("SELECT COUNT(*) FROM medications")
    suspend fun countMedications(): Int

    @Query("SELECT COUNT(*) FROM custom_trackers")
    suspend fun countCustomTrackers(): Int

    // Batch inserts for fast, low-memory encrypted vault restores (10k+ messages in <1s)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCompanionMessages(messages: List<CompanionMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMusicTracks(tracks: List<MusicTrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBodyScans(scans: List<BodyScanEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedications(meds: List<MedicationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedicationLogs(logs: List<MedicationLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRehabSessions(sessions: List<RehabSessionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSleepLogs(logs: List<SleepLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFocusSessions(sessions: List<FocusSessionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDailyHabits(habits: List<DailyHabitEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeedPosts(posts: List<FeedPostEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMealLogs(meals: List<MealLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkoutLogs(workouts: List<WorkoutLogEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBodyMeasurements(measurements: List<BodyMeasurementEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomTrackers(trackers: List<CustomTrackerEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomTrackerEntries(entries: List<CustomTrackerEntryEntity>)
}
