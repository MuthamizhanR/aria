package com.solstice.app.viewmodel

import com.solstice.app.data.db.BodyMeasurementEntity
import com.solstice.app.data.db.BodyScanEntity
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.db.CustomTrackerEntity
import com.solstice.app.data.db.CustomTrackerEntryEntity
import com.solstice.app.data.db.DailyHabitEntity
import com.solstice.app.data.db.FeedPostEntity
import com.solstice.app.data.db.FocusSessionEntity
import com.solstice.app.data.db.MealLogEntity
import com.solstice.app.data.db.MedicationEntity
import com.solstice.app.data.db.MedicationLogEntity
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.MoodDiaryEntryEntity
import com.solstice.app.data.db.MusicTrackEntity
import com.solstice.app.data.db.RehabSessionEntity
import com.solstice.app.data.db.SleepLogEntity
import com.solstice.app.data.db.WorkoutLogEntity
import com.solstice.app.data.prefs.UserProfileSettings
import com.solstice.app.domain.AriaMoodState
import com.solstice.app.domain.CircadianEngine
import com.solstice.app.domain.CircadianSummary
import com.solstice.app.domain.CompanionPersonaMode
import com.solstice.app.domain.CorrelationInsight
import com.solstice.app.domain.DailyPhoneUsageSummary
import com.solstice.app.domain.DosezyAdherenceSummary
import com.solstice.app.domain.InferredLifeProfile
import com.solstice.app.domain.NutritionDailySummary
import com.solstice.app.domain.RelationshipRhythmReport
import com.solstice.app.domain.ScaleTrendSummary
import com.solstice.app.domain.WholeLifeContextBuilder

data class SolsticeUiState(
    val settings: UserProfileSettings = UserProfileSettings(),
    val darkTheme: Boolean = true,
    val scans: List<BodyScanEntity> = emptyList(),
    val medications: List<MedicationEntity> = emptyList(),
    val medicationLogs: List<MedicationLogEntity> = emptyList(),
    val rehabSessions: List<RehabSessionEntity> = emptyList(),
    val sleepLogs: List<SleepLogEntity> = emptyList(),
    val focusSessions: List<FocusSessionEntity> = emptyList(),
    val moodEntries: List<MoodDiaryEntryEntity> = emptyList(),
    val companionMessages: List<CompanionMessageEntity> = emptyList(),
    val habits: List<DailyHabitEntity> = emptyList(),
    val memories: List<MemoryNodeEntity> = emptyList(),
    val musicTracks: List<MusicTrackEntity> = emptyList(),
    val feedPosts: List<FeedPostEntity> = emptyList(),
    // Remodeled wellness suite tables
    val mealLogs: List<MealLogEntity> = emptyList(),
    val workoutLogs: List<WorkoutLogEntity> = emptyList(),
    val bodyMeasurements: List<BodyMeasurementEntity> = emptyList(),
    val customTrackers: List<CustomTrackerEntity> = emptyList(),
    val customTrackerEntries: List<CustomTrackerEntryEntity> = emptyList(),
    // Computed live intelligence
    val circadian: CircadianSummary = CircadianEngine.analyze(emptyList(), null, 23, 18, 15),
    val phoneUsage: DailyPhoneUsageSummary = DailyPhoneUsageSummary(),
    val personaMode: CompanionPersonaMode = CompanionPersonaMode.UNCONDITIONAL_PARTNER,
    val ariaMood: AriaMoodState = AriaMoodState(),
    val nutritionToday: NutritionDailySummary = NutritionDailySummary(),
    val scaleSummary: ScaleTrendSummary = ScaleTrendSummary(),
    val dosezySummary: DosezyAdherenceSummary = DosezyAdherenceSummary(),
    val relationshipRhythm: RelationshipRhythmReport = RelationshipRhythmReport(),
    val lifeProfile: InferredLifeProfile = InferredLifeProfile(),
    val correlations: List<CorrelationInsight> = emptyList(),
    val isLowMoodStreak: Boolean = false,
    val isAnalyzingScan: Boolean = false,
    val isAriaTyping: Boolean = false,
    val isSyncingDrive: Boolean = false,
    val isNotificationListenerEnabled: Boolean = false,
    val isAppUnlocked: Boolean = true,
    val availableNimModels: List<String> = emptyList(),
    val isFetchingNimModels: Boolean = false,
    val lastAriaReplyForSpeech: String? = null,
    val statusBanner: String? = null,
    val companionLifeSnapshot: com.solstice.app.domain.AriaLifeSnapshot = com.solstice.app.domain.AriaLifeSnapshot(
        presence = com.solstice.app.domain.AriaPresenceMode.ONLINE,
        statusLabel = "online",
        currentActivity = "",
        isAsleep = false,
        angerLevel = 0,
        angerReason = "",
        replyDelayMs = 1_500L,
        shouldLeaveOnRead = false
    ),
    val lastReadByCompanionMs: Long = 0L,
    val totalCompanionMessageCount: Int = 0,
    val hasMoreCompanionMessages: Boolean = false,
    val isLoadingOlderMessages: Boolean = false,
    val isPreviewingVoice: Boolean = false,
    val draftText: String = "",
    val replyingToMessage: CompanionMessageEntity? = null,
    val pinnedMessages: List<CompanionMessageEntity> = emptyList(),
    val starredMessages: List<CompanionMessageEntity> = emptyList(),
    val lockScreenCallReadiness: com.solstice.app.domain.LockScreenCallReadinessStatus = com.solstice.app.domain.LockScreenCallReadinessStatus(),
    val showLockScreenCallPromptBanner: Boolean = false,
    // Solstice v6.0 — Cloud Auth, Privacy Consent, Brick-by-Brick Relationship & Admin-Only CoT Relay
    val isVerifiedAdmin: Boolean = false,
    val cloudUserProfile: com.solstice.app.data.cloud.UserAccountProfileDoc? = null,
    val showPrivacyConsentDialog: Boolean = false,
    val relationshipProgress: com.solstice.app.domain.RelationshipProgressState = com.solstice.app.domain.RelationshipProgressState(),
    val latestMilestoneBanner: String? = null,
    val adminCotConfig: com.solstice.app.domain.AdminCotRelayConfig = com.solstice.app.domain.AdminCotRelayConfig(),
    val adminCotTraces: List<com.solstice.app.domain.AdminCotTraceEntry> = emptyList()
)

enum class AriaVideoCallMode {
    NONE,
    INCOMING_RINGING,
    ACTIVE
}

internal fun buildLiveContextSummary(state: SolsticeUiState): String =
    WholeLifeContextBuilder.buildForAria(state)
