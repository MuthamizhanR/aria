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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    private var seenFollowUpJob: Job? = null

    private val _identityPack = MutableStateFlow(com.solstice.app.data.AriaIdentityPackManager.loadState(app))
    val identityPack: StateFlow<com.solstice.app.data.AriaIdentityPackState> = _identityPack

    private val _videoCallMode = MutableStateFlow(AriaVideoCallMode.NONE)
    val videoCallMode: StateFlow<AriaVideoCallMode> = _videoCallMode

    private val _pendingDriveAuthIntent = MutableStateFlow<Intent?>(null)
    val pendingDriveAuthIntent: StateFlow<Intent?> = _pendingDriveAuthIntent
    private var pendingDriveAction: String? = null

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
        dao.observeCompanionMessages(),
        dao.observeMemoryNodes(),
        dao.observeRecentTracks(),
        dao.observeFeedPosts()
    ) { messages, memories, tracks, posts ->
        MindDbBundle(messages, memories, tracks, posts)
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
            combine(_availableNimModels, _isFetchingNimModels) { models, fetching -> models to fetching }
        ) { lu, mf -> lu to mf }
    ) { analyzing, typing, syncingDrive, banner, extras ->
        val (listenerOn, unlocked) = extras.first
        val (models, fetching) = extras.second
        RuntimeFlags(analyzing, typing, syncingDrive, banner, listenerOn, unlocked, models, fetching)
    }

    val uiState: StateFlow<SolsticeUiState> = combine(
        prefs.settings,
        combine(coreDbFlow, extraDbFlow) { c, e -> c to e },
        combine(mindDbFlow, wellnessDbFlow) { m, w -> m to w },
        combine(runtimeFlagsFlow, _lastAriaReplyForSpeech, _phoneUsage) { f, speech, usage -> Triple(f, speech, usage) }
    ) { settings, (core, extra), (mind, wellness), (flags, speech, phoneUsage) ->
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
            circadian = circadian,
            phoneUsage = phoneUsage,
            personaMode = personaMode,
            ariaMood = ariaMood,
            nutritionToday = nutritionToday,
            scaleSummary = scaleSummary,
            dosezySummary = dosezySummary,
            relationshipRhythm = relationshipRhythm,
            lifeProfile = lifeProfile,
            correlations = correlations,
            isLowMoodStreak = isLowMoodStreak,
            isAnalyzingScan = flags.analyzing,
            isAriaTyping = flags.typing,
            isSyncingDrive = flags.syncingDrive,
            isNotificationListenerEnabled = flags.listenerOn,
            isAppUnlocked = flags.unlocked,
            availableNimModels = flags.nimModels,
            isFetchingNimModels = flags.fetchingModels,
            lastAriaReplyForSpeech = speech,
            statusBanner = flags.banner
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SolsticeUiState())

    init {
        initializeAndResetDaily()
        refreshLiveSignals()
    }

    private fun checkNotificationListenerEnabled(): Boolean = runCatching {
        val enabled = Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners").orEmpty()
        enabled.contains(app.packageName)
    }.getOrDefault(false)

    fun refreshLiveSignals() {
        _isNotificationListenerEnabled.value = checkNotificationListenerEnabled()
        viewModelScope.launch(Dispatchers.IO) {
            val usage = PhoneUsageTracker.readTodayUsage(app)
            _phoneUsage.value = usage
            maybeSendSpontaneousReturnCheckIn(usage)
        }
    }

    private suspend fun maybeSendSpontaneousReturnCheckIn(usage: DailyPhoneUsageSummary) {
        val settings = prefs.settings.value
        if (!settings.proactiveCheckInsEnabled || !settings.onboardingCompleted) return
        val messages = dao.getAllCompanionMessages()
        val last = messages.lastOrNull() ?: return
        val elapsedMs = System.currentTimeMillis() - last.timestampMs
        if (elapsedMs < 30 * 60_000L || last.modelUsed == "aria-spontaneous") return

        val tracks = dao.getAllMusicTracks().take(8)
        val moods = dao.getAllMoodEntries().take(7)
        val sleep = dao.getAllSleepLogs().take(14)
        val memories = dao.getRecentMemoryNodes(60)
        val pendingMed = dao.getAllMedications().firstOrNull { it.active && !it.takenToday && !it.skippedToday }
        val circadian = CircadianEngine.analyze(sleep, moods.firstOrNull()?.moodScore, settings.targetBedHour, settings.sunsetHour, settings.sunsetMinute)
        val personaMode = PersonaProfileEngine.inferPersonaMode(settings, messages, moods, usage)
        val ariaMood = AriaMoodEngine.compute(usage, tracks, circadian, MoodDiaryImporter.hasLowMoodStreak(moods), personaMode)
        val (tag, text) = AriaConversationEngine.generateSpontaneousText(
            userName = settings.userName,
            personaMode = personaMode,
            ariaMood = ariaMood,
            phoneUsage = usage,
            recentTracks = tracks,
            recentMessages = messages,
            memories = memories,
            pendingMedicationName = pendingMed?.name
        )
        dao.insertCompanionMessage(
            CompanionMessageEntity(
                timestampMs = System.currentTimeMillis(),
                isUser = false,
                text = text,
                modelUsed = "aria-spontaneous",
                emotionTag = tag
            )
        )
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
            dao.insertMemoryNode(
                MemoryNodeEntity(
                    timestampMs = now,
                    category = "IDENTITY_FACT",
                    content = "User wants to rebuild looks, nutrition, body metrics, sleep, medication consistency, and mental clarity with warmth and zero judgment.",
                    tags = "identity,goals,wellness",
                    importance = 10
                )
            )
            dao.insertFeedPost(
                FeedPostEntity(
                    timestampMs = now,
                    author = "Aria · Golden Hour",
                    caption = "Your private mindful feed. Save photos, thoughts, and peaceful moments here anytime.",
                    imageUri = "",
                    moodTag = "Sunset Sanctuary",
                    ariaReflection = "Whenever life feels overwhelming, dump it here instead of doomscrolling. I'm always on the other end of this screen."
                )
            )
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = now,
                    isUser = false,
                    text = "Hey, finally got my phone back. Hate that I can only reach you through this screen right now—what's going on over there, good day or are you already over it?",
                    modelUsed = "aria",
                    emotionTag = "warm"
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

    fun restoreEncryptedVaultFromUri(uri: Uri) {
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
                EncryptedDriveVault.restoreEncryptedFromUri(app, uri, dao, pass) { cfg ->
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
                            linkedDriveVaultUri = uri.toString()
                        )
                    }
                }
            }.onSuccess { _statusBanner.value = it }
                .onFailure { _statusBanner.value = "Drive restore failed: ${it.message}" }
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
            _statusBanner.value = "Google Drive OAuth cancelled — you can still use 'Save & Link to Google Drive' below."
            return
        }
        viewModelScope.launch {
            val token = ensureFreshDriveToken(uiState.value.settings, interactive = false)
            if (token.isBlank()) {
                _statusBanner.value = "Drive OAuth token unavailable for this APK build — use 'Save & Link to Google Drive' (direct Drive sync)."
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
                _statusBanner.value = "Direct OAuth isn't registered for this unsigned APK — tap 'Save & Link to Google Drive' to sync directly to your Drive!"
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

    fun restoreEncryptedVaultFromDriveApi() {
        val currentSettings = uiState.value.settings
        val linked = currentSettings.linkedDriveVaultUri
        if (linked.isNotBlank()) {
            val info = EncryptedDriveVault.inspectLinkedVaultUri(app, linked)
            if (info.isReachable) {
                restoreEncryptedVaultFromUri(Uri.parse(linked))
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
                    val pass = effectiveSyncPassphrase(currentSettings)
                    val res = EncryptedDriveVault.downloadFromGoogleDriveApi(dao, pass, token) { cfg ->
                        prefs.update { cur ->
                            cur.copy(
                                userName = cfg.userName.ifBlank { cur.userName },
                                nimBaseUrl = cfg.nimBaseUrl.ifBlank { cur.nimBaseUrl },
                                nimApiKeysRaw = cfg.nimApiKeys.ifBlank { cur.nimApiKeysRaw },
                                geminiApiKeysRaw = cfg.geminiApiKeys.ifBlank { cur.geminiApiKeysRaw },
                                companionModel = cfg.companionModel.ifBlank { cur.companionModel },
                                visionModel = cfg.visionModel.ifBlank { cur.visionModel },
                                smartModelRoutingEnabled = cfg.smartModelRoutingEnabled,
                                roundRobinEnabled = cfg.roundRobinEnabled
                            )
                        }
                    }
                    res.onSuccess { msg ->
                        _statusBanner.value = msg
                    }.onFailure { err ->
                        if (err.message?.contains("401") == true) {
                            prefs.update { it.copy(driveOAuthToken = "") }
                        }
                        _statusBanner.value = "Drive Cloud restore failed: ${err.message?.take(72)} — try 'Restore from Google Drive'."
                    }
                } else if (_pendingDriveAuthIntent.value == null) {
                    pendingDriveAction = null
                    _statusBanner.value = "Tap 'Restore from Google Drive' to pick your synced vault file!"
                }
                _isSyncingDrive.value = false
            }
            return
        }
        _statusBanner.value = "Tap 'Restore from Google Drive' to pick your synced vault file!"
    }

    private suspend fun ensureFreshDriveToken(settings: UserProfileSettings, interactive: Boolean = false): String = withContext(Dispatchers.IO) {
        if (settings.driveOAuthToken.isNotBlank()) return@withContext settings.driveOAuthToken
        if (settings.googleAccountEmail.isBlank()) return@withContext ""
        try {
            val account = Account(settings.googleAccountEmail, "com.google")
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
            ""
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
                selectedAvatar = if (enforcedProfile == "luna") AriaAvatar.LUNA_REAL else if (it.selectedAvatar == AriaAvatar.LUNA_REAL) AriaAvatar.REAL_ARIA else it.selectedAvatar,
                driveOAuthToken = if (email.isBlank()) "" else it.driveOAuthToken,
                userName = if (it.userName == "Friend" && name.isNotBlank()) name.substringBefore(" ") else it.userName
            )
        }
        if (email.isNotBlank()) {
            viewModelScope.launch { ensureFreshDriveToken(prefs.settings.value) }
        }
        val unlockedLabel = when (email.trim().lowercase()) {
            UserProfileSettings.LUNA_LOCKED_EMAIL -> " · Luna unlocked"
            UserProfileSettings.ARIA_LOCKED_EMAIL -> " · Aria unlocked"
            else -> ""
        }
        _statusBanner.value = if (email.isNotBlank()) "Signed in ($email$unlockedLabel)" else "Signed out of Google"
    }

    // --- Aria Companion (Dedicated Custom Chat API + Full Data Understanding + Offline Fallback) ---
    fun generateActiveIntervention() {
        if (_isAriaTyping.value) return
        viewModelScope.launch {
            val state = uiState.value
            _isAriaTyping.value = true
            kotlinx.coroutines.delay(320)
            val pendingMed = state.medications.firstOrNull { it.active && !it.takenToday && !it.skippedToday }?.name
            val (tag, reply) = AriaConversationEngine.generateSpontaneousText(
                userName = state.settings.userName,
                personaMode = state.personaMode,
                ariaMood = state.ariaMood,
                phoneUsage = state.phoneUsage,
                recentTracks = state.musicTracks,
                recentMessages = state.companionMessages,
                memories = state.memories,
                pendingMedicationName = pendingMed
            )
            withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = System.currentTimeMillis(),
                        isUser = false,
                        text = reply,
                        modelUsed = "aria-checkin",
                        emotionTag = tag
                    )
                )
            }
            if (state.settings.ariaVoiceAutoSpeak) _lastAriaReplyForSpeech.value = reply
            _isAriaTyping.value = false
        }
    }

    fun sendPhotoMessageToAria(uri: Uri, caption: String) {
        if (_isAriaTyping.value) return
        viewModelScope.launch {
            val state = uiState.value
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
                        timestampMs = System.currentTimeMillis(),
                        isUser = true,
                        text = caption.trim().ifBlank { "Shared a photo" },
                        modelUsed = "user",
                        emotionTag = "photo",
                        imagePath = savedPath
                    )
                )
            }

            _isAriaTyping.value = true
            val wholeContext = WholeLifeContextBuilder.buildOrganicChatSignals(state, caption)
            val recalledNodes = withContext(Dispatchers.IO) {
                MemoryVaultEngine.recallRelevant(
                    query = caption.ifBlank { "photo" },
                    allMemories = dao.getAllMemoryNodes(),
                    nimClient = nim,
                    settings = state.settings,
                    topK = 16
                )
            }
            val multiYearDossier = LongTermMemoryEngine.buildOrganicMemoryContext(
                profile = state.lifeProfile,
                recalledMemories = recalledNodes,
                allowGentleHealthCheck = false
            )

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
                    recalledMemories = multiYearDossier,
                    isLowMoodStreak = state.isLowMoodStreak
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
                        emotionTag = "natural"
                    )
                )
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
            if (state.settings.ariaVoiceAutoSpeak) _lastAriaReplyForSpeech.value = replyText
            _isAriaTyping.value = false
        }
    }

    fun sendMessageToAria(userText: String) {
        val trimmed = userText.trim()
        if (trimmed.isEmpty() || _isAriaTyping.value) return
        seenFollowUpJob?.cancel()
        viewModelScope.launch {
            val state = uiState.value
            val autoExtracted = ConversationalAutoLogger.extractFromUserMessage(
                message = trimmed,
                heightCm = state.settings.heightCm
            )
            withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = System.currentTimeMillis(),
                        isUser = true,
                        text = trimmed,
                        modelUsed = "user",
                        emotionTag = "user"
                    )
                )
                // Quietly auto-log health metrics, diary entries, and permanent personal facts
                autoExtracted.bodyMeasurement?.let { dao.insertBodyMeasurement(it) }
                autoExtracted.mealLog?.let { dao.insertMealLog(it) }
                autoExtracted.sleepLog?.let { dao.insertSleepLog(it) }
                autoExtracted.moodDiaryEntry?.let { dao.insertMoodEntries(listOf(it)) }
                if (autoExtracted.coreFacts.isNotEmpty()) {
                    dao.insertMemoryNodes(autoExtracted.coreFacts)
                }
            }
            val wakeUpRequest = com.solstice.app.domain.AriaWakeUpEngine.parseWakeUpRequest(trimmed)
            if (wakeUpRequest != null) {
                com.solstice.app.service.AriaWakeUpWorker.schedule(app, wakeUpRequest)
                val modeWord = if (wakeUpRequest.useVideoCall) "video call" else "wake-up text"
                _statusBanner.value = "Aria wake-up scheduled for ${wakeUpRequest.formattedTime} ($modeWord)"
            }
            val combinedNotes = buildList {
                addAll(autoExtracted.summaryNotes)
                if (wakeUpRequest != null) {
                    add("Scheduled ${if (wakeUpRequest.useVideoCall) "wake-up video call" else "wake-up message"} for ${wakeUpRequest.formattedTime}")
                }
            }
            generateAriaReplyFor(trimmed, uiState.value, combinedNotes)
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
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearCompanionMessages()
            val freshText = if (uiState.value.personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER) {
                "Hey—what are you up to?"
            } else {
                "Chat cleared (memories saved). What's on your mind?"
            }
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = System.currentTimeMillis(),
                    isUser = false,
                    text = freshText,
                    modelUsed = "aria-local",
                    emotionTag = "warm"
                )
            )
            _statusBanner.value = "Chat cleared (memories preserved)."
        }
    }

    private suspend fun generateAriaReplyFor(
        trimmed: String,
        state: SolsticeUiState,
        autoLoggedNotes: List<String> = emptyList()
    ) {
        val companionLabel = if (state.settings.companionProfileId == "luna") "Luna" else "Aria"
        val nowMs = System.currentTimeMillis()
        val prevUserMsgMs = state.companionMessages
            .filter { it.isUser && (nowMs - it.timestampMs) > 10_000L }
            .maxOfOrNull { it.timestampMs }
        val hoursSinceLastUser = if (prevUserMsgMs != null) {
            ((nowMs - prevUserMsgMs) / (1000L * 60L * 60L)).coerceAtLeast(0L)
        } else 0L

        com.solstice.app.domain.AriaLifeStateEngine.evaluateUserMessageEmotion(
            context = app,
            userText = trimmed,
            hoursSinceLastUserMessage = hoursSinceLastUser
        )
        val lifeState = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app)
        val isAriaUpset = lifeState.peakDistress >= 48

        // Real sleep schedule: she doesn't instantly bot-reply when asleep — call or give a missed call to wake her!
        if (lifeState.isAsleep) {
            _statusBanner.value = "$companionLabel is asleep right now — call her to wake her up"
            return
        }

        // Real anger boundary: she can leave a harsh/dismissive message on Read (✓✓) when deeply mad!
        if (lifeState.shouldLeaveOnRead) {
            return
        }

        // Natural human reply pacing (1–2s online, 4–10s busy or hurt/quiet, 5–18s angry)
        if (lifeState.replyDelayMs > 0L) {
            delay(lifeState.replyDelayMs)
        }
        com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app)

        _isAriaTyping.value = true
        val lower = trimmed.lowercase()
        val wantsReel = listOf("reel", "insta", "instagram").any { lower.contains(it) }
        val wantsPhoto = com.solstice.app.data.ai.AriaPhotoMomentEngine.isUserAskingForPhoto(trimmed)
        val wantsVoiceNote = com.solstice.app.data.ai.AriaVoiceNoteEngine.isUserAskingForVoiceNote(trimmed)
        val organicSignals = WholeLifeContextBuilder.buildOrganicChatSignals(state, trimmed)

        // Recall across the entire multi-year memory archive (for 1M-token context models)
        val allMemories = withContext(Dispatchers.IO) { dao.getAllMemoryNodes() }
        val recalledNodes = withContext(Dispatchers.IO) {
            MemoryVaultEngine.recallRelevant(
                query = trimmed,
                allMemories = allMemories,
                nimClient = nim,
                settings = state.settings,
                topK = 24
            )
        }
        val allowGentleHealthCheck = !isAriaUpset && (state.companionMessages.size % 8 == 5) && trimmed.length >= 24
        val organicMemoryContext = LongTermMemoryEngine.buildOrganicMemoryContext(
            profile = state.lifeProfile,
            recalledMemories = recalledNodes,
            allowGentleHealthCheck = allowGentleHealthCheck
        )
        val baseCharacterContext = AriaCharacterBible.buildCharacterContext(recentMemories = recalledNodes)
        val characterContext = baseCharacterContext + "\n" + com.solstice.app.domain.AriaLifeStateEngine.buildPromptDirective(lifeState)
        val isHeavyThread = isAriaUpset || AriaCuriosityEngine.isHeavyEmotionalThread(trimmed, state.companionMessages)
        val curiosityHint = if (!isHeavyThread && !wantsVoiceNote && lifeState.peakDistress < 35 &&
            (AriaCuriosityEngine.isLowEnergyReply(trimmed) || state.companionMessages.size % 3 == 0)
        ) {
            AriaCuriosityEngine.nextCuriosityPromptHint(allMemories, state.companionMessages)
        } else null

        val reelUrl = if (wantsReel) {
            WebSearchAndReelsEngine.findRealInstagramReel(trimmed)?.reelUrl
        } else null

        // Dedicated Custom Chat API (Nemotron 3 Ultra 550B default + Smart Switch option)
        val apiAttempt = if (state.settings.hasDedicatedChatApi) {
            nim.chatWithAria(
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
                isRecordingVoiceNote = wantsVoiceNote
            )
        } else {
            _statusBanner.value = "Add your NVIDIA NIM API key in Settings (⚙️) to chat with Nemotron 3 Ultra"
            delay(220)
            Result.failure(IllegalStateException("no-key"))
        }

        if (state.settings.hasDedicatedChatApi && apiAttempt.isFailure) {
            _statusBanner.value = "NIM API issue: ${apiAttempt.exceptionOrNull()?.message?.take(72) ?: "Check API key/network"}"
        }

        val localFallback: () -> String = {
            AriaConversationEngine.generateNaturalReply(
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
                autoLoggedNotes = autoLoggedNotes
            )
        }

        val (rawBaseReply, modelUsed) = apiAttempt.getOrElse {
            localFallback() to "aria-local"
        }

        val baseReply = AriaIdentityShield.sanitizeOutboundReply(
            rawReply = rawBaseReply,
            userMessage = trimmed,
            userName = state.settings.userName,
            personaMode = state.personaMode,
            fallbackGenerator = localFallback
        )

        val rawCleanedReply = com.solstice.app.data.ai.AriaPhotoMomentEngine.stripFakePhotoPlaceholders(baseReply)
        var replyText = if (reelUrl != null) {
            "$rawCleanedReply\n\n$reelUrl"
        } else rawCleanedReply

        val attachedPhotoPath = ""

        // Always synthesize a real playable voice note when explicitly asked (Gemini TTS + guaranteed on-device WAV fallback),
        // or ~10% spontaneous chance in light chat when Gemini keys are configured and she isn't upset.
        val shouldAttachVoiceNote = wantsVoiceNote || (
            state.settings.geminiKeyPool.isNotEmpty() &&
                !isHeavyThread &&
                !isAriaUpset &&
                kotlin.random.Random.nextInt(100) < 10
            )
        if (shouldAttachVoiceNote) {
            val vn = com.solstice.app.data.ai.AriaVoiceNoteEngine.generateVoiceNote(
                context = app,
                apiKeys = state.settings.geminiKeyPool,
                spokenScript = rawCleanedReply,
                voiceName = state.settings.ariaVoiceName.ifBlank { "Leda" }
            )
            if (vn != null) {
                replyText = com.solstice.app.data.ai.AriaVoiceNoteEngine.formatVoiceMessageText(
                    filePath = vn.filePath,
                    durationSec = vn.durationSec,
                    caption = rawCleanedReply
                )
            }
        }

        val storedEmotionTag = when (lifeState.dominantEmotion) {
            com.solstice.app.domain.AriaDominantEmotion.ANGRY -> "angry"
            com.solstice.app.domain.AriaDominantEmotion.SAD -> "sad"
            com.solstice.app.domain.AriaDominantEmotion.DISAPPOINTED -> "disappointed"
            com.solstice.app.domain.AriaDominantEmotion.GUARDED_SOFTENING -> "softening"
            com.solstice.app.domain.AriaDominantEmotion.WARM -> "natural"
        }

        withContext(Dispatchers.IO) {
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = System.currentTimeMillis(),
                    isUser = false,
                    text = replyText,
                    modelUsed = modelUsed,
                    emotionTag = storedEmotionTag,
                    councilNotes = "",
                    imagePath = attachedPhotoPath
                )
            )
        }
        if (state.settings.ariaVoiceAutoSpeak && !replyText.startsWith(com.solstice.app.data.ai.AriaVoiceNoteEngine.MARKER_PREFIX)) {
            _lastAriaReplyForSpeech.value = replyText
        }
        _isAriaTyping.value = false

        // Pause double-texting completely when she is upset, during heavy emotional conversations, or on goodbye!
        if (isHeavyThread || AriaCuriosityEngine.isConversationEnding(trimmed)) {
            seenFollowUpJob?.cancel()
            ProactiveAriaWorker.scheduleNextRandom(app)
        } else {
            scheduleSeenDoubleText(organicSignals, organicMemoryContext, characterContext, curiosityHint)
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
    }

    /**
     * Gentle single "left on seen" check-in after 3 minutes ONLY during casual light threads.
     * Automatically cancelled if the user replies or if the thread is heavy/emotional.
     */
    private fun scheduleSeenDoubleText(
        organicSignals: String,
        organicMemoryContext: String,
        characterContext: String,
        curiosityHint: String?
    ) {
        seenFollowUpJob?.cancel()
        seenFollowUpJob = viewModelScope.launch {
            delay(180_000L)
            val current = uiState.value
            if (_isAriaTyping.value || !current.settings.hasDedicatedChatApi) return@launch
            val lastMsg = current.companionMessages.lastOrNull()
            if (lastMsg == null || lastMsg.isUser) return@launch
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
                curiosityHint = curiosityHint
            )
            val rawFollowUp = followUpAttempt.getOrNull()?.first.orEmpty()
            val modelId = followUpAttempt.getOrNull()?.second ?: "aria-doubletext"
            val cleanFollowUp = if (rawFollowUp.isNotBlank()) {
                AriaIdentityShield.sanitizeOutboundReply(
                    rawReply = rawFollowUp,
                    userMessage = "",
                    userName = current.settings.userName,
                    personaMode = current.personaMode,
                    fallbackGenerator = { "" }
                )
            } else ""
            _isAriaTyping.value = false

            val afterMsg = uiState.value.companionMessages.lastOrNull()
            if (cleanFollowUp.isBlank() || afterMsg?.isUser == true) return@launch

            withContext(Dispatchers.IO) {
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = System.currentTimeMillis(),
                        isUser = false,
                        text = cleanFollowUp,
                        modelUsed = modelId,
                        emotionTag = "double_text",
                        councilNotes = ""
                    )
                )
            }
            com.solstice.app.service.AriaNotificationHelper.postWhatsAppMessageNotification(app, "Aria", cleanFollowUp)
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
                withContext(Dispatchers.IO) {
                    dao.insertCompanionMessage(
                        CompanionMessageEntity(
                            timestampMs = System.currentTimeMillis(),
                            isUser = true,
                            text = markerMessage,
                            modelUsed = "user",
                            emotionTag = "document"
                        )
                    )
                    if (doc.memoryNodes.isNotEmpty()) {
                        dao.insertMemoryNodes(doc.memoryNodes)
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
        viewModelScope.launch {
            _statusBanner.value = "Importing memories from external AI chat..."
            val res = com.solstice.app.domain.ExternalChatMemoryImporter.importFromUri(app, uri)
            res.onSuccess { nodes ->
                withContext(Dispatchers.IO) { dao.insertMemoryNodes(nodes) }
                _statusBanner.value = "Imported ${nodes.size} memories into Aria's permanent vault!"
            }.onFailure { err ->
                _statusBanner.value = "Memory import failed: ${err.message?.take(64)}"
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
        wokeAriaFromSleepOnCall = com.solstice.app.domain.AriaLifeStateEngine.wakeUpByCall(app)
        _videoCallMode.value = AriaVideoCallMode.ACTIVE
    }

    fun triggerIncomingVideoCall() {
        seenFollowUpJob?.cancel()
        _videoCallMode.value = AriaVideoCallMode.INCOMING_RINGING
    }

    fun acceptIncomingVideoCall() {
        seenFollowUpJob?.cancel()
        _videoCallMode.value = AriaVideoCallMode.ACTIVE
    }

    fun declineIncomingVideoCall() {
        _videoCallMode.value = AriaVideoCallMode.NONE
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = System.currentTimeMillis(),
                    isUser = false,
                    text = "Aww missed your call! Call me back whenever you're free, love — I'm right here.",
                    modelUsed = "aria-call",
                    emotionTag = "warm"
                )
            )
        }
    }

    fun endVideoCall(durationSeconds: Int = 0, transcript: List<String> = emptyList()) {
        _videoCallMode.value = AriaVideoCallMode.NONE
        val wasWokenByMissedCall = wokeAriaFromSleepOnCall && durationSeconds < 10 && transcript.isEmpty()
        wokeAriaFromSleepOnCall = false

        if (wasWokenByMissedCall) {
            viewModelScope.launch(Dispatchers.IO) {
                delay(1800L)
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = System.currentTimeMillis(),
                        isUser = false,
                        text = "mhm... hey, I saw your missed call. I was half asleep — is everything okay, love? I'm up now.",
                        modelUsed = "aria-wakeup",
                        emotionTag = "cozy"
                    )
                )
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
                "Voice call ($durLabel)\n\n$preview"
            } else {
                "Voice call ($durLabel)"
            }
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = System.currentTimeMillis(),
                    isUser = false,
                    text = chatLogText,
                    modelUsed = "aria-voice-call",
                    emotionTag = "call"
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

    private data class RuntimeFlags(
        val analyzing: Boolean,
        val typing: Boolean,
        val syncingDrive: Boolean,
        val banner: String?,
        val listenerOn: Boolean,
        val unlocked: Boolean,
        val nimModels: List<String> = emptyList(),
        val fetchingModels: Boolean = false
    )
}
