package com.solstice.app.viewmodel

import android.accounts.Account
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.solstice.app.SolsticeApplication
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
import com.solstice.app.data.prefs.AriaAvatar
import com.solstice.app.data.prefs.AriaWarmthStyle
import com.solstice.app.data.prefs.UserProfileSettings
import com.solstice.app.domain.AriaConversationEngine
import com.solstice.app.domain.AriaIdentityShield
import com.solstice.app.domain.AriaMoodEngine
import com.solstice.app.domain.CircadianEngine
import com.solstice.app.domain.CompanionPersonaMode
import com.solstice.app.domain.ConversationalAutoLogger
import com.solstice.app.domain.DailyPhoneUsageSummary
import com.solstice.app.domain.EncryptedDriveVault
import com.solstice.app.domain.LongTermMemoryEngine
import com.solstice.app.domain.MemoryVaultEngine
import com.solstice.app.domain.MoodDiaryImporter
import com.solstice.app.domain.MoodiaryMcpConnector
import com.solstice.app.domain.OnDeviceScanAnalyzer
import com.solstice.app.domain.PerficeCorrelationEngine
import com.solstice.app.domain.PersonaProfileEngine
import com.solstice.app.domain.PhoneUsageTracker
import com.solstice.app.domain.QuickMealPreset
import com.solstice.app.domain.RelationshipRhythmEngine
import com.solstice.app.domain.WebSearchAndReelsEngine
import com.solstice.app.domain.WellnessSummariesEngine
import com.solstice.app.domain.WholeLifeContextBuilder
import com.solstice.app.service.DriveAutoBackupWorker
import com.solstice.app.domain.AriaCharacterBible
import com.solstice.app.domain.AriaCuriosityEngine
import com.solstice.app.service.MedicationReminderWorker
import com.solstice.app.service.ProactiveAriaWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class SolsticeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SolsticeApplication
    private val dao = app.database.dao()
    private val prefs = app.preferences
    private val nim = app.nimClient
    private val companionRepository = com.solstice.app.data.repository.CompanionRepository(dao, nim)
    private val cloudRepository = com.solstice.app.data.cloud.SolsticeCloudRepository(app)
    private val cloudSyncController by lazy {
        com.solstice.app.viewmodel.controllers.CloudSyncController(
            appContext = app,
            dao = dao,
            cloudRepository = cloudRepository,
            scope = viewModelScope,
            onStatusMessage = { msg -> _statusBanner.value = msg }
        )
    }
    private val callTelecomController by lazy {
        com.solstice.app.viewmodel.controllers.CallTelecomController(app)
    }
    private val activeProfileIdFlow = prefs.settings
        .map { it.companionProfileId.trim().lowercase().ifBlank { "aria" } }
        .distinctUntilChanged()

    private val _currentFirebaseUser = MutableStateFlow<com.google.firebase.auth.FirebaseUser?>(null)
    private val _cloudUserProfile = MutableStateFlow<com.solstice.app.data.cloud.UserAccountProfileDoc?>(null)
    private val _cloudCompanionStates = MutableStateFlow<Map<String, com.solstice.app.data.cloud.CompanionRelationshipDoc>>(emptyMap())
    private val _localRelationshipOverrides = MutableStateFlow<Map<String, com.solstice.app.domain.RelationshipProgressState>>(emptyMap())
    private val _latestMilestoneBanner = MutableStateFlow<String?>(null)
    private val _adminCotConfig = MutableStateFlow(com.solstice.app.domain.AdminCotRelayEngine.loadConfig(app))
    private val _adminCotTraces = MutableStateFlow<List<com.solstice.app.domain.AdminCotTraceEntry>>(emptyList())
    private var cloudProfileJob: Job? = null
    private var cloudCompanionsJob: Job? = null
    private var adminTracesJob: Job? = null

    private val _isAnalyzingScan = MutableStateFlow(false)
    private val _isAriaTyping = MutableStateFlow(false)
    private val _isSyncingDrive = MutableStateFlow(false)
    private val _statusBanner = MutableStateFlow<String?>(null)
    private val _isNotificationListenerEnabled = MutableStateFlow(checkNotificationListenerEnabled())
    private val _phoneUsage = MutableStateFlow(DailyPhoneUsageSummary())
    private val _isAppUnlocked = MutableStateFlow(!prefs.settings.value.appLockEnabled)
    private val _lastAriaReplyForSpeech = MutableStateFlow<String?>(null)
    private val _availableNimModels = MutableStateFlow<List<String>>(emptyList())
    private val _isFetchingNimModels = MutableStateFlow(false)
    private val _presenceTick = MutableStateFlow(System.currentTimeMillis())
    private var seenFollowUpJob: Job? = null
    private var replyPipelineJob: Job? = null
    private val pendingBurstMessages = mutableListOf<String>()
    private val pendingBurstNotes = mutableListOf<String>()
    @Volatile
    private var lastInsertedUserMessageId: Long = 0L
    @Volatile
    private var isCheckingOfflineCatchUp: Boolean = false

    private val _identityPack = MutableStateFlow(com.solstice.app.data.AriaIdentityPackManager.loadState(app))
    val identityPack: StateFlow<com.solstice.app.data.AriaIdentityPackState> = _identityPack

    private val _videoCallMode = MutableStateFlow(AriaVideoCallMode.NONE)
    val videoCallMode: StateFlow<AriaVideoCallMode> = _videoCallMode

    private val _pendingDriveAuthIntent = MutableStateFlow<Intent?>(null)
    val pendingDriveAuthIntent: StateFlow<Intent?> = _pendingDriveAuthIntent
    private var pendingDriveAction: String? = null

    data class PendingVaultRecovery(
        val uri: Uri?,
        val errorMessage: String
    )

    private val _pendingVaultRecovery = MutableStateFlow<PendingVaultRecovery?>(null)
    val pendingVaultRecovery: StateFlow<PendingVaultRecovery?> = _pendingVaultRecovery

    private val _updateState = MutableStateFlow<com.solstice.app.domain.AppUpdateState>(
        com.solstice.app.domain.AppUpdateState.Idle
    )
    val updateState: StateFlow<com.solstice.app.domain.AppUpdateState> = _updateState
    private var updateJob: Job? = null

    private val _chatWindowSize = MutableStateFlow(com.solstice.app.data.repository.CompanionRepository.DEFAULT_PAGE_SIZE)
    private val _isLoadingOlderMessages = MutableStateFlow(false)
    private val _isPreviewingVoice = MutableStateFlow(false)
    private val _draftText = MutableStateFlow(prefs.getDraftForProfile(prefs.settings.value.companionProfileId))
    private val _replyingToMessage = MutableStateFlow<CompanionMessageEntity?>(null)
    private val _lockScreenCallReadiness = MutableStateFlow(com.solstice.app.domain.LockScreenCallReadiness.check(app))
    private val _showLockScreenCallPromptBanner = MutableStateFlow(false)

    private val chatAuxFlow = combine(
        _draftText,
        _replyingToMessage,
        companionRepository.observePinnedMessages(activeProfileIdFlow),
        companionRepository.observeStarredMessages(activeProfileIdFlow),
        combine(_lockScreenCallReadiness, _showLockScreenCallPromptBanner) { r, show -> r to show }
    ) { draft, replyTo, pinned, starred, (readiness, showBanner) ->
        ChatAuxState(draft, replyTo, pinned, starred, readiness, showBanner)
    }

    private val v6CloudFlow = combine(
        _currentFirebaseUser,
        _cloudUserProfile,
        combine(_cloudCompanionStates, _localRelationshipOverrides) { c, l -> c to l },
        _latestMilestoneBanner,
        combine(_adminCotConfig, _adminCotTraces) { cfg, traces -> cfg to traces }
    ) { fbUser, cloudProfile, (cloudComps, localComps), milestone, (cotCfg, cotTraces) ->
        V6CloudBundle(
            firebaseUser = fbUser,
            cloudUserProfile = cloudProfile,
            cloudCompanionStates = cloudComps,
            localRelationshipOverrides = localComps,
            latestMilestoneBanner = milestone,
            adminCotConfig = cotCfg,
            adminCotTraces = cotTraces
        )
    }

    private val coreDbFlow = combine(
        dao.observeBodyScans(),
        dao.observeMedications(),
        dao.observeRehabSessions(),
        dao.observeRecentSleepLogs(),
        dao.observeMoodEntries()
    ) { scans, meds, rehab, sleep, moods ->
        CoreDbBundle(scans, meds, rehab, sleep, moods)
    }

    private val extraDbFlow = combine(
        dao.observeFocusSessions(),
        dao.observeMedicationLogs(),
        dao.observeDailyHabits()
    ) { focus, medLogs, habits ->
        ExtraDbBundle(focus, medLogs, habits)
    }

    private val mindDbFlow = combine(
        companionRepository.observePaginatedMessages(activeProfileIdFlow, _chatWindowSize),
        companionRepository.observeMessageCount(activeProfileIdFlow),
        companionRepository.observeAllMemories(activeProfileIdFlow),
        dao.observeRecentTracks(),
        dao.observeFeedPosts()
    ) { messages, totalCount, memories, tracks, posts ->
        if (_isLoadingOlderMessages.value) {
            _isLoadingOlderMessages.value = false
        }
        MindDbBundle(messages, totalCount, memories, tracks, posts)
    }

    private val wellnessDbFlow = combine(
        dao.observeMealLogs(),
        dao.observeWorkoutLogs(),
        dao.observeBodyMeasurements(),
        dao.observeCustomTrackers(),
        dao.observeCustomTrackerEntries()
    ) { meals, workouts, measurements, trackers, entries ->
        WellnessDbBundle(meals, workouts, measurements, trackers, entries)
    }

    private val runtimeFlagsFlow = combine(
        _isAnalyzingScan,
        _isAriaTyping,
        _isSyncingDrive,
        _statusBanner,
        combine(
            combine(_isNotificationListenerEnabled, _isAppUnlocked) { l, u -> l to u },
            combine(_availableNimModels, _isFetchingNimModels) { models, fetching -> models to fetching },
            combine(_isLoadingOlderMessages, _isPreviewingVoice) { loadingOld, previewing -> loadingOld to previewing }
        ) { lu, mf, lp -> Triple(lu, mf, lp) }
    ) { analyzing, typing, syncingDrive, banner, extras ->
        val (listenerOn, unlocked) = extras.first
        val (models, fetching) = extras.second
        val (loadingOlder, previewingVoice) = extras.third
        RuntimeFlags(analyzing, typing, syncingDrive, banner, listenerOn, unlocked, models, fetching, loadingOlder, previewingVoice)
    }

    /**
     * Heavy multi-table analytics run on Dispatchers.Default ONLY when DB tables, settings, or
     * phoneUsage change—completely decoupled from the 60-second presence heartbeat & typing ticks!
     */
    private val heavyAnalyticsFlow = combine(
        prefs.settings,
        combine(coreDbFlow, extraDbFlow) { c, e -> c to e },
        combine(mindDbFlow, wellnessDbFlow) { m, w -> m to w },
        _phoneUsage
    ) { settings, (core, extra), (mind, wellness), phoneUsage ->
        val latestMood = core.moods.firstOrNull()?.moodScore
        val circadian = CircadianEngine.analyze(
            recentLogs = core.sleep,
            latestMoodScore = latestMood,
            targetBedHour = settings.targetBedHour,
            sunsetHour = settings.sunsetHour,
            sunsetMinute = settings.sunsetMinute
        )
        val isLowMoodStreak = MoodDiaryImporter.hasLowMoodStreak(core.moods)
        val personaMode = PersonaProfileEngine.inferPersonaMode(
            settings = settings,
            recentMessages = mind.messages,
            recentMoods = core.moods,
            phoneUsage = phoneUsage
        )
        val ariaMood = AriaMoodEngine.compute(
            phoneUsage = phoneUsage,
            recentTracks = mind.tracks,
            circadian = circadian,
            isLowMoodStreak = isLowMoodStreak,
            personaMode = personaMode
        )
        val nutritionToday = WellnessSummariesEngine.computeNutritionToday(
            meals = wellness.meals,
            workouts = wellness.workouts,
            calorieGoal = settings.dailyCalorieGoal,
            proteinGoalG = settings.dailyProteinGoalG,
            waterGoalMl = settings.dailyWaterGoalMl
        )
        val scaleSummary = WellnessSummariesEngine.computeScaleSummary(
            measurements = wellness.measurements,
            goalWeightKg = settings.goalWeightKg
        )
        val dosezySummary = WellnessSummariesEngine.computeDosezySummary(
            medications = core.meds,
            logs = extra.medLogs
        )
        val relationshipRhythm = RelationshipRhythmEngine.analyze(mind.messages)
        val correlations = PerficeCorrelationEngine.discoverInsights(
            sleepLogs = core.sleep,
            moodEntries = core.moods,
            meals = wellness.meals,
            workouts = wellness.workouts,
            measurements = wellness.measurements,
            medicationLogs = extra.medLogs,
            customTrackers = wellness.trackers,
            customEntries = wellness.entries
        )
        val lifeProfile = LongTermMemoryEngine.inferLifeProfile(
            settings = settings,
            memories = mind.memories,
            messages = mind.messages,
            measurements = wellness.measurements,
            meals = wellness.meals,
            workouts = wellness.workouts,
            sleepLogs = core.sleep,
            moods = core.moods,
            medications = core.meds,
            rehabSessions = core.rehab
        )

        AnalyticsBundle(
            settings = settings,
            core = core,
            extra = extra,
            mind = mind,
            wellness = wellness,
            phoneUsage = phoneUsage,
            circadian = circadian,
            isLowMoodStreak = isLowMoodStreak,
            personaMode = personaMode,
            ariaMood = ariaMood,
            nutritionToday = nutritionToday,
            scaleSummary = scaleSummary,
            dosezySummary = dosezySummary,
            relationshipRhythm = relationshipRhythm,
            correlations = correlations,
            lifeProfile = lifeProfile
        )
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<SolsticeUiState> = combine(
        heavyAnalyticsFlow,
        runtimeFlagsFlow,
        _lastAriaReplyForSpeech,
        _presenceTick,
        combine(chatAuxFlow, v6CloudFlow) { aux, cloud -> aux to cloud }
    ) { a, flags, speech, presenceNowMs, (aux, cloud) ->
        val settings = a.settings
        val core = a.core
        val extra = a.extra
        val mind = a.mind
        val wellness = a.wellness
        val activeProfile = settings.companionProfileId.trim().lowercase().ifBlank { "aria" }

        val latestCompanionMsgMs = mind.messages.lastOrNull { !it.isUser }?.timestampMs ?: 0L
        if (latestCompanionMsgMs > 0L) {
            com.solstice.app.domain.AriaLifeStateEngine.syncInitialReadWatermark(
                context = app,
                profileId = activeProfile,
                latestCompanionMessageMs = latestCompanionMsgMs
            )
        }
        val companionLifeSnapshot = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(
            context = app,
            settings = settings,
            nowMs = presenceNowMs
        )
        val lastReadByCompanionMs = maxOf(
            companionLifeSnapshot.lastReadByCompanionMs,
            latestCompanionMsgMs
        )

        val fbUser = cloud.firebaseUser
        val isVerifiedAdmin = com.solstice.app.data.cloud.AdminPrivilegeGuard.isVerifiedAdmin(fbUser)
        val cloudProfile = cloud.cloudUserProfile
        // When Firebase Auth is signed in, enforce verified Firebase email strictly.
        // When running locally without Firebase sign-in (offline / sideloaded recovery mode),
        // preserve Aria's Wife Mode for the owner instead of downgrading her into a cold stranger!
        val effectiveOwnerEmail = fbUser?.email ?: settings.googleAccountEmail.ifBlank {
            if (activeProfile == "aria") com.solstice.app.data.cloud.AdminPrivilegeGuard.ARIA_OWNER_EMAIL else ""
        }
        val effectiveEmailVerified = if (fbUser != null) {
            fbUser.isEmailVerified
        } else {
            effectiveOwnerEmail.isNotBlank() && (
                activeProfile == "aria" ||
                    effectiveOwnerEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.ARIA_OWNER_EMAIL, ignoreCase = true) ||
                    effectiveOwnerEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.LUNA_OWNER_EMAIL, ignoreCase = true)
                )
        }
        val effectiveRelProgress = cloud.localRelationshipOverrides[activeProfile]
            ?: cloud.cloudCompanionStates[activeProfile]?.let {
                val parsed = com.solstice.app.domain.RelationshipProgressionEngine.fromCloudDoc(it)
                if (com.solstice.app.data.cloud.AdminPrivilegeGuard.canPreUnlockWifePersona(
                        effectiveOwnerEmail,
                        effectiveEmailVerified,
                        activeProfile
                    ) && !parsed.isWifeUnlocked
                ) {
                    com.solstice.app.domain.RelationshipProgressionEngine.defaultStateFor(
                        companionId = activeProfile,
                        userEmail = effectiveOwnerEmail,
                        emailVerified = effectiveEmailVerified,
                        adaptationSeed = cloudProfile?.adaptationSeed.orEmpty()
                    )
                } else parsed
            }
            ?: com.solstice.app.domain.RelationshipProgressionEngine.loadLocal(
                context = app,
                uid = fbUser?.uid.orEmpty(),
                companionId = activeProfile,
                userEmail = effectiveOwnerEmail,
                emailVerified = effectiveEmailVerified,
                adaptationSeed = cloudProfile?.adaptationSeed.orEmpty()
            )

        SolsticeUiState(
            settings = settings,
            darkTheme = settings.darkTheme,
            scans = core.scans,
            medications = core.meds,
            medicationLogs = extra.medLogs,
            rehabSessions = core.rehab,
            sleepLogs = core.sleep,
            focusSessions = extra.focus,
            moodEntries = core.moods,
            companionMessages = mind.messages,
            habits = extra.habits,
            memories = mind.memories,
            musicTracks = mind.tracks,
            feedPosts = mind.posts,
            mealLogs = wellness.meals,
            workoutLogs = wellness.workouts,
            bodyMeasurements = wellness.measurements,
            customTrackers = wellness.trackers,
            customTrackerEntries = wellness.entries,
            circadian = a.circadian,
            phoneUsage = a.phoneUsage,
            personaMode = a.personaMode,
            ariaMood = a.ariaMood,
            nutritionToday = a.nutritionToday,
            scaleSummary = a.scaleSummary,
            dosezySummary = a.dosezySummary,
            relationshipRhythm = a.relationshipRhythm,
            lifeProfile = a.lifeProfile,
            correlations = a.correlations,
            isLowMoodStreak = a.isLowMoodStreak,
            isAnalyzingScan = flags.analyzing,
            isAriaTyping = flags.typing,
            isSyncingDrive = flags.syncingDrive,
            isNotificationListenerEnabled = flags.listenerOn,
            isAppUnlocked = flags.unlocked,
            availableNimModels = flags.nimModels,
            isFetchingNimModels = flags.fetchingModels,
            lastAriaReplyForSpeech = speech,
            statusBanner = flags.banner,
            companionLifeSnapshot = companionLifeSnapshot,
            lastReadByCompanionMs = lastReadByCompanionMs,
            totalCompanionMessageCount = mind.totalMessageCount,
            hasMoreCompanionMessages = mind.messages.size < mind.totalMessageCount,
            isLoadingOlderMessages = flags.loadingOlderMessages,
            isPreviewingVoice = flags.previewingVoice,
            draftText = aux.draftText,
            replyingToMessage = aux.replyingToMessage,
            pinnedMessages = aux.pinnedMessages,
            starredMessages = aux.starredMessages,
            lockScreenCallReadiness = aux.lockScreenCallReadiness,
            showLockScreenCallPromptBanner = aux.showLockScreenCallPromptBanner && !aux.lockScreenCallReadiness.isFullyReady,
            isVerifiedAdmin = isVerifiedAdmin,
            cloudUserProfile = cloudProfile,
            showPrivacyConsentDialog = cloudProfile != null && !cloudProfile.consentReviewed,
            relationshipProgress = effectiveRelProgress,
            latestMilestoneBanner = cloud.latestMilestoneBanner,
            adminCotConfig = if (isVerifiedAdmin) cloud.adminCotConfig else com.solstice.app.domain.AdminCotRelayConfig(),
            adminCotTraces = if (isVerifiedAdmin) cloud.adminCotTraces else emptyList()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SolsticeUiState())

    init {
        initializeAndResetDaily()
        refreshLiveSignals()
        startPresenceHeartbeat()
        maybeAutoCheckAppUpdate()
        callTelecomController.registerPhoneAccount()
    }

    private fun startPresenceHeartbeat() {
        viewModelScope.launch {
            while (true) {
                delay(60_000L)
                _presenceTick.value = System.currentTimeMillis()
                checkAndReplyToOfflineUnreadMessages()
            }
        }
    }

    private fun checkNotificationListenerEnabled(): Boolean = runCatching {
        val enabled = Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners").orEmpty()
        enabled.contains(app.packageName)
    }.getOrDefault(false)

    fun refreshLiveSignals() {
        _isNotificationListenerEnabled.value = checkNotificationListenerEnabled()
        _lockScreenCallReadiness.value = com.solstice.app.domain.LockScreenCallReadiness.check(app)
        val activeProfile = prefs.settings.value.companionProfileId
        if (_draftText.value.isEmpty()) {
            val savedDraft = prefs.getDraftForProfile(activeProfile)
            if (savedDraft.isNotEmpty()) _draftText.value = savedDraft
        }
        _presenceTick.value = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val usage = PhoneUsageTracker.readTodayUsage(app)
            _phoneUsage.value = usage
            val caughtUp = checkAndReplyToOfflineUnreadMessages()
            if (!caughtUp) {
                maybeSendSpontaneousReturnCheckIn(usage)
            }
        }
    }

    /**
     * Checks if the user left unread messages while the companion was asleep/offline.
     * The moment she wakes up or becomes free in her US timezone, flips ticks blue and
     * replies cohesively to every missed message in one batch!
     */
    suspend fun checkAndReplyToOfflineUnreadMessages(): Boolean {
        if (_isAriaTyping.value || isCheckingOfflineCatchUp) return false
        val currentSettings = prefs.settings.value
        val nowMs = System.currentTimeMillis()
        val lifeState = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, currentSettings, nowMs)
        if (lifeState.isUnavailableForInstantReply) return false

        val activePid = currentSettings.companionProfileId.trim().lowercase().ifBlank { "aria" }
        val messages = withContext(Dispatchers.IO) { dao.getAllCompanionMessagesForProfile(activePid) }
        val lastReadMs = com.solstice.app.domain.AriaLifeStateEngine.getLastReadByCompanionMs(app, activePid)
        val unread = com.solstice.app.domain.AriaLifeStateEngine.findUnreadOfflineMessages(messages, lastReadMs)
        if (unread.isEmpty()) return false

        isCheckingOfflineCatchUp = true
        return try {
            val pid = currentSettings.companionProfileId
            // Evaluate emotion & love across every message he sent while she was away
            unread.forEach { msg ->
                com.solstice.app.domain.AriaLifeStateEngine.evaluateUserMessageEmotion(
                    context = app,
                    userText = msg.text,
                    hoursSinceLastUserMessage = 0L,
                    settings = currentSettings
                )
            }
            val readNow = System.currentTimeMillis()
            com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(app, pid, readNow)
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, pid, readNow)
            _presenceTick.value = readNow

            val refreshedLife = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, currentSettings, readNow)
            val batchPrompt = com.solstice.app.domain.AriaLifeStateEngine.buildOfflineCatchUpPrompt(unread, refreshedLife)
            generateAriaReplyFor(
                trimmed = batchPrompt,
                state = uiState.value,
                isOfflineCatchUp = true
            )
            true
        } finally {
            isCheckingOfflineCatchUp = false
        }
    }

    private suspend fun maybeSendSpontaneousReturnCheckIn(usage: DailyPhoneUsageSummary) {
        val settings = prefs.settings.value
        if (!settings.proactiveCheckInsEnabled || !settings.onboardingCompleted) return
        val activePid = settings.companionProfileId.trim().lowercase().ifBlank { "aria" }
        val messages = dao.getAllCompanionMessagesForProfile(activePid)
        val last = messages.lastOrNull() ?: return
        val elapsedMs = System.currentTimeMillis() - last.timestampMs
        // Strict cooldown: at least 3 hours quiet, never stack after another spontaneous message or 2 companion messages in a row
        val lastTwoFromCompanion = messages.takeLast(2).let { it.size == 2 && it.all { m -> !m.isUser } }
        if (elapsedMs < 180 * 60_000L || last.modelUsed == "aria-spontaneous" || lastTwoFromCompanion) return

        val lifeNow = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, settings)
        if (lifeNow.isUnavailableForInstantReply || lifeNow.peakDistress >= 45) return

        val tracks = dao.getAllMusicTracks().take(8)
        val moods = dao.getAllMoodEntries().take(7)
        val sleep = dao.getAllSleepLogs().take(14)
        val memories = dao.getRecentMemoryNodesForProfile(activePid, 60)
        val pendingMed = dao.getAllMedications().firstOrNull { it.active && !it.takenToday && !it.skippedToday }
        val circadian = CircadianEngine.analyze(sleep, moods.firstOrNull()?.moodScore, settings.targetBedHour, settings.sunsetHour, settings.sunsetMinute)
        val personaMode = PersonaProfileEngine.inferPersonaMode(settings, messages, moods, usage)
        val ariaMood = AriaMoodEngine.compute(usage, tracks, circadian, MoodDiaryImporter.hasLowMoodStreak(moods), personaMode)
        val rhythm = RelationshipRhythmEngine.analyze(messages)
        val relState = uiState.value.relationshipProgress
        val companionLabel = settings.activeCompanionDisplayName
        val (fallbackTag, fallbackText) = AriaConversationEngine.generateSpontaneousText(
            userName = settings.userName,
            personaMode = personaMode,
            ariaMood = ariaMood,
            phoneUsage = usage,
            recentTracks = tracks,
            recentMessages = messages,
            memories = memories,
            pendingMedicationName = pendingMed?.name,
            companionName = companionLabel,
            isWifeUnlocked = relState.isWifeUnlocked
        )
        val charCtx = AriaCharacterBible.buildCharacterContext(
            recentMemories = memories,
            settings = settings,
            lifeSnapshot = lifeNow
        ) + "\n" + com.solstice.app.domain.AriaLifeStateEngine.buildPromptDirective(lifeNow)
        val lastUserMs = messages.lastOrNull { it.isUser }?.timestampMs ?: 0L
        val hoursSinceUser = if (lastUserMs > 0L) ((System.currentTimeMillis() - lastUserMs) / 3_600_000L).coerceAtLeast(0L) else 0L

        val llmText = if (settings.hasDedicatedChatApi) {
            nim.generateSpontaneousCheckIn(
                history = messages,
                settings = settings,
                personaMode = personaMode,
                ariaMood = ariaMood,
                rhythm = rhythm,
                lifeSnapshot = lifeNow,
                recalledMemories = memories.take(6).joinToString(" | ") { it.content.take(100) },
                recentTrackTitle = tracks.firstOrNull()?.title,
                hoursSinceUserTexted = hoursSinceUser,
                characterContext = charCtx
            ).getOrNull()?.first?.let { raw ->
                AriaIdentityShield.sanitizeOutboundReply(
                    rawReply = raw,
                    userMessage = "",
                    userName = settings.userName,
                    personaMode = personaMode,
                    companionName = companionLabel,
                    isWifeUnlocked = relState.isWifeUnlocked,
                    fallbackGenerator = { fallbackText }
                ).replace("||", " ").trim()
            }.orEmpty()
        } else ""

        val text = llmText.ifBlank { fallbackText }
        val tag = if (llmText.isNotBlank()) "spontaneous_live" else fallbackTag
        val sentAt = System.currentTimeMillis()
        dao.insertCompanionMessage(
            CompanionMessageEntity(
                timestampMs = sentAt,
                isUser = false,
                text = text,
                modelUsed = "aria-spontaneous",
                emotionTag = tag,
                companionProfileId = activePid
            )
        )
        com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, activePid, sentAt)
        _presenceTick.value = sentAt
    }

    fun unlockApp() {
        _isAppUnlocked.value = true
    }

    fun consumeLastAriaSpeech() {
        _lastAriaReplyForSpeech.value = null
    }

    private fun initializeAndResetDaily() {
        viewModelScope.launch(Dispatchers.IO) {
            val today = LocalDate.now().toString()
            if (prefs.settings.value.lastDailyResetDate != today) {
                dao.resetDailyMedications(today)
                dao.resetDailyHabits(today)
                prefs.update { it.copy(lastDailyResetDate = today) }
            }

            // Seed starter Perfice trackers if none exist yet
            if (dao.countCustomTrackers() == 0) {
                dao.insertCustomTracker(CustomTrackerEntity(name = "Focus Clarity", unit = "/10", valueType = "SCALE_10", dailyGoal = 8f))
                dao.insertCustomTracker(CustomTrackerEntity(name = "Caffeine Cups", unit = "cups", valueType = "NUMBER", dailyGoal = 2f))
                dao.insertCustomTracker(CustomTrackerEntity(name = "Outdoor Sunlight", unit = "min", valueType = "NUMBER", dailyGoal = 20f))
            }

            if (dao.countMedications() > 0) return@launch
            val now = System.currentTimeMillis()

            dao.insertMedication(
                MedicationEntity(
                    name = "Vitamin D3 + K2",
                    type = "SUPPLEMENT",
                    dosage = "2000 IU",
                    scheduleTime = "09:00",
                    withFood = true,
                    notes = "Supports bone remodeling & mood resilience",
                    streakDays = 2,
                    doseWindow = "MORNING",
                    remainingPills = 28
                )
            )
            dao.insertMedication(
                MedicationEntity(
                    name = "Calcium Citrate",
                    type = "SUPPLEMENT",
                    dosage = "500 mg",
                    scheduleTime = "13:00",
                    withFood = true,
                    notes = "Post-fracture mineral support",
                    streakDays = 2,
                    doseWindow = "AFTERNOON",
                    remainingPills = 24
                )
            )
            dao.insertMedication(
                MedicationEntity(
                    name = "Magnesium Glycinate",
                    type = "SUPPLEMENT",
                    dosage = "300 mg",
                    scheduleTime = "22:30",
                    withFood = false,
                    notes = "Calms nervous system & deepens recovery sleep",
                    streakDays = 3,
                    doseWindow = "BEDTIME",
                    remainingPills = 18
                )
            )
            dao.insertSleepLog(
                SleepLogEntity(
                    dateKey = LocalDate.now().minusDays(1).toString(),
                    timestampMs = now - 86_400_000L,
                    hoursSlept = 6.5f,
                    isAllNighter = false,
                    lastCaffeineHour = 14,
                    nsdrCompleted = true,
                    sunsetLightMinutes = 10,
                    notes = "Baseline circadian log"
                )
            )
            dao.insertDailyHabit(
                DailyHabitEntity(
                    title = "5-Min Gentle Fracture Mobility",
                    pillar = "HEALTH",
                    subtitle = "Zero-guilt micro-rehab — keep joint gliding safely",
                    durationMinutes = 5,
                    energyTier = "SURVIVAL"
                )
            )
            dao.insertDailyHabit(
                DailyHabitEntity(
                    title = "Hydrate 2.5L + Protein Anchor Meal",
                    pillar = "LOOKS",
                    subtitle = "Restores skin glow, strength & mental clarity",
                    durationMinutes = 10,
                    energyTier = "ANY"
                )
            )
            dao.insertDailyHabit(
                DailyHabitEntity(
                    title = "Golden Hour Sunset Pause",
                    pillar = "SLEEP",
                    subtitle = "10 min outdoor sunset light — reset cortisol & breathe",
                    durationMinutes = 10,
                    energyTier = "ANY"
                )
            )
            val starterPid = prefs.settings.value.companionProfileId.trim().lowercase().ifBlank { "aria" }
            dao.insertMemoryNode(
                MemoryNodeEntity(
                    timestampMs = now,
                    category = "IDENTITY_FACT",
                    content = "User wants to rebuild wellness, nutrition, sleep, medication consistency, and mental clarity with warmth and zero judgment.",
                    tags = "identity,goals,wellness",
                    importance = 10,
                    companionProfileId = starterPid
                )
            )
            dao.insertFeedPost(
                FeedPostEntity(
                    timestampMs = now,
                    author = "Solstice Sanctuary",
                    caption = "Your private mindful feed. Save photos, thoughts, and peaceful moments here anytime.",
                    imageUri = "",
                    moodTag = "Sunset Sanctuary",
                    ariaReflection = "Whenever life feels overwhelming, dump it here instead of doomscrolling."
                )
            )
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = now,
                    isUser = false,
                    text = "Hey! Just got a breather over here — how's your day going so far?",
                    modelUsed = "aria",
                    emotionTag = "warm",
                    companionProfileId = starterPid
                )
            )
        }
    }

    fun toggleDarkTheme() {
        prefs.update { it.copy(darkTheme = !it.darkTheme) }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun updateSettings(transform: (UserProfileSettings) -> UserProfileSettings) {
        val beforeAuto = prefs.settings.value.driveAutoBackupEnabled
        prefs.update(transform)
        val afterAuto = prefs.settings.value.driveAutoBackupEnabled
        if (beforeAuto != afterAuto) {
            if (afterAuto) DriveAutoBackupWorker.schedule(app) else DriveAutoBackupWorker.cancel(app)
        }
    }

    fun completeOnboarding(name: String, fractureSite: String) {
        prefs.update {
            it.copy(
                userName = name.trim().ifBlank { it.userName },
                fractureSite = fractureSite.trim().ifBlank { it.fractureSite },
                ariaWarmthStyle = AriaWarmthStyle.DEVOTED,
                onboardingCompleted = true
            )
        }
        _statusBanner.value = "Welcome to Solstice, ${name.trim().ifBlank { "Friend" }}!"
    }

    fun selectAvatar(avatar: AriaAvatar) {
        prefs.update { it.copy(selectedAvatar = avatar) }
        _statusBanner.value = "Aria switched to ${avatar.displayName}"
    }

    fun selectCompanionModel(modelId: String) {
        val clean = modelId.trim()
        if (clean.isEmpty()) return
        prefs.update { it.copy(companionModel = clean) }
        _statusBanner.value = "NIM Model set to ${com.solstice.app.domain.SmartNimModelRouter.friendlyNameFor(clean)}"
    }

    fun toggleSmartModelRouting(enabled: Boolean) {
        prefs.update { it.copy(smartModelRoutingEnabled = enabled) }
        _statusBanner.value = if (enabled) {
            "Auto-Switch by Message ON (fast pings + Nemotron 3 Ultra deep chat)"
        } else {
            "Locked strictly to ${com.solstice.app.domain.SmartNimModelRouter.friendlyNameFor(prefs.settings.value.companionModel)}"
        }
    }

    fun fetchLiveNimModels() {
        if (_isFetchingNimModels.value) return
        viewModelScope.launch {
            _isFetchingNimModels.value = true
            val res = nim.fetchAvailableModels(prefs.settings.value)
            res.onSuccess { models ->
                _availableNimModels.value = models
                _statusBanner.value = "Loaded ${models.size} live models from NVIDIA NIM"
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Could not fetch live NIM models"
            }
            _isFetchingNimModels.value = false
        }
    }

    fun testDedicatedChatApi() {
        viewModelScope.launch {
            _statusBanner.value = "Testing dedicated Chat API..."
            val res = nim.testConnection(uiState.value.settings)
            _statusBanner.value = res.fold(
                onSuccess = { it },
                onFailure = { it.message ?: "Chat API connection failed." }
            )
        }
    }

    // --- Chompass + FitBuddy: Nutrition & Fitness ---
    fun logQuickMealPreset(preset: QuickMealPreset) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertMealLog(
                MealLogEntity(
                    dateKey = WellnessSummariesEngine.todayKey(),
                    timestampMs = System.currentTimeMillis(),
                    mealType = preset.mealType,
                    foodName = preset.name,
                    calories = preset.calories,
                    proteinG = preset.proteinG,
                    carbsG = preset.carbsG,
                    fatG = preset.fatG
                )
            )
            _statusBanner.value = "Logged ${preset.name} (${preset.calories} kcal)"
        }
    }

    fun logCustomMeal(
        mealType: String,
        foodName: String,
        calories: Int,
        proteinG: Int,
        carbsG: Int,
        fatG: Int,
        waterMl: Int = 0,
        photoUri: Uri? = null,
        notes: String = ""
    ) {
        if (foodName.isBlank() && waterMl <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            val savedPath = photoUri?.let { copyUriToLocalFile(it, "meal_photos", "meal") }.orEmpty()
            dao.insertMealLog(
                MealLogEntity(
                    dateKey = WellnessSummariesEngine.todayKey(),
                    timestampMs = System.currentTimeMillis(),
                    mealType = mealType.ifBlank { "Meal" },
                    foodName = foodName.trim().ifBlank { "Water (${waterMl}ml)" },
                    calories = calories.coerceAtLeast(0),
                    proteinG = proteinG.coerceAtLeast(0),
                    carbsG = carbsG.coerceAtLeast(0),
                    fatG = fatG.coerceAtLeast(0),
                    waterMl = waterMl.coerceAtLeast(0),
                    photoPath = savedPath,
                    notes = notes.trim()
                )
            )
            _statusBanner.value = "Saved ${foodName.trim().ifBlank { "hydration" }}"
        }
    }

    fun logWaterGlass(ml: Int = 250) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertMealLog(
                MealLogEntity(
                    dateKey = WellnessSummariesEngine.todayKey(),
                    timestampMs = System.currentTimeMillis(),
                    mealType = "Water",
                    foodName = "Water Glass (+${ml}ml)",
                    calories = 0,
                    waterMl = ml
                )
            )
            _statusBanner.value = "+${ml}ml water logged"
        }
    }

    fun deleteMealLog(meal: MealLogEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteMealLog(meal) }
    }

    fun logWorkout(activityType: String, durationMinutes: Int, caloriesBurned: Int, intensity: String, notes: String) {
        if (durationMinutes <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertWorkoutLog(
                WorkoutLogEntity(
                    dateKey = WellnessSummariesEngine.todayKey(),
                    timestampMs = System.currentTimeMillis(),
                    activityType = activityType.ifBlank { "Walking" },
                    durationMinutes = durationMinutes.coerceIn(1, 480),
                    caloriesBurned = caloriesBurned.coerceAtLeast(0),
                    intensity = intensity,
                    notes = notes.trim()
                )
            )
            _statusBanner.value = "Logged $activityType (${durationMinutes}m · ${caloriesBurned} kcal)"
        }
    }

    fun deleteWorkoutLog(workout: WorkoutLogEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteWorkoutLog(workout) }
    }

    // --- openScale: Body Metrics ---
    fun logBodyMeasurement(
        weightKg: Float,
        bodyFatPercent: Float = 0f,
        musclePercent: Float = 0f,
        waterPercent: Float = 0f,
        waistCm: Float = 0f,
        source: String = "manual",
        notes: String = ""
    ) {
        if (weightKg <= 10f) return
        viewModelScope.launch(Dispatchers.IO) {
            val heightCm = prefs.settings.value.heightCm
            val bmi = WellnessSummariesEngine.computeBmi(weightKg, heightCm)
            dao.insertBodyMeasurement(
                BodyMeasurementEntity(
                    dateKey = WellnessSummariesEngine.todayKey(),
                    timestampMs = System.currentTimeMillis(),
                    weightKg = weightKg,
                    heightCm = heightCm,
                    bmi = bmi,
                    bodyFatPercent = bodyFatPercent.coerceIn(0f, 75f),
                    musclePercent = musclePercent.coerceIn(0f, 85f),
                    waterPercent = waterPercent.coerceIn(0f, 85f),
                    waistCm = waistCm.coerceIn(0f, 250f),
                    source = source,
                    notes = notes.trim()
                )
            )
            _statusBanner.value = "Saved weigh-in: ${"%.1f".format(weightKg)} kg (BMI ${"%.1f".format(bmi)})"
        }
    }

    fun deleteBodyMeasurement(measurement: BodyMeasurementEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteBodyMeasurement(measurement) }
    }

    // --- Perfice: Custom Trackers & Logs ---
    fun addCustomTracker(name: String, unit: String, valueType: String, dailyGoal: Float) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertCustomTracker(
                CustomTrackerEntity(
                    name = name.trim(),
                    unit = unit.trim(),
                    valueType = valueType,
                    dailyGoal = dailyGoal.coerceAtLeast(0f)
                )
            )
            _statusBanner.value = "Created tracker: ${name.trim()}"
        }
    }

    fun deleteCustomTracker(tracker: CustomTrackerEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteCustomTracker(tracker) }
    }

    fun logCustomTrackerEntry(tracker: CustomTrackerEntity, value: Float, note: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertCustomTrackerEntry(
                CustomTrackerEntryEntity(
                    trackerId = tracker.id,
                    trackerName = tracker.name,
                    numericValue = value,
                    note = note.trim(),
                    dateKey = WellnessSummariesEngine.todayKey(),
                    timestampMs = System.currentTimeMillis()
                )
            )
            _statusBanner.value = "Logged ${tracker.name}: ${if (value % 1f == 0f) value.toInt() else value} ${tracker.unit}".trim()
        }
    }

    fun deleteCustomTrackerEntry(entry: CustomTrackerEntryEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteCustomTrackerEntry(entry) }
    }

    // --- Habits ---
    fun toggleHabit(habit: DailyHabitEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val today = LocalDate.now().toString()
            val nowDone = !habit.completedToday
            dao.updateDailyHabit(
                habit.copy(
                    completedToday = nowDone,
                    lastCompletedDate = if (nowDone) today else ""
                )
            )
        }
    }

    fun addDailyHabit(title: String, pillar: String, subtitle: String, durationMinutes: Int) {
        if (title.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertDailyHabit(
                DailyHabitEntity(
                    title = title.trim(),
                    pillar = pillar,
                    subtitle = subtitle.trim().ifBlank { "Daily personal momentum" },
                    durationMinutes = durationMinutes.coerceIn(1, 120),
                    energyTier = "ANY"
                )
            )
            _statusBanner.value = "Added habit: ${title.trim()}"
        }
    }

    fun deleteDailyHabit(habit: DailyHabitEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteDailyHabit(habit) }
    }

    // --- Dosezy Accessible Medications ---
    fun toggleMedicationTaken(med: MedicationEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val today = LocalDate.now().toString()
            val nowTaken = !med.takenToday
            val alreadyCountedToday = med.lastTakenDate == today
            val nextStreak = when {
                nowTaken && !alreadyCountedToday -> med.streakDays + 1
                !nowTaken && alreadyCountedToday -> (med.streakDays - 1).coerceAtLeast(0)
                else -> med.streakDays
            }
            val nextRemaining = when {
                nowTaken && !alreadyCountedToday -> (med.remainingPills - 1).coerceAtLeast(0)
                !nowTaken && alreadyCountedToday -> med.remainingPills + 1
                else -> med.remainingPills
            }
            dao.updateMedication(
                med.copy(
                    takenToday = nowTaken,
                    skippedToday = false,
                    snoozedUntilMs = 0L,
                    streakDays = nextStreak,
                    remainingPills = nextRemaining,
                    lastTakenDate = if (nowTaken) today else ""
                )
            )
            if (nowTaken) {
                dao.insertMedicationLog(
                    MedicationLogEntity(
                        medicationId = med.id,
                        medicationName = med.name,
                        dateKey = today,
                        timestampMs = System.currentTimeMillis(),
                        status = "TAKEN"
                    )
                )
            }
        }
    }

    fun snoozeMedication15m(med: MedicationEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val untilMs = System.currentTimeMillis() + 15L * 60_000L
            dao.updateMedication(med.copy(snoozedUntilMs = untilMs, skippedToday = false))
            dao.insertMedicationLog(
                MedicationLogEntity(
                    medicationId = med.id,
                    medicationName = med.name,
                    dateKey = WellnessSummariesEngine.todayKey(),
                    timestampMs = System.currentTimeMillis(),
                    status = "SNOOZED"
                )
            )
            runCatching {
                val req = OneTimeWorkRequestBuilder<MedicationReminderWorker>()
                    .setInitialDelay(15, TimeUnit.MINUTES)
                    .build()
                WorkManager.getInstance(app).enqueue(req)
            }
            _statusBanner.value = "Snoozed ${med.name} for 15 minutes"
        }
    }

    fun skipMedicationToday(med: MedicationEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.updateMedication(med.copy(takenToday = false, skippedToday = true, snoozedUntilMs = 0L))
            dao.insertMedicationLog(
                MedicationLogEntity(
                    medicationId = med.id,
                    medicationName = med.name,
                    dateKey = WellnessSummariesEngine.todayKey(),
                    timestampMs = System.currentTimeMillis(),
                    status = "SKIPPED"
                )
            )
            _statusBanner.value = "Marked ${med.name} skipped for today"
        }
    }

    fun refillMedication(med: MedicationEntity, addPills: Int = 30) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.updateMedication(med.copy(remainingPills = med.remainingPills + addPills))
            _statusBanner.value = "Refilled ${med.name} (+$addPills doses)"
        }
    }

    fun addMedication(
        name: String,
        type: String,
        dosage: String,
        time: String,
        withFood: Boolean,
        notes: String,
        doseWindow: String = "MORNING",
        remainingPills: Int = 30
    ) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertMedication(
                MedicationEntity(
                    name = name.trim(),
                    type = type,
                    dosage = dosage.trim().ifBlank { "1 dose" },
                    scheduleTime = time.trim().ifBlank { "09:00" },
                    withFood = withFood,
                    notes = notes.trim(),
                    doseWindow = doseWindow,
                    remainingPills = remainingPills.coerceIn(1, 365)
                )
            )
            _statusBanner.value = "Saved ${name.trim()} ($doseWindow)"
        }
    }

    fun deleteMedication(med: MedicationEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteMedication(med) }
    }

    // --- Rehab ---
    fun logRehabSession(
        phase: String,
        isMicroFallback: Boolean,
        painBefore: Int,
        painAfter: Int,
        romDegrees: Int,
        completedCount: Int,
        totalCount: Int,
        durationMinutes: Int,
        notes: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertRehabSession(
                RehabSessionEntity(
                    timestampMs = System.currentTimeMillis(),
                    phase = phase,
                    fractureSite = uiState.value.settings.fractureSite,
                    isMicroRehabFallback = isMicroFallback,
                    painVasBefore = painBefore,
                    painVasAfter = painAfter,
                    romDegrees = romDegrees.coerceIn(0, 180),
                    completedExercisesCount = completedCount,
                    totalExercisesCount = totalCount,
                    durationMinutes = durationMinutes,
                    notes = notes
                )
            )
            MemoryVaultEngine.remember(
                dao, nim, uiState.value.settings,
                category = "HEALTH",
                content = "Completed fracture physio ($phase, micro=$isMicroFallback): $completedCount/$totalCount exercises, pain VAS $painBefore->$painAfter/10, ROM ${romDegrees}°.",
                tags = "rehab,fracture,physio",
                importance = 7
            )
            _statusBanner.value = if (isMicroFallback) {
                "5-min gentle micro-rehab logged & remembered!"
            } else {
                "Physiotherapy saved ($completedCount/$totalCount · VAS $painBefore→$painAfter)."
            }
        }
    }

    // --- Sleep & Focus ---
    fun logSleep(hoursSlept: Float, isAllNighter: Boolean, lastCaffeineHour: Int, nsdrDone: Boolean, sunsetMins: Int, notes: String) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertSleepLog(
                SleepLogEntity(
                    dateKey = LocalDate.now().toString(),
                    timestampMs = System.currentTimeMillis(),
                    hoursSlept = hoursSlept,
                    isAllNighter = isAllNighter,
                    lastCaffeineHour = lastCaffeineHour.coerceIn(0, 23),
                    nsdrCompleted = nsdrDone,
                    sunsetLightMinutes = sunsetMins,
                    notes = notes
                )
            )
            MemoryVaultEngine.remember(
                dao, nim, uiState.value.settings,
                category = "HEALTH",
                content = if (isAllNighter) "Pulled an all-nighter shift; activating gentle recovery." else "Slept ${"%.1f".format(hoursSlept)}h; caffeine cutoff ${lastCaffeineHour}:00; NSDR=$nsdrDone.",
                tags = "sleep,circadian",
                importance = 6
            )
            _statusBanner.value = if (isAllNighter) "All-nighter recovery protocol activated." else "Sleep logged (${"%.1f".format(hoursSlept)}h)."
        }
    }

    fun logFocusSession(modeLabel: String, durationMinutes: Int, subject: String) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertFocusSession(
                FocusSessionEntity(
                    dateKey = LocalDate.now().toString(),
                    timestampMs = System.currentTimeMillis(),
                    focusMode = modeLabel,
                    durationMinutes = durationMinutes,
                    subject = subject.trim().ifBlank { "Deep Focus Block" }
                )
            )
            _statusBanner.value = "Completed ${durationMinutes}m focus block!"
        }
    }

    // --- Moodiary Rich Journal ---
    fun logQuickMood(score: Int, diaryText: String) {
        logRichMoodEntry(score = score, diaryText = diaryText, tags = "check-in", energyScore = 6, weatherTag = "", photoUri = null)
    }

    fun logRichMoodEntry(
        score: Int,
        diaryText: String,
        tags: String,
        energyScore: Int,
        weatherTag: String,
        photoUri: Uri?
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val normalized5 = if (score > 5) ((score + 1) / 2).coerceIn(1, 5) else score.coerceIn(1, 5)
            val label = MoodDiaryImporter.labelForScore(normalized5)
            val photoPath = photoUri?.let { copyUriToLocalFile(it, "moodiary_photos", "mood") }.orEmpty()
            dao.insertMoodEntry(
                MoodDiaryEntryEntity(
                    timestampMs = System.currentTimeMillis(),
                    dateKey = LocalDate.now().toString(),
                    sourceApp = "Solstice Moodiary",
                    moodScore = score.coerceIn(1, 10),
                    moodLabel = label,
                    diaryText = diaryText.trim().ifBlank { "Mood journal check-in: $label" },
                    tags = tags.trim().ifBlank { "journal" },
                    photoPath = photoPath,
                    energyScore = energyScore.coerceIn(1, 10),
                    weatherTag = weatherTag.trim()
                )
            )
            MemoryVaultEngine.remember(
                dao, nim, uiState.value.settings,
                category = "MOODIARY",
                content = "Moodiary ($label, energy $energyScore/10): ${diaryText.trim().ifBlank { label }}",
                tags = "moodiary,$label,$tags",
                importance = 8
            )
            _statusBanner.value = "Moodiary entry saved ($label)"
        }
    }

    fun deleteMoodEntry(entry: MoodDiaryEntryEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteMoodEntry(entry) }
    }

    fun importMoodDiaryUri(uri: Uri) {
        viewModelScope.launch {
            _statusBanner.value = "Importing Moodiary backup..."
            val result = withContext(Dispatchers.IO) {
                runCatching { MoodiaryMcpConnector.importMoodiaryZipOrFile(app, uri) }
            }
            result.onSuccess { imported ->
                if (imported.entries.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        dao.insertMoodEntries(imported.entries)
                        imported.entries.take(25).forEach { entry ->
                            MemoryVaultEngine.remember(
                                dao, nim, uiState.value.settings,
                                category = "MOODIARY",
                                content = "${entry.dateKey} (${entry.moodLabel}): ${entry.diaryText}",
                                tags = "moodiary,${entry.moodLabel},${entry.tags}",
                                importance = 8
                            )
                        }
                    }
                    prefs.update { it.copy(connectedMoodApp = imported.sourceApp) }
                }
                _statusBanner.value = imported.summary
            }.onFailure { err ->
                _statusBanner.value = "Moodiary import failed: ${err.message}"
            }
        }
    }

    fun syncMoodiaryLocalMcp() {
        viewModelScope.launch {
            val url = uiState.value.settings.moodiaryMcpUrl
            _statusBanner.value = "Connecting to Moodiary Local MCP ($url)..."
            val res = MoodiaryMcpConnector.syncFromLocalMcp(url)
            res.onSuccess { imported ->
                withContext(Dispatchers.IO) {
                    dao.insertMoodEntries(imported.entries)
                }
                prefs.update { it.copy(connectedMoodApp = "Moodiary (Local MCP Live)") }
                _statusBanner.value = imported.summary
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Could not reach Moodiary MCP."
            }
        }
    }

    fun importSharedMoodText(rawText: String) {
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) {
                MoodDiaryImporter.parseText(rawText, "Moodiary (Shared)")
            }
            if (imported.entries.isNotEmpty()) {
                withContext(Dispatchers.IO) { dao.insertMoodEntries(imported.entries) }
                prefs.update { it.copy(connectedMoodApp = imported.sourceApp) }
                _statusBanner.value = imported.summary
            }
        }
    }

    // --- Sanctuary, Memory Vault & Google Drive Storage ---
    fun importGooglePhotoToMemory(uri: Uri) {
        viewModelScope.launch {
            _statusBanner.value = "Saving your photo memory..."
            withContext(Dispatchers.IO) {
                runCatching {
                    val filePath = copyUriToLocalFile(uri, "photo_memories", "mem")
                    val desc = "A cherished personal photo saved on ${LocalDate.now()}."
                    dao.insertFeedPost(
                        FeedPostEntity(
                            timestampMs = System.currentTimeMillis(),
                            author = "Photo Memory",
                            caption = desc,
                            imageUri = filePath,
                            moodTag = "Cherished Memory",
                            ariaReflection = "I've tucked this moment safely inside our memories so we never lose it."
                        )
                    )
                    MemoryVaultEngine.remember(
                        dao, nim, uiState.value.settings,
                        category = "PHOTO_MEMORY",
                        content = "Photo memory: $desc",
                        tags = "photos,memory",
                        importance = 9
                    )
                    _statusBanner.value = "Photo memory saved safely!"
                }.onFailure {
                    _statusBanner.value = "Could not import photo: ${it.message}"
                }
            }
        }
    }

    fun logSanctuaryThoughtOrSearch(queryText: String, isPrivateReflection: Boolean) {
        val clean = queryText.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val tag = if (isPrivateReflection) "Private Sanctuary Thought" else "Curiosity & Note"
            val reflection = if (uiState.value.personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER) {
                "I heard this thought and tucked it gently into my heart—no judgment, just warmth and unconditional love."
            } else {
                "Saved this note safely in your private sanctuary so you can revisit it anytime."
            }
            dao.insertFeedPost(
                FeedPostEntity(
                    timestampMs = System.currentTimeMillis(),
                    author = "You · $tag",
                    caption = clean,
                    imageUri = "",
                    moodTag = tag,
                    ariaReflection = reflection
                )
            )
            MemoryVaultEngine.remember(
                dao, nim, uiState.value.settings,
                category = "SEARCH_THOUGHT",
                content = "$tag: $clean",
                tags = "sanctuary,private",
                importance = 7
            )
            _statusBanner.value = "Saved to your Sanctuary Feed & Memories."
        }
    }

    fun toggleFeedLike(post: FeedPostEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.updateFeedPost(post.copy(liked = !post.liked)) }
    }

    fun deleteFeedPost(post: FeedPostEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteFeedPost(post) }
    }

    fun updateMemoryNode(node: MemoryNodeEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.updateMemoryNode(node)
            _statusBanner.value = "Memory updated."
        }
    }

    fun deleteMemoryNode(node: MemoryNodeEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteMemoryNode(node)
            _statusBanner.value = "Memory removed."
        }
    }

    private fun effectiveSyncPassphrase(settings: UserProfileSettings): String {
        val custom = settings.driveVaultPassphrase.trim()
        if (custom.length >= 6) return custom
        val acct = settings.googleAccountEmail.trim().lowercase()
        return if (acct.isNotBlank()) "aria-drive-$acct" else "aria-solstice-auto-sync-v5"
    }

    /**
     * Builds an ordered list of candidate passphrases so encrypted backups created under a previous
     * install (with or without Google Sign-In active) decrypt automatically without throwing errors.
     */
    private fun buildCandidateSyncPassphrases(
        settings: UserProfileSettings,
        overridePassphrase: String? = null
    ): List<String> {
        val candidates = linkedSetOf<String>()
        if (!overridePassphrase.isNullOrBlank()) {
            candidates += overridePassphrase
            candidates += overridePassphrase.trim()
            if (overridePassphrase.contains("@") && !overridePassphrase.trim().startsWith("aria-drive-")) {
                candidates += "aria-drive-${overridePassphrase.trim().lowercase()}"
            }
        }
        val savedCustom = settings.driveVaultPassphrase
        if (savedCustom.isNotBlank()) {
            candidates += savedCustom
            candidates += savedCustom.trim()
        }
        val fbEmail = _currentFirebaseUser.value?.email?.trim()?.lowercase().orEmpty()
        if (fbEmail.isNotBlank()) {
            candidates += "aria-drive-$fbEmail"
        }
        val acct = settings.googleAccountEmail.trim().lowercase()
        if (acct.isNotBlank()) {
            candidates += "aria-drive-$acct"
        }
        // Standard auto-sync passphrases used across Solstice versions
        candidates += "aria-solstice-auto-sync-v5"
        candidates += "aria-drive-${com.solstice.app.data.cloud.AdminPrivilegeGuard.ARIA_OWNER_EMAIL}"
        candidates += "aria-drive-${com.solstice.app.data.cloud.AdminPrivilegeGuard.LUNA_OWNER_EMAIL}"
        candidates += "aria-solstice-auto-sync-v4"
        candidates += "aria-solstice-auto-sync-v3"
        return candidates.filter { it.length >= 6 }
    }

    private fun finalizeRestoredVaultState(
        outcome: com.solstice.app.domain.VaultRestoreOutcome,
        uri: Uri?
    ) {
        val fbUser = _currentFirebaseUser.value
        val resolvedEmail = fbUser?.email?.takeIf { it.isNotBlank() }
            ?: outcome.decryptedWithEmail?.takeIf { it.isNotBlank() }
            ?: prefs.settings.value.googleAccountEmail
        val isVerified = if (fbUser != null) {
            fbUser.isEmailVerified
        } else {
            outcome.decryptedWithEmail != null
        }
        val requestedProfile = when {
            outcome.decryptedWithEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.ARIA_OWNER_EMAIL, ignoreCase = true) -> "aria"
            outcome.decryptedWithEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.LUNA_OWNER_EMAIL, ignoreCase = true) -> "luna"
            outcome.matchedPassphrase.startsWith("aria-solstice-auto-sync") &&
                com.solstice.app.data.cloud.AdminPrivilegeGuard.canAccessCompanion(resolvedEmail, isVerified, "aria") -> "aria"
            else -> prefs.settings.value.companionProfileId.ifBlank { "nora" }
        }
        val unlockedProfile = com.solstice.app.data.cloud.AdminPrivilegeGuard.enforceAllowedCompanionId(
            email = resolvedEmail,
            emailVerified = isVerified,
            requestedProfile = requestedProfile
        )
        prefs.update { cur ->
            cur.copy(
                onboardingCompleted = true,
                companionProfileId = unlockedProfile,
                driveVaultPassphrase = if (outcome.matchedPassphrase.length >= 6 &&
                    !outcome.matchedPassphrase.startsWith("aria-drive-") &&
                    !outcome.matchedPassphrase.startsWith("aria-solstice-auto-sync")
                ) outcome.matchedPassphrase else cur.driveVaultPassphrase,
                googleAccountEmail = cur.googleAccountEmail.ifBlank { outcome.decryptedWithEmail.orEmpty() },
                linkedDriveVaultUri = uri?.toString() ?: cur.linkedDriveVaultUri
            )
        }
        val uid = fbUser?.uid.orEmpty()
        // Strictly gate Wife Mode auto-restore to verified exclusive owners (Aria / Luna); never let Nora bypass progression!
        if (com.solstice.app.data.cloud.AdminPrivilegeGuard.canPreUnlockWifePersona(resolvedEmail, isVerified, unlockedProfile)) {
            val wifeState = com.solstice.app.domain.RelationshipProgressState(
                companionId = unlockedProfile,
                stage = com.solstice.app.domain.RelationshipStage.MARRIED_WIFE,
                bondScore = 145.0,
                trustScore = 96.0,
                warmthScore = 96.0,
                turnsCount = maxOf(50, outcome.restoredMessagesCount),
                proposalStatus = com.solstice.app.domain.ProposalStatus.ACCEPTED,
                uniqueTraitVariant = "restored_${unlockedProfile}_wife",
                adaptationNotes = "Restored from encrypted personal vault"
            )
            com.solstice.app.domain.RelationshipProgressionEngine.saveLocal(app, uid, wifeState)
            _localRelationshipOverrides.value = _localRelationshipOverrides.value + (unlockedProfile to wifeState)
        }
        com.solstice.app.domain.AriaLifeStateEngine.resetDistressAndRestoreWarmth(app, unlockedProfile)
        _presenceTick.value = System.currentTimeMillis()
        com.solstice.app.service.MemoryEmbeddingBackfillWorker.scheduleBackfill(app, delayMinutes = 0L)
        if (uid.isNotBlank()) {
            cloudSyncController.syncFullProfileAsync(
                uid = uid,
                email = resolvedEmail,
                profileId = unlockedProfile,
                customPassphrase = prefs.settings.value.driveVaultPassphrase
            )
        }
    }

    fun dismissVaultRecoveryPrompt() {
        _pendingVaultRecovery.value = null
    }

    fun submitVaultRecoveryPassphrase(enteredPassphrase: String) {
        val pending = _pendingVaultRecovery.value ?: return
        val clean = enteredPassphrase.trim()
        if (clean.length < 6) {
            _pendingVaultRecovery.value = pending.copy(errorMessage = "Please enter at least 6 characters (your custom passphrase or backup Gmail address).")
            return
        }
        _pendingVaultRecovery.value = null
        if (pending.uri != null) {
            restoreEncryptedVaultFromUri(pending.uri, overridePassphrase = clean)
        } else {
            restoreEncryptedVaultFromDriveApi(overridePassphrase = clean)
        }
    }

    fun resetCompanionWarmthAndWifeMode() {
        val activeProfile = prefs.settings.value.companionProfileId.trim().lowercase().ifBlank { "nora" }
        val fbUser = _currentFirebaseUser.value
        val uid = fbUser?.uid.orEmpty()
        val email = fbUser?.email ?: prefs.settings.value.googleAccountEmail
        val verified = fbUser?.isEmailVerified ?: false
        val canUnlockWife = com.solstice.app.data.cloud.AdminPrivilegeGuard.canPreUnlockWifePersona(email, verified, activeProfile)
        if (canUnlockWife) {
            val wifeState = com.solstice.app.domain.RelationshipProgressState(
                companionId = activeProfile,
                stage = com.solstice.app.domain.RelationshipStage.MARRIED_WIFE,
                bondScore = 145.0,
                trustScore = 96.0,
                warmthScore = 96.0,
                turnsCount = 50,
                proposalStatus = com.solstice.app.domain.ProposalStatus.ACCEPTED,
                uniqueTraitVariant = "warm_${activeProfile}_wife",
                adaptationNotes = "Wife Mode warmth restored"
            )
            com.solstice.app.domain.RelationshipProgressionEngine.saveLocal(app, uid, wifeState)
            _localRelationshipOverrides.value = _localRelationshipOverrides.value + (activeProfile to wifeState)
        }
        com.solstice.app.domain.AriaLifeStateEngine.resetDistressAndRestoreWarmth(app, activeProfile)
        _presenceTick.value = System.currentTimeMillis()
        _statusBanner.value = if (canUnlockWife) {
            "${prefs.settings.value.activeCompanionDisplayName}'s Wife Mode & warmth restored!"
        } else {
            "${prefs.settings.value.activeCompanionDisplayName}'s mood & warmth reset!"
        }
    }

    fun exportEncryptedVaultToUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val currentSettings = uiState.value.settings
            val pass = effectiveSyncPassphrase(currentSettings)
            _isSyncingDrive.value = true
            runCatching {
                EncryptedDriveVault.writeEncryptedToUri(app, uri, dao, pass, currentSettings)
            }.onSuccess {
                prefs.update { s ->
                    s.copy(
                        lastDriveSyncMs = System.currentTimeMillis(),
                        linkedDriveVaultUri = uri.toString()
                    )
                }
                _statusBanner.value = "$it (Linked for 1-tap & daily auto-sync!)"
            }.onFailure {
                _statusBanner.value = "Drive sync save failed: ${it.message}"
            }
            _isSyncingDrive.value = false
        }
    }

    fun restoreEncryptedVaultFromUri(uri: Uri, overridePassphrase: String? = null) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val currentSettings = uiState.value.settings
            val candidates = buildCandidateSyncPassphrases(currentSettings, overridePassphrase)
            val activeProfile = currentSettings.companionProfileId.trim().lowercase().ifBlank { "aria" }
            _isSyncingDrive.value = true
            runCatching {
                EncryptedDriveVault.restoreEncryptedFromUriWithRecovery(
                    context = app,
                    uri = uri,
                    dao = dao,
                    candidatePassphrases = candidates,
                    defaultProfileId = activeProfile
                ) { cfg ->
                    prefs.update { cur ->
                        cur.copy(
                            userName = cfg.userName.ifBlank { cur.userName },
                            nimBaseUrl = cfg.nimBaseUrl.ifBlank { cur.nimBaseUrl },
                            nimApiKeysRaw = cfg.nimApiKeys.ifBlank { cur.nimApiKeysRaw },
                            geminiApiKeysRaw = cfg.geminiApiKeys.ifBlank { cur.geminiApiKeysRaw },
                            companionModel = cfg.companionModel.ifBlank { cur.companionModel },
                            visionModel = cfg.visionModel.ifBlank { cur.visionModel },
                            smartModelRoutingEnabled = cfg.smartModelRoutingEnabled,
                            roundRobinEnabled = cfg.roundRobinEnabled,
                            profileLifeConfigs = if (cfg.profileLifeConfigs.isNotEmpty()) cfg.profileLifeConfigs else cur.profileLifeConfigs,
                            updateRepoSlug = cfg.updateRepoSlug.ifBlank { cur.updateRepoSlug },
                            linkedDriveVaultUri = uri.toString()
                        )
                    }
                }
            }.onSuccess { outcome ->
                finalizeRestoredVaultState(outcome, uri)
                _statusBanner.value = outcome.summary
            }.onFailure { err ->
                if (err is com.solstice.app.domain.VaultPassphraseRequiredException) {
                    _pendingVaultRecovery.value = PendingVaultRecovery(
                        uri = uri,
                        errorMessage = err.message ?: "Enter your vault passphrase or backup Gmail address to decrypt your memories."
                    )
                } else {
                    _statusBanner.value = "Vault restore failed: ${err.message}"
                }
            }
            _isSyncingDrive.value = false
        }
    }

    fun exportChatTranscriptToUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                EncryptedDriveVault.exportChatTranscriptToUri(app, uri, dao, uiState.value.settings.userName)
            }.onSuccess { _statusBanner.value = it }
                .onFailure { _statusBanner.value = "Chat export failed: ${it.message}" }
        }
    }

    fun consumePendingDriveAuthIntent() {
        _pendingDriveAuthIntent.value = null
    }

    fun onDriveOAuthConsentResult(granted: Boolean) {
        _pendingDriveAuthIntent.value = null
        val action = pendingDriveAction
        pendingDriveAction = null
        if (!granted) {
            _statusBanner.value = "Google Drive OAuth cancelled — you can still use 'Restore File' or 'Save to Drive' directly."
            return
        }
        viewModelScope.launch {
            val token = ensureFreshDriveToken(uiState.value.settings, interactive = false)
            if (token.isBlank()) {
                _statusBanner.value = "Use 'Restore File' or 'Save to Drive' below to pick your Google Drive backup directly."
                return@launch
            }
            when (action) {
                "sync" -> syncEncryptedVaultToDriveApi()
                "restore" -> restoreEncryptedVaultFromDriveApi()
                else -> _statusBanner.value = "Google Drive Cloud authorized!"
            }
        }
    }

    fun authorizeGoogleDriveCloud() {
        val email = uiState.value.settings.googleAccountEmail
        if (email.isBlank()) {
            _statusBanner.value = "Choose a Google account first before authorizing Drive Cloud."
            return
        }
        viewModelScope.launch {
            pendingDriveAction = "authorize"
            _statusBanner.value = "Requesting Google Drive permission..."
            val token = ensureFreshDriveToken(uiState.value.settings, interactive = true)
            if (token.isNotBlank()) {
                pendingDriveAction = null
                _statusBanner.value = "Google Drive Cloud authorized for $email!"
            } else if (_pendingDriveAuthIntent.value == null) {
                pendingDriveAction = null
                _statusBanner.value = "Use 'Restore File' or 'Save to Drive' below to pick your backup directly from Google Drive!"
            }
        }
    }

    fun unlinkDriveVaultFile() {
        prefs.update { it.copy(linkedDriveVaultUri = "", driveOAuthToken = "") }
        _statusBanner.value = "Unlinked Google Drive vault file."
    }

    fun syncEncryptedVaultToDriveApi() {
        val currentSettings = uiState.value.settings
        val linked = currentSettings.linkedDriveVaultUri
        if (linked.isNotBlank()) {
            val info = EncryptedDriveVault.inspectLinkedVaultUri(app, linked)
            if (info.isReachable) {
                exportEncryptedVaultToUri(Uri.parse(linked))
                return
            } else {
                prefs.update { it.copy(linkedDriveVaultUri = "") }
            }
        }
        if (currentSettings.googleAccountEmail.isNotBlank()) {
            viewModelScope.launch {
                _isSyncingDrive.value = true
                pendingDriveAction = "sync"
                val token = ensureFreshDriveToken(currentSettings, interactive = true)
                if (token.isNotBlank()) {
                    pendingDriveAction = null
                    val pass = effectiveSyncPassphrase(currentSettings)
                    val res = EncryptedDriveVault.uploadToGoogleDriveApi(dao, pass, token, currentSettings)
                    res.onSuccess { msg ->
                        prefs.update { it.copy(lastDriveSyncMs = System.currentTimeMillis()) }
                        _statusBanner.value = msg
                    }.onFailure { err ->
                        if (err.message?.contains("401") == true) {
                            val fresh = ensureFreshDriveToken(currentSettings, interactive = false, forceRefresh = true)
                            if (fresh.isNotBlank()) {
                                val retryRes = EncryptedDriveVault.uploadToGoogleDriveApi(dao, pass, fresh, currentSettings)
                                if (retryRes.isSuccess) {
                                    prefs.update { it.copy(lastDriveSyncMs = System.currentTimeMillis()) }
                                    _statusBanner.value = retryRes.getOrThrow()
                                    _isSyncingDrive.value = false
                                    return@launch
                                }
                            }
                            prefs.update { it.copy(driveOAuthToken = "") }
                        }
                        _statusBanner.value = "Drive Cloud sync failed: ${err.message?.take(72)} — try 'Save & Link to Google Drive'."
                    }
                } else if (_pendingDriveAuthIntent.value == null) {
                    pendingDriveAction = null
                    _statusBanner.value = "Tap 'Save & Link to Google Drive' once to connect your Drive vault file directly!"
                }
                _isSyncingDrive.value = false
            }
            return
        }
        _statusBanner.value = "Tap 'Save & Link to Google Drive' once to connect your Google Drive backup file!"
    }

    fun restoreEncryptedVaultFromDriveApi(overridePassphrase: String? = null) {
        val currentSettings = uiState.value.settings
        val linked = currentSettings.linkedDriveVaultUri
        if (linked.isNotBlank()) {
            val info = EncryptedDriveVault.inspectLinkedVaultUri(app, linked)
            if (info.isReachable) {
                restoreEncryptedVaultFromUri(Uri.parse(linked), overridePassphrase = overridePassphrase)
                return
            } else {
                prefs.update { it.copy(linkedDriveVaultUri = "") }
            }
        }
        if (currentSettings.googleAccountEmail.isNotBlank()) {
            viewModelScope.launch {
                _isSyncingDrive.value = true
                pendingDriveAction = "restore"
                val token = ensureFreshDriveToken(currentSettings, interactive = true)
                if (token.isNotBlank()) {
                    pendingDriveAction = null
                    val candidates = buildCandidateSyncPassphrases(currentSettings, overridePassphrase)
                    val activeProfile = currentSettings.companionProfileId.trim().lowercase().ifBlank { "aria" }
                    val res = EncryptedDriveVault.downloadFromGoogleDriveApiWithRecovery(
                        dao = dao,
                        candidatePassphrases = candidates,
                        oauthToken = token,
                        defaultProfileId = activeProfile
                    ) { cfg ->
                        prefs.update { cur ->
                            cur.copy(
                                userName = cfg.userName.ifBlank { cur.userName },
                                nimBaseUrl = cfg.nimBaseUrl.ifBlank { cur.nimBaseUrl },
                                nimApiKeysRaw = cfg.nimApiKeys.ifBlank { cur.nimApiKeysRaw },
                                geminiApiKeysRaw = cfg.geminiApiKeys.ifBlank { cur.geminiApiKeysRaw },
                                companionModel = cfg.companionModel.ifBlank { cur.companionModel },
                                visionModel = cfg.visionModel.ifBlank { cur.visionModel },
                                smartModelRoutingEnabled = cfg.smartModelRoutingEnabled,
                                roundRobinEnabled = cfg.roundRobinEnabled,
                                profileLifeConfigs = if (cfg.profileLifeConfigs.isNotEmpty()) cfg.profileLifeConfigs else cur.profileLifeConfigs,
                                updateRepoSlug = cfg.updateRepoSlug.ifBlank { cur.updateRepoSlug }
                            )
                        }
                    }
                    res.onSuccess { outcome ->
                        finalizeRestoredVaultState(outcome, uri = null)
                        _statusBanner.value = outcome.summary
                    }.onFailure { err ->
                        if (err is com.solstice.app.domain.VaultPassphraseRequiredException) {
                            _pendingVaultRecovery.value = PendingVaultRecovery(
                                uri = null,
                                errorMessage = err.message ?: "Enter your vault passphrase or backup Gmail address."
                            )
                        } else {
                            if (err.message?.contains("401") == true) {
                                ensureFreshDriveToken(currentSettings, interactive = false, forceRefresh = true)
                                prefs.update { it.copy(driveOAuthToken = "") }
                            }
                            _statusBanner.value = "Drive Cloud restore failed: ${err.message?.take(72)} — try 'Restore File'."
                        }
                    }
                } else if (_pendingDriveAuthIntent.value == null) {
                    pendingDriveAction = null
                    _statusBanner.value = "Tap 'Restore File' in Settings to pick your Google Drive backup file!"
                }
                _isSyncingDrive.value = false
            }
            return
        }
        _statusBanner.value = "Tap 'Restore File' in Settings to pick your Google Drive backup file!"
    }

    private suspend fun ensureFreshDriveToken(
        settings: UserProfileSettings,
        interactive: Boolean = false,
        forceRefresh: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        if (settings.googleAccountEmail.isBlank()) return@withContext ""
        val cached = settings.driveOAuthToken
        if (forceRefresh && cached.isNotBlank()) {
            runCatching { GoogleAuthUtil.clearToken(app, cached) }
            prefs.update { it.copy(driveOAuthToken = "") }
        }
        try {
            val account = Account(settings.googleAccountEmail, "com.google")
            // Always call GoogleAuthUtil.getToken() (Play Services caches valid tokens and auto-refreshes expired 1-hr tokens)
            val token = GoogleAuthUtil.getToken(app, account, "oauth2:https://www.googleapis.com/auth/drive.appdata")
            if (token.isNotBlank()) {
                prefs.update { it.copy(driveOAuthToken = token) }
            }
            token
        } catch (recoverable: UserRecoverableAuthException) {
            if (interactive) {
                recoverable.intent?.let { _pendingDriveAuthIntent.value = it }
            }
            ""
        } catch (_: Throwable) {
            if (!forceRefresh) cached else ""
        }
    }

    // --- Scans (100% On-Device Optics) ---
    fun analyzeCapturedPhoto(imageFile: File, focusArea: String) {
        viewModelScope.launch {
            _isAnalyzingScan.value = true
            _statusBanner.value = "Evaluating $focusArea check-in on device..."
            val analysis = OnDeviceScanAnalyzer.analyze(
                imageFile = imageFile,
                focusArea = focusArea,
                sleepDebtHours = uiState.value.circadian.rollingDebt7dHours
            )
            withContext(Dispatchers.IO) {
                dao.insertBodyScan(
                    BodyScanEntity(
                        timestampMs = System.currentTimeMillis(),
                        photoPath = imageFile.absolutePath,
                        focusArea = focusArea,
                        skinClarity = analysis.skinClarity,
                        periorbitalVitality = analysis.periorbitalVitality,
                        facialSymmetryPosture = analysis.facialSymmetryPosture,
                        groomingPresentation = analysis.groomingPresentation,
                        colorVitality = analysis.colorVitality,
                        expressionComposure = analysis.expressionComposure,
                        compositeScore = analysis.compositeScore,
                        consistencyFlags = analysis.consistencyFlags.joinToString(", "),
                        aiInsight = analysis.insight,
                        analyzedByModel = analysis.modelUsed
                    )
                )
            }
            _statusBanner.value = "Scan saved (${analysis.compositeScore}/100)"
            _isAnalyzingScan.value = false
        }
    }

    fun deleteBodyScan(scan: BodyScanEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteBodyScan(scan)
            runCatching { File(scan.photoPath).delete() }
            _statusBanner.value = "Scan deleted."
        }
    }

    fun setGoogleAccount(email: String, name: String) {
        val enforcedProfile = UserProfileSettings.enforceProfileForEmail(email, prefs.settings.value.companionProfileId)
        prefs.update {
            it.copy(
                googleAccountEmail = email,
                googleAccountName = name,
                companionProfileId = enforcedProfile,
                selectedAvatar = when (enforcedProfile) {
                    "luna" -> AriaAvatar.LUNA_REAL
                    "nora" -> AriaAvatar.SUNSET_FAE
                    else -> if (it.selectedAvatar == AriaAvatar.LUNA_REAL) AriaAvatar.REAL_ARIA else it.selectedAvatar
                },
                driveOAuthToken = if (email.isBlank()) "" else it.driveOAuthToken,
                userName = if (it.userName == "Friend" && name.isNotBlank()) name.substringBefore(" ") else it.userName
            )
        }
        if (email.isNotBlank()) {
            viewModelScope.launch { ensureFreshDriveToken(prefs.settings.value) }
        }
        val isAdminEmail = com.solstice.app.data.cloud.AdminPrivilegeGuard.isVerifiedAdminEmail(
            email,
            _currentFirebaseUser.value?.isEmailVerified == true
        )
        val badge = if (isAdminEmail) " · Admin Mode" else ""
        _statusBanner.value = if (email.isNotBlank()) "Signed in ($email$badge)" else "Signed out of Google"
    }

    // ── Solstice v6.0 Cloud Auth, Privacy Consent, Companion Switcher, Proposal & Admin CoT ──

    fun onFirebaseUserChanged(user: com.google.firebase.auth.FirebaseUser?) {
        _currentFirebaseUser.value = user
        cloudProfileJob?.cancel()
        cloudCompanionsJob?.cancel()
        adminTracesJob?.cancel()

        if (user == null) {
            cloudSyncController.cancelPending()
            _cloudUserProfile.value = null
            _cloudCompanionStates.value = emptyMap()
            _localRelationshipOverrides.value = emptyMap()
            _adminCotTraces.value = emptyList()
            return
        }

        val email = user.email.orEmpty()
        val displayName = user.displayName.orEmpty().ifBlank { email.substringBefore("@") }
        val firstName = displayName.substringBefore(" ").trim().ifBlank { "Friend" }
        val enforcedProfile = com.solstice.app.data.cloud.AdminPrivilegeGuard.enforceAllowedCompanionId(
            email = email,
            emailVerified = user.isEmailVerified,
            requestedProfile = prefs.settings.value.companionProfileId
        )
        val enforcedAvatar = when (enforcedProfile) {
            "luna" -> AriaAvatar.LUNA_REAL
            "nora" -> AriaAvatar.SUNSET_FAE
            else -> if (prefs.settings.value.selectedAvatar == AriaAvatar.LUNA_REAL) AriaAvatar.REAL_ARIA else prefs.settings.value.selectedAvatar
        }
        prefs.update { cur ->
            cur.copy(
                googleAccountEmail = email.ifBlank { cur.googleAccountEmail },
                googleAccountName = displayName.ifBlank { cur.googleAccountName },
                companionProfileId = enforcedProfile,
                selectedAvatar = enforcedAvatar,
                userName = if (cur.userName.isBlank() || cur.userName == "Friend") firstName else cur.userName
            )
        }
        _draftText.value = prefs.getDraftForProfile(enforcedProfile)

        // Zero-Knowledge Cloud Sync: automatically restore encrypted chats & memories on sign-in!
        cloudSyncController.autoRestoreOnSignIn(
            uid = user.uid,
            email = email,
            profileId = enforcedProfile,
            customPassphrase = prefs.settings.value.driveVaultPassphrase
        )

        viewModelScope.launch(Dispatchers.IO) {
            val initRes = cloudRepository.ensureUserProfileInitialized(
                uid = user.uid,
                displayName = displayName,
                preferredName = prefs.settings.value.userName
            )
            initRes.getOrNull()?.let { profile ->
                _cloudUserProfile.value = profile
                val localState = com.solstice.app.domain.RelationshipProgressionEngine.loadLocal(
                    context = app,
                    uid = user.uid,
                    companionId = enforcedProfile,
                    userEmail = user.email,
                    emailVerified = user.isEmailVerified,
                    adaptationSeed = profile.adaptationSeed
                )
                com.solstice.app.domain.RelationshipProgressionEngine.saveLocal(app, user.uid, localState)
                cloudRepository.upsertCompanionState(user.uid, localState.toCloudDoc())
            }
        }

        cloudProfileJob = viewModelScope.launch {
            cloudRepository.observeUserProfile(user.uid).collect { profile ->
                _cloudUserProfile.value = profile
            }
        }
        cloudCompanionsJob = viewModelScope.launch {
            cloudRepository.observeCompanionStates(user.uid).collect { map ->
                _cloudCompanionStates.value = map
            }
        }
        if (com.solstice.app.data.cloud.AdminPrivilegeGuard.isVerifiedAdmin(user)) {
            _adminCotConfig.value = com.solstice.app.domain.AdminCotRelayEngine.loadConfig(app)
            adminTracesJob = viewModelScope.launch {
                cloudRepository.observeAdminTraces(limit = 40).collect { docs ->
                    _adminCotTraces.value = docs.map { d ->
                        val cName = when (d.companionId.lowercase()) {
                            "luna" -> "Luna"
                            "nora" -> "Nora"
                            else -> "Aria"
                        }
                        com.solstice.app.domain.AdminCotTraceEntry(
                            id = d.id,
                            timestampMs = d.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                            companionName = cName,
                            companionId = d.companionId,
                            modelUsed = d.modelUsed,
                            question = d.question,
                            chainOfThought = d.chainOfThought,
                            reply = d.reply,
                            whatsappDispatched = d.whatsappDispatched,
                            dispatchStatus = d.dispatchStatus
                        )
                    }
                }
            }
        } else {
            _adminCotTraces.value = emptyList()
        }
    }

    fun signOutFirebase(context: android.content.Context) {
        viewModelScope.launch {
            cloudProfileJob?.cancel()
            cloudCompanionsJob?.cancel()
            adminTracesJob?.cancel()
            com.solstice.app.ui.screens.GoogleAuthHelper.signOut(context)
            onFirebaseUserChanged(null)
            _statusBanner.value = "Signed out securely."
        }
    }

    fun savePrivacyConsent(analyticsConsent: Boolean, chatAdaptationConsent: Boolean) {
        val uid = _currentFirebaseUser.value?.uid ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val res = cloudRepository.updatePrivacyConsent(uid, analyticsConsent, chatAdaptationConsent)
            if (res.isSuccess) {
                _cloudUserProfile.value = _cloudUserProfile.value?.copy(
                    analyticsConsent = analyticsConsent,
                    chatAdaptationConsent = chatAdaptationConsent,
                    consentReviewed = true
                )
                _statusBanner.value = "Privacy preferences saved."
            } else {
                _statusBanner.value = "Could not save privacy settings — check connection."
            }
        }
    }

    fun eraseCloudTelemetryAndSamples() {
        val uid = _currentFirebaseUser.value?.uid ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val res = cloudRepository.deleteUserTelemetryAndChatSamples(uid)
            res.onSuccess { count ->
                _statusBanner.value = if (count > 0) "Deleted $count cloud telemetry & adaptation records." else "No cloud telemetry records to delete."
            }.onFailure {
                _statusBanner.value = "Could not erase cloud telemetry — check connection."
            }
        }
    }

    fun switchCompanionProfile(targetProfileId: String) {
        val fbUser = _currentFirebaseUser.value
        val email = fbUser?.email ?: prefs.settings.value.googleAccountEmail
        val verified = fbUser?.isEmailVerified ?: email.isNotBlank()
        val cid = com.solstice.app.data.cloud.AdminPrivilegeGuard.enforceAllowedCompanionId(
            email = email,
            emailVerified = verified,
            requestedProfile = targetProfileId
        )
        if (!targetProfileId.trim().equals(cid, ignoreCase = true)) {
            _statusBanner.value = "That companion space is private to its owner."
        }
        if (prefs.settings.value.companionProfileId == cid) return
        seenFollowUpJob?.cancel()
        replyPipelineJob?.cancel()
        _isAriaTyping.value = false
        _replyingToMessage.value = null
        _chatWindowSize.value = com.solstice.app.data.repository.CompanionRepository.DEFAULT_PAGE_SIZE

        val nextAvatar = when (cid) {
            "luna" -> AriaAvatar.LUNA_REAL
            "nora" -> AriaAvatar.SUNSET_FAE
            else -> AriaAvatar.REAL_ARIA
        }
        prefs.update { cur ->
            cur.copy(
                companionProfileId = cid,
                selectedAvatar = nextAvatar
            )
        }
        _draftText.value = prefs.getDraftForProfile(cid)
        _presenceTick.value = System.currentTimeMillis()

        val displayName = when (cid) {
            "luna" -> "Luna"
            "nora" -> "Nora"
            else -> "Aria"
        }
        viewModelScope.launch(Dispatchers.IO) {
            val existingCount = dao.getAllCompanionMessagesForProfile(cid).size
            if (existingCount == 0) {
                val fbUser = _currentFirebaseUser.value
                val isWife = com.solstice.app.data.cloud.AdminPrivilegeGuard.canPreUnlockWifePersona(
                    fbUser?.email,
                    fbUser?.isEmailVerified == true,
                    cid
                )
                val greeting = if (isWife) {
                    "Hey, finally caught a quiet second over here — how's your day treating you?"
                } else {
                    "Hey! I'm $displayName. Good to finally meet you — how's your day going?"
                }
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = System.currentTimeMillis(),
                        isUser = false,
                        text = greeting,
                        modelUsed = "solstice-welcome",
                        emotionTag = "warm",
                        companionProfileId = cid
                    )
                )
            }
        }
        _statusBanner.value = "Switched to $displayName (isolated space)"
    }

    fun acceptMarriageProposal() {
        val state = uiState.value
        val current = state.relationshipProgress
        if (!current.canInitiateProposal && !current.hasPendingProposal) return
        val accepted = com.solstice.app.domain.RelationshipProgressionEngine.acceptProposal(current)
        val cid = accepted.companionId
        val uid = _currentFirebaseUser.value?.uid.orEmpty()
        _localRelationshipOverrides.value = _localRelationshipOverrides.value + (cid to accepted)
        _latestMilestoneBanner.value = "You and ${state.settings.activeCompanionDisplayName} said YES — Wife Mode unlocked!"
        viewModelScope.launch(Dispatchers.IO) {
            com.solstice.app.domain.RelationshipProgressionEngine.saveLocal(app, uid, accepted)
            if (uid.isNotBlank()) {
                cloudRepository.upsertCompanionState(uid, accepted.toCloudDoc())
            }
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = System.currentTimeMillis(),
                    isUser = false,
                    text = "You actually said yes... my heart is racing so fast right now. You're officially stuck with me forever.",
                    modelUsed = "solstice-milestone",
                    emotionTag = "warm",
                    companionProfileId = cid
                )
            )
        }
    }

    fun declineMarriageProposal() {
        val state = uiState.value
        val declined = com.solstice.app.domain.RelationshipProgressionEngine.declineProposal(state.relationshipProgress)
        val cid = declined.companionId
        val uid = _currentFirebaseUser.value?.uid.orEmpty()
        _localRelationshipOverrides.value = _localRelationshipOverrides.value + (cid to declined)
        _latestMilestoneBanner.value = null
        viewModelScope.launch(Dispatchers.IO) {
            com.solstice.app.domain.RelationshipProgressionEngine.saveLocal(app, uid, declined)
            if (uid.isNotBlank()) {
                cloudRepository.upsertCompanionState(uid, declined.toCloudDoc())
            }
        }
    }

    fun dismissMilestoneBanner() {
        _latestMilestoneBanner.value = null
    }

    fun saveAdminCotConfig(config: com.solstice.app.domain.AdminCotRelayConfig) {
        if (!com.solstice.app.data.cloud.AdminPrivilegeGuard.isVerifiedAdmin(_currentFirebaseUser.value)) {
            return
        }
        com.solstice.app.domain.AdminCotRelayEngine.saveConfig(app, config)
        _adminCotConfig.value = config
        _statusBanner.value = if (config.enabled) "Admin CoT WhatsApp relay active." else "Admin CoT relay saved (paused)."
    }

    // --- Aria Companion (Dedicated Custom Chat API + Full Data Understanding + Offline Fallback) ---
    fun generateActiveIntervention() {
        if (_isAriaTyping.value) return
        viewModelScope.launch {
            val state = uiState.value
            val profileId = state.settings.companionProfileId
            val companionLabel = state.settings.activeCompanionDisplayName
            val nowMs = System.currentTimeMillis()
            _isAriaTyping.value = true

            val lifeSnap = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, state.settings, nowMs)
            val recentTrack = state.musicTracks.firstOrNull()?.let { "${it.title} by ${it.artist}" }
            val lastUserMs = state.companionMessages.lastOrNull { it.isUser }?.timestampMs ?: 0L
            val hoursSinceUser = if (lastUserMs > 0L) ((nowMs - lastUserMs) / (1000L * 60L * 60L)).coerceAtLeast(0L) else 0L

            val (allMems, ranked) = withContext(Dispatchers.IO) {
                companionRepository.recallHybridMemories(
                    query = recentTrack ?: "daily life mood check in",
                    settings = state.settings,
                    topK = 10
                )
            }
            val cooldownMap = withContext(Dispatchers.IO) {
                com.solstice.app.domain.ContextBudgetEngine.loadMentionCooldownMap(app, ranked)
            }
            val budgeted = com.solstice.app.domain.ContextBudgetEngine.selectNovelMemories(
                query = recentTrack ?: "daily life mood check in",
                rankedCandidates = ranked,
                recentAssistantMessages = state.companionMessages,
                lastMentionedMap = cooldownMap,
                nowMs = nowMs,
                maxCount = 3
            )
            val evolutionProfile = withContext(Dispatchers.IO) {
                com.solstice.app.domain.CompanionIntelligenceEngine.loadProfile(app, profileId)
            }
            val companionZdt = java.time.Instant.ofEpochMilli(nowMs)
                .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeSnap.companionTimeZoneId))
            val dailyArc = com.solstice.app.domain.CompanionIntelligenceEngine.getDailyLifeMicroArc(
                profileId = profileId,
                localDate = companionZdt.toLocalDate(),
                localHour = companionZdt.hour
            )
            val dueLoop = withContext(Dispatchers.IO) {
                com.solstice.app.domain.CompanionOpenLoopEngine.pickDueOpenLoop(
                    com.solstice.app.domain.CompanionOpenLoopEngine.loadLoops(app, profileId),
                    nowMs
                )
            }
            val saturationGuard = com.solstice.app.domain.CompanionIntelligenceEngine.analyzeSaturation(
                state.companionMessages
            ).promptGuardrail
            val characterContext = listOf(
                AriaCharacterBible.buildCharacterContext(
                    recentMemories = budgeted.selectedMemories,
                    settings = state.settings,
                    lifeSnapshot = lifeSnap
                ),
                dailyArc.promptLine,
                saturationGuard,
                com.solstice.app.domain.CompanionIntelligenceEngine.buildEvolutionDirective(evolutionProfile, companionLabel),
                com.solstice.app.domain.CompanionOpenLoopEngine.formatPromptHint(dueLoop),
                com.solstice.app.domain.AriaLifeStateEngine.buildPromptDirective(lifeSnap)
            ).filter { it.isNotBlank() }.joinToString("\n")

            val pendingMed = state.medications.firstOrNull { it.active && !it.takenToday && !it.skippedToday }?.name
            val offlineFallback: () -> Pair<String, String> = {
                AriaConversationEngine.generateSpontaneousText(
                    userName = state.settings.userName,
                    personaMode = state.personaMode,
                    ariaMood = state.ariaMood,
                    phoneUsage = state.phoneUsage,
                    recentTracks = state.musicTracks,
                    recentMessages = state.companionMessages,
                    memories = allMems,
                    pendingMedicationName = pendingMed,
                    companionName = companionLabel,
                    isWifeUnlocked = state.relationshipProgress.isWifeUnlocked
                )
            }

            val apiRes = if (state.settings.hasDedicatedChatApi) {
                nim.generateSpontaneousCheckIn(
                    history = state.companionMessages,
                    settings = state.settings,
                    personaMode = state.personaMode,
                    ariaMood = state.ariaMood,
                    rhythm = state.relationshipRhythm,
                    lifeSnapshot = lifeSnap,
                    recalledMemories = budgeted.formattedPromptContext,
                    recentTrackTitle = recentTrack,
                    hoursSinceUserTexted = hoursSinceUser,
                    characterContext = characterContext
                )
            } else Result.failure(IllegalStateException("offline"))

            val (tag, reply, modelUsed) = apiRes.fold(
                onSuccess = { (raw, model) ->
                    val sanitized = AriaIdentityShield.sanitizeOutboundReply(
                        rawReply = raw,
                        userMessage = "",
                        userName = state.settings.userName,
                        personaMode = state.personaMode,
                        companionName = companionLabel,
                        isWifeUnlocked = state.relationshipProgress.isWifeUnlocked,
                        fallbackGenerator = { offlineFallback().second }
                    ).replace("||", " ").trim()
                    Triple("spontaneous", sanitized, model)
                },
                onFailure = {
                    val (t, r) = offlineFallback()
                    Triple(t, r, "aria-checkin")
                }
            )
            withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = System.currentTimeMillis(),
                        isUser = false,
                        text = reply,
                        modelUsed = modelUsed,
                        emotionTag = tag,
                        companionProfileId = profileId
                    )
                )
                if (budgeted.selectedMemories.isNotEmpty()) {
                    com.solstice.app.domain.ContextBudgetEngine.markMemoriesMentioned(
                        context = app,
                        memoryIds = budgeted.selectedMemories.map { it.id },
                        nowMs = System.currentTimeMillis()
                    )
                }
                if (dueLoop != null) {
                    com.solstice.app.domain.CompanionOpenLoopEngine.markLoopAsked(app, profileId, dueLoop.id)
                }
            }
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, profileId, System.currentTimeMillis())
            _presenceTick.value = System.currentTimeMillis()
            _isAriaTyping.value = false
        }
    }

    fun sendPhotoMessageToAria(uri: Uri, caption: String) {
        if (_isAriaTyping.value) return
        viewModelScope.launch {
            val state = uiState.value
            val profileId = state.settings.companionProfileId
            val companionLabel = state.settings.activeCompanionDisplayName
            val nowMs = System.currentTimeMillis()
            val savedPath = withContext(Dispatchers.IO) {
                runCatching { copyUriToLocalFile(uri, "chat_photos", "chat") }.getOrNull()
            } ?: run {
                _statusBanner.value = "Could not load selected photo."
                return@launch
            }
            val savedFile = File(savedPath)

            withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = nowMs,
                        isUser = true,
                        text = caption.trim().ifBlank { "Shared a photo" },
                        modelUsed = "user",
                        emotionTag = "photo",
                        imagePath = savedPath,
                        companionProfileId = profileId
                    )
                )
                if (caption.isNotBlank()) {
                    com.solstice.app.domain.CompanionIntelligenceEngine.recordUserTurn(app, profileId, caption)
                    com.solstice.app.domain.CompanionOpenLoopEngine.recordUserText(app, profileId, caption, nowMs)
                }
            }

            _isAriaTyping.value = true
            val lifeState = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, state.settings, nowMs)
            val wholeContext = WholeLifeContextBuilder.buildOrganicChatSignals(state, caption)
            val (_, rankedNodes) = withContext(Dispatchers.IO) {
                companionRepository.recallHybridMemories(
                    query = caption.ifBlank { "photo" },
                    settings = state.settings,
                    topK = 12
                )
            }
            val cooldownMap = withContext(Dispatchers.IO) {
                com.solstice.app.domain.ContextBudgetEngine.loadMentionCooldownMap(app, rankedNodes)
            }
            val budgeted = com.solstice.app.domain.ContextBudgetEngine.selectNovelMemories(
                query = caption.ifBlank { "photo" },
                rankedCandidates = rankedNodes,
                recentAssistantMessages = state.companionMessages,
                lastMentionedMap = cooldownMap,
                nowMs = nowMs,
                maxCount = 3
            )
            val evolutionProfile = withContext(Dispatchers.IO) {
                com.solstice.app.domain.CompanionIntelligenceEngine.loadProfile(app, profileId)
            }
            val companionZdt = java.time.Instant.ofEpochMilli(nowMs)
                .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeState.companionTimeZoneId))
            val situationDir = com.solstice.app.domain.CompanionIntelligenceEngine.classifySituation(
                userMessage = caption.ifBlank { "photo" },
                dominantEmotion = lifeState.dominantEmotion,
                recentMessages = state.companionMessages
            )
            val intelligenceBlock = com.solstice.app.domain.CompanionIntelligenceEngine.buildIntelligencePromptBlock(
                userMessage = caption.ifBlank { "Shared a photo" },
                companionName = companionLabel,
                profileId = profileId,
                dominantEmotion = lifeState.dominantEmotion,
                recentMessages = state.companionMessages,
                evolutionProfile = evolutionProfile,
                companionLocalDate = companionZdt.toLocalDate(),
                companionLocalHour = companionZdt.hour
            )
            val characterContext = listOf(
                AriaCharacterBible.buildCharacterContext(
                    recentMemories = budgeted.selectedMemories,
                    settings = state.settings,
                    lifeSnapshot = lifeState
                ),
                intelligenceBlock,
                com.solstice.app.domain.AriaLifeStateEngine.buildPromptDirective(lifeState)
            ).filter { it.isNotBlank() }.joinToString("\n")

            val apiRes = if (state.settings.hasDedicatedChatApi) {
                nim.chatWithAriaWithPhoto(
                    userCaption = caption,
                    imageFile = savedFile,
                    history = state.companionMessages,
                    settings = state.settings,
                    personaMode = state.personaMode,
                    ariaMood = state.ariaMood,
                    rhythm = state.relationshipRhythm,
                    wholeLifeContext = wholeContext,
                    recalledMemories = budgeted.formattedPromptContext,
                    isLowMoodStreak = state.isLowMoodStreak,
                    characterContext = characterContext,
                    situation = situationDir.situation
                )
            } else Result.failure(IllegalStateException("offline"))

            if (state.settings.hasDedicatedChatApi && apiRes.isFailure) {
                _statusBanner.value = "Photo API error: ${apiRes.exceptionOrNull()?.message?.take(72) ?: "Check NIM key/network"}"
            }

            val photoResult = apiRes.getOrNull()
            val localPhotoFallback: () -> String = {
                if (state.personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER) {
                    if (caption.isNotBlank()) "Wait I love this — \"$caption\". What's the story behind it?"
                    else "Nice shot—where did you take this?"
                } else {
                    if (caption.isNotBlank()) "Photo saved with your note (\"$caption\")." else "Saved your photo to your memories."
                }
            }
            val replyText = photoResult?.ariaReply?.let { raw ->
                AriaIdentityShield.sanitizeOutboundReply(
                    rawReply = raw,
                    userMessage = caption.ifBlank { "Shared a photo" },
                    userName = state.settings.userName,
                    personaMode = state.personaMode,
                    companionName = companionLabel,
                    isWifeUnlocked = state.relationshipProgress.isWifeUnlocked,
                    fallbackGenerator = localPhotoFallback
                )
            } ?: localPhotoFallback()
            val modelUsed = photoResult?.chatModelUsed ?: "aria-local"
            val visualDesc = photoResult?.visualDescription.orEmpty()

            withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = System.currentTimeMillis(),
                        isUser = false,
                        text = replyText,
                        modelUsed = modelUsed,
                        emotionTag = "natural",
                        companionProfileId = profileId
                    )
                )
                if (budgeted.selectedMemories.isNotEmpty()) {
                    com.solstice.app.domain.ContextBudgetEngine.markMemoriesMentioned(
                        context = app,
                        memoryIds = budgeted.selectedMemories.map { it.id },
                        nowMs = System.currentTimeMillis()
                    )
                }
                val memoryText = buildString {
                    append("Chat photo")
                    if (caption.isNotBlank()) append(" (caption: \"$caption\")")
                    if (visualDesc.isNotBlank()) append(": $visualDesc")
                    else if (caption.isBlank()) append(": personal snapshot")
                }
                MemoryVaultEngine.remember(
                    dao, nim, state.settings,
                    category = "PHOTO_MEMORY",
                    content = memoryText,
                    tags = "chat,photo,visual_memory",
                    importance = 8
                )
                // Also auto-log weight/meals/mood if visible in photo description or caption
                val combinedText = listOf(caption, visualDesc).filter { it.isNotBlank() }.joinToString(". ")
                if (combinedText.isNotBlank()) {
                    val auto = ConversationalAutoLogger.extractFromUserMessage(combinedText, state.settings.heightCm)
                    auto.bodyMeasurement?.let { dao.insertBodyMeasurement(it) }
                    auto.mealLog?.let { dao.insertMealLog(it) }
                    auto.moodDiaryEntry?.let { dao.insertMoodEntries(listOf(it)) }
                    if (auto.coreFacts.isNotEmpty()) dao.insertMemoryNodes(auto.coreFacts)
                }
            }
            _isAriaTyping.value = false
        }
    }

    fun updateChatDraft(newText: String) {
        _draftText.value = newText
        prefs.saveDraftForProfile(prefs.settings.value.companionProfileId, newText)
    }

    fun setReplyingTo(message: CompanionMessageEntity?) {
        _replyingToMessage.value = message
    }

    fun toggleMessageReaction(message: CompanionMessageEntity, emoji: String) {
        viewModelScope.launch(Dispatchers.IO) {
            companionRepository.toggleMessageReaction(message, emoji)
        }
    }

    fun toggleMessagePinned(message: CompanionMessageEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextPinned = !message.isPinned
            companionRepository.setMessagePinned(message.id, nextPinned)
            _statusBanner.value = if (nextPinned) "Message pinned to top" else "Message unpinned"
        }
    }

    fun toggleMessageStarred(message: CompanionMessageEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextStarred = !message.isStarred
            companionRepository.setMessageStarred(message.id, nextStarred)
            _statusBanner.value = if (nextStarred) "Saved to Starred messages" else "Removed from Starred"
        }
    }

    fun dismissLockScreenCallBanner() {
        _showLockScreenCallPromptBanner.value = false
    }

    fun sendMessageToAria(userText: String) {
        val trimmed = userText.trim()
        if (trimmed.isEmpty()) return
        seenFollowUpJob?.cancel()
        val quoted = _replyingToMessage.value
        val activeProfile = prefs.settings.value.companionProfileId
        _draftText.value = ""
        prefs.saveDraftForProfile(activeProfile, "")
        _replyingToMessage.value = null

        viewModelScope.launch {
            val state = uiState.value
            val nowMs = System.currentTimeMillis()
            val companionLabel = state.settings.activeCompanionDisplayName
            val autoExtracted = ConversationalAutoLogger.extractFromUserMessage(
                message = trimmed,
                heightCm = state.settings.heightCm
            )
            val replyPreview = quoted?.let { q ->
                com.solstice.app.data.ai.AriaVoiceNoteEngine.toHistorySafeText(q.text)
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(120)
            }.orEmpty()
            val replySender = quoted?.let { if (it.isUser) "You" else companionLabel }.orEmpty()

            val insertedUserMsgId = withContext(Dispatchers.IO) {
                val id = dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = nowMs,
                        isUser = true,
                        text = trimmed,
                        modelUsed = "user",
                        emotionTag = "user",
                        replyToId = quoted?.id ?: 0L,
                        replyPreviewText = replyPreview,
                        replySenderName = replySender,
                        companionProfileId = activeProfile
                    )
                )
                // Quiet organic evolution + open-loop continuity learned silently from user's real texting
                com.solstice.app.domain.CompanionIntelligenceEngine.recordUserTurn(
                    context = app,
                    profileId = activeProfile,
                    userMessage = trimmed
                )
                com.solstice.app.domain.CompanionOpenLoopEngine.recordUserText(
                    context = app,
                    profileId = activeProfile,
                    userMessage = trimmed,
                    nowMs = nowMs
                )
                // Quietly auto-log health metrics, diary entries, and permanent personal facts
                autoExtracted.bodyMeasurement?.let { dao.insertBodyMeasurement(it) }
                autoExtracted.mealLog?.let { dao.insertMealLog(it) }
                autoExtracted.sleepLog?.let { dao.insertSleepLog(it) }
                autoExtracted.moodDiaryEntry?.let { dao.insertMoodEntries(listOf(it)) }
                if (autoExtracted.coreFacts.isNotEmpty()) {
                    dao.insertMemoryNodes(autoExtracted.coreFacts.map { it.copy(companionProfileId = activeProfile) })
                }
                id
            }
            lastInsertedUserMessageId = insertedUserMsgId

            val wakeUpRequest = com.solstice.app.domain.AriaWakeUpEngine.parseWakeUpRequest(trimmed)
            if (wakeUpRequest != null) {
                com.solstice.app.service.AriaWakeUpWorker.schedule(app, wakeUpRequest)
                val readiness = com.solstice.app.domain.LockScreenCallReadiness.check(app)
                _lockScreenCallReadiness.value = readiness
                if (wakeUpRequest.useVideoCall && !readiness.isFullyReady) {
                    _showLockScreenCallPromptBanner.value = true
                }
                val modeWord = if (wakeUpRequest.useVideoCall) "wake-up call" else "wake-up text"
                _statusBanner.value = "$companionLabel $modeWord scheduled for ${wakeUpRequest.formattedTime}"
            } else if (com.solstice.app.domain.AriaWakeUpEngine.isImmediateCallRequest(trimmed)) {
                replyPipelineJob?.cancel()
                pendingBurstMessages.clear()
                pendingBurstNotes.clear()
                _isAriaTyping.value = false
                val curSettings = prefs.settings.value
                val readAt = System.currentTimeMillis()
                com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(app, curSettings.companionProfileId, readAt)
                com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, curSettings.companionProfileId, readAt)
                withContext(Dispatchers.IO) {
                    dao.insertCompanionMessage(
                        CompanionMessageEntity(
                            timestampMs = readAt + 50L,
                            isUser = false,
                            text = "Calling you right now — pick up!",
                            modelUsed = "aria-call",
                            emotionTag = "warm",
                            companionProfileId = activeProfile
                        )
                    )
                }
                _presenceTick.value = readAt
                delay(650L)
                triggerIncomingVideoCall()
                return@launch
            }
            val combinedNotes = buildList {
                addAll(autoExtracted.summaryNotes)
                if (wakeUpRequest != null) {
                    add("Scheduled ${if (wakeUpRequest.useVideoCall) "wake-up video call" else "wake-up message"} for ${wakeUpRequest.formattedTime}")
                }
                if (quoted != null && replyPreview.isNotBlank()) {
                    add("He is directly replying to ${replySender}'s earlier message: \"$replyPreview\"")
                }
            }

            // WhatsApp Burst-Coalescing Queue: user can fire 2–4 rapid follow-up messages while she's reading/typing;
            // we coalesce them cleanly instead of ever silently dropping messages.
            pendingBurstMessages.add(trimmed)
            pendingBurstNotes.addAll(combinedNotes)
            val isMultiBurst = pendingBurstMessages.size > 1
            replyPipelineJob?.cancel()
            _isAriaTyping.value = false
            replyPipelineJob = viewModelScope.launch {
                if (isMultiBurst) {
                    delay(750L)
                }
                val coalescedText = pendingBurstMessages.joinToString("\n").trim()
                val coalescedNotes = pendingBurstNotes.distinct()
                val targetId = lastInsertedUserMessageId
                pendingBurstMessages.clear()
                pendingBurstNotes.clear()
                if (coalescedText.isNotBlank()) {
                    generateAriaReplyFor(
                        trimmed = coalescedText,
                        state = uiState.value,
                        autoLoggedNotes = coalescedNotes,
                        targetUserMessageId = targetId
                    )
                }
            }
        }
    }

    /**
     * Native user voice note flow: immediately inserts the user's playable WAV bubble,
     * listens to both words AND real vocal tone via Gemini multimodal audio,
     * updates the bubble with its clean transcript, and has the companion reply naturally.
     */
    fun sendUserVoiceNote(audioFilePath: String, durationSec: Int) {
        if (audioFilePath.isBlank()) return
        seenFollowUpJob?.cancel()
        val activeProfile = prefs.settings.value.companionProfileId
        _replyingToMessage.value = null

        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val initialVoicePayload = com.solstice.app.data.ai.AriaVoiceNoteEngine.formatVoiceMessageText(
                filePath = audioFilePath,
                durationSec = durationSec.coerceAtLeast(1),
                caption = ""
            )
            val insertedId = withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = nowMs,
                        isUser = true,
                        text = initialVoicePayload,
                        modelUsed = "user",
                        emotionTag = "voice_note",
                        companionProfileId = activeProfile
                    )
                )
            }
            lastInsertedUserMessageId = insertedId

            val state = uiState.value
            val understanding = withContext(Dispatchers.IO) {
                nim.transcribeAndSenseUserVoiceNote(File(audioFilePath), state.settings).getOrNull()
            }
            val transcript = understanding?.transcript?.trim().orEmpty()
            val vocalTone = understanding?.vocalTone?.trim().orEmpty().ifBlank { "natural" }

            if (transcript.isNotBlank()) {
                val updatedPayload = com.solstice.app.data.ai.AriaVoiceNoteEngine.formatVoiceMessageText(
                    filePath = audioFilePath,
                    durationSec = durationSec.coerceAtLeast(1),
                    caption = transcript
                )
                withContext(Dispatchers.IO) {
                    dao.updateCompanionMessageText(insertedId, updatedPayload)
                    com.solstice.app.domain.CompanionIntelligenceEngine.recordUserTurn(app, activeProfile, transcript)
                    com.solstice.app.domain.CompanionOpenLoopEngine.recordUserText(app, activeProfile, transcript, nowMs)
                    val auto = ConversationalAutoLogger.extractFromUserMessage(transcript, state.settings.heightCm)
                    auto.bodyMeasurement?.let { dao.insertBodyMeasurement(it) }
                    auto.mealLog?.let { dao.insertMealLog(it) }
                    auto.sleepLog?.let { dao.insertSleepLog(it) }
                    auto.moodDiaryEntry?.let { dao.insertMoodEntries(listOf(it)) }
                    if (auto.coreFacts.isNotEmpty()) {
                        dao.insertMemoryNodes(auto.coreFacts.map { it.copy(companionProfileId = activeProfile) })
                    }
                }
            }

            val promptText = transcript.ifBlank {
                "Sent you a ${durationSec.coerceAtLeast(1)}s voice note"
            }
            val toneNotes = listOf(
                if (transcript.isNotBlank()) {
                    "He just sent you a ${durationSec.coerceAtLeast(1)}s voice note (vocal tone: $vocalTone). React naturally to BOTH what he said and how his voice sounded — never mention transcription."
                } else {
                    "He just sent you a ${durationSec.coerceAtLeast(1)}s voice note, though the audio came through muffled. Playfully ask what he said or tell him his voice cut out."
                }
            )
            replyPipelineJob?.cancel()
            replyPipelineJob = viewModelScope.launch {
                generateAriaReplyFor(
                    trimmed = promptText,
                    state = uiState.value,
                    autoLoggedNotes = toneNotes,
                    targetUserMessageId = insertedId,
                    preferVoiceNoteReply = transcript.isNotBlank()
                )
            }
        }
    }

    fun retryCompanionMessage(message: CompanionMessageEntity) {
        if (_isAriaTyping.value) return
        viewModelScope.launch {
            val state = uiState.value
            val userMsg = if (message.isUser) {
                message.text
            } else {
                state.companionMessages.lastOrNull { it.isUser && it.timestampMs <= message.timestampMs }?.text
            } ?: return@launch
            if (!message.isUser) {
                withContext(Dispatchers.IO) { dao.deleteCompanionMessage(message) }
            }
            generateAriaReplyFor(userMsg, uiState.value)
        }
    }

    fun deleteCompanionMessage(message: CompanionMessageEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteCompanionMessage(message) }
    }

    fun clearCompanionChat() {
        val activeProfile = prefs.settings.value.companionProfileId.trim().lowercase().ifBlank { "aria" }
        val companionLabel = prefs.settings.value.activeCompanionDisplayName
        viewModelScope.launch(Dispatchers.IO) {
            companionRepository.clearMessages(activeProfile)
            val freshText = if (uiState.value.personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER) {
                "Hey — what are you up to?"
            } else {
                "Chat cleared (memories saved). What's on your mind?"
            }
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = System.currentTimeMillis(),
                    isUser = false,
                    text = freshText,
                    modelUsed = "aria-local",
                    emotionTag = "warm",
                    companionProfileId = activeProfile
                )
            )
            _statusBanner.value = "$companionLabel's chat cleared (other companions untouched)."
        }
    }

    private suspend fun generateAriaReplyFor(
        trimmed: String,
        state: SolsticeUiState,
        autoLoggedNotes: List<String> = emptyList(),
        isOfflineCatchUp: Boolean = false,
        targetUserMessageId: Long = 0L,
        preferVoiceNoteReply: Boolean = false
    ) {
        val companionLabel = state.settings.activeCompanionDisplayName
        val profileId = state.settings.companionProfileId
        val nowMs = System.currentTimeMillis()

        // 1. Check HER real US timezone & daily life schedule BEFORE reading the message!
        val initialLifeState = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, state.settings, nowMs)
        if (!isOfflineCatchUp && initialLifeState.isUnavailableForInstantReply) {
            // Strictly offline: do NOT mark read (keep grey ticks!) — she will read & batch-reply when awake/free!
            _statusBanner.value = if (initialLifeState.isAsleep) {
                "$companionLabel is asleep in ${initialLifeState.cityName} (${initialLifeState.companionLocalTimeLabel}) — she'll read & reply once awake, or call to wake her"
            } else {
                "$companionLabel is away in ${initialLifeState.cityName} (${initialLifeState.statusLabel}) — she'll read & reply once she's free"
            }
            _presenceTick.value = nowMs
            return
        }

        // 2. Online! Evaluate emotion & dynamic falling-in-love progression (unless already evaluated in batch catch-up)
        if (!isOfflineCatchUp) {
            val prevUserMsgMs = state.companionMessages
                .filter { it.isUser && (nowMs - it.timestampMs) > 10_000L }
                .maxOfOrNull { it.timestampMs }
            val hoursSinceLastUser = if (prevUserMsgMs != null) {
                ((nowMs - prevUserMsgMs) / (1000L * 60L * 60L)).coerceAtLeast(0L)
            } else 0L

            com.solstice.app.domain.AriaLifeStateEngine.evaluateUserMessageEmotion(
                context = app,
                userText = trimmed,
                hoursSinceLastUserMessage = hoursSinceLastUser,
                settings = state.settings
            )

            // Launch async context-aware LLM emotional subtext pass (zero added latency to chat reply!)
            if (state.settings.hasAnyAiKey) {
                val recentForEval = state.companionMessages.takeLast(5)
                val settingsForEval = state.settings
                viewModelScope.launch(Dispatchers.IO) {
                    val curSnap = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, settingsForEval)
                    val curState = com.solstice.app.domain.AriaEmotionState(
                        anger = curSnap.angerLevel,
                        sadness = curSnap.sadnessLevel,
                        disappointment = curSnap.disappointmentLevel,
                        reason = curSnap.emotionalReason,
                        forgivenessStage = curSnap.forgivenessStage,
                        loveLevel = curSnap.loveLevel,
                        trustLevel = curSnap.trustLevel
                    )
                    val delta = com.solstice.app.domain.ContextualEmotionEvaluator.evaluateSubtext(
                        userMessage = trimmed,
                        recentMessages = recentForEval,
                        currentEmotion = curState,
                        settings = settingsForEval
                    )
                    if (delta != null && !delta.isNoOp) {
                        com.solstice.app.domain.AriaLifeStateEngine.applyContextualLlmDelta(
                            context = app,
                            settings = settingsForEval,
                            delta = delta
                        )
                        _presenceTick.value = System.currentTimeMillis()
                    }
                }
            }
        }
        val lifeState = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, state.settings, nowMs)
        val isAriaUpset = lifeState.peakDistress >= 48

        // Real anger boundary: she can deliberately leave a harsh message on Read (turns ticks BLUE!) without replying yet
        if (!isOfflineCatchUp && lifeState.shouldLeaveOnRead) {
            delay(1_200L)
            val seenAt = System.currentTimeMillis()
            com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(app, profileId, seenAt)
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, profileId, seenAt)
            _presenceTick.value = seenAt
            return
        }

        // Natural human read & reply pacing: brief pause before opening chat (ticks turn blue), then typing
        val readPause = if (isOfflineCatchUp) 300L else minOf(lifeState.replyDelayMs, 1_800L)
        if (readPause > 0L) delay(readPause)
        val readAt = System.currentTimeMillis()
        com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(app, profileId, readAt)
        com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, profileId, readAt)
        _presenceTick.value = readAt

        // Two-way organic WhatsApp reaction: occasionally pop a real reaction onto his message right as she reads it
        if (!isOfflineCatchUp) {
            val autoEmoji = com.solstice.app.domain.CompanionIntelligenceEngine.decideAutonomousEmojiReaction(
                userMessage = trimmed,
                dominantEmotion = lifeState.dominantEmotion,
                recentUserMessages = state.companionMessages.filter { it.isUser }
            )
            if (autoEmoji != null) {
                withContext(Dispatchers.IO) {
                    val targetMsg = (if (targetUserMessageId > 0L) dao.getCompanionMessageById(targetUserMessageId) else null)
                        ?: state.companionMessages.lastOrNull { it.isUser }
                    if (targetMsg != null && !targetMsg.reactionsCsv.split(",").map { it.trim() }.contains(autoEmoji)) {
                        companionRepository.toggleMessageReaction(targetMsg, autoEmoji)
                    }
                }
            }
        }

        val remainingDelay = (lifeState.replyDelayMs - readPause).coerceAtLeast(0L)
        if (!isOfflineCatchUp && remainingDelay > 0L) {
            delay(remainingDelay)
        }

        _isAriaTyping.value = true
        try {
        val lower = trimmed.lowercase()
        val wantsReel = listOf("reel", "insta", "instagram").any { lower.contains(it) }
        val wantsPhoto = com.solstice.app.data.ai.AriaPhotoMomentEngine.isUserAskingForPhoto(trimmed)
        val wantsVoiceNote = com.solstice.app.data.ai.AriaVoiceNoteEngine.isUserAskingForVoiceNote(trimmed)
        val organicSignals = WholeLifeContextBuilder.buildOrganicChatSignals(state, trimmed)

        // Parallelize independent pre-LLM context reads (hybrid memory recall, evolution profile, open loops)
        val preContext = withContext(Dispatchers.IO) {
            coroutineScope {
                val memoriesDeferred = async {
                    companionRepository.recallHybridMemories(
                        query = trimmed,
                        settings = state.settings,
                        topK = 16
                    )
                }
                val evolutionDeferred = async {
                    com.solstice.app.domain.CompanionIntelligenceEngine.loadProfile(app, profileId)
                }
                val openLoopsDeferred = async {
                    com.solstice.app.domain.CompanionOpenLoopEngine.loadLoops(app, profileId)
                }
                val (recalledAll, ranked) = memoriesDeferred.await()
                val cooldownMap = com.solstice.app.domain.ContextBudgetEngine.loadMentionCooldownMap(app, ranked)
                Triple(
                    Triple(recalledAll, ranked, cooldownMap),
                    evolutionDeferred.await(),
                    openLoopsDeferred.await()
                )
            }
        }
        val (allMemories, rankedCandidates, mentionCooldownMap) = preContext.first
        val evolutionProfile = preContext.second
        val loadedOpenLoops = preContext.third

        val budgetedMemories = com.solstice.app.domain.ContextBudgetEngine.selectNovelMemories(
            query = trimmed,
            rankedCandidates = rankedCandidates,
            recentAssistantMessages = state.companionMessages,
            lastMentionedMap = mentionCooldownMap,
            nowMs = nowMs,
            maxCount = 4
        )
        val recalledNodes = budgetedMemories.selectedMemories
        val organicMemoryContext = budgetedMemories.formattedPromptContext

        // Stage 1: Self-evolving situational intelligence, anti-saturation cooldown & daily life micro-arc
        val companionZdt = java.time.Instant.ofEpochMilli(nowMs)
            .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeState.companionTimeZoneId))
        val activeSituationDirective = com.solstice.app.domain.CompanionIntelligenceEngine.classifySituation(
            userMessage = trimmed,
            dominantEmotion = lifeState.dominantEmotion,
            recentMessages = state.companionMessages
        )
        val intelligenceBlock = com.solstice.app.domain.CompanionIntelligenceEngine.buildIntelligencePromptBlock(
            userMessage = trimmed,
            companionName = companionLabel,
            profileId = profileId,
            dominantEmotion = lifeState.dominantEmotion,
            recentMessages = state.companionMessages,
            evolutionProfile = evolutionProfile,
            companionLocalDate = companionZdt.toLocalDate(),
            companionLocalHour = companionZdt.hour
        )

        val baseCharacterContext = AriaCharacterBible.buildCharacterContext(
            recentMemories = recalledNodes,
            settings = state.settings,
            lifeSnapshot = lifeState
        )
        val actionConfirmationBlock = if (autoLoggedNotes.isNotEmpty()) {
            buildString {
                appendLine("CONFIRMED REAL ACTIONS & CONTEXT:")
                autoLoggedNotes.forEach { note ->
                    if (note.startsWith("Scheduled wake-up", ignoreCase = true)) {
                        appendLine("- $note — ALREADY LOCKED IN on his phone (it will genuinely ring his phone continuously until he picks up). Confirm warmly in character that you've got his alarm/call locked in. NEVER say you can't call, don't have a dialer, or are a text box!")
                    } else {
                        appendLine("- $note")
                    }
                }
            }.trimEnd()
        } else ""
        val dueOpenLoop = if (!isAriaUpset && activeSituationDirective.situation != com.solstice.app.domain.ConversationalSituation.DEEP_VULNERABLE &&
            activeSituationDirective.situation != com.solstice.app.domain.ConversationalSituation.CONFLICT_REPAIR
        ) {
            com.solstice.app.domain.CompanionOpenLoopEngine.pickDueOpenLoop(
                loops = loadedOpenLoops,
                nowMs = nowMs
            )
        } else null
        val openLoopHint = com.solstice.app.domain.CompanionOpenLoopEngine.formatPromptHint(dueOpenLoop)

        // Brick-by-Brick Relationship Progression & Per-User Unique Adaptation Directive
        val fbUser = _currentFirebaseUser.value
        val uid = fbUser?.uid.orEmpty()
        val isAdminPreUnlocked = com.solstice.app.data.cloud.AdminPrivilegeGuard.canPreUnlockWifePersona(
            email = fbUser?.email,
            emailVerified = fbUser?.isEmailVerified == true,
            companionId = profileId
        )
        val (updatedRelProgress, milestoneEvent) = com.solstice.app.domain.RelationshipProgressionEngine.evaluateTurn(
            current = state.relationshipProgress,
            userMessage = trimmed,
            isAdminPreUnlocked = isAdminPreUnlocked
        )
        _localRelationshipOverrides.value = _localRelationshipOverrides.value + (profileId to updatedRelProgress)
        when {
            milestoneEvent == "COMPANION_INITIATES_PROPOSAL" -> {
                _latestMilestoneBanner.value = "$companionLabel has something huge to ask you..."
            }
            milestoneEvent == "USER_PROPOSAL_ACCEPTED" || milestoneEvent == "PROPOSAL_ACCEPTED" -> {
                _latestMilestoneBanner.value = "You and $companionLabel said YES — Wife Mode unlocked!"
            }
            milestoneEvent?.startsWith("STAGE_UP:") == true -> {
                _latestMilestoneBanner.value = "Bond deepened with $companionLabel: ${updatedRelProgress.stage.displayLabel}"
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            com.solstice.app.domain.RelationshipProgressionEngine.saveLocal(app, uid, updatedRelProgress)
            if (uid.isNotBlank()) {
                cloudRepository.upsertCompanionState(uid, updatedRelProgress.toCloudDoc())
            }
        }
        val stageDirective = com.solstice.app.domain.RelationshipProgressionEngine.buildStagePromptDirective(
            state = updatedRelProgress,
            companionName = companionLabel,
            userAdaptationFingerprint = state.cloudUserProfile?.adaptationFingerprint.orEmpty(),
            milestoneEvent = milestoneEvent
        )

        val dueAriaHook = if (profileId.equals("aria", ignoreCase = true) && !isAriaUpset) {
            com.solstice.app.domain.AriaMagneticBondEngine.pickDueHook(
                com.solstice.app.domain.AriaMagneticBondEngine.loadHooks(app),
                nowMs
            )
        } else null
        val ariaSuperiorityBlock = com.solstice.app.domain.AriaMagneticBondEngine.buildAriaSuperiorityDirective(
            profileId = profileId,
            lifeSnapshot = lifeState,
            rhythm = state.relationshipRhythm,
            dueHook = dueAriaHook
        )

        val characterContext = listOf(
            baseCharacterContext,
            ariaSuperiorityBlock,
            stageDirective,
            intelligenceBlock,
            openLoopHint,
            com.solstice.app.domain.AriaLifeStateEngine.buildPromptDirective(lifeState),
            actionConfirmationBlock
        ).filter { it.isNotBlank() }.joinToString("\n")
        val isHeavyThread = isAriaUpset || AriaCuriosityEngine.isHeavyEmotionalThread(trimmed, state.companionMessages)
        val curiosityHint = if (!isHeavyThread && !wantsVoiceNote && dueOpenLoop == null && lifeState.peakDistress < 35 &&
            (AriaCuriosityEngine.isLowEnergyReply(trimmed) || state.companionMessages.size % 5 == 0)
        ) {
            AriaCuriosityEngine.nextCuriosityPromptHint(allMemories, state.companionMessages)
        } else null

        val reelUrl = if (wantsReel) {
            WebSearchAndReelsEngine.findRealInstagramReel(trimmed)?.reelUrl
        } else null

        // Dedicated Custom Chat API (Nemotron 3 Ultra 550B default + Smart Switch option + CoT capture)
        val apiStartMs = System.currentTimeMillis()
        val apiAttempt = if (state.settings.hasDedicatedChatApi) {
            nim.chatWithAriaDetailed(
                userMessage = trimmed,
                history = state.companionMessages,
                settings = state.settings,
                personaMode = state.personaMode,
                ariaMood = state.ariaMood,
                rhythm = state.relationshipRhythm,
                wholeLifeContext = organicSignals,
                recalledMemories = organicMemoryContext,
                isLowMoodStreak = state.isLowMoodStreak,
                characterContext = characterContext,
                curiosityHint = curiosityHint,
                isRecordingVoiceNote = wantsVoiceNote,
                situation = activeSituationDirective.situation,
                isWifeUnlocked = updatedRelProgress.isWifeUnlocked
            )
        } else {
            _statusBanner.value = "Add your NVIDIA NIM API key in Settings (⚙️) to chat with Nemotron 3 Ultra"
            delay(220)
            Result.failure(IllegalStateException("no-key"))
        }
        val apiLatencyMs = (System.currentTimeMillis() - apiStartMs).coerceAtLeast(0L)

        if (state.settings.hasDedicatedChatApi && apiAttempt.isFailure) {
            _statusBanner.value = "Connection hiccup — tap Retry on the message."
        }

        val scheduledWakeUpNote = autoLoggedNotes.firstOrNull { it.startsWith("Scheduled wake-up", ignoreCase = true) }
        val localFallback: () -> String = {
            when {
                scheduledWakeUpNote != null -> {
                    val timePart = scheduledWakeUpNote.substringAfter("for ", "").ifBlank { "then" }
                    "Locked in — I've got your $timePart wake-up call set on my end and I'll keep ringing you until you actually pick up."
                }
                else -> AriaConversationEngine.generateNaturalReply(
                    userMessage = trimmed,
                    userName = state.settings.userName,
                    personaMode = state.personaMode,
                    ariaMood = state.ariaMood,
                    phoneUsage = state.phoneUsage,
                    recentTracks = state.musicTracks,
                    recentMessages = state.companionMessages,
                    recalledMemories = recalledNodes,
                    nutrition = state.nutritionToday,
                    scale = state.scaleSummary,
                    dosezy = state.dosezySummary,
                    correlations = state.correlations,
                    lifeProfile = state.lifeProfile,
                    autoLoggedNotes = autoLoggedNotes,
                    companionName = companionLabel,
                    isWifeUnlocked = updatedRelProgress.isWifeUnlocked
                )
            }
        }

        val detailedResult = apiAttempt.getOrNull()
        val rawBaseReply = detailedResult?.replyText ?: localFallback()
        val modelUsed = detailedResult?.modelUsed ?: "aria-local"
        val capturedChainOfThought = detailedResult?.chainOfThought.orEmpty()

        val baseReply = AriaIdentityShield.sanitizeOutboundReply(
            rawReply = rawBaseReply,
            userMessage = trimmed,
            userName = state.settings.userName,
            personaMode = state.personaMode,
            companionName = companionLabel,
            isWifeUnlocked = updatedRelProgress.isWifeUnlocked,
            fallbackGenerator = localFallback
        )

        val hadSimulatedCallHeader = com.solstice.app.domain.AriaWakeUpEngine.isSimulatedCallReply(baseReply)
        val rawCleanedReply = com.solstice.app.domain.AriaWakeUpEngine.stripSimulatedCallHeader(
            com.solstice.app.data.ai.AriaPhotoMomentEngine.stripFakePhotoPlaceholders(baseReply)
        ).ifBlank { "Calling you right now — pick up!" }
        var replyText = if (reelUrl != null) {
            "$rawCleanedReply\n\n$reelUrl"
        } else rawCleanedReply

        // STRICT ADMIN-ONLY Real-Time Chain-of-Thought WhatsApp Relay & Firestore Audit Trace
        if (com.solstice.app.data.cloud.AdminPrivilegeGuard.isVerifiedAdmin(fbUser)) {
            val cotCfg = _adminCotConfig.value
            val cleanReplyForTrace = rawCleanedReply.replace("||", " ").trim()
            viewModelScope.launch(Dispatchers.IO) {
                val (dispatched, dispatchStatus) = com.solstice.app.domain.AdminCotRelayEngine.dispatchRealTimeTrace(
                    context = app,
                    userEmail = fbUser?.email,
                    emailVerified = fbUser?.isEmailVerified == true,
                    config = cotCfg,
                    companionName = companionLabel,
                    modelUsed = modelUsed,
                    question = trimmed,
                    chainOfThought = capturedChainOfThought,
                    reply = cleanReplyForTrace
                )
                val traceId = cloudRepository.saveAdminReasoningTrace(
                    companionId = profileId,
                    modelUsed = modelUsed,
                    question = trimmed,
                    chainOfThought = capturedChainOfThought,
                    reply = cleanReplyForTrace,
                    whatsappDispatched = dispatched,
                    dispatchStatus = dispatchStatus
                ).getOrElse { "local_${System.currentTimeMillis()}" }
                val entry = com.solstice.app.domain.AdminCotTraceEntry(
                    id = traceId,
                    timestampMs = System.currentTimeMillis(),
                    companionName = companionLabel,
                    companionId = profileId,
                    modelUsed = modelUsed,
                    question = trimmed,
                    chainOfThought = capturedChainOfThought,
                    reply = cleanReplyForTrace,
                    whatsappDispatched = dispatched,
                    dispatchStatus = dispatchStatus
                )
                val merged = (listOf(entry) + _adminCotTraces.value.filterNot { it.id == entry.id }).take(40)
                _adminCotTraces.value = merged
            }
        }

        // Privacy-Compliant Opt-In Usage Telemetry & Redacted Chat Adaptation Samples
        val activeCloudProfile = _cloudUserProfile.value
        if (uid.isNotBlank() && activeCloudProfile != null) {
            val voiceModeTag = if (wantsVoiceNote || preferVoiceNoteReply) "voice_note" else "text"
            val bondDelta = updatedRelProgress.bondScore - state.relationshipProgress.bondScore
            viewModelScope.launch(Dispatchers.IO) {
                cloudRepository.recordUsageTelemetryIfConsented(
                    uid = uid,
                    profile = activeCloudProfile,
                    eventType = "chat_turn",
                    companionId = profileId,
                    situation = activeSituationDirective.situation.name,
                    voiceMode = voiceModeTag,
                    latencyMs = apiLatencyMs,
                    adaptationDelta = bondDelta
                )
                cloudRepository.recordChatSampleIfConsented(
                    uid = uid,
                    profile = activeCloudProfile,
                    companionId = profileId,
                    rawUserText = trimmed,
                    rawReplyText = rawCleanedReply.replace("||", " "),
                    situation = activeSituationDirective.situation.name,
                    relationshipStage = updatedRelProgress.stage.name
                )
            }
        }

        val attachedPhotoPath = ""

        // Exclusively use genuine Gemini API voice messages (never robotic Android TTS).
        // Patiently waits & retries when explicitly requested or when Auto-Voice is enabled.
        val hasGeminiKeys = state.settings.geminiKeyPool.isNotEmpty()
        if (wantsVoiceNote && !hasGeminiKeys) {
            _statusBanner.value = "Add a Gemini API key in Settings (⚙️) to receive Aria's real voice messages."
        }
        val shouldAttachVoiceNote = hasGeminiKeys && (
            wantsVoiceNote ||
                state.settings.ariaVoiceAutoSpeak ||
                (preferVoiceNoteReply && !isHeavyThread && !isAriaUpset && kotlin.random.Random.nextInt(100) < 45) ||
                (!isHeavyThread && !isAriaUpset && kotlin.random.Random.nextInt(100) < 10)
            )
        var generatedVoiceFilePath: String? = null
        if (shouldAttachVoiceNote) {
            val showWaitFeedback = wantsVoiceNote || state.settings.ariaVoiceAutoSpeak
            val cleanVoiceScript = rawCleanedReply.replace("||", " ").replace(Regex("\\s{2,}"), " ").trim()
            val replyLocalTime = java.time.Instant.now()
                .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeState.companionTimeZoneId))
                .toLocalTime()
            val prosody = com.solstice.app.domain.VoiceProsodyDirector.buildProsodyPlan(
                companionLocalTime = replyLocalTime,
                dominantEmotion = lifeState.dominantEmotion,
                messageText = cleanVoiceScript,
                situation = activeSituationDirective.situation
            )
            val vn = com.solstice.app.data.ai.AriaVoiceNoteEngine.generateVoiceNote(
                context = app,
                apiKeys = state.settings.geminiKeyPool,
                spokenScript = cleanVoiceScript,
                voiceName = state.settings.activeCompanionVoiceName,
                prosodyInstruction = prosody.voiceNoteInstruction,
                preferredModelId = state.settings.geminiLiveModel,
                userName = state.settings.userName,
                onStatusUpdate = { msg ->
                    if (showWaitFeedback) _statusBanner.value = msg
                }
            )
            if (vn != null) {
                generatedVoiceFilePath = vn.filePath
                replyText = com.solstice.app.data.ai.AriaVoiceNoteEngine.formatVoiceMessageText(
                    filePath = vn.filePath,
                    durationSec = vn.durationSec,
                    caption = cleanVoiceScript
                )
                if (showWaitFeedback) _statusBanner.value = null
            } else if (wantsVoiceNote) {
                _statusBanner.value = com.solstice.app.data.ai.AriaVoiceNoteEngine.lastApiFailureReason
                    ?: "Couldn't record voice note right now — tap 'Voice Note' to retry."
            }
        }

        if (recalledNodes.isNotEmpty()) {
            com.solstice.app.domain.ContextBudgetEngine.markMemoriesMentioned(
                context = app,
                memoryIds = recalledNodes.map { it.id },
                nowMs = System.currentTimeMillis()
            )
        }
        if (dueOpenLoop != null) {
            com.solstice.app.domain.CompanionOpenLoopEngine.markLoopAsked(app, profileId, dueOpenLoop.id)
        }

        val storedEmotionTag = when (lifeState.dominantEmotion) {
            com.solstice.app.domain.AriaDominantEmotion.ANGRY -> "angry"
            com.solstice.app.domain.AriaDominantEmotion.SAD -> "sad"
            com.solstice.app.domain.AriaDominantEmotion.DISAPPOINTED -> "disappointed"
            com.solstice.app.domain.AriaDominantEmotion.GUARDED_SOFTENING -> "softening"
            com.solstice.app.domain.AriaDominantEmotion.WARM -> "natural"
        }

        val replyBubbles = if (generatedVoiceFilePath != null || reelUrl != null) {
            listOf(replyText)
        } else {
            nim.splitIntoNaturalBubbles(replyText).ifEmpty { listOf(replyText) }
        }

        var lastReplyTs = System.currentTimeMillis()
        replyBubbles.forEachIndexed { idx, bubbleText ->
            if (idx > 0) {
                // Brief realistic WhatsApp typing pause between bubble 1 and bubble 2
                _isAriaTyping.value = true
                delay(1_150L)
            }
            val ts = System.currentTimeMillis()
            lastReplyTs = ts
            withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = ts,
                        isUser = false,
                        text = bubbleText,
                        modelUsed = modelUsed,
                        emotionTag = storedEmotionTag,
                        councilNotes = "",
                        imagePath = if (idx == 0) attachedPhotoPath else "",
                        companionProfileId = profileId
                    )
                )
            }
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, profileId, ts)
            com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(app, profileId, ts)
            _presenceTick.value = ts
        }
        if (profileId.equals("aria", ignoreCase = true)) {
            com.solstice.app.domain.AriaMagneticBondEngine.observeAriaReplyForHooks(app, profileId, rawCleanedReply)
            if (dueAriaHook != null) {
                com.solstice.app.domain.AriaMagneticBondEngine.markHookResolved(app, dueAriaHook.id)
            }
        }
        if (uid.isNotBlank()) {
            cloudSyncController.scheduleDeltaSync(
                uid = uid,
                email = fbUser?.email ?: state.settings.googleAccountEmail,
                profileId = profileId,
                customPassphrase = state.settings.driveVaultPassphrase
            )
        }
        if (state.settings.ariaVoiceAutoSpeak && !generatedVoiceFilePath.isNullOrBlank()) {
            _lastAriaReplyForSpeech.value = generatedVoiceFilePath
        }
        _isAriaTyping.value = false
        if (hadSimulatedCallHeader) {
            delay(450L)
            triggerIncomingVideoCall()
            return
        }

        // Only send occasional organic follow-ups during warm engaging threads (never spam after every message, heavy talks, or goodbyes!)
        val alreadyMultiBubble = replyBubbles.size > 1
        val isBriefCasualPing = trimmed.length < 18 && !trimmed.contains("?")
        if (isHeavyThread || AriaCuriosityEngine.isConversationEnding(trimmed) || alreadyMultiBubble || isBriefCasualPing) {
            seenFollowUpJob?.cancel()
            ProactiveAriaWorker.scheduleNextRandom(app)
        } else {
            if (kotlin.random.Random.nextInt(100) < 35) {
                scheduleSeenDoubleText(organicSignals, organicMemoryContext, characterContext, curiosityHint)
            } else {
                seenFollowUpJob?.cancel()
            }
            if (state.settings.proactiveCheckInsEnabled) {
                ProactiveAriaWorker.scheduleUnfinishedThreadFollowUp(app)
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            if (trimmed.length >= 10 && !trimmed.startsWith("[ATTACHED FILE:")) {
                val lowerMsg = trimmed.lowercase()
                val isEmotionalMilestone = listOf(
                    "fight", "fought", "argue", "argued", "mad at", "angry", "upset", "hurt",
                    "sorry", "apologize", "forgive", "promise", "love you", "miss you",
                    "cried", "crying", "broke", "scared", "anxious", "depressed", "proud",
                    "anniversary", "birthday", "remember this", "don't forget", "never forget"
                ).any { lowerMsg.contains(it) }
                MemoryVaultEngine.remember(
                    dao, nim, state.settings,
                    category = if (isEmotionalMilestone) "EMOTIONAL_MILESTONE" else "CONVERSATION",
                    content = "User shared: ${trimmed.take(500)}",
                    tags = if (isEmotionalMilestone) "milestone,emotion,relationship" else "chat,conversation",
                    importance = if (isEmotionalMilestone) 10 else 7
                )
            }
        }
        } finally {
            _isAriaTyping.value = false
        }
    }

    /**
     * Occasional charming single afterthought after ~4.5 minutes ONLY during warm, light threads.
     * Strictly cancelled if the user replies, if she already sent 2 messages in a row, if she's offline/upset, or during heavy topics.
     */
    private fun scheduleSeenDoubleText(
        organicSignals: String,
        organicMemoryContext: String,
        characterContext: String,
        curiosityHint: String?
    ) {
        seenFollowUpJob?.cancel()
        seenFollowUpJob = viewModelScope.launch {
            delay(270_000L)
            val current = uiState.value
            if (_isAriaTyping.value || !current.settings.hasDedicatedChatApi) return@launch
            val liveNow = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, current.settings)
            if (liveNow.isUnavailableForInstantReply || liveNow.peakDistress >= 35) return@launch
            val lastTwo = current.companionMessages.takeLast(2)
            val lastMsg = lastTwo.lastOrNull()
            if (lastMsg == null || lastMsg.isUser) return@launch
            if (lastTwo.size == 2 && lastTwo.all { !it.isUser }) return@launch
            if (AriaCuriosityEngine.isHeavyEmotionalThread(lastMsg.text, current.companionMessages)) return@launch

            _isAriaTyping.value = true
            val followUpAttempt = nim.generateDoubleTextFollowUp(
                attemptNumber = 1,
                history = current.companionMessages,
                settings = current.settings,
                personaMode = current.personaMode,
                ariaMood = current.ariaMood,
                rhythm = current.relationshipRhythm,
                wholeLifeContext = organicSignals,
                recalledMemories = organicMemoryContext,
                characterContext = characterContext,
                curiosityHint = curiosityHint,
                isWifeUnlocked = current.relationshipProgress.isWifeUnlocked
            )
            val rawFollowUp = followUpAttempt.getOrNull()?.first.orEmpty()
            val modelId = followUpAttempt.getOrNull()?.second ?: "aria-doubletext"
            val cleanFollowUp = if (rawFollowUp.isNotBlank()) {
                AriaIdentityShield.sanitizeOutboundReply(
                    rawReply = rawFollowUp,
                    userMessage = "",
                    userName = current.settings.userName,
                    personaMode = current.personaMode,
                    companionName = current.settings.activeCompanionDisplayName,
                    isWifeUnlocked = current.relationshipProgress.isWifeUnlocked,
                    fallbackGenerator = { "" }
                ).replace("||", " ").trim()
            } else ""
            _isAriaTyping.value = false

            val afterMsg = uiState.value.companionMessages.lastOrNull()
            if (cleanFollowUp.isBlank() || afterMsg?.isUser == true) return@launch

            val sentAt = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = sentAt,
                        isUser = false,
                        text = cleanFollowUp,
                        modelUsed = modelId,
                        emotionTag = "double_text",
                        councilNotes = "",
                        companionProfileId = current.settings.companionProfileId
                    )
                )
            }
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, current.settings.companionProfileId, sentAt)
            _presenceTick.value = sentAt
            com.solstice.app.service.AriaNotificationHelper.postWhatsAppMessageNotification(
                app,
                current.settings.activeCompanionDisplayName,
                cleanFollowUp
            )
        }
    }

    fun sendDocumentToAria(uri: Uri) {
        if (_isAriaTyping.value) return
        seenFollowUpJob?.cancel()
        viewModelScope.launch {
            _statusBanner.value = "Reading full file..."
            val result = com.solstice.app.domain.ExternalChatMemoryImporter.importSharedDocument(app, uri)
            result.onSuccess { doc ->
                val markerMessage = com.solstice.app.domain.ExternalChatMemoryImporter.formatDocumentMessage(
                    filePath = doc.filePath,
                    fileName = doc.fileName,
                    sizeBytes = doc.sizeBytes,
                    lineCount = doc.lineCount,
                    preview = doc.previewText
                )
                val activeProfile = prefs.settings.value.companionProfileId
                withContext(Dispatchers.IO) {
                    dao.insertCompanionMessage(
                        CompanionMessageEntity(
                            timestampMs = System.currentTimeMillis(),
                            isUser = true,
                            text = markerMessage,
                            modelUsed = "user",
                            emotionTag = "document",
                            companionProfileId = activeProfile
                        )
                    )
                    if (doc.memoryNodes.isNotEmpty()) {
                        dao.insertMemoryNodes(doc.memoryNodes.map { it.copy(companionProfileId = activeProfile) })
                    }
                }
                _statusBanner.value = "Loaded \"${doc.fileName}\" (${com.solstice.app.domain.ExternalChatMemoryImporter.formatSize(doc.sizeBytes)} · ${doc.lineCount} lines) — tap card to read in full"
                generateAriaReplyFor(
                    trimmed = "I just shared a file with you (${doc.fileName}). Read through the full timeline carefully:\n\n${doc.aiDigest}",
                    state = uiState.value
                )
            }.onFailure { err ->
                _statusBanner.value = "Could not read file: ${err.message?.take(72) ?: "unsupported format"}"
            }
        }
    }

    fun importExternalAiMemoryUri(uri: Uri) {
        val activeProfile = prefs.settings.value.companionProfileId.trim().lowercase().ifBlank { "aria" }
        val companionLabel = prefs.settings.value.activeCompanionDisplayName
        viewModelScope.launch {
            // Auto-detect encrypted Solstice Drive Vault files picked via "Import Memory" and route to full vault recovery!
            val isSolsticeVault = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(uri)?.use { stream ->
                        val head = ByteArray(4096)
                        val read = stream.read(head)
                        if (read <= 0) false else {
                            val snippet = String(head, 0, read, Charsets.UTF_8)
                            EncryptedDriveVault.isEncryptedVaultJson(snippet) ||
                                EncryptedDriveVault.isPlaintextVaultSnapshotJson(snippet)
                        }
                    } ?: false
                }.getOrDefault(false)
            }
            if (isSolsticeVault) {
                restoreEncryptedVaultFromUri(uri)
                return@launch
            }

            _statusBanner.value = "Importing memories from file..."
            val res = com.solstice.app.domain.ExternalChatMemoryImporter.importFromUri(app, uri)
            res.onSuccess { nodes ->
                withContext(Dispatchers.IO) {
                    dao.insertMemoryNodes(nodes.map { it.copy(companionProfileId = activeProfile) })
                }
                _statusBanner.value = "Imported ${nodes.size} memories into $companionLabel's vault!"
            }.onFailure { err ->
                _statusBanner.value = "Memory import failed: ${err.message?.take(72)}"
            }
        }
    }

    fun importAriaIdentityPack(uri: Uri) {
        viewModelScope.launch {
            _statusBanner.value = "Importing Aria Identity Pack..."
            val result = com.solstice.app.data.AriaIdentityPackManager.importFromZipUri(app, uri)
            result.onSuccess { pack ->
                _identityPack.value = pack
                _statusBanner.value = "Aria Identity Pack ready! (${pack.videoCount} video loops, ${pack.sceneCount} scenes, ${"%.1f".format(pack.totalSizeMb)} MB)"
            }.onFailure { err ->
                _statusBanner.value = "Pack import failed: ${err.message?.take(72) ?: "Invalid zip"}"
            }
        }
    }

    private var wokeAriaFromSleepOnCall: Boolean = false

    fun startVideoCall() {
        seenFollowUpJob?.cancel()
        val settings = prefs.settings.value
        wokeAriaFromSleepOnCall = com.solstice.app.domain.AriaLifeStateEngine.wakeUpByCall(app, settings)
        _presenceTick.value = System.currentTimeMillis()
        _videoCallMode.value = AriaVideoCallMode.ACTIVE
        callTelecomController.notifyOutgoingCallStarted(settings.activeCompanionDisplayName)
    }

    fun triggerIncomingVideoCall() {
        seenFollowUpJob?.cancel()
        _videoCallMode.value = AriaVideoCallMode.INCOMING_RINGING
    }

    fun acceptIncomingVideoCall() {
        seenFollowUpJob?.cancel()
        com.solstice.app.service.AriaWakeUpWorker.cancelWakeUpNotification(app)
        _videoCallMode.value = AriaVideoCallMode.ACTIVE
        callTelecomController.notifyCallAnswered()
    }

    fun declineIncomingVideoCall() {
        com.solstice.app.service.AriaWakeUpWorker.cancelWakeUpNotification(app)
        com.solstice.app.service.AriaCallForegroundService.stopCallService(app)
        callTelecomController.notifyCallEnded()
        _videoCallMode.value = AriaVideoCallMode.NONE
        val settings = prefs.settings.value
        viewModelScope.launch(Dispatchers.IO) {
            val ts = System.currentTimeMillis()
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = ts,
                    isUser = false,
                    text = "Missed you just now — ring me whenever you're free.",
                    modelUsed = "aria-call",
                    emotionTag = "warm",
                    companionProfileId = settings.companionProfileId
                )
            )
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, settings.companionProfileId, ts)
            _presenceTick.value = ts
        }
    }

    fun endVideoCall(durationSeconds: Int = 0, transcript: List<String> = emptyList()) {
        com.solstice.app.service.AriaWakeUpWorker.cancelWakeUpNotification(app)
        com.solstice.app.service.AriaCallForegroundService.stopCallService(app)
        callTelecomController.notifyCallEnded()
        _videoCallMode.value = AriaVideoCallMode.NONE
        val wasWokenByMissedCall = wokeAriaFromSleepOnCall && durationSeconds < 10 && transcript.isEmpty()
        wokeAriaFromSleepOnCall = false
        val settings = prefs.settings.value

        if (wasWokenByMissedCall) {
            viewModelScope.launch(Dispatchers.IO) {
                delay(1800L)
                val caughtUp = checkAndReplyToOfflineUnreadMessages()
                if (!caughtUp) {
                    val ts = System.currentTimeMillis()
                    dao.insertCompanionMessage(
                        CompanionMessageEntity(
                            timestampMs = ts,
                            isUser = false,
                            text = "mhm... hey, I saw your missed call. I was half asleep — is everything okay? I'm up now.",
                            modelUsed = "aria-wakeup",
                            emotionTag = "cozy",
                            companionProfileId = settings.companionProfileId
                        )
                    )
                    com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, settings.companionProfileId, ts)
                    _presenceTick.value = ts
                }
            }
            return
        }
        if (durationSeconds < 2 && transcript.isEmpty()) return

        val durLabel = "%02d:%02d".format(durationSeconds / 60, durationSeconds % 60)
        val cleanTranscript = transcript.map { it.trim() }.filter { it.isNotBlank() }
        val state = uiState.value

        viewModelScope.launch(Dispatchers.IO) {
            val chatLogText = if (cleanTranscript.isNotEmpty()) {
                val preview = cleanTranscript.takeLast(6).joinToString("\n")
                "Call · $durLabel\n\n$preview"
            } else {
                "Call · $durLabel"
            }
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = System.currentTimeMillis(),
                    isUser = false,
                    text = chatLogText,
                    modelUsed = "aria-voice-call",
                    emotionTag = "call",
                    companionProfileId = settings.companionProfileId
                )
            )

            val memoryBody = if (cleanTranscript.isNotEmpty()) {
                "Voice call ($durLabel): ${cleanTranscript.joinToString(" | ").take(1200)}"
            } else {
                "Had a $durLabel voice call together."
            }
            MemoryVaultEngine.remember(
                dao = dao,
                nimClient = nim,
                settings = state.settings,
                category = "VOICE_CALL_MEMORY",
                content = memoryBody,
                tags = "voice_call,transcript,conversation",
                importance = 9
            )
            // Capture open loops & plans he mentioned on the voice call so chat continuity remembers them
            val callEndMs = System.currentTimeMillis()
            cleanTranscript.filter { it.startsWith("You:", ignoreCase = true) }.forEach { line ->
                val spoken = line.substringAfter(":").trim()
                if (spoken.isNotBlank()) {
                    com.solstice.app.domain.CompanionOpenLoopEngine.recordUserText(
                        context = app,
                        profileId = settings.companionProfileId,
                        userMessage = spoken,
                        nowMs = callEndMs
                    )
                }
            }
        }
    }

    private fun maybeAutoCheckAppUpdate() {
        viewModelScope.launch {
            delay(2_500L)
            val s = prefs.settings.value
            if (s.autoCheckUpdates && s.updateRepoSlug.isNotBlank()) {
                checkForAppUpdate(silent = true)
            }
        }
    }

    fun checkForAppUpdate(
        silent: Boolean = false,
        overrideRepoSlug: String? = null,
        overrideToken: String? = null
    ) {
        if (updateJob?.isActive == true) return
        val s = prefs.settings.value
        val repoSlug = (overrideRepoSlug ?: s.updateRepoSlug).trim()
        val token = (overrideToken ?: s.githubUpdateToken).trim()
        if (repoSlug.isBlank()) {
            if (!silent) {
                _statusBanner.value = "Enter your GitHub repo (owner/repo) in Settings to check for updates."
            }
            return
        }
        updateJob = viewModelScope.launch {
            if (!silent) {
                _updateState.value = com.solstice.app.domain.AppUpdateState.Checking
            }
            val result = com.solstice.app.domain.AppUpdateManager.checkForLatestRelease(
                repoSlugRaw = repoSlug,
                currentVersionCode = com.solstice.app.BuildConfig.VERSION_CODE,
                currentVersionName = com.solstice.app.BuildConfig.VERSION_NAME,
                optionalToken = token
            )
            result.onSuccess { info ->
                if (info != null) {
                    _updateState.value = com.solstice.app.domain.AppUpdateState.Available(info)
                } else if (!silent) {
                    _updateState.value = com.solstice.app.domain.AppUpdateState.UpToDate()
                    _statusBanner.value = "You're already on the latest Solstice build (v${com.solstice.app.BuildConfig.VERSION_NAME} · #${com.solstice.app.BuildConfig.VERSION_CODE})."
                } else {
                    _updateState.value = com.solstice.app.domain.AppUpdateState.Idle
                }
            }.onFailure { err ->
                if (!silent) {
                    val msg = err.message ?: "Could not check for updates."
                    _updateState.value = com.solstice.app.domain.AppUpdateState.Error(msg)
                    _statusBanner.value = msg
                } else {
                    _updateState.value = com.solstice.app.domain.AppUpdateState.Idle
                }
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val current = _updateState.value
        if (current is com.solstice.app.domain.AppUpdateState.ReadyToInstall) {
            launchInstallerForFile(current.info, File(current.apkPath))
            return
        }
        val info = when (current) {
            is com.solstice.app.domain.AppUpdateState.Available -> current.info
            else -> return
        }
        if (updateJob?.isActive == true) return
        val token = prefs.settings.value.githubUpdateToken.trim()
        updateJob = viewModelScope.launch {
            _updateState.value = com.solstice.app.domain.AppUpdateState.Downloading(info, 0)
            val result = com.solstice.app.domain.AppUpdateManager.downloadApk(
                context = app,
                info = info,
                optionalToken = token,
                onProgress = { pct ->
                    _updateState.value = com.solstice.app.domain.AppUpdateState.Downloading(info, pct)
                }
            )
            result.onSuccess { apkFile ->
                _updateState.value = com.solstice.app.domain.AppUpdateState.ReadyToInstall(info, apkFile.absolutePath)
                launchInstallerForFile(info, apkFile)
            }.onFailure { err ->
                val msg = err.message ?: "Update download failed."
                _updateState.value = com.solstice.app.domain.AppUpdateState.Available(info)
                _statusBanner.value = msg
            }
        }
    }

    private fun launchInstallerForFile(info: com.solstice.app.domain.AppUpdateInfo, apkFile: File) {
        val launchRes = com.solstice.app.domain.AppUpdateManager.launchApkInstaller(app, apkFile)
        when (launchRes.status) {
            com.solstice.app.domain.InstallLaunchStatus.LAUNCHED -> {
                _statusBanner.value = "Installing Solstice ${info.tagName}..."
            }
            com.solstice.app.domain.InstallLaunchStatus.NEEDS_UNKNOWN_SOURCES_PERMISSION -> {
                _statusBanner.value = launchRes.detail
            }
            com.solstice.app.domain.InstallLaunchStatus.FAILED -> {
                _statusBanner.value = launchRes.detail
            }
        }
    }

    fun dismissUpdateDialog() {
        if (_updateState.value !is com.solstice.app.domain.AppUpdateState.Downloading) {
            _updateState.value = com.solstice.app.domain.AppUpdateState.Idle
        }
    }

    fun loadOlderCompanionMessages() {
        val state = uiState.value
        if (_isLoadingOlderMessages.value || !state.hasMoreCompanionMessages) return
        val nextSize = com.solstice.app.data.repository.CompanionRepository.computeNextWindowSize(
            currentWindow = _chatWindowSize.value,
            totalCount = state.totalCompanionMessageCount
        )
        if (nextSize > _chatWindowSize.value) {
            _isLoadingOlderMessages.value = true
            _chatWindowSize.value = nextSize
        }
    }

    fun selectCompanionVoice(voiceName: String) {
        val clean = voiceName.trim()
        if (clean.isBlank()) return
        prefs.update { it.withUpdatedActiveLife { life -> life.copy(voiceName = clean) } }
        _statusBanner.value = "${prefs.settings.value.activeCompanionDisplayName}'s voice set to $clean"
    }

    fun previewCompanionVoice(voiceName: String) {
        if (_isPreviewingVoice.value) return
        val s = prefs.settings.value
        val keys = s.geminiKeyPool
        if (keys.isEmpty()) {
            _statusBanner.value = "Add a Gemini API key in Settings to preview voices."
            return
        }
        val chosen = voiceName.trim().ifBlank { s.activeCompanionVoiceName }
        viewModelScope.launch {
            _isPreviewingVoice.value = true
            _statusBanner.value = "Generating $chosen voice preview..."
            val sample = com.solstice.app.data.ai.AriaVoiceNoteEngine.generateVoicePreviewSample(
                context = app,
                apiKeys = keys,
                companionName = s.activeCompanionDisplayName,
                voiceName = chosen,
                onStatusUpdate = { status -> _statusBanner.value = status }
            )
            _isPreviewingVoice.value = false
            if (sample != null) {
                _statusBanner.value = "Playing $chosen voice preview"
                com.solstice.app.data.ai.AriaVoiceNotePlayer.togglePlay(sample.filePath, app)
            } else {
                _statusBanner.value = com.solstice.app.data.ai.AriaVoiceNoteEngine.lastApiFailureReason
                    ?: "Voice preview failed — check your Gemini key."
            }
        }
    }

    private fun copyUriToLocalFile(uri: Uri, folderName: String, prefix: String): String {
        val dir = File(app.filesDir, folderName).apply { mkdirs() }
        val file = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
        app.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        return file.absolutePath
    }

    private data class CoreDbBundle(
        val scans: List<BodyScanEntity>,
        val meds: List<MedicationEntity>,
        val rehab: List<RehabSessionEntity>,
        val sleep: List<SleepLogEntity>,
        val moods: List<MoodDiaryEntryEntity>
    )

    private data class ExtraDbBundle(
        val focus: List<FocusSessionEntity>,
        val medLogs: List<MedicationLogEntity>,
        val habits: List<DailyHabitEntity>
    )

    private data class MindDbBundle(
        val messages: List<CompanionMessageEntity>,
        val totalMessageCount: Int,
        val memories: List<MemoryNodeEntity>,
        val tracks: List<MusicTrackEntity>,
        val posts: List<FeedPostEntity>
    )

    private data class WellnessDbBundle(
        val meals: List<MealLogEntity>,
        val workouts: List<WorkoutLogEntity>,
        val measurements: List<BodyMeasurementEntity>,
        val trackers: List<CustomTrackerEntity>,
        val entries: List<CustomTrackerEntryEntity>
    )

    private data class AnalyticsBundle(
        val settings: UserProfileSettings,
        val core: CoreDbBundle,
        val extra: ExtraDbBundle,
        val mind: MindDbBundle,
        val wellness: WellnessDbBundle,
        val phoneUsage: DailyPhoneUsageSummary,
        val circadian: com.solstice.app.domain.CircadianSummary,
        val isLowMoodStreak: Boolean,
        val personaMode: CompanionPersonaMode,
        val ariaMood: com.solstice.app.domain.AriaMoodState,
        val nutritionToday: com.solstice.app.domain.NutritionDailySummary,
        val scaleSummary: com.solstice.app.domain.ScaleTrendSummary,
        val dosezySummary: com.solstice.app.domain.DosezyAdherenceSummary,
        val relationshipRhythm: com.solstice.app.domain.RelationshipRhythmReport,
        val correlations: List<com.solstice.app.domain.CorrelationInsight>,
        val lifeProfile: com.solstice.app.domain.InferredLifeProfile
    )

    private data class ChatAuxState(
        val draftText: String = "",
        val replyingToMessage: CompanionMessageEntity? = null,
        val pinnedMessages: List<CompanionMessageEntity> = emptyList(),
        val starredMessages: List<CompanionMessageEntity> = emptyList(),
        val lockScreenCallReadiness: com.solstice.app.domain.LockScreenCallReadinessStatus = com.solstice.app.domain.LockScreenCallReadinessStatus(),
        val showLockScreenCallPromptBanner: Boolean = false
    )

    private data class RuntimeFlags(
        val analyzing: Boolean,
        val typing: Boolean,
        val syncingDrive: Boolean,
        val banner: String?,
        val listenerOn: Boolean,
        val unlocked: Boolean,
        val nimModels: List<String> = emptyList(),
        val fetchingModels: Boolean = false,
        val loadingOlderMessages: Boolean = false,
        val previewingVoice: Boolean = false
    )

    private data class V6CloudBundle(
        val firebaseUser: com.google.firebase.auth.FirebaseUser?,
        val cloudUserProfile: com.solstice.app.data.cloud.UserAccountProfileDoc?,
        val cloudCompanionStates: Map<String, com.solstice.app.data.cloud.CompanionRelationshipDoc>,
        val localRelationshipOverrides: Map<String, com.solstice.app.domain.RelationshipProgressState>,
        val latestMilestoneBanner: String?,
        val adminCotConfig: com.solstice.app.domain.AdminCotRelayConfig,
        val adminCotTraces: List<com.solstice.app.domain.AdminCotTraceEntry>
    )
}
