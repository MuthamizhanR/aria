package com.solstice.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import java.io.File
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.solstice.app.data.db.FeedPostEntity
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.MoodDiaryEntryEntity
import com.solstice.app.data.prefs.UserProfileSettings
import com.solstice.app.domain.CircadianEngine
import com.solstice.app.ui.components.EvolutionTrendChart
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun SleepMindScreen(
    state: SolsticeUiState,
    isTablet: Boolean,
    onLogSleep: (Float, Boolean, Int, Boolean, Int, String) -> Unit,
    onLogFocusSession: (String, Int, String) -> Unit,
    onUpdateSettings: ((UserProfileSettings) -> UserProfileSettings) -> Unit,
    onImportMoodUri: (Uri) -> Unit,
    onLogQuickMood: (Int, String) -> Unit,
    onLogRichMood: (Int, String, String, Int, String, Uri?) -> Unit = { s, t, _, _, _, _ -> onLogQuickMood(s, t) },
    onDeleteMoodEntry: (MoodDiaryEntryEntity) -> Unit,
    onSyncMoodiaryMcp: () -> Unit,
    onImportPhotoMemory: (Uri) -> Unit,
    onLogSanctuarySearch: (String, Boolean) -> Unit,
    onToggleFeedLike: (FeedPostEntity) -> Unit,
    onDeleteFeedPost: (FeedPostEntity) -> Unit,
    onUpdateMemory: (MemoryNodeEntity) -> Unit,
    onDeleteMemory: (MemoryNodeEntity) -> Unit,
    onExportEncryptedVault: (Uri) -> Unit,
    onRestoreEncryptedVault: (Uri) -> Unit,
    onSyncDriveApi: () -> Unit,
    onRestoreDriveApi: () -> Unit,
    initialSubTab: Int = 1,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var subTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
    val subTabs = listOf("Sleep & Focus", "Moodiary", "Sanctuary")

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportMoodUri(uri) }

    Column(modifier = modifier.fillMaxSize()) {
        if (onBack != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("mind_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Home")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Moodiary, Sleep & Sanctuary", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Private journal, circadian recovery & encrypted vault",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            subTabs.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = subTabs.size),
                    modifier = Modifier.testTag("mind_subtab_$idx")
                ) {
                    Text(label, maxLines = 1)
                }
            }
        }

        when (subTab) {
            0 -> {
                if (isTablet) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            item { SleepRecoveryCard(state = state, onLogSleep = onLogSleep) }
                            item { CircadianTargetsCard(state = state, onUpdateSettings = onUpdateSettings) }
                        }
                        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            item { KnowledgeFocusCard(state = state, onLogFocusSession = onLogFocusSession) }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item { SleepRecoveryCard(state = state, onLogSleep = onLogSleep) }
                        item { KnowledgeFocusCard(state = state, onLogFocusSession = onLogFocusSession) }
                        item { CircadianTargetsCard(state = state, onUpdateSettings = onUpdateSettings) }
                        item { Spacer(Modifier.height(72.dp)) }
                    }
                }
            }

            1 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        MoodDiarySyncCard(
                            state = state,
                            onOpenPicker = { filePicker.launch(arrayOf("*/*")) },
                            onSyncMcp = onSyncMoodiaryMcp,
                            onLogRichMood = onLogRichMood,
                            onDeleteMoodEntry = onDeleteMoodEntry
                        )
                    }
                    item { Spacer(Modifier.height(48.dp)) }
                }
            }

            else -> {
                SanctuaryFeedScreen(
                    state = state,
                    onImportPhotoMemory = onImportPhotoMemory,
                    onLogSanctuarySearch = onLogSanctuarySearch,
                    onToggleLike = onToggleFeedLike,
                    onDeleteFeedPost = onDeleteFeedPost,
                    onUpdateMemory = onUpdateMemory,
                    onDeleteMemory = onDeleteMemory,
                    onExportEncryptedVault = onExportEncryptedVault,
                    onRestoreEncryptedVault = onRestoreEncryptedVault,
                    onSyncDriveApi = onSyncDriveApi,
                    onRestoreDriveApi = onRestoreDriveApi,
                    onSyncMoodiaryMcp = onSyncMoodiaryMcp,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun SleepRecoveryCard(
    state: SolsticeUiState,
    onLogSleep: (Float, Boolean, Int, Boolean, Int, String) -> Unit
) {
    val ext = LocalSolsticeColors.current
    var hoursSlept by remember { mutableFloatStateOf(6.5f) }
    var lastCaffeineHour by remember { mutableFloatStateOf(state.circadian.caffeineCutoffHour.toFloat()) }
    var isAllNighter by remember { mutableStateOf(false) }
    var nsdrDone by remember { mutableStateOf(false) }
    var nsdrRunning by remember { mutableStateOf(false) }
    var nsdrSeconds by remember { mutableIntStateOf(20 * 60) }

    LaunchedEffect(nsdrRunning, nsdrSeconds) {
        if (nsdrRunning && nsdrSeconds > 0) {
            delay(1000)
            nsdrSeconds -= 1
            if (nsdrSeconds == 0) {
                nsdrRunning = false
                nsdrDone = true
            }
        }
    }

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = ext.sleepViolet, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sleepmaxxing & Recovery", style = MaterialTheme.typography.titleLarge)
                    Text(state.circadian.sunsetCountdownLabel, style = MaterialTheme.typography.labelMedium, color = ext.looksGold)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("7-Day Sleep Debt", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = CircadianEngine.formatHoursMinutes(state.circadian.rollingDebt7dHours),
                            style = MaterialTheme.typography.headlineSmall,
                            color = if (state.circadian.isHighDebt) ext.painDanger else ext.sleepViolet
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Caffeine Cutoff", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "%02d:00".format(state.circadian.caffeineCutoffHour),
                            style = MaterialTheme.typography.headlineSmall,
                            color = ext.looksGold
                        )
                    }
                }
            }

            Text(state.circadian.recoveryGuidance, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // Sleep Trend Chart
            val sleepPoints = state.sleepLogs.reversed().map { it.dateKey.takeLast(5) to it.hoursSlept }
            if (sleepPoints.size >= 2) {
                EvolutionTrendChart(
                    title = "Sleep Consistency Trend",
                    points = sleepPoints,
                    lineColor = ext.sleepViolet,
                    unitSuffix = "h"
                )
            }

            // 20-Min NSDR Timer
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ext.sleepViolet.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, ext.sleepViolet.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.SelfImprovement, contentDescription = null, tint = ext.sleepViolet, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("20-Min NSDR Deep Rest", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (nsdrRunning) {
                                "Breathe gently · %02d:%02d left".format(nsdrSeconds / 60, nsdrSeconds % 60)
                            } else "Window: 13:00–15:30 · Clears adenosine cleanly",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            if (nsdrRunning) nsdrRunning = false else {
                                nsdrSeconds = 20 * 60
                                nsdrRunning = true
                            }
                        },
                        shape = CircleShape
                    ) {
                        Icon(if (nsdrRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (nsdrRunning) "Stop" else "Start")
                    }
                }
            }

            Text("Last Night's Sleep: ${"%.1f".format(if (isAllNighter) 0f else hoursSlept)}h", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = if (isAllNighter) 0f else hoursSlept,
                onValueChange = {
                    isAllNighter = false
                    hoursSlept = it
                },
                valueRange = 0f..10f,
                steps = 19
            )

            Text("Last Caffeine Intake: %02d:00".format(lastCaffeineHour.roundToInt()), style = MaterialTheme.typography.labelLarge)
            Slider(
                value = lastCaffeineHour,
                onValueChange = { lastCaffeineHour = it },
                valueRange = 6f..22f,
                steps = 15
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = isAllNighter, onCheckedChange = { isAllNighter = it })
                Text("I pulled an all-nighter (activate gentle recovery)", style = MaterialTheme.typography.bodyMedium)
            }

            Button(
                onClick = {
                    onLogSleep(
                        if (isAllNighter) 0f else hoursSlept,
                        isAllNighter,
                        lastCaffeineHour.roundToInt(),
                        nsdrDone,
                        10,
                        if (isAllNighter) "All-nighter shift" else "Logged via Solstice"
                    )
                },
                modifier = Modifier.fillMaxWidth().testTag("save_sleep_button"),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                Text("Save Sleep & Rebalance Today")
            }
        }
    }
}

@Composable
private fun CircadianTargetsCard(
    state: SolsticeUiState,
    onUpdateSettings: ((UserProfileSettings) -> UserProfileSettings) -> Unit
) {
    val ext = LocalSolsticeColors.current
    var wakeHour by remember(state.settings.targetWakeHour) { mutableFloatStateOf(state.settings.targetWakeHour.toFloat()) }
    var bedHour by remember(state.settings.targetBedHour) { mutableFloatStateOf(state.settings.targetBedHour.toFloat()) }
    var sunsetHour by remember(state.settings.sunsetHour) { mutableFloatStateOf(state.settings.sunsetHour.toFloat()) }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = ext.looksGold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Circadian Targets", style = MaterialTheme.typography.titleMedium)
            }
            Text("Target Wake: %02d:00  ·  Target Bed: %02d:00  ·  Sunset: %02d:15".format(
                wakeHour.roundToInt(), bedHour.roundToInt(), sunsetHour.roundToInt()
            ), style = MaterialTheme.typography.labelLarge, color = ext.looksGold)

            Text("Target Wake Hour", style = MaterialTheme.typography.labelMedium)
            Slider(value = wakeHour, onValueChange = { wakeHour = it }, valueRange = 4f..11f, steps = 6)

            Text("Target Bed Hour", style = MaterialTheme.typography.labelMedium)
            Slider(value = bedHour, onValueChange = { bedHour = it }, valueRange = 20f..23f, steps = 2)

            Text("Local Sunset Hour", style = MaterialTheme.typography.labelMedium)
            Slider(value = sunsetHour, onValueChange = { sunsetHour = it }, valueRange = 16f..21f, steps = 4)

            OutlinedButton(
                onClick = {
                    onUpdateSettings {
                        it.copy(
                            targetWakeHour = wakeHour.roundToInt(),
                            targetBedHour = bedHour.roundToInt(),
                            sunsetHour = sunsetHour.roundToInt()
                        )
                    }
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Circadian Schedule")
            }
        }
    }
}

@Composable
private fun KnowledgeFocusCard(
    state: SolsticeUiState,
    onLogFocusSession: (String, Int, String) -> Unit
) {
    val ext = LocalSolsticeColors.current
    val mode = state.circadian.recommendedFocusMode
    var subject by remember { mutableStateOf("") }
    var timerRunning by remember { mutableStateOf(false) }
    var secondsLeft by remember(mode) { mutableIntStateOf(mode.workMinutes * 60) }
    val todayKey = remember { LocalDate.now().toString() }
    val todayBlocks = remember(state.focusSessions) { state.focusSessions.count { it.dateKey == todayKey } }

    LaunchedEffect(timerRunning, secondsLeft) {
        if (timerRunning && secondsLeft > 0) {
            delay(1000)
            secondsLeft -= 1
            if (secondsLeft == 0) {
                timerRunning = false
                onLogFocusSession(mode.label, mode.workMinutes, subject)
            }
        }
    }

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Psychology, contentDescription = null, tint = ext.mindSky, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Knowledgemaxxing · ${mode.label}", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "${mode.workMinutes}m focus / ${mode.breakMinutes}m break · Today: $todayBlocks/${mode.maxBlocks} blocks",
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.mindSky
                    )
                }
            }
            Text(mode.guidance, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text("What are you focusing on? (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "%02d:%02d".format(secondsLeft / 60, secondsLeft % 60),
                    style = MaterialTheme.typography.displaySmall,
                    color = ext.mindSky
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onLogFocusSession(mode.label, mode.workMinutes, subject)
                            subject = ""
                        },
                        shape = CircleShape
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Log block", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Log")
                    }
                    Button(
                        onClick = {
                            if (timerRunning) timerRunning = false else {
                                if (secondsLeft == 0) secondsLeft = mode.workMinutes * 60
                                timerRunning = true
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.testTag("focus_sprint_button")
                    ) {
                        Icon(if (timerRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (timerRunning) "Pause" else "Start")
                    }
                }
            }

            if (state.focusSessions.isNotEmpty()) {
                state.focusSessions.take(4).forEach { fs ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(fs.subject, style = MaterialTheme.typography.labelLarge)
                            Text("${fs.durationMinutes}m · ${fs.dateKey}", style = MaterialTheme.typography.labelMedium, color = ext.mindSky)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoodDiarySyncCard(
    state: SolsticeUiState,
    onOpenPicker: () -> Unit,
    onSyncMcp: () -> Unit,
    onLogRichMood: (Int, String, String, Int, String, Uri?) -> Unit,
    onDeleteMoodEntry: (MoodDiaryEntryEntity) -> Unit
) {
    val ext = LocalSolsticeColors.current
    var moodSlider by remember { mutableFloatStateOf(7f) }
    var energySlider by remember { mutableFloatStateOf(6f) }
    var selectedTag by remember { mutableStateOf("Calm") }
    var diaryNote by remember { mutableStateOf("") }
    var attachedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) attachedPhotoUri = uri
    }

    val filteredEntries = remember(state.moodEntries, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) state.moodEntries
        else state.moodEntries.filter {
            it.diaryText.lowercase().contains(q) ||
                it.moodLabel.lowercase().contains(q) ||
                it.tags.lowercase().contains(q) ||
                it.dateKey.contains(q)
        }
    }

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WbTwilight, contentDescription = null, tint = ext.companionRose, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Moodiary Rich Journal", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Source: ${state.settings.connectedMoodApp}",
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.companionRose
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onOpenPicker,
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import")
                }
                OutlinedButton(
                    onClick = onSyncMcp,
                    modifier = Modifier.weight(1f),
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Local MCP")
                }
            }

            Text("Mood (${moodSlider.roundToInt()}/10) · Energy (${energySlider.roundToInt()}/10)", style = MaterialTheme.typography.titleMedium)
            Slider(value = moodSlider, onValueChange = { moodSlider = it }, valueRange = 1f..10f, steps = 8)
            Slider(value = energySlider, onValueChange = { energySlider = it }, valueRange = 1f..10f, steps = 8)

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("Calm", "Grateful", "Focused", "Hopeful", "Tired", "Stressed", "Lonely")) { tag ->
                    FilterChip(
                        selected = selectedTag == tag,
                        onClick = { selectedTag = tag },
                        label = { Text(tag) }
                    )
                }
            }

            OutlinedTextField(
                value = diaryNote,
                onValueChange = { diaryNote = it },
                label = { Text("Write freely—how is your heart & day unfolding?") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f),
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (attachedPhotoUri != null) "Photo Ready" else "Add Photo")
                }
                Button(
                    onClick = {
                        onLogRichMood(
                            moodSlider.roundToInt(),
                            diaryNote,
                            selectedTag,
                            energySlider.roundToInt(),
                            "",
                            attachedPhotoUri
                        )
                        diaryNote = ""
                        attachedPhotoUri = null
                    },
                    modifier = Modifier.weight(1f).testTag("save_mood_button"),
                    shape = CircleShape
                ) {
                    Text("Save Entry")
                }
            }

            if (state.moodEntries.isNotEmpty()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search ${state.moodEntries.size} journal entries...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                )
                filteredEntries.take(25).forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${entry.moodLabel} (${entry.moodScore}) · Energy ${entry.energyScore}/10 · ${entry.dateKey}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.companionRose
                                    )
                                    if (entry.tags.isNotBlank()) {
                                        Text(
                                            "#${entry.tags}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ext.sleepViolet
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(entry.diaryText, style = MaterialTheme.typography.bodyMedium)
                                }
                                IconButton(onClick = { onDeleteMoodEntry(entry) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete mood entry", modifier = Modifier.size(18.dp))
                                }
                            }
                            if (entry.photoPath.isNotBlank() && File(entry.photoPath).exists()) {
                                AsyncImage(
                                    model = File(entry.photoPath),
                                    contentDescription = "Journal photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
