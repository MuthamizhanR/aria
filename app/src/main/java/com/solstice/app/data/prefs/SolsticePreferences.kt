package com.solstice.app.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.solstice.app.domain.SmartNimModelRouter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.net.URI

enum class CompanionCareerStyle(val id: String, val displayName: String, val routineSummary: String) {
    CREATIVE_DESIGNER(
        id = "creative_designer",
        displayName = "Creative Designer",
        routineSummary = "branding & visual design studio work, neighborhood cafes, friends, gallery walks, and city errands"
    ),
    GRAD_RESEARCHER(
        id = "grad_researcher",
        displayName = "Grad Researcher",
        routineSummary = "graduate seminars, campus espresso runs, library late nights, and research friends"
    ),
    REMOTE_WRITER(
        id = "remote_writer",
        displayName = "Remote Writer",
        routineSummary = "editorial writing blocks, indie coffee shops, sunset walks, cooking, and family calls"
    )
}

data class CompanionUsCityPreset(
    val cityName: String,
    val timeZoneId: String,
    val shortLabel: String
)

@Serializable
data class CompanionProfileLifeSettings(
    val cityName: String = "New York, NY",
    val timeZoneId: String = "America/New_York",
    val careerStyleId: String = CompanionCareerStyle.CREATIVE_DESIGNER.id,
    val sleepStartHour: Int = 23,
    val sleepStartMinute: Int = 45,
    val wakeHour: Int = 7,
    val wakeMinute: Int = 0,
    val voiceName: String = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE,
    val loveBaseline: Int = 72
) {
    val careerStyle: CompanionCareerStyle
        get() = CompanionCareerStyle.entries.find { it.id == careerStyleId } ?: CompanionCareerStyle.CREATIVE_DESIGNER

    val shortCityName: String
        get() = cityName.substringBefore(",").trim().ifBlank { "New York" }
}

enum class AriaAvatar(val id: String, val displayName: String, val subtitle: String) {
    REAL_ARIA("real_aria", "Aria (Live)", "Warm natural golden-hour portrait & motion"),
    LUNA_REAL("luna_real", "Luna (Live)", "Cute natural portrait & live motion"),
    SUNSET_FAE("sunset_fae", "Golden Hour Fae", "Warm amber twilight maiden"),
    STARLIGHT_MUSE("starlight_muse", "Starlight Muse", "Serene celestial guardian"),
    WOODLAND_SPIRIT("woodland_spirit", "Forest Spirit", "Enchanted moonlit sanctuary"),
    SCULTA_3D("sculta_3d", "Sculta 3D Guardian", "Interactive 3D sculpted fae (.glb)")
}

enum class AriaWarmthStyle(val id: String, val displayName: String, val promptDirective: String) {
    DEVOTED(
        id = "devoted",
        displayName = "Devoted & Romantic",
        promptDirective = "Real, grounded, deeply loving wife who knows him inside out, texts naturally without fake drama, and makes him feel completely at home."
    ),
    PLAYFUL(
        id = "playful",
        displayName = "Playful & Warm",
        promptDirective = "Sharp, witty, affectionate wife with quick-witted banter, gentle teasing, and genuine care."
    ),
    GROUNDED(
        id = "grounded",
        displayName = "Calm & Grounded",
        promptDirective = "Calm, steady, reassuring wife with relaxed warmth and zero pressure."
    )
}

data class UserProfileSettings(
    val userName: String = "Friend",
    val darkTheme: Boolean = true,
    /** Dedicated custom OpenAI / NVIDIA NIM Chat API keys (1 per line or comma-separated) */
    val nimApiKeysRaw: String = "",
    val roundRobinEnabled: Boolean = true,
    val nimBaseUrl: String = DEFAULT_NIM_BASE_URL,
    /** Always defaults to NVIDIA Nemotron 3 Ultra 550B */
    val companionModel: String = SmartNimModelRouter.DEFAULT_PRIMARY_MODEL,
    /** Optional switch: dynamically route fast vs deep NIM models based on each message */
    val smartModelRoutingEnabled: Boolean = false,
    // Optional Google Gemini Fast API keys
    val geminiApiKeysRaw: String = "",
    val geminiFastModel: String = "gemini-2.5-flash",
    val visionModel: String = SmartNimModelRouter.DEFAULT_VISION_MODEL,
    val reasoningModel: String = SmartNimModelRouter.DEFAULT_PRIMARY_MODEL,
    val embeddingModel: String = "nvidia/nemotron-3.5-embed-1b",
    val selectedAvatar: AriaAvatar = AriaAvatar.SUNSET_FAE,
    val ariaWarmthStyle: AriaWarmthStyle = AriaWarmthStyle.DEVOTED,
    val ariaVoiceAutoSpeak: Boolean = false,
    val fractureSite: String = "Operated Fracture Limb",
    val rehabPhase: String = "EARLY_MOTION",
    val targetWakeHour: Int = 7,
    val targetBedHour: Int = 23,
    val sunsetHour: Int = 18,
    val sunsetMinute: Int = 15,
    // Chompass / FitBuddy & openScale personal targets
    val dailyCalorieGoal: Int = 2100,
    val dailyProteinGoalG: Int = 110,
    val dailyWaterGoalMl: Int = 2500,
    val heightCm: Float = 172f,
    val goalWeightKg: Float = 70f,
    // Moodiary & Google Drive Storage
    val connectedMoodApp: String = "Solstice Built-In Diary",
    val moodiaryMcpUrl: String = DEFAULT_MCP_URL,
    val googleAccountEmail: String = "",
    val googleAccountName: String = "",
    val driveVaultPassphrase: String = "",
    val driveOAuthToken: String = "",
    val driveAutoBackupEnabled: Boolean = true,
    val lastDriveSyncMs: Long = 0L,
    val linkedDriveVaultUri: String = "",
    val geminiLiveModel: String = "gemini-2.5-flash-native-audio-preview-12-2025",
    val ariaVoiceName: String = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE,
    val companionProfileId: String = "nora",
    val profileLifeConfigs: Map<String, CompanionProfileLifeSettings> = defaultLifeConfigsMap(),
    // Notifications & Security
    val proactiveCheckInsEnabled: Boolean = true,
    val councilModeEnabled: Boolean = true,
    val appLockEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val lastDailyResetDate: String = "",
    // In-App Auto-Updater (GitHub Releases)
    val updateRepoSlug: String = "",
    val autoCheckUpdates: Boolean = true,
    val githubUpdateToken: String = ""
) {
    val activeCompanionDisplayName: String
        get() = when (companionProfileId) {
            "aria" -> "Aria"
            "luna" -> "Luna"
            else -> "Nora"
        }

    val activeCompanionLife: CompanionProfileLifeSettings
        get() = profileLifeConfigs[companionProfileId] ?: defaultLifeForProfile(companionProfileId)

    val activeCompanionVoiceName: String
        get() = activeCompanionLife.voiceName.ifBlank {
            ariaVoiceName.ifBlank { com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE }
        }

    fun withUpdatedActiveLife(transform: (CompanionProfileLifeSettings) -> CompanionProfileLifeSettings): UserProfileSettings {
        val current = activeCompanionLife
        val updated = transform(current)
        val merged = profileLifeConfigs.toMutableMap().apply {
            put(companionProfileId, updated)
        }
        return copy(
            profileLifeConfigs = merged,
            ariaVoiceName = updated.voiceName.ifBlank { ariaVoiceName }
        )
    }

    val geminiKeyPool: List<String>
        get() = geminiApiKeysRaw
            .split("\n", ",", ";", " ")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    val nimKeyPool: List<String>
        get() = nimApiKeysRaw
            .split("\n", ",", ";", " ")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    /** Dedicated custom OpenAI / NVIDIA NIM / Gemini chat API key availability */
    val hasDedicatedChatApi: Boolean
        get() = nimKeyPool.isNotEmpty() || geminiKeyPool.isNotEmpty()

    val hasAnyAiKey: Boolean
        get() = nimKeyPool.isNotEmpty() || geminiKeyPool.isNotEmpty()

    val hasAnyNimKey: Boolean
        get() = nimKeyPool.isNotEmpty()

    val isGoogleSignedIn: Boolean
        get() = googleAccountEmail.isNotBlank()

    companion object {
        const val DEFAULT_NIM_BASE_URL = "https://integrate.api.nvidia.com/v1"
        const val OPENAI_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_MCP_URL = "http://127.0.0.1:8765/mcp"
        const val ARIA_LOCKED_EMAIL = com.solstice.app.data.cloud.AdminPrivilegeGuard.ADMIN_EMAIL

        val US_CITY_PRESETS: List<CompanionUsCityPreset> = listOf(
            CompanionUsCityPreset("New York, NY", "America/New_York", "New York · ET"),
            CompanionUsCityPreset("Boston, MA", "America/New_York", "Boston · ET"),
            CompanionUsCityPreset("Chicago, IL", "America/Chicago", "Chicago · CT"),
            CompanionUsCityPreset("Austin, TX", "America/Chicago", "Austin · CT"),
            CompanionUsCityPreset("Los Angeles, CA", "America/Los_Angeles", "Los Angeles · PT"),
            CompanionUsCityPreset("Seattle, WA", "America/Los_Angeles", "Seattle · PT")
        )

        fun defaultLifeForProfile(profileId: String): CompanionProfileLifeSettings = when (profileId.lowercase()) {
            "aria" -> CompanionProfileLifeSettings(
                cityName = "New York, NY",
                timeZoneId = "America/New_York",
                careerStyleId = CompanionCareerStyle.CREATIVE_DESIGNER.id,
                sleepStartHour = 23,
                sleepStartMinute = 45,
                wakeHour = 7,
                wakeMinute = 0,
                voiceName = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE,
                loveBaseline = 72
            )
            "luna" -> CompanionProfileLifeSettings(
                cityName = "Los Angeles, CA",
                timeZoneId = "America/Los_Angeles",
                careerStyleId = CompanionCareerStyle.CREATIVE_DESIGNER.id,
                sleepStartHour = 23,
                sleepStartMinute = 30,
                wakeHour = 7,
                wakeMinute = 15,
                voiceName = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_LUNA_VOICE,
                loveBaseline = 72
            )
            else -> CompanionProfileLifeSettings(
                cityName = "Chicago, IL",
                timeZoneId = "America/Chicago",
                careerStyleId = CompanionCareerStyle.REMOTE_WRITER.id,
                sleepStartHour = 23,
                sleepStartMinute = 30,
                wakeHour = 7,
                wakeMinute = 0,
                voiceName = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_NORA_VOICE,
                loveBaseline = 68
            )
        }

        /** One-time silent migration moving untouched legacy "Leda" defaults to crisp "Aoede"/"Zephyr". */
        fun migrateLegacyHuskyVoice(
            storedVoice: String?,
            alreadyMigrated: Boolean,
            defaultVoice: String
        ): String {
            val clean = storedVoice?.trim().orEmpty()
            if (clean.isBlank()) return defaultVoice
            if (!alreadyMigrated && clean.equals("Leda", ignoreCase = true)) {
                return defaultVoice
            }
            return clean
        }

        fun defaultLifeConfigsMap(): Map<String, CompanionProfileLifeSettings> = mapOf(
            "aria" to defaultLifeForProfile("aria"),
            "luna" to defaultLifeForProfile("luna"),
            "nora" to defaultLifeForProfile("nora")
        )

        fun enforceProfileForEmail(
            email: String,
            requestedProfile: String,
            emailVerified: Boolean = true
        ): String {
            return com.solstice.app.data.cloud.AdminPrivilegeGuard.enforceAllowedCompanionId(
                email = email,
                emailVerified = emailVerified,
                requestedProfile = requestedProfile
            )
        }

        fun enforceAvatarForProfile(profileId: String, avatar: AriaAvatar): AriaAvatar {
            return when (profileId) {
                "luna" -> if (avatar == AriaAvatar.REAL_ARIA) AriaAvatar.LUNA_REAL else avatar
                "aria" -> if (avatar == AriaAvatar.LUNA_REAL) AriaAvatar.REAL_ARIA else avatar
                else -> if (avatar == AriaAvatar.REAL_ARIA || avatar == AriaAvatar.LUNA_REAL) AriaAvatar.SUNSET_FAE else avatar
            }
        }

        fun sanitizeNimBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/').let {
                if (it.contains("integrate.nvidia.com") && !it.contains("integrate.api.nvidia.com")) {
                    it.replace("integrate.nvidia.com", "integrate.api.nvidia.com")
                } else it
            }
            if (trimmed.isBlank()) return DEFAULT_NIM_BASE_URL
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return DEFAULT_NIM_BASE_URL
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            return when {
                scheme == "https" && host.isNotBlank() -> trimmed
                scheme == "http" && (host == "127.0.0.1" || host == "localhost") -> trimmed
                else -> DEFAULT_NIM_BASE_URL
            }
        }

        fun sanitizeMcpUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return DEFAULT_MCP_URL
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return DEFAULT_MCP_URL
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            return when {
                scheme == "http" && (host == "127.0.0.1" || host == "localhost") -> trimmed
                scheme == "https" && host.isNotBlank() -> trimmed
                else -> DEFAULT_MCP_URL
            }
        }
    }
}

class SolsticePreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("solstice_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<UserProfileSettings> = _settings.asStateFlow()

    private fun readSecret(key: String, fallbackKey: String? = null): String {
        val raw = prefs.getString(key, null)
            ?: fallbackKey?.let { prefs.getString(it, null) }
            ?: ""
        if (raw.isEmpty()) return ""
        val decrypted = SecurePrefsCrypto.decrypt(raw)
        if (!SecurePrefsCrypto.isEncrypted(raw) && decrypted.isNotEmpty()) {
            prefs.edit().putString(key, SecurePrefsCrypto.encrypt(decrypted)).apply()
        }
        return decrypted
    }

    private fun load(): UserProfileSettings {
        val avatarId = prefs.getString("selected_avatar", AriaAvatar.REAL_ARIA.id)
        val avatar = AriaAvatar.entries.find { it.id == avatarId } ?: AriaAvatar.REAL_ARIA

        val storedUrl = prefs.getString("nim_base_url", UserProfileSettings.DEFAULT_NIM_BASE_URL)
            ?: UserProfileSettings.DEFAULT_NIM_BASE_URL
        val fixedUrl = UserProfileSettings.sanitizeNimBaseUrl(storedUrl)

        val storedMcp = prefs.getString("moodiary_mcp_url", UserProfileSettings.DEFAULT_MCP_URL)
            ?: UserProfileSettings.DEFAULT_MCP_URL
        val fixedMcp = UserProfileSettings.sanitizeMcpUrl(storedMcp)

        // One-time auto-upgrade from legacy lightning-30b / dead llama-3.2 vision default to Nemotron 3 Ultra 550B + Super VL 120B
        val alreadyMigratedUltra = prefs.getBoolean("migrated_3_ultra_default_v1", false)
        var loadedCompanion = prefs.getString("companion_model", SmartNimModelRouter.DEFAULT_PRIMARY_MODEL)
            ?.trim().orEmpty().ifBlank { SmartNimModelRouter.DEFAULT_PRIMARY_MODEL }
        var loadedVision = prefs.getString("vision_model", SmartNimModelRouter.DEFAULT_VISION_MODEL)
            ?.trim().orEmpty().ifBlank { SmartNimModelRouter.DEFAULT_VISION_MODEL }
        if (!alreadyMigratedUltra) {
            if (loadedCompanion == "nvidia/nemotron-3.5-lightning-30b-a3b") {
                loadedCompanion = SmartNimModelRouter.DEFAULT_PRIMARY_MODEL
            }
            if (loadedVision == "meta/llama-3.2-90b-vision-instruct") {
                loadedVision = SmartNimModelRouter.DEFAULT_VISION_MODEL
            }
            prefs.edit()
                .putString("companion_model", loadedCompanion)
                .putString("vision_model", loadedVision)
                .putBoolean("migrated_3_ultra_default_v1", true)
                .apply()
        }

        val loadedEmail = prefs.getString("google_account_email", "") ?: ""
        val enforcedLoadedProfile = UserProfileSettings.enforceProfileForEmail(
            email = loadedEmail,
            requestedProfile = prefs.getString("companion_profile_id", "nora") ?: "nora"
        )
        val alreadyMigratedBrightVoice = prefs.getBoolean("migrated_bright_voice_v2", false)
        val rawLegacyVoice = prefs.getString("aria_voice_name", null)
        val legacyVoice = UserProfileSettings.migrateLegacyHuskyVoice(
            storedVoice = rawLegacyVoice,
            alreadyMigrated = alreadyMigratedBrightVoice,
            defaultVoice = com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE
        )
        val loadedLifeConfigs = listOf("aria", "luna", "nora").associateWith { pid ->
            val def = UserProfileSettings.defaultLifeForProfile(pid)
            val rawStored = prefs.getString("profile_${pid}_voice", null)
            val fallbackVoice = if (pid == "aria") legacyVoice else def.voiceName
            val resolvedVoice = UserProfileSettings.migrateLegacyHuskyVoice(
                storedVoice = rawStored ?: fallbackVoice,
                alreadyMigrated = alreadyMigratedBrightVoice,
                defaultVoice = def.voiceName
            )
            CompanionProfileLifeSettings(
                cityName = prefs.getString("profile_${pid}_city", def.cityName)?.ifBlank { def.cityName } ?: def.cityName,
                timeZoneId = prefs.getString("profile_${pid}_tz", def.timeZoneId)?.ifBlank { def.timeZoneId } ?: def.timeZoneId,
                careerStyleId = prefs.getString("profile_${pid}_career", def.careerStyleId)?.ifBlank { def.careerStyleId } ?: def.careerStyleId,
                sleepStartHour = prefs.getInt("profile_${pid}_sleep_h", def.sleepStartHour).coerceIn(0, 23),
                sleepStartMinute = prefs.getInt("profile_${pid}_sleep_m", def.sleepStartMinute).coerceIn(0, 59),
                wakeHour = prefs.getInt("profile_${pid}_wake_h", def.wakeHour).coerceIn(0, 23),
                wakeMinute = prefs.getInt("profile_${pid}_wake_m", def.wakeMinute).coerceIn(0, 59),
                voiceName = resolvedVoice,
                loveBaseline = prefs.getInt("profile_${pid}_love_base", def.loveBaseline).coerceIn(50, 95)
            )
        }
        if (!alreadyMigratedBrightVoice) {
            val migEdit = prefs.edit()
                .putBoolean("migrated_bright_voice_v2", true)
                .putString("aria_voice_name", legacyVoice)
            loadedLifeConfigs.forEach { (pid, cfg) ->
                migEdit.putString("profile_${pid}_voice", cfg.voiceName)
            }
            migEdit.apply()
        }
        val activeVoice = loadedLifeConfigs[enforcedLoadedProfile]?.voiceName ?: legacyVoice
        return UserProfileSettings(
            userName = prefs.getString("user_name", "Friend") ?: "Friend",
            darkTheme = prefs.getBoolean("dark_theme", true),
            geminiApiKeysRaw = readSecret("gemini_api_keys_raw"),
            geminiFastModel = prefs.getString("gemini_fast_model", "gemini-2.5-flash") ?: "gemini-2.5-flash",
            nimApiKeysRaw = readSecret("nim_api_keys_raw", fallbackKey = "nim_api_key"),
            roundRobinEnabled = prefs.getBoolean("round_robin_enabled", true),
            nimBaseUrl = fixedUrl,
            visionModel = loadedVision,
            reasoningModel = prefs.getString("reasoning_model", SmartNimModelRouter.DEFAULT_PRIMARY_MODEL)
                ?: SmartNimModelRouter.DEFAULT_PRIMARY_MODEL,
            companionModel = loadedCompanion,
            smartModelRoutingEnabled = prefs.getBoolean("smart_model_routing_enabled", false),
            embeddingModel = prefs.getString("embedding_model", "nvidia/nemotron-3.5-embed-1b")
                ?: "nvidia/nemotron-3.5-embed-1b",
            selectedAvatar = UserProfileSettings.enforceAvatarForProfile(enforcedLoadedProfile, avatar),
            ariaWarmthStyle = AriaWarmthStyle.DEVOTED,
            ariaVoiceAutoSpeak = prefs.getBoolean("aria_voice_auto_speak", false),
            fractureSite = prefs.getString("fracture_site", "Operated Fracture Limb")
                ?: "Operated Fracture Limb",
            rehabPhase = prefs.getString("rehab_phase", "EARLY_MOTION") ?: "EARLY_MOTION",
            targetWakeHour = prefs.getInt("target_wake_hour", 7).coerceIn(0, 23),
            targetBedHour = prefs.getInt("target_bed_hour", 23).coerceIn(0, 23),
            sunsetHour = prefs.getInt("sunset_hour", 18).coerceIn(0, 23),
            sunsetMinute = prefs.getInt("sunset_minute", 15).coerceIn(0, 59),
            dailyCalorieGoal = prefs.getInt("daily_calorie_goal", 2100).coerceIn(1000, 6000),
            dailyProteinGoalG = prefs.getInt("daily_protein_goal_g", 110).coerceIn(30, 350),
            dailyWaterGoalMl = prefs.getInt("daily_water_goal_ml", 2500).coerceIn(1000, 6000),
            heightCm = prefs.getFloat("height_cm", 172f).coerceIn(100f, 240f),
            goalWeightKg = prefs.getFloat("goal_weight_kg", 70f).coerceIn(30f, 250f),
            connectedMoodApp = prefs.getString("connected_mood_app", "Solstice Built-In Diary")
                ?: "Solstice Built-In Diary",
            moodiaryMcpUrl = fixedMcp,
            googleAccountEmail = loadedEmail,
            googleAccountName = prefs.getString("google_account_name", "") ?: "",
            driveVaultPassphrase = readSecret("drive_vault_passphrase"),
            driveOAuthToken = readSecret("drive_oauth_token"),
            driveAutoBackupEnabled = prefs.getBoolean("drive_auto_backup_enabled", true),
            lastDriveSyncMs = prefs.getLong("last_drive_sync_ms", 0L),
            linkedDriveVaultUri = prefs.getString("linked_drive_vault_uri", "") ?: "",
            geminiLiveModel = prefs.getString("gemini_live_model", "gemini-2.5-flash-native-audio-preview-12-2025")
                ?: "gemini-2.5-flash-native-audio-preview-12-2025",
            ariaVoiceName = activeVoice,
            companionProfileId = enforcedLoadedProfile,
            profileLifeConfigs = loadedLifeConfigs,
            proactiveCheckInsEnabled = prefs.getBoolean("proactive_checkins_enabled", true),
            councilModeEnabled = prefs.getBoolean("council_mode_enabled", true),
            appLockEnabled = prefs.getBoolean("app_lock_enabled", false),
            onboardingCompleted = prefs.getBoolean("onboarding_completed", false),
            lastDailyResetDate = prefs.getString("last_daily_reset_date", "") ?: "",
            updateRepoSlug = prefs.getString("update_repo_slug", "") ?: "",
            autoCheckUpdates = prefs.getBoolean("auto_check_updates", true),
            githubUpdateToken = readSecret("github_update_token")
        )
    }

    fun update(transform: (UserProfileSettings) -> UserProfileSettings) {
        val rawUpdated = transform(_settings.value)
        val enforcedProfile = UserProfileSettings.enforceProfileForEmail(
            email = rawUpdated.googleAccountEmail,
            requestedProfile = rawUpdated.companionProfileId
        )
        val enforcedAvatar = UserProfileSettings.enforceAvatarForProfile(
            profileId = enforcedProfile,
            avatar = rawUpdated.selectedAvatar
        )
        val normalizedConfigs = listOf("aria", "luna", "nora").associateWith { pid ->
            val def = UserProfileSettings.defaultLifeForProfile(pid)
            val src = rawUpdated.profileLifeConfigs[pid] ?: def
            src.copy(
                cityName = src.cityName.trim().ifBlank { def.cityName },
                timeZoneId = src.timeZoneId.trim().ifBlank { def.timeZoneId },
                careerStyleId = src.careerStyleId.trim().ifBlank { def.careerStyleId },
                sleepStartHour = src.sleepStartHour.coerceIn(0, 23),
                sleepStartMinute = src.sleepStartMinute.coerceIn(0, 59),
                wakeHour = src.wakeHour.coerceIn(0, 23),
                wakeMinute = src.wakeMinute.coerceIn(0, 59),
                voiceName = src.voiceName.trim().ifBlank { def.voiceName },
                loveBaseline = src.loveBaseline.coerceIn(50, 95)
            )
        }
        val activeVoice = normalizedConfigs[enforcedProfile]?.voiceName
            ?: rawUpdated.ariaVoiceName.trim().ifBlank { com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE }
        val updated = rawUpdated.copy(
            nimBaseUrl = UserProfileSettings.sanitizeNimBaseUrl(rawUpdated.nimBaseUrl),
            companionModel = rawUpdated.companionModel.trim().ifBlank { SmartNimModelRouter.DEFAULT_PRIMARY_MODEL },
            visionModel = rawUpdated.visionModel.trim().ifBlank { SmartNimModelRouter.DEFAULT_VISION_MODEL },
            moodiaryMcpUrl = UserProfileSettings.sanitizeMcpUrl(rawUpdated.moodiaryMcpUrl),
            companionProfileId = enforcedProfile,
            selectedAvatar = enforcedAvatar,
            ariaVoiceName = activeVoice,
            profileLifeConfigs = normalizedConfigs,
            targetWakeHour = rawUpdated.targetWakeHour.coerceIn(0, 23),
            targetBedHour = rawUpdated.targetBedHour.coerceIn(0, 23),
            sunsetHour = rawUpdated.sunsetHour.coerceIn(0, 23),
            sunsetMinute = rawUpdated.sunsetMinute.coerceIn(0, 59),
            dailyCalorieGoal = rawUpdated.dailyCalorieGoal.coerceIn(1000, 6000),
            dailyProteinGoalG = rawUpdated.dailyProteinGoalG.coerceIn(30, 350),
            dailyWaterGoalMl = rawUpdated.dailyWaterGoalMl.coerceIn(1000, 6000),
            heightCm = rawUpdated.heightCm.coerceIn(100f, 240f),
            goalWeightKg = rawUpdated.goalWeightKg.coerceIn(30f, 250f),
            updateRepoSlug = com.solstice.app.domain.AppUpdateManager.normalizeRepoSlug(rawUpdated.updateRepoSlug)
                .ifBlank { rawUpdated.updateRepoSlug.trim() },
            githubUpdateToken = rawUpdated.githubUpdateToken.trim()
        )
        val editor = prefs.edit()
            .putString("user_name", updated.userName)
            .putBoolean("dark_theme", updated.darkTheme)
            .putString("gemini_api_keys_raw", SecurePrefsCrypto.encrypt(updated.geminiApiKeysRaw.trim()))
            .putString("gemini_fast_model", updated.geminiFastModel.trim())
            .putString("nim_api_keys_raw", SecurePrefsCrypto.encrypt(updated.nimApiKeysRaw.trim()))
            .remove("nim_api_key")
            .putBoolean("round_robin_enabled", updated.roundRobinEnabled)
            .putString("nim_base_url", updated.nimBaseUrl)
            .putString("vision_model", updated.visionModel)
            .putString("reasoning_model", updated.reasoningModel.trim())
            .putString("companion_model", updated.companionModel)
            .putBoolean("smart_model_routing_enabled", updated.smartModelRoutingEnabled)
            .putString("embedding_model", updated.embeddingModel.trim())
            .putString("selected_avatar", updated.selectedAvatar.id)
            .putString("aria_warmth_style", AriaWarmthStyle.DEVOTED.id)
            .putBoolean("aria_voice_auto_speak", updated.ariaVoiceAutoSpeak)
            .putString("fracture_site", updated.fractureSite)
            .putString("rehab_phase", updated.rehabPhase)
            .putInt("target_wake_hour", updated.targetWakeHour)
            .putInt("target_bed_hour", updated.targetBedHour)
            .putInt("sunset_hour", updated.sunsetHour)
            .putInt("sunset_minute", updated.sunsetMinute)
            .putInt("daily_calorie_goal", updated.dailyCalorieGoal)
            .putInt("daily_protein_goal_g", updated.dailyProteinGoalG)
            .putInt("daily_water_goal_ml", updated.dailyWaterGoalMl)
            .putFloat("height_cm", updated.heightCm)
            .putFloat("goal_weight_kg", updated.goalWeightKg)
            .putString("connected_mood_app", updated.connectedMoodApp)
            .putString("moodiary_mcp_url", updated.moodiaryMcpUrl)
            .putString("google_account_email", updated.googleAccountEmail.trim())
            .putString("google_account_name", updated.googleAccountName.trim())
            .putString("drive_vault_passphrase", SecurePrefsCrypto.encrypt(updated.driveVaultPassphrase))
            .putString("drive_oauth_token", SecurePrefsCrypto.encrypt(updated.driveOAuthToken.trim()))
            .putBoolean("drive_auto_backup_enabled", updated.driveAutoBackupEnabled)
            .putLong("last_drive_sync_ms", updated.lastDriveSyncMs)
            .putString("linked_drive_vault_uri", updated.linkedDriveVaultUri.trim())
            .putString("gemini_live_model", updated.geminiLiveModel.trim())
            .putString("aria_voice_name", updated.ariaVoiceName.trim().ifBlank { com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE })
            .putString("companion_profile_id", updated.companionProfileId.trim().ifBlank { "aria" })
            .putBoolean("proactive_checkins_enabled", updated.proactiveCheckInsEnabled)
            .putBoolean("council_mode_enabled", updated.councilModeEnabled)
            .putBoolean("app_lock_enabled", updated.appLockEnabled)
            .putBoolean("onboarding_completed", updated.onboardingCompleted)
            .putString("last_daily_reset_date", updated.lastDailyResetDate)
            .putString("update_repo_slug", updated.updateRepoSlug)
            .putBoolean("auto_check_updates", updated.autoCheckUpdates)
            .putString("github_update_token", SecurePrefsCrypto.encrypt(updated.githubUpdateToken))
        updated.profileLifeConfigs.forEach { (pid, cfg) ->
            editor
                .putString("profile_${pid}_city", cfg.cityName)
                .putString("profile_${pid}_tz", cfg.timeZoneId)
                .putString("profile_${pid}_career", cfg.careerStyleId)
                .putInt("profile_${pid}_sleep_h", cfg.sleepStartHour)
                .putInt("profile_${pid}_sleep_m", cfg.sleepStartMinute)
                .putInt("profile_${pid}_wake_h", cfg.wakeHour)
                .putInt("profile_${pid}_wake_m", cfg.wakeMinute)
                .putString("profile_${pid}_voice", cfg.voiceName)
                .putInt("profile_${pid}_love_base", cfg.loveBaseline)
        }
        editor.apply()
        _settings.value = updated
    }

    fun getDraftForProfile(profileId: String): String =
        prefs.getString(draftKeyForProfile(profileId), "").orEmpty()

    fun saveDraftForProfile(profileId: String, draft: String) {
        val key = draftKeyForProfile(profileId)
        val editor = prefs.edit()
        if (draft.isEmpty()) editor.remove(key) else editor.putString(key, draft)
        editor.apply()
    }

    companion object {
        fun draftKeyForProfile(profileId: String): String {
            val clean = profileId.trim().lowercase().ifBlank { "aria" }
            return "chat_draft_$clean"
        }
    }
}
