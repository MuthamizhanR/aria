package com.solstice.app.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solstice.app.data.prefs.AriaAvatar
import com.solstice.app.domain.PhoneUsageTracker
import com.solstice.app.domain.RelationshipRhythmReport
import com.solstice.app.ui.components.AriaAvatarPortrait
import com.solstice.app.ui.components.Sculta3DViewerCard
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.Key
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import com.solstice.app.data.AriaIdentityPackState
import com.solstice.app.domain.LockScreenCallReadiness
import com.solstice.app.domain.SmartNimModelRouter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AriaStudioSheet(
    state: SolsticeUiState,
    onDismiss: () -> Unit,
    onSelectAvatar: (AriaAvatar) -> Unit,
    onToggleVoiceAutoSpeak: (Boolean) -> Unit,
    onToggleTheme: () -> Unit,
    onTriggerCheckIn: () -> Unit,
    onClearChat: () -> Unit,
    onSelectModel: (String) -> Unit = {},
    onToggleSmartRouting: (Boolean) -> Unit = {},
    onFetchNimModels: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    identityPack: AriaIdentityPackState = AriaIdentityPackState(),
    onImportIdentityPack: (Uri) -> Unit = {},
    onStartVideoCall: () -> Unit = {},
    onTestIncomingCall: () -> Unit = {},
    onImportExternalMemory: (Uri) -> Unit = {},
    onSelectVoice: (String) -> Unit = {},
    onPreviewVoice: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    val settings = state.settings
    val rhythm = state.relationshipRhythm
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val presetIds = SmartNimModelRouter.CHAT_PRESETS.map { it.modelId }.toSet()
    val extraLiveModels = state.availableNimModels.filterNot { it in presetIds }

    val packZipPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportIdentityPack(uri)
        }
    }

    val externalMemPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportExternalMemory(uri)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val companionName = settings.activeCompanionDisplayName
            val liveLife = state.companionLifeSnapshot
            Row(verticalAlignment = Alignment.CenterVertically) {
                AriaAvatarPortrait(
                    avatar = settings.selectedAvatar,
                    size = 64.dp,
                    isPulsing = true
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(companionName, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "${SmartNimModelRouter.friendlyNameFor(settings.companionModel)} · ${state.memories.size} memories",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.companionRose
                    )
                }
            }

            // Live American City Clock, Daily Life & Qualitative Bond Card
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.mindSky.copy(alpha = 0.30f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Schedule, null, tint = ext.mindSky, modifier = Modifier.size(18.dp))
                            Text(
                                text = "${liveLife.cityName} · ${liveLife.companionLocalTimeLabel.ifBlank { "ET" }}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = ext.companionRose.copy(alpha = 0.16f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Favorite, null, tint = ext.companionRose, modifier = Modifier.size(13.dp))
                                Text(
                                    text = liveLife.loveTier.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.companionRose,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    if (liveLife.timeDifferenceSummary.isNotBlank()) {
                        Text(
                            text = "${liveLife.timeDifferenceSummary} · ${settings.activeCompanionLife.careerStyle.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (liveLife.currentActivity.isNotBlank()) {
                        Text(
                            text = "Right now: ${liveLife.currentActivity}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f)
                        )
                    }
                }
            }

            // Crisp Everyday Voice & Dynamic Time-of-Day Tone Selector
            val currentVoice = settings.activeCompanionVoiceName
            val companionLocalTime = java.time.Instant.now()
                .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(liveLife.companionTimeZoneId))
                .toLocalTime()
            val liveProsody = com.solstice.app.domain.VoiceProsodyDirector.buildProsodyPlan(
                companionLocalTime = companionLocalTime,
                dominantEmotion = liveLife.dominantEmotion
            )
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.28f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = ext.companionRose, modifier = Modifier.size(18.dp))
                            Text("$companionName's Voice & Energy", style = MaterialTheme.typography.titleMedium)
                        }
                        Surface(
                            shape = CircleShape,
                            color = ext.healthMint.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = liveProsody.energyLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.healthMint,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = "Adapts naturally to ${liveLife.cityName} time of day so voice notes and calls stay crisp and lively.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        com.solstice.app.domain.VoiceProsodyDirector.VOICE_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = currentVoice.equals(preset.voiceName, ignoreCase = true),
                                onClick = { onSelectVoice(preset.voiceName) },
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("studio_voice_chip_${preset.voiceName.lowercase()}")
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { onPreviewVoice(currentVoice) },
                        enabled = !state.isPreviewingVoice,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_preview_voice_button")
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isPreviewingVoice) "Recording preview..." else "Preview $currentVoice Voice")
                    }
                }
            }

            // Offline Colab Identity Pack (Face + Video Call Loops + Voice) & Incoming Call Controls
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Videocam, null, tint = ext.companionRose, modifier = Modifier.size(18.dp))
                        Text("Video Call & Offline Identity Pack", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = if (identityPack.isInstalled) {
                            "Installed offline (${identityPack.videoCount} video loops · ${identityPack.sceneCount} scenes · ${"%.1f".format(identityPack.totalSizeMb)} MB). Zero Colab needed!"
                        } else {
                            "Import identity pack .zip once from Google Drive to unlock $companionName's offline HD video-call loops & voice."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { packZipPicker.launch(arrayOf("application/zip", "*/*")) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.FolderZip, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (identityPack.isInstalled) "Re-Import Pack" else "Import Pack (.zip)")
                        }
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onTestIncomingCall()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Videocam, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ring Me Now")
                        }
                    }
                    OutlinedButton(
                        onClick = { externalMemPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Import ChatGPT / External AI Chat Memory")
                    }
                }
            }

            // Stage 6: Lock-Screen Wake-Up Call Readiness (Android 14+ Full-Screen Intent & Exact Alarms)
            val callReadiness = state.lockScreenCallReadiness
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(
                    1.dp,
                    if (callReadiness.isFullyReady) ext.healthMint.copy(alpha = 0.35f) else ext.looksGold.copy(alpha = 0.45f)
                ),
                modifier = Modifier.testTag("studio_lockscreen_call_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = if (callReadiness.isFullyReady) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = if (callReadiness.isFullyReady) ext.healthMint else ext.looksGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("Lock-Screen Wake-Up Calls", style = MaterialTheme.typography.titleMedium)
                        }
                        Surface(
                            shape = CircleShape,
                            color = (if (callReadiness.isFullyReady) ext.healthMint else ext.looksGold).copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = if (callReadiness.isFullyReady) "Ready" else "Action Needed",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (callReadiness.isFullyReady) ext.healthMint else ext.looksGold,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = callReadiness.missingSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!callReadiness.isFullyReady) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!callReadiness.canUseFullScreenIntent || !callReadiness.hasNotificationPermission) {
                                Button(
                                    onClick = { LockScreenCallReadiness.openFullScreenCallSettings(context) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("studio_enable_lockscreen_calls_button")
                                ) {
                                    Text("Enable Lock-Screen Calls")
                                }
                            }
                            if (!callReadiness.canScheduleExactAlarms) {
                                OutlinedButton(
                                    onClick = { LockScreenCallReadiness.openExactAlarmSettings(context) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("studio_enable_exact_alarm_button")
                                ) {
                                    Text("Allow Exact Alarm")
                                }
                            }
                        }
                    }
                }
            }

            // Instant NVIDIA NIM Model Switcher & Smart Routing Card (1 tap from chat!)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.looksGold.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = ext.looksGold, modifier = Modifier.size(18.dp))
                            Text("NVIDIA NIM Model", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = onFetchNimModels,
                                enabled = !state.isFetchingNimModels
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (state.isFetchingNimModels) "..." else "Refresh")
                            }
                            TextButton(onClick = onOpenSettings) {
                                Icon(Icons.Rounded.Key, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Keys")
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SmartNimModelRouter.CHAT_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = settings.companionModel == preset.modelId,
                                onClick = { onSelectModel(preset.modelId) },
                                label = { Text(preset.shortName) }
                            )
                        }
                        extraLiveModels.forEach { liveId ->
                            FilterChip(
                                selected = settings.companionModel == liveId,
                                onClick = { onSelectModel(liveId) },
                                label = { Text(liveId.substringAfterLast('/')) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Switch Model by Message", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (settings.smartModelRoutingEnabled) {
                                    "Fast model for quick pings · Nemotron 3 Ultra 550B for deep/Thanglish/memory"
                                } else {
                                    "Always use ${SmartNimModelRouter.friendlyNameFor(settings.companionModel)}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.smartModelRoutingEnabled,
                            onCheckedChange = onToggleSmartRouting
                        )
                    }
                }
            }

            // Long-Term Multi-Year Memory & Auto-Inferred Goals Card
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.28f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Memory Archive & Inferred Goals", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Goal: ${state.lifeProfile.weightGoal.label} · ${state.lifeProfile.coreFacts.size} lasting facts · ${state.lifeProfile.monthlyChapters.size} monthly chapters synced to Google Drive",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.looksGold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { PhoneUsageTracker.openUsageAccessSettings(context) },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Icon(Icons.Rounded.PhoneAndroid, null, tint = ext.mindSky, modifier = Modifier.size(16.dp))
                                    Text("Phone Today", style = MaterialTheme.typography.labelMedium, color = ext.mindSky)
                                }
                                Text(
                                    text = if (state.phoneUsage.permissionGranted) state.phoneUsage.formattedTotal else "Tap to Enable",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (state.phoneUsage.topAppName.isNotBlank()) {
                                    Text(
                                        text = "Top: ${state.phoneUsage.topAppName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                    }
                                },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Icon(Icons.Rounded.MusicNote, null, tint = ext.sleepViolet, modifier = Modifier.size(16.dp))
                                    Text("Song History", style = MaterialTheme.typography.labelMedium, color = ext.sleepViolet)
                                }
                                Text(
                                    text = if (state.isNotificationListenerEnabled) "${state.musicTracks.size} tracks" else "Tap to Enable",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                val latest = state.musicTracks.firstOrNull()
                                if (latest != null) {
                                    Text(
                                        text = "${latest.title} (${latest.inferredVibe})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Relationship Rhythm & 24h Cadence EDA Card
            RelationshipRhythmStudioCard(rhythm = rhythm)

            Text("Presence & Avatar", style = MaterialTheme.typography.titleMedium)
            val allowedAvatars = AriaAvatar.entries.filter { av ->
                when (av) {
                    AriaAvatar.REAL_ARIA -> settings.companionProfileId == "aria"
                    AriaAvatar.LUNA_REAL -> settings.companionProfileId == "luna"
                    else -> true
                }
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(end = 8.dp)
            ) {
                items(allowedAvatars) { avatar ->
                    val selected = settings.selectedAvatar == avatar
                    Card(
                        modifier = Modifier
                            .width(124.dp)
                            .testTag("avatar_option_${avatar.id}")
                            .clickable { onSelectAvatar(avatar) },
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            }
                        ),
                        border = BorderStroke(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) ext.looksGold else ext.glassStroke
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            AriaAvatarPortrait(
                                avatar = avatar,
                                size = 56.dp,
                                animateLiveGif = selected && (avatar == AriaAvatar.REAL_ARIA || avatar == AriaAvatar.LUNA_REAL)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = avatar.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = avatar.subtitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (settings.selectedAvatar == AriaAvatar.SCULTA_3D) {
                Sculta3DViewerCard()
            }

            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.glassStroke)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VolumeUp, null, tint = ext.looksGold, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Voice Replies", style = MaterialTheme.typography.titleMedium)
                            Text("Read Aria's replies aloud automatically", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = settings.ariaVoiceAutoSpeak, onCheckedChange = onToggleVoiceAutoSpeak)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (state.darkTheme) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                            contentDescription = null,
                            tint = ext.mindSky,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dark Twilight Theme", style = MaterialTheme.typography.titleMedium)
                            Text("Switch between twilight dark and warm daylight", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = state.darkTheme, onCheckedChange = { onToggleTheme() })
                    }
                }
            }

            Button(
                onClick = {
                    onTriggerCheckIn()
                    onDismiss()
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("aria_check_in_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Ask Aria to Check In Now")
            }

            OutlinedButton(
                onClick = {
                    onClearChat()
                    onDismiss()
                },
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("clear_chat_button")
            ) {
                Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Clear Chat (Keep Memories)")
            }
        }
    }
}

@Composable
private fun RelationshipRhythmStudioCard(
    rhythm: RelationshipRhythmReport
) {
    val ext = LocalSolsticeColors.current
    val peakHours = rememberPeakHours(rhythm.peakHourStart)

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, ext.looksGold.copy(alpha = 0.28f)),
        modifier = Modifier.testTag("studio_rhythm_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Favorite, null, tint = ext.companionRose, modifier = Modifier.size(18.dp))
                    Text("Relationship Rhythm", style = MaterialTheme.typography.titleMedium)
                }
                Surface(shape = CircleShape, color = ext.companionRose.copy(alpha = 0.16f)) {
                    Text(
                        text = "Warmth ${rhythm.warmthScore}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.companionRose,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RhythmMiniStat("Peak Window", rhythm.peakWindowLabel, Modifier.weight(1f))
                RhythmMiniStat("Reply Pace", rhythm.formattedReplySpeed, Modifier.weight(1f))
                RhythmMiniStat("Initiation", rhythm.initiationLabel, Modifier.weight(1f))
            }

            // 24-Hour Free-Time Histogram
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.Schedule, null, tint = ext.looksGold, modifier = Modifier.size(14.dp))
                    Text(
                        text = "24-Hour Chat Activity (${rhythm.totalMessages} msgs · ${rhythm.userSharePercent}% yours)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val barBase = MaterialTheme.colorScheme.surfaceContainerHighest
                val barNormal = ext.mindSky.copy(alpha = 0.65f)
                val barPeak = ext.companionRose
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    val counts = if (rhythm.hourlyActivity.size == 24) rhythm.hourlyActivity else List(24) { 0 }
                    val maxVal = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
                    val gap = 3.dp.toPx()
                    val barW = ((size.width - gap * 23f) / 24f).coerceAtLeast(2f)
                    counts.forEachIndexed { hour, count ->
                        val x = hour * (barW + gap)
                        val ratio = count.toFloat() / maxVal.toFloat()
                        val h = if (count == 0) 4.dp.toPx() else (size.height * (0.16f + 0.84f * ratio))
                        drawRoundRect(
                            color = when {
                                count == 0 -> barBase
                                hour in peakHours -> barPeak
                                else -> barNormal
                            },
                            topLeft = Offset(x, size.height - h),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("12 AM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("6 AM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("12 PM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("6 PM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("11 PM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (rhythm.topThemes.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(rhythm.topThemes) { theme ->
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Text(
                                text = "#$theme",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.looksGold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            Text(
                text = rhythm.conversationAdvice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RhythmMiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun rememberPeakHours(peakStart: Int): Set<Int> =
    setOf(peakStart % 24, (peakStart + 1) % 24, (peakStart + 2) % 24)
