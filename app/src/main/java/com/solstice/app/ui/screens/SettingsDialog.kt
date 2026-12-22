package com.solstice.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.AccountPicker
import com.google.android.gms.common.api.Scope
import com.solstice.app.data.prefs.UserProfileSettings
import com.solstice.app.domain.PhoneUsageTracker
import com.solstice.app.ui.theme.LocalSolsticeColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.LaunchedEffect
import com.solstice.app.BuildConfig
import com.solstice.app.domain.AppUpdateState
import com.solstice.app.domain.EncryptedDriveVault
import com.solstice.app.domain.ExternalChatMemoryImporter
import com.solstice.app.domain.SmartNimModelRouter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    settings: UserProfileSettings,
    onDismiss: () -> Unit,
    onSave: ((UserProfileSettings) -> UserProfileSettings) -> Unit,
    onTestChatApi: () -> Unit,
    onSyncDriveApi: () -> Unit,
    onRestoreDriveApi: () -> Unit,
    onGoogleAccountSelected: (String, String) -> Unit,
    availableNimModels: List<String> = emptyList(),
    isFetchingNimModels: Boolean = false,
    onFetchNimModels: () -> Unit = {},
    onExportVaultUri: (android.net.Uri) -> Unit = {},
    onRestoreVaultUri: (android.net.Uri) -> Unit = {},
    onExportChatUri: (android.net.Uri) -> Unit = {},
    pendingDriveAuthIntent: Intent? = null,
    onConsumeDriveAuthIntent: () -> Unit = {},
    onDriveAuthConsentResult: (Boolean) -> Unit = {},
    onAuthorizeDriveCloud: () -> Unit = {},
    onUnlinkDriveVault: () -> Unit = {},
    updateState: AppUpdateState = AppUpdateState.Idle,
    onCheckForUpdate: (repoSlug: String, token: String) -> Unit = { _, _ -> },
    isPreviewingVoice: Boolean = false,
    onPreviewVoice: (String) -> Unit = {},
    cloudUserProfile: com.solstice.app.data.cloud.UserAccountProfileDoc? = null,
    relationshipProgress: com.solstice.app.domain.RelationshipProgressState = com.solstice.app.domain.RelationshipProgressState(),
    onSwitchCompanion: (String) -> Unit = {},
    onSavePrivacyConsent: (analyticsConsent: Boolean, chatAdaptationConsent: Boolean) -> Unit = { _, _ -> },
    onEraseCloudTelemetry: () -> Unit = {},
    onResetCompanionWarmth: () -> Unit = {},
    onSignOut: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current

    var userName by remember(settings) { mutableStateOf(settings.userName) }
    var chatBaseUrl by remember(settings) { mutableStateOf(settings.nimBaseUrl) }
    var chatModel by remember(settings) { mutableStateOf(settings.companionModel) }
    var smartModelRouting by remember(settings) { mutableStateOf(settings.smartModelRoutingEnabled) }
    var visionModel by remember(settings) { mutableStateOf(settings.visionModel) }
    var chatApiKeys by remember(settings) { mutableStateOf(settings.nimApiKeysRaw) }
    var geminiApiKeys by remember(settings) { mutableStateOf(settings.geminiApiKeysRaw) }
    var geminiLiveModel by remember(settings) { mutableStateOf(settings.geminiLiveModel) }
    var companionProfileId by remember(settings) { mutableStateOf(settings.companionProfileId) }
    val initialActiveLife = remember(settings, companionProfileId) {
        settings.profileLifeConfigs[companionProfileId] ?: UserProfileSettings.defaultLifeForProfile(companionProfileId)
    }
    var ariaVoiceName by remember(settings, companionProfileId) {
        mutableStateOf(initialActiveLife.voiceName.ifBlank { com.solstice.app.domain.VoiceProsodyDirector.DEFAULT_ARIA_VOICE })
    }
    var companionCityName by remember(settings, companionProfileId) { mutableStateOf(initialActiveLife.cityName) }
    var companionTimeZoneId by remember(settings, companionProfileId) { mutableStateOf(initialActiveLife.timeZoneId) }
    var companionCareerStyleId by remember(settings, companionProfileId) { mutableStateOf(initialActiveLife.careerStyleId) }
    var companionSleepHour by remember(settings, companionProfileId) { mutableStateOf(initialActiveLife.sleepStartHour.toString()) }
    var companionWakeHour by remember(settings, companionProfileId) { mutableStateOf(initialActiveLife.wakeHour.toString()) }
    var roundRobinEnabled by remember(settings) { mutableStateOf(settings.roundRobinEnabled) }

    var dailyCalGoal by remember(settings) { mutableStateOf(settings.dailyCalorieGoal.toString()) }
    var dailyProteinGoal by remember(settings) { mutableStateOf(settings.dailyProteinGoalG.toString()) }
    var dailyWaterGoal by remember(settings) { mutableStateOf(settings.dailyWaterGoalMl.toString()) }
    var heightCm by remember(settings) { mutableStateOf("%.0f".format(settings.heightCm)) }
    var goalWeightKg by remember(settings) { mutableStateOf("%.1f".format(settings.goalWeightKg)) }

    var driveAutoBackup by remember(settings) { mutableStateOf(settings.driveAutoBackupEnabled) }
    var vaultPassphrase by remember(settings) { mutableStateOf(settings.driveVaultPassphrase) }
    var moodiaryMcpUrl by remember(settings) { mutableStateOf(settings.moodiaryMcpUrl) }
    var proactiveEnabled by remember(settings) { mutableStateOf(settings.proactiveCheckInsEnabled) }
    var voiceAutoSpeak by remember(settings) { mutableStateOf(settings.ariaVoiceAutoSpeak) }
    var appLockEnabled by remember(settings) { mutableStateOf(settings.appLockEnabled) }
    var darkTheme by remember(settings) { mutableStateOf(settings.darkTheme) }
    var fractureSite by remember(settings) { mutableStateOf(settings.fractureSite) }
    var updateRepoSlug by remember(settings) { mutableStateOf(settings.updateRepoSlug) }
    var autoCheckUpdates by remember(settings) { mutableStateOf(settings.autoCheckUpdates) }
    var githubUpdateToken by remember(settings) { mutableStateOf(settings.githubUpdateToken) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val accountPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val email = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME).orEmpty()
            if (email.isNotBlank()) {
                val display = email.substringBefore("@").replaceFirstChar { it.uppercase() }
                onGoogleAccountSelected(email, display)
            }
        }
    }

    val googleSignInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        runCatching {
            val account = task.result
            val email = account?.email.orEmpty()
            val name = account?.displayName.orEmpty()
            if (email.isNotBlank()) {
                onGoogleAccountSelected(email, name)
            } else {
                val pickIntent = AccountPicker.newChooseAccountIntent(
                    AccountPicker.AccountChooserOptions.Builder()
                        .setAllowableAccountsTypes(listOf("com.google"))
                        .build()
                )
                accountPickerLauncher.launch(pickIntent)
            }
        }.onFailure {
            val pickIntent = AccountPicker.newChooseAccountIntent(
                AccountPicker.AccountChooserOptions.Builder()
                    .setAllowableAccountsTypes(listOf("com.google"))
                    .build()
            )
            accountPickerLauncher.launch(pickIntent)
        }
    }

    val driveOAuthConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        onDriveAuthConsentResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(pendingDriveAuthIntent) {
        if (pendingDriveAuthIntent != null) {
            onConsumeDriveAuthIntent()
            runCatching { driveOAuthConsentLauncher.launch(pendingDriveAuthIntent) }
                .onFailure { onDriveAuthConsentResult(false) }
        }
    }

    val saveVaultLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportVaultUri(uri)
    }

    val restoreVaultLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onRestoreVaultUri(uri)
    }

    val exportChatLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) onExportChatUri(uri)
    }

    fun applySave() {
        onSave {
            val activePid = UserProfileSettings.enforceProfileForEmail(it.googleAccountEmail, companionProfileId)
            val prevLife = it.profileLifeConfigs[activePid] ?: UserProfileSettings.defaultLifeForProfile(activePid)
            val updatedLife = prevLife.copy(
                cityName = companionCityName.trim().ifBlank { prevLife.cityName },
                timeZoneId = companionTimeZoneId.trim().ifBlank { prevLife.timeZoneId },
                careerStyleId = companionCareerStyleId.trim().ifBlank { prevLife.careerStyleId },
                sleepStartHour = companionSleepHour.toIntOrNull()?.coerceIn(0, 23) ?: prevLife.sleepStartHour,
                wakeHour = companionWakeHour.toIntOrNull()?.coerceIn(0, 23) ?: prevLife.wakeHour,
                voiceName = ariaVoiceName.trim().ifBlank { prevLife.voiceName }
            )
            val updatedMap = it.profileLifeConfigs.toMutableMap().apply {
                put(activePid, updatedLife)
            }
            it.copy(
                userName = userName.ifBlank { "Friend" },
                darkTheme = darkTheme,
                nimBaseUrl = UserProfileSettings.sanitizeNimBaseUrl(chatBaseUrl),
                companionModel = chatModel.trim().ifBlank { SmartNimModelRouter.DEFAULT_PRIMARY_MODEL },
                smartModelRoutingEnabled = smartModelRouting,
                visionModel = visionModel.trim().ifBlank { SmartNimModelRouter.DEFAULT_VISION_MODEL },
                nimApiKeysRaw = chatApiKeys.trim(),
                geminiApiKeysRaw = geminiApiKeys.trim(),
                geminiLiveModel = geminiLiveModel.trim().ifBlank { "gemini-2.5-flash-native-audio-preview-12-2025" },
                ariaVoiceName = updatedLife.voiceName,
                companionProfileId = activePid,
                profileLifeConfigs = updatedMap,
                roundRobinEnabled = roundRobinEnabled,
                dailyCalorieGoal = dailyCalGoal.toIntOrNull()?.coerceIn(1000, 6000) ?: it.dailyCalorieGoal,
                dailyProteinGoalG = dailyProteinGoal.toIntOrNull()?.coerceIn(30, 350) ?: it.dailyProteinGoalG,
                dailyWaterGoalMl = dailyWaterGoal.toIntOrNull()?.coerceIn(1000, 6000) ?: it.dailyWaterGoalMl,
                heightCm = heightCm.toFloatOrNull()?.coerceIn(100f, 240f) ?: it.heightCm,
                goalWeightKg = goalWeightKg.toFloatOrNull()?.coerceIn(30f, 250f) ?: it.goalWeightKg,
                driveAutoBackupEnabled = driveAutoBackup,
                driveVaultPassphrase = vaultPassphrase,
                moodiaryMcpUrl = UserProfileSettings.sanitizeMcpUrl(moodiaryMcpUrl),
                proactiveCheckInsEnabled = proactiveEnabled,
                councilModeEnabled = false,
                ariaVoiceAutoSpeak = voiceAutoSpeak,
                appLockEnabled = appLockEnabled,
                fractureSite = fractureSite.ifBlank { "Operated Fracture Limb" },
                updateRepoSlug = updateRepoSlug.trim(),
                autoCheckUpdates = autoCheckUpdates,
                githubUpdateToken = githubUpdateToken.trim()
            )
        }
    }

    val lastSyncLabel = remember(settings.lastDriveSyncMs) {
        if (settings.lastDriveSyncMs <= 0L) "Not synced yet"
        else "Last synced ${SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(settings.lastDriveSyncMs))}"
    }

    val presetIds = remember { SmartNimModelRouter.CHAT_PRESETS.map { it.modelId }.toSet() }
    val extraLiveModels = remember(availableNimModels) {
        availableNimModels.filterNot { it in presetIds }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Solstice · NVIDIA NIM Models, Keys & Drive") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Dedicated Chat-Only AI API (NVIDIA NIM / OpenAI)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ext.companionRose, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("NVIDIA NIM Brain & Model Selection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Defaulted to Nemotron 3 Ultra 550B. Tap any chip below to switch models.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = chatBaseUrl.contains("nvidia.com", ignoreCase = true),
                                onClick = {
                                    chatBaseUrl = UserProfileSettings.DEFAULT_NIM_BASE_URL
                                    if (chatModel.startsWith("gpt-")) chatModel = SmartNimModelRouter.DEFAULT_PRIMARY_MODEL
                                    if (visionModel.startsWith("gpt-")) visionModel = SmartNimModelRouter.DEFAULT_VISION_MODEL
                                },
                                label = { Text("NVIDIA NIM") }
                            )
                            FilterChip(
                                selected = chatBaseUrl.contains("openai.com", ignoreCase = true),
                                onClick = {
                                    chatBaseUrl = UserProfileSettings.OPENAI_BASE_URL
                                    if (chatModel.contains("nvidia/")) chatModel = "gpt-4o-mini"
                                    if (visionModel.contains("meta/") || visionModel.contains("nvidia/")) visionModel = "gpt-4o-mini"
                                },
                                label = { Text("OpenAI") }
                            )
                        }

                        val keyCount = remember(chatApiKeys) {
                            chatApiKeys.split("\n", ",", ";", " ").map { it.trim() }.filter { it.isNotBlank() }.distinct().size
                        }
                        OutlinedTextField(
                            value = chatApiKeys,
                            onValueChange = { chatApiKeys = it },
                            label = { Text("NVIDIA NIM API Keys (1 per line · $keyCount loaded)") },
                            supportingText = { Text("Paste 3–4+ keys for automatic round-robin & failover. Keystore encrypted.") },
                            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dedicated_chat_api_key_input")
                        )
                        SettingsToggleRow("Round-Robin Across All API Keys", roundRobinEnabled) { roundRobinEnabled = it }

                        // NIM Primary Chat Model Selector Chips
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Primary NIM Chat Model", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            TextButton(
                                onClick = {
                                    applySave()
                                    onFetchNimModels()
                                },
                                enabled = !isFetchingNimModels
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isFetchingNimModels) "Loading..." else "Fetch Live Models")
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SmartNimModelRouter.CHAT_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = chatModel == preset.modelId,
                                    onClick = { chatModel = preset.modelId },
                                    label = { Text(preset.shortName) }
                                )
                            }
                            extraLiveModels.forEach { liveId ->
                                FilterChip(
                                    selected = chatModel == liveId,
                                    onClick = { chatModel = liveId },
                                    label = { Text(liveId.substringAfterLast('/')) }
                                )
                            }
                        }

                        val activePreset = SmartNimModelRouter.CHAT_PRESETS.firstOrNull { it.modelId == chatModel }
                        if (activePreset != null) {
                            Text(
                                text = activePreset.subtitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.looksGold
                            )
                        }

                        // Optional Smart Switch by Message Toggle
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SettingsToggleRow("Auto-Switch Model by Message", smartModelRouting) { smartModelRouting = it }
                                Text(
                                    text = if (smartModelRouting) {
                                        "ON: Snappy model for 1–5 word pings, Nemotron 3 Ultra 550B for deep/emotional/Thanglish/memory chats."
                                    } else {
                                        "OFF (Default): Locked strictly to ${SmartNimModelRouter.friendlyNameFor(chatModel)} on every message."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        OutlinedTextField(
                            value = chatModel,
                            onValueChange = { chatModel = it },
                            label = { Text("Active / Custom Chat Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("Photo Vision Model", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SmartNimModelRouter.VISION_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = visionModel == preset.modelId,
                                    onClick = { visionModel = preset.modelId },
                                    label = { Text(preset.shortName) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = visionModel,
                            onValueChange = { visionModel = it },
                            label = { Text("Photo Vision Model ID (auto-fallback enabled)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = chatBaseUrl,
                            onValueChange = { chatBaseUrl = it },
                            label = { Text("NIM / OpenAI-Compatible Base URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = geminiApiKeys,
                            onValueChange = { geminiApiKeys = it },
                            label = { Text("Google Gemini Key(s) — Live Voice Call & Backup") },
                            supportingText = { Text("Powers real-time Gemini Live human voice calls (paste 1–3 keys, one per line)") },
                            minLines = 1,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("Gemini Live Voice Call Model", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "Gemini 2.5 Native Audio" to "gemini-2.5-flash-native-audio-preview-12-2025",
                                "Gemini 3.8 Live" to "gemini-3.8-live",
                                "Gemini 4 Live" to "gemini-4-live"
                            ).forEach { (label, id) ->
                                FilterChip(
                                    selected = geminiLiveModel == id,
                                    onClick = { geminiLiveModel = id },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        val activeCompanionLabel = when (companionProfileId) {
                            "luna" -> "Luna"
                            "aria" -> "Aria"
                            else -> "Nora"
                        }
                        Text("$activeCompanionLabel Call & Voice Note Voice", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            com.solstice.app.domain.VoiceProsodyDirector.VOICE_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = ariaVoiceName.equals(preset.voiceName, ignoreCase = true),
                                    onClick = { ariaVoiceName = preset.voiceName },
                                    label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("settings_voice_chip_${preset.voiceName.lowercase()}")
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                applySave()
                                onPreviewVoice(ariaVoiceName)
                            },
                            enabled = !isPreviewingVoice,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_preview_voice_button")
                        ) {
                            Text(if (isPreviewingVoice) "Recording $ariaVoiceName preview..." else "Preview $ariaVoiceName Voice")
                        }

                        Text("$activeCompanionLabel's American City & Time Zone", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            UserProfileSettings.US_CITY_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = companionCityName == preset.cityName && companionTimeZoneId == preset.timeZoneId,
                                    onClick = {
                                        companionCityName = preset.cityName
                                        companionTimeZoneId = preset.timeZoneId
                                    },
                                    label = { Text(preset.shortLabel, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        val previewZone = remember(companionTimeZoneId) {
                            com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(companionTimeZoneId)
                        }
                        val previewLocalClock = remember(companionTimeZoneId) {
                            java.time.Instant.now().atZone(previewZone)
                                .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a z", Locale.US))
                        }
                        val previewOffset = remember(companionTimeZoneId, companionCityName) {
                            com.solstice.app.domain.AriaLifeStateEngine.formatTimeDifferenceSummary(
                                nowMs = System.currentTimeMillis(),
                                companionZone = previewZone,
                                userZone = java.time.ZoneId.systemDefault(),
                                shortCityName = companionCityName.substringBefore(",").trim().ifBlank { "New York" }
                            )
                        }
                        Text(
                            text = "$companionCityName · $previewLocalClock ($previewOffset)",
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.companionRose
                        )

                        Text("$activeCompanionLabel's Career & Daily Routine", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            com.solstice.app.data.prefs.CompanionCareerStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = companionCareerStyleId == style.id,
                                    onClick = { companionCareerStyleId = style.id },
                                    label = { Text(style.displayName, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = companionSleepHour,
                                onValueChange = { companionSleepHour = it.filter(Char::isDigit).take(2) },
                                label = { Text("Sleep Hour (US 0–23)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = companionWakeHour,
                                onValueChange = { companionWakeHour = it.filter(Char::isDigit).take(2) },
                                label = { Text("Wake Hour (US 0–23)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                applySave()
                                onTestChatApi()
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("test_chat_api_button")
                        ) {
                            Text("Save & Test All API Keys")
                        }
                    }
                }

                // 2. Google Account (Profile) & Verified Google Drive Encrypted Vault
                val linkedVaultInfo = remember(settings.linkedDriveVaultUri, settings.lastDriveSyncMs) {
                    EncryptedDriveVault.inspectLinkedVaultUri(context, settings.linkedDriveVaultUri)
                }
                val hasOAuthToken = settings.driveOAuthToken.isNotBlank()
                val isDriveConnected = linkedVaultInfo.isReachable || hasOAuthToken

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Part A: Google Profile (Companion Access) — honestly labelled, never confused with Drive sync!
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AccountCircle, contentDescription = null, tint = ext.mindSky, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (settings.isGoogleSignedIn) settings.googleAccountEmail else "Google Account (Profile)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (settings.isGoogleSignedIn) {
                                        "Active profile · ${settings.activeCompanionDisplayName} unlocked"
                                    } else {
                                        "Pick your Google account for companion access & identity"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                if (settings.isGoogleSignedIn) {
                                    onGoogleAccountSelected("", "")
                                } else {
                                    val pickIntent = AccountPicker.newChooseAccountIntent(
                                        AccountPicker.AccountChooserOptions.Builder()
                                            .setAllowableAccountsTypes(listOf("com.google"))
                                            .build()
                                    )
                                    accountPickerLauncher.launch(pickIntent)
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("google_account_button")
                        ) {
                            Text(if (settings.isGoogleSignedIn) "Switch / Remove Google Account" else "Choose Google Account")
                        }

                        // Part B: Verified Google Drive Encrypted Backup Status
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isDriveConnected) {
                                ext.healthMint.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isDriveConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                                    contentDescription = null,
                                    tint = if (isDriveConnected) ext.healthMint else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when {
                                            linkedVaultInfo.isReachable -> "Connected · ${linkedVaultInfo.providerLabel}"
                                            hasOAuthToken -> "Connected · Google Drive AppData Cloud"
                                            else -> "Google Drive Vault Not Linked Yet"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDriveConnected) ext.healthMint else MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = when {
                                            linkedVaultInfo.isReachable -> {
                                                val sz = if (linkedVaultInfo.sizeBytes > 0L) {
                                                    " (${ExternalChatMemoryImporter.formatSize(linkedVaultInfo.sizeBytes)})"
                                                } else ""
                                                "${linkedVaultInfo.fileName}$sz · $lastSyncLabel"
                                            }
                                            hasOAuthToken -> "Private appDataFolder · $lastSyncLabel"
                                            else -> "Picking an email alone doesn't sync Drive. Tap 'Save & Link to Google Drive' below to pick a real folder inside your Google Drive."
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        SettingsToggleRow("Daily Automatic Drive Backup", driveAutoBackup) { driveAutoBackup = it }

                        OutlinedTextField(
                            value = vaultPassphrase,
                            onValueChange = { vaultPassphrase = it },
                            label = { Text("Vault Passphrase (Optional — Auto-Detected on Restore)") },
                            placeholder = { Text("Leave blank for automatic recovery or enter custom key") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_vault_passphrase_input")
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    applySave()
                                    saveVaultLauncher.launch("aria_sync_vault.json")
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_link_drive_button")
                            ) {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (linkedVaultInfo.isReachable) "Change File" else "Save to Drive")
                            }
                            OutlinedButton(
                                onClick = {
                                    applySave()
                                    restoreVaultLauncher.launch(arrayOf("application/json", "*/*"))
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("restore_link_drive_button")
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Restore File")
                            }
                        }

                        if (isDriveConnected) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = {
                                        applySave()
                                        onSyncDriveApi()
                                    },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sync_drive_now_button")
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sync Now")
                                }
                                OutlinedButton(
                                    onClick = {
                                        applySave()
                                        onRestoreDriveApi()
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("restore_drive_now_button")
                                ) {
                                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Restore Now")
                                }
                            }
                            if (linkedVaultInfo.isReachable) {
                                TextButton(
                                    onClick = onUnlinkDriveVault,
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Unlink Drive File")
                                }
                            }
                        } else if (settings.isGoogleSignedIn) {
                            OutlinedButton(
                                onClick = {
                                    applySave()
                                    onAuthorizeDriveCloud()
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("authorize_drive_oauth_button")
                            ) {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Authorize Google Drive OAuth Cloud")
                            }
                        }

                        OutlinedButton(
                            onClick = { exportChatLauncher.launch("aria_chat_export.txt") },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Export Full Chat Transcript (.txt)")
                        }
                    }
                }

                // 3. Wellness & Scale Goals
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Daily Nutrition & Body Scale Targets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = dailyCalGoal,
                                onValueChange = { dailyCalGoal = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Kcal Goal") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = dailyProteinGoal,
                                onValueChange = { dailyProteinGoal = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Protein (g)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = heightCm,
                                onValueChange = { heightCm = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                label = { Text("Height (cm)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = goalWeightKg,
                                onValueChange = { goalWeightKg = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                label = { Text("Goal (kg)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = dailyWaterGoal,
                            onValueChange = { dailyWaterGoal = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Water Target (ml)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 4. Privacy & Profile
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ext.healthMint.copy(alpha = 0.1f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ext.healthMint, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "API keys and Drive passphrases are encrypted with Android Keystore.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedTextField(
                    value = userName,
                    onValueChange = { userName = it },
                    label = { Text("Your Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Live Signal Permissions
                OutlinedButton(
                    onClick = { PhoneUsageTracker.openUsageAccessSettings(context) },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Daily Phone Usage Access")
                }

                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Song History Access")
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(
                        onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Allow Check-In Notifications")
                    }
                }

                SettingsToggleRow("Random Spontaneous Check-In Texts", proactiveEnabled) { proactiveEnabled = it }
                SettingsToggleRow("Spoken Voice Replies", voiceAutoSpeak) { voiceAutoSpeak = it }
                SettingsToggleRow("Dark Twilight Theme", darkTheme) { darkTheme = it }
                SettingsToggleRow("Device PIN / Biometric App Lock", appLockEnabled) { appLockEnabled = it }

                OutlinedTextField(
                    value = fractureSite,
                    onValueChange = { fractureSite = it },
                    label = { Text("Fracture / Rehab Site") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = moodiaryMcpUrl,
                    onValueChange = { moodiaryMcpUrl = it },
                    label = { Text("Moodiary Local Sync URL (localhost)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // 5. In-App Auto-Update (GitHub Releases)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = ext.companionRose,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "In-App Auto-Update",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Installed: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}). Every push to GitHub builds a new Release APK you can install in one tap.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = updateRepoSlug,
                            onValueChange = { updateRepoSlug = it },
                            label = { Text("GitHub Repo (owner/repo or URL)") },
                            placeholder = { Text("e.g. owner/solstice-app") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_update_repo_input")
                        )
                        OutlinedTextField(
                            value = githubUpdateToken,
                            onValueChange = { githubUpdateToken = it },
                            label = { Text("GitHub Token (optional, private repo only)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_update_token_input")
                        )
                        SettingsToggleRow("Auto-check updates on launch", autoCheckUpdates) {
                            autoCheckUpdates = it
                        }
                        val isChecking = updateState is AppUpdateState.Checking
                        Button(
                            onClick = {
                                applySave()
                                onCheckForUpdate(updateRepoSlug, githubUpdateToken)
                            },
                            enabled = !isChecking,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_check_update_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isChecking) "Checking GitHub Releases..." else "Check for Update Now")
                        }
                    }
                }

                // 6. Isolated Companion Space Switcher + Privacy & Cloud Adaptation Controls
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val allowedCompanions = com.solstice.app.data.cloud.AdminPrivilegeGuard.allowedCompanionIdsFor(
                            email = settings.googleAccountEmail,
                            emailVerified = settings.googleAccountEmail.isNotBlank()
                        )
                        val companionLabels = mapOf(
                            "aria" to "Aria (Exclusive)",
                            "luna" to "Luna (Exclusive)",
                            "nora" to "Nora"
                        )
                        Text(
                            text = if (allowedCompanions.size == 1) {
                                "Your Companion Space (${companionLabels[allowedCompanions.first()] ?: "Nora"})"
                            } else {
                                "Companion Space (Strictly Isolated)"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Private isolated chat history, memory vault, and bond (${relationshipProgress.stage.displayLabel} · Bond ${relationshipProgress.bondScore.toInt()}/100).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            allowedCompanions.forEach { pid ->
                                val label = companionLabels[pid] ?: pid.replaceFirstChar { it.uppercase() }
                                FilterChip(
                                    selected = settings.companionProfileId == pid,
                                    onClick = {
                                        companionProfileId = pid
                                        onSwitchCompanion(pid)
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("switch_companion_$pid")
                                )
                            }
                        }
                        val canResetWifeMode = com.solstice.app.data.cloud.AdminPrivilegeGuard.canPreUnlockWifePersona(
                            email = settings.googleAccountEmail,
                            emailVerified = settings.googleAccountEmail.isNotBlank(),
                            companionId = settings.companionProfileId
                        )
                        OutlinedButton(
                            onClick = onResetCompanionWarmth,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_restore_wife_warmth_button")
                        ) {
                            Text(if (canResetWifeMode) "Restore Warmth & Wife Mode Now" else "Reset Mood & Clear Tension")
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    var analyticsOptIn by remember(cloudUserProfile) {
                        mutableStateOf(cloudUserProfile?.analyticsConsent ?: false)
                    }
                    var chatAdaptationOptIn by remember(cloudUserProfile) {
                        mutableStateOf(cloudUserProfile?.chatAdaptationConsent ?: false)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = ext.healthMint,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Cloud Privacy & Unique Model Adaptation",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        val firebaseConfigured = remember(context) {
                            com.solstice.app.data.cloud.FirebaseSafeRuntime.isAvailable(context)
                        }
                        if (!firebaseConfigured) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Offline CI Build: google-services.json was not bundled in this APK, so Google Sign-In, Firestore Cloud Sync, Exclusive Aria/Luna Wife Unlock, and Admin CoT Inspector are locked. Add the GOOGLE_SERVICES_JSON secret in GitHub Actions and rebuild.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        if (!cloudUserProfile?.adaptationFingerprint.isNullOrBlank()) {
                            Text(
                                text = "Your Unique Adaptation Signature: ${cloudUserProfile?.adaptationFingerprint}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.companionRose
                            )
                        }
                        SettingsToggleRow("Anonymized Usage Analytics (Opt-In)", analyticsOptIn) { next ->
                            analyticsOptIn = next
                            onSavePrivacyConsent(next, chatAdaptationOptIn)
                        }
                        SettingsToggleRow("Redacted Chat Adaptation Samples (Opt-In)", chatAdaptationOptIn) { next ->
                            chatAdaptationOptIn = next
                            onSavePrivacyConsent(analyticsOptIn, next)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onEraseCloudTelemetry,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_erase_cloud_telemetry_button")
                            ) {
                                Text("Erase Telemetry")
                            }
                            OutlinedButton(
                                onClick = onSignOut,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_sign_out_button")
                            ) {
                                Text("Sign Out")
                            }
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    applySave()
                    onDismiss()
                },
                modifier = Modifier.testTag("settings_done_button")
            ) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
