package com.solstice.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solstice.app.data.db.DailyHabitEntity
import com.solstice.app.domain.CircadianEngine
import com.solstice.app.ui.components.AriaAvatarPortrait
import com.solstice.app.ui.components.EvolutionTrendChart
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class HomeDestination {
    HUB,
    NUTRITION,
    BODY_SCALE,
    DOSEZY_MEDS,
    MOODIARY,
    PERFICE,
    DAILY_SCAN,
    SANCTUARY
}

@Composable
fun HomeScreen(
    state: SolsticeUiState,
    isTablet: Boolean,
    onOpenAria: () -> Unit,
    onOpenDestination: (HomeDestination) -> Unit,
    onSyncDriveNow: () -> Unit,
    onToggleHabit: (DailyHabitEntity) -> Unit,
    onAddHabit: (String, String, String, Int) -> Unit,
    onDeleteHabit: (DailyHabitEntity) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalSolsticeColors.current
    val latestScan = state.scans.firstOrNull()
    val latestMood = state.moodEntries.firstOrNull()
    val nutrition = state.nutritionToday
    val scale = state.scaleSummary
    val dosezy = state.dosezySummary
    val rhythm = state.relationshipRhythm
    val topCorrelation = state.correlations.firstOrNull()
    var showAddHabitDialog by remember { mutableStateOf(false) }

    val driveSyncLabel = remember(state.settings.isGoogleSignedIn, state.settings.lastDriveSyncMs) {
        when {
            !state.settings.isGoogleSignedIn -> "Connect Drive Storage"
            state.settings.lastDriveSyncMs <= 0L -> "Drive ready · Tap to sync"
            else -> "Synced ${SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(state.settings.lastDriveSyncMs))}"
        }
    }

    if (showAddHabitDialog) {
        AddHabitDialog(
            onDismiss = { showAddHabitDialog = false },
            onSave = { title, pillar, subtitle, mins ->
                onAddHabit(title, pillar, subtitle, mins)
                showAddHabitDialog = false
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Header + Google Drive Sync Status Pill
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WbTwilight, "Sunset anchor", tint = ext.looksGold, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = state.circadian.sunsetCountdownLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = ext.looksGold
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Welcome back, ${state.settings.userName}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onToggleTheme) {
                            Icon(
                                imageVector = if (state.darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Toggle theme",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("home_settings_button")) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Open settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Google Drive Storage Sync Pill
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, ext.healthMint.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_drive_sync_pill")
                        .clickable {
                            if (state.settings.isGoogleSignedIn) onSyncDriveNow() else onOpenSettings()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (state.isSyncingDrive) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ext.healthMint)
                            } else {
                                Icon(
                                    imageVector = if (state.settings.isGoogleSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                                    contentDescription = "Google Drive storage",
                                    tint = ext.healthMint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = if (state.isSyncingDrive) "Syncing encrypted vault to Drive…" else "Google Drive · $driveSyncLabel",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = if (state.settings.isGoogleSignedIn) "Sync" else "Setup",
                            style = MaterialTheme.typography.labelLarge,
                            color = ext.healthMint,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 2. Compact Aria + Relationship Rhythm Glance Card
        item {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.companionRose.copy(alpha = 0.34f)),
                modifier = Modifier.testTag("home_relationship_rhythm_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.linearGradient(listOf(ext.twilightGradientStart, MaterialTheme.colorScheme.surfaceContainer)))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AriaAvatarPortrait(avatar = state.settings.selectedAvatar, size = 60.dp, isPulsing = true)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(state.settings.activeCompanionDisplayName, style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${state.lifeProfile.totalArchiveSpanLabel} · Peak ${rhythm.peakWindowLabel} · ${rhythm.formattedReplySpeed}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onOpenAria,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_talk_aria_button")
                        ) {
                            Icon(Icons.Rounded.Favorite, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Talk to Aria", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onOpenDestination(HomeDestination.SANCTUARY) },
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_sanctuary_button")
                        ) {
                            Text("Memories (${state.memories.size})", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 3. Bento Wellness Hub Grid (6 Dedicated Tracker Cards)
        item {
            val nutritionStat = "${nutrition.netCalories} / ${nutrition.calorieGoal} kcal"
            val nutritionSub = "P ${nutrition.proteinG}g · Water ${nutrition.waterMl}ml · ${nutrition.workoutMinutesToday}m workout"

            val scaleStat = scale.latest?.let { "${"%.1f".format(it.weightKg)} kg" } ?: "Log Weight"
            val scaleSub = scale.latest?.let {
                val delta = scale.weightDelta7dKg?.let { d -> " · ${if (d >= 0f) "+" else ""}${"%.1f".format(d)}kg 7d" } ?: ""
                "BMI ${"%.1f".format(it.bmi)} (${scale.bmiCategory})$delta"
            } ?: "openScale body metrics & BLE"

            val medsStat = "${dosezy.takenToday}/${dosezy.totalActive} Taken"
            val medsSub = when {
                dosezy.lowRefillMeds.isNotEmpty() -> "${dosezy.lowRefillMeds.size} low refill · ${dosezy.adherencePercent7d}% 7d"
                dosezy.totalActive > 0 -> "${dosezy.adherencePercent7d}% 7d adherence · Next ${dosezy.nextDueWindow}"
                else -> "Dosezy high-contrast meds + rehab"
            }

            val moodStat = latestMood?.let { "${it.moodLabel} ${it.moodScore}/10" } ?: "Moodiary"
            val moodSub = "Energy ${latestMood?.energyScore ?: 6}/10 · Sleep debt ${CircadianEngine.formatHoursMinutes(state.circadian.rollingDebt7dHours)}"

            val perficeStat = if (state.correlations.isNotEmpty()) "${state.correlations.size} Insights" else "${state.customTrackers.size} Trackers"
            val perficeSub = topCorrelation?.headline ?: "Log habits & uncover correlations"

            val scanStat = latestScan?.let { "${it.compositeScore}/100" } ?: "Daily Scan"
            val scanSub = latestScan?.let { "Skin ${it.skinClarity} · Posture ${it.facialSymmetryPosture}" } ?: "On-device face & posture check"

            val cards = listOf(
                BentoModuleSpec("Nutrition & Fitness", nutritionStat, nutritionSub, ext.looksGold, Icons.Rounded.Restaurant, "bento_nutrition", HomeDestination.NUTRITION),
                BentoModuleSpec("Body Scale", scaleStat, scaleSub, ext.mindSky, Icons.Rounded.MonitorWeight, "bento_scale", HomeDestination.BODY_SCALE),
                BentoModuleSpec("Dosezy Meds", medsStat, medsSub, ext.healthMint, Icons.Rounded.Medication, "bento_meds", HomeDestination.DOSEZY_MEDS),
                BentoModuleSpec("Moodiary & Sleep", moodStat, moodSub, ext.sleepViolet, Icons.Rounded.Book, "bento_moodiary", HomeDestination.MOODIARY),
                BentoModuleSpec("Perfice Insights", perficeStat, perficeSub, ext.companionRose, Icons.Rounded.AutoGraph, "bento_perfice", HomeDestination.PERFICE),
                BentoModuleSpec("Daily Scan", scanStat, scanSub, ext.looksGold, Icons.Rounded.CameraAlt, "bento_scan", HomeDestination.DAILY_SCAN)
            )

            val cols = if (isTablet) 3 else 2
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Wellness Hub", style = MaterialTheme.typography.titleLarge)
                cards.chunked(cols).forEach { rowCards ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowCards.forEach { spec ->
                            HomeBentoCard(
                                spec = spec,
                                onClick = { onOpenDestination(spec.destination) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(cols - rowCards.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 4. Daily Actions Checklist
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Right Now — Daily Actions", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(
                    onClick = { showAddHabitDialog = true },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("add_habit_button")
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.habits.forEach { habit ->
                    val accent = when (habit.pillar) {
                        "LOOKS" -> ext.looksGold
                        "HEALTH" -> ext.healthMint
                        "SLEEP" -> ext.sleepViolet
                        else -> ext.mindSky
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleHabit(habit) },
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, if (habit.completedToday) ext.healthMint.copy(alpha = 0.4f) else ext.glassStroke)
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (habit.completedToday) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = "Toggle habit",
                                tint = if (habit.completedToday) ext.healthMint else accent,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(habit.title, style = MaterialTheme.typography.titleMedium)
                                Text(habit.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Surface(shape = CircleShape, color = accent.copy(alpha = 0.16f)) {
                                Text(
                                    text = "${habit.durationMinutes}m",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            IconButton(onClick = { onDeleteHabit(habit) }) {
                                Icon(Icons.Rounded.DeleteOutline, "Delete habit", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // 5. Evolution Trend Chart
        item {
            val scanPoints = state.scans.take(7).reversed().mapIndexed { idx, s -> "S${idx + 1}" to s.compositeScore.toFloat() }
            val sleepPoints = state.sleepLogs.take(7).reversed().mapIndexed { idx, s -> "D${idx + 1}" to (s.hoursSlept * 12.5f).coerceIn(0f, 100f) }
            val chartPoints = if (scanPoints.size >= 2) scanPoints else sleepPoints
            val chartTitle = if (scanPoints.size >= 2) "Looks & Vitality Evolution" else "Circadian Recovery Index"
            EvolutionTrendChart(title = chartTitle, points = chartPoints, lineColor = ext.looksGold)
            Spacer(Modifier.height(24.dp))
        }
    }
}

private data class BentoModuleSpec(
    val title: String,
    val stat: String,
    val subtitle: String,
    val accent: Color,
    val icon: ImageVector,
    val testTag: String,
    val destination: HomeDestination
)

@Composable
private fun HomeBentoCard(
    spec: BentoModuleSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .testTag(spec.testTag)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, spec.accent.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(shape = CircleShape, color = spec.accent.copy(alpha = 0.16f)) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = spec.title,
                        tint = spec.accent,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(18.dp)
                    )
                }
                Text(
                    text = spec.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = spec.stat,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = spec.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AddHabitDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, Int) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var pillar by remember { mutableStateOf("HEALTH") }
    var minutesText by remember { mutableStateOf("10") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Daily Action") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Action title") }, singleLine = true)
                OutlinedTextField(value = subtitle, onValueChange = { subtitle = it }, label = { Text("Why it matters") }, singleLine = true)
                OutlinedTextField(value = minutesText, onValueChange = { minutesText = it.filter { ch -> ch.isDigit() } }, label = { Text("Duration (minutes)") }, singleLine = true)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("LOOKS", "HEALTH", "SLEEP", "KNOWLEDGE")) { p ->
                        FilterChip(selected = pillar == p, onClick = { pillar = p }, label = { Text(p) })
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(title, pillar, subtitle, minutesText.toIntOrNull() ?: 10) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
