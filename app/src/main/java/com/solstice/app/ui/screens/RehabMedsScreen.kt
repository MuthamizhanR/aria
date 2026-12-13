package com.solstice.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.solstice.app.data.db.MedicationEntity
import com.solstice.app.data.db.RehabSessionEntity
import com.solstice.app.domain.FractureRehabEngine
import com.solstice.app.domain.PainGuardrailStatus
import com.solstice.app.domain.RehabPhase
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RehabMedsScreen(
    state: SolsticeUiState,
    isTablet: Boolean,
    onToggleMedication: (MedicationEntity) -> Unit,
    onSnoozeMedication: (MedicationEntity) -> Unit = {},
    onSkipMedication: (MedicationEntity) -> Unit = {},
    onRefillMedication: (MedicationEntity) -> Unit = {},
    onAddMedication: (String, String, String, String, Boolean, String, String, Int) -> Unit,
    onDeleteMedication: (MedicationEntity) -> Unit,
    onLogRehabSession: (String, Boolean, Int, Int, Int, Int, Int, Int, String) -> Unit,
    onUpdateRehabPhase: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showAddMedDialog by remember { mutableStateOf(false) }

    if (showAddMedDialog) {
        AddMedicationDialog(
            onDismiss = { showAddMedDialog = false },
            onSave = { name, type, dosage, time, withFood, notes, window, pills ->
                onAddMedication(name, type, dosage, time, withFood, notes, window, pills)
                showAddMedDialog = false
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (onBack != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("meds_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Home")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dosezy Meds & Rehab", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Accessible high-contrast doses, refills & fracture physio",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (isTablet) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(modifier = Modifier.weight(1.0f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item {
                        MedicationTrackerCard(
                            state = state,
                            onToggleMedication = onToggleMedication,
                            onSnoozeMedication = onSnoozeMedication,
                            onSkipMedication = onSkipMedication,
                            onRefillMedication = onRefillMedication,
                            onDeleteMedication = onDeleteMedication,
                            onOpenAddDialog = { showAddMedDialog = true }
                        )
                    }
                }
                LazyColumn(modifier = Modifier.weight(1.0f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item {
                        FractureRehabCard(
                            state = state,
                            onLogRehabSession = onLogRehabSession,
                            onUpdateRehabPhase = onUpdateRehabPhase
                        )
                    }
                    if (state.rehabSessions.isNotEmpty()) {
                        item { RehabHistoryCard(sessions = state.rehabSessions) }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    MedicationTrackerCard(
                        state = state,
                        onToggleMedication = onToggleMedication,
                        onSnoozeMedication = onSnoozeMedication,
                        onSkipMedication = onSkipMedication,
                        onRefillMedication = onRefillMedication,
                        onDeleteMedication = onDeleteMedication,
                        onOpenAddDialog = { showAddMedDialog = true }
                    )
                }
                item {
                    FractureRehabCard(
                        state = state,
                        onLogRehabSession = onLogRehabSession,
                        onUpdateRehabPhase = onUpdateRehabPhase
                    )
                }
                if (state.rehabSessions.isNotEmpty()) {
                    item { RehabHistoryCard(sessions = state.rehabSessions) }
                }
                item { Spacer(Modifier.height(48.dp)) }
            }
        }
    }
}

@Composable
private fun FractureRehabCard(
    state: SolsticeUiState,
    onLogRehabSession: (String, Boolean, Int, Int, Int, Int, Int, Int, String) -> Unit,
    onUpdateRehabPhase: (String) -> Unit
) {
    val ext = LocalSolsticeColors.current
    val currentPhase = RehabPhase.entries.find { it.id == state.settings.rehabPhase } ?: RehabPhase.EARLY_MOTION
    var isMicroFallback by remember(state.circadian.recentAllNighter) {
        mutableStateOf(state.circadian.recentAllNighter || state.circadian.rollingDebt7dHours >= 4f)
    }
    var painBeforeSlider by remember { mutableFloatStateOf(2f) }
    var painAfterSlider by remember { mutableFloatStateOf(2f) }
    var romSlider by remember { mutableFloatStateOf(95f) }

    val painBefore = painBeforeSlider.roundToInt()
    val painAfter = painAfterSlider.roundToInt()
    val romDegrees = romSlider.roundToInt()
    val peakPain = maxOf(painBefore, painAfter)
    val guardrail = FractureRehabEngine.evaluatePainGuardrail(peakPain)

    val exercises = remember(currentPhase, isMicroFallback) {
        FractureRehabEngine.exercisesFor(currentPhase, isMicroFallback)
    }
    val completedMap = remember(currentPhase, isMicroFallback) { mutableStateMapOf<String, Boolean>() }
    var activeTimerExerciseId by remember { mutableStateOf<String?>(null) }
    var timerSecondsLeft by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeTimerExerciseId, timerSecondsLeft) {
        if (activeTimerExerciseId != null && timerSecondsLeft > 0) {
            delay(1000)
            timerSecondsLeft -= 1
            if (timerSecondsLeft == 0) {
                completedMap[activeTimerExerciseId!!] = true
                activeTimerExerciseId = null
            }
        }
    }

    val guardrailColor = when (guardrail) {
        PainGuardrailStatus.SAFE -> ext.painSafe
        PainGuardrailStatus.CAUTION -> ext.painCaution
        PainGuardrailStatus.HARD_STOP -> ext.painDanger
    }

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Healing, contentDescription = null, tint = ext.healthMint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Post-Fracture Physiotherapy", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "${state.settings.fractureSite} · ${currentPhase.title} (${currentPhase.romTarget})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Clinical safety notice
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = ext.mindSky, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Personal recovery log only — always follow your orthopedic surgeon or physiotherapist's cleared load limits.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(RehabPhase.entries) { phase ->
                    FilterChip(
                        selected = phase == currentPhase,
                        onClick = { onUpdateRehabPhase(phase.id) },
                        label = { Text(phase.weeksLabel) }
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, ext.looksGold.copy(alpha = 0.3f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Exhausted / Post-All-Nighter Mode", style = MaterialTheme.typography.titleMedium, color = ext.looksGold)
                        Text(
                            text = "5-min zero-load gentle micro-rehab to protect momentum.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isMicroFallback,
                        onCheckedChange = { isMicroFallback = it },
                        modifier = Modifier.testTag("rehab_micro_switch")
                    )
                }
            }

            // Pre / Post Pain VAS + ROM Degrees
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = guardrailColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, guardrailColor.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (guardrail == PainGuardrailStatus.HARD_STOP) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = guardrailColor, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(guardrail.title, style = MaterialTheme.typography.titleMedium, color = guardrailColor)
                        }
                        Text(
                            text = "VAS $painBefore→$painAfter / 10",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = guardrailColor
                        )
                    }

                    Text("Pre-Session Pain VAS: $painBefore / 10", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = painBeforeSlider,
                        onValueChange = { painBeforeSlider = it },
                        valueRange = 0f..10f,
                        steps = 9
                    )

                    Text("Post-Session Pain VAS: $painAfter / 10", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = painAfterSlider,
                        onValueChange = { painAfterSlider = it },
                        valueRange = 0f..10f,
                        steps = 9
                    )

                    Text("Measured Range of Motion (ROM): ${romDegrees}°", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = romSlider,
                        onValueChange = { romSlider = it },
                        valueRange = 0f..180f,
                        steps = 35
                    )

                    Text(guardrail.guidance, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }

            if (guardrail != PainGuardrailStatus.HARD_STOP) {
                exercises.forEach { ex ->
                    val done = completedMap[ex.id] == true
                    val isTiming = activeTimerExerciseId == ex.id
                    val effectiveHold = if (guardrail == PainGuardrailStatus.CAUTION) {
                        (ex.holdSeconds / 2).coerceAtLeast(3)
                    } else ex.holdSeconds

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { completedMap[ex.id] = !done }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (done) "Completed" else "Not completed",
                                tint = if (done) ext.healthMint else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ex.name, style = MaterialTheme.typography.titleMedium)
                                Text(ex.cue, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${effectiveHold}s hold × ${ex.reps} reps", style = MaterialTheme.typography.labelMedium, color = ext.healthMint)
                            }
                            OutlinedButton(
                                onClick = {
                                    activeTimerExerciseId = ex.id
                                    timerSecondsLeft = effectiveHold
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Start timer", modifier = Modifier.size(16.dp))
                                Text(if (isTiming) "${timerSecondsLeft}s" else "${effectiveHold}s")
                            }
                        }
                    }
                }

                val doneCount = exercises.count { completedMap[it.id] == true }
                Button(
                    onClick = {
                        onLogRehabSession(
                            currentPhase.id,
                            isMicroFallback,
                            painBefore,
                            painAfter,
                            romDegrees,
                            doneCount.coerceAtLeast(1),
                            exercises.size,
                            if (isMicroFallback) 5 else 15,
                            if (isMicroFallback) "Completed gentle 5-min micro-rehab" else "Completed ${currentPhase.title}"
                        )
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_rehab_session_button"),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    Text("Save Rehab Session ($doneCount/${exercises.size} · ROM ${romDegrees}°)")
                }
            }
        }
    }
}

@Composable
private fun RehabHistoryCard(sessions: List<RehabSessionEntity>) {
    val ext = LocalSolsticeColors.current
    val fmt = remember { SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()) }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = ext.healthMint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Recent Rehab History (${sessions.size})", style = MaterialTheme.typography.titleMedium)
            }
            sessions.take(5).forEach { s ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${s.phase.replace('_', ' ')} ${if (s.isMicroRehabFallback) "· Micro" else ""}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${fmt.format(Date(s.timestampMs))} · ${s.completedExercisesCount}/${s.totalExercisesCount} exercises",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("VAS ${s.painVasBefore}→${s.painVasAfter}", style = MaterialTheme.typography.labelLarge, color = ext.looksGold)
                            if (s.romDegrees > 0) {
                                Text("ROM ${s.romDegrees}°", style = MaterialTheme.typography.labelMedium, color = ext.healthMint)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MedicationTrackerCard(
    state: SolsticeUiState,
    onToggleMedication: (MedicationEntity) -> Unit,
    onSnoozeMedication: (MedicationEntity) -> Unit,
    onSkipMedication: (MedicationEntity) -> Unit,
    onRefillMedication: (MedicationEntity) -> Unit,
    onDeleteMedication: (MedicationEntity) -> Unit,
    onOpenAddDialog: () -> Unit
) {
    val ext = LocalSolsticeColors.current
    val summary = state.dosezySummary
    val medications = state.medications
    val windows = listOf("MORNING", "AFTERNOON", "EVENING", "BEDTIME")

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, ext.looksGold.copy(alpha = 0.28f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Medication, contentDescription = null, tint = ext.looksGold, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Dosezy Care Schedule", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = "${summary.takenToday}/${summary.totalActive} today · ${summary.adherencePercent7d}% 7d adherence",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedButton(
                    onClick = onOpenAddDialog,
                    shape = CircleShape,
                    modifier = Modifier.testTag("add_medication_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add medicine", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }

            // Low Refill Alert Banner
            if (summary.lowRefillMeds.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ext.painCaution.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, ext.painCaution.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.LocalPharmacy, contentDescription = null, tint = ext.painCaution)
                        Text(
                            "Low refill: ${summary.lowRefillMeds.joinToString { "${it.name} (${it.remainingPills} left)" }}",
                            style = MaterialTheme.typography.labelLarge,
                            color = ext.painCaution,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            val grouped = medications.groupBy { it.doseWindow.uppercase() }
            windows.forEach { window ->
                val list = grouped[window].orEmpty()
                if (list.isNotEmpty()) {
                    Text(
                        window.lowercase().replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelLarge,
                        color = ext.looksGold,
                        fontWeight = FontWeight.Bold
                    )
                    list.forEach { med ->
                        DosezyHighContrastMedCard(
                            med = med,
                            onTake = { onToggleMedication(med) },
                            onSnooze = { onSnoozeMedication(med) },
                            onSkip = { onSkipMedication(med) },
                            onRefill = { onRefillMedication(med) },
                            onDelete = { onDeleteMedication(med) }
                        )
                    }
                }
            }
            // Any custom window not in standard 4
            val others = medications.filter { it.doseWindow.uppercase() !in windows }
            others.forEach { med ->
                DosezyHighContrastMedCard(
                    med = med,
                    onTake = { onToggleMedication(med) },
                    onSnooze = { onSnoozeMedication(med) },
                    onSkip = { onSkipMedication(med) },
                    onRefill = { onRefillMedication(med) },
                    onDelete = { onDeleteMedication(med) }
                )
            }
        }
    }
}

@Composable
private fun DosezyHighContrastMedCard(
    med: MedicationEntity,
    onTake: () -> Unit,
    onSnooze: () -> Unit,
    onSkip: () -> Unit,
    onRefill: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = LocalSolsticeColors.current
    val isLow = med.remainingPills <= med.refillThreshold
    val borderColor = when {
        med.takenToday -> ext.healthMint.copy(alpha = 0.55f)
        med.skippedToday -> MaterialTheme.colorScheme.outlineVariant
        else -> ext.looksGold.copy(alpha = 0.45f)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.5.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (med.takenToday) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = "Dose status",
                    tint = if (med.takenToday) ext.healthMint else ext.looksGold,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${med.name} · ${med.dosage}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${med.scheduleTime} · ${if (med.withFood) "With food" else "Anytime"} · ${med.streakDays}d streak · ${med.remainingPills} left",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isLow) ext.painCaution else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isLow) {
                    TextButton(onClick = onRefill) { Text("+30") }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Remove medication",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Tremor-friendly large 52dp action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onTake,
                    modifier = Modifier
                        .weight(1.3f)
                        .height(52.dp)
                        .testTag("dosezy_take_${med.id}"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (med.takenToday) ext.healthMint else MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (med.takenToday) "Taken" else "Take Now", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onSnooze,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("dosezy_snooze_${med.id}"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("15m")
                }
                OutlinedButton(
                    onClick = onSkip,
                    modifier = Modifier
                        .weight(0.85f)
                        .height(52.dp)
                        .testTag("dosezy_skip_${med.id}"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(if (med.skippedToday) "Skipped" else "Skip")
                }
            }
        }
    }
}

@Composable
private fun AddMedicationDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Boolean, String, String, Int) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var dosage by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("09:00") }
    var doseWindow by remember { mutableStateOf("MORNING") }
    var pillsText by remember { mutableStateOf("30") }
    var withFood by remember { mutableStateOf(true) }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Medicine or Supplement") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name (e.g. Omega-3, Calcium)") }, singleLine = true)
                OutlinedTextField(value = dosage, onValueChange = { dosage = it }, label = { Text("Dosage (e.g. 500 mg)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = time, onValueChange = { time = it }, label = { Text("Time (HH:mm)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = pillsText, onValueChange = { pillsText = it.filter(Char::isDigit) }, label = { Text("Pill count") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("MORNING", "AFTERNOON", "EVENING", "BEDTIME")) { w ->
                        FilterChip(
                            selected = doseWindow == w,
                            onClick = { doseWindow = w },
                            label = { Text(w.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Purpose / notes") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = withFood, onCheckedChange = { withFood = it })
                    Text("Take with food")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(name, "MEDICATION", dosage, time, withFood, notes, doseWindow, pillsText.toIntOrNull() ?: 30)
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
