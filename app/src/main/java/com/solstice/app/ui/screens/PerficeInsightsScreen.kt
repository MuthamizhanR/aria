package com.solstice.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.solstice.app.data.db.CustomTrackerEntity
import com.solstice.app.data.db.CustomTrackerEntryEntity
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState

@Composable
fun PerficeInsightsScreen(
    state: SolsticeUiState,
    onBack: () -> Unit,
    onAddTracker: (String, String, String, Float) -> Unit,
    onDeleteTracker: (CustomTrackerEntity) -> Unit,
    onLogEntry: (CustomTrackerEntity, Float, String) -> Unit,
    onDeleteEntry: (CustomTrackerEntryEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalSolsticeColors.current
    var showCreateTracker by remember { mutableStateOf(false) }
    var loggingTracker by remember { mutableStateOf<CustomTrackerEntity?>(null) }

    if (showCreateTracker) {
        CreateTrackerDialog(
            onDismiss = { showCreateTracker = false },
            onCreate = { name, unit, type, goal ->
                onAddTracker(name, unit, type, goal)
                showCreateTracker = false
            }
        )
    }

    loggingTracker?.let { tracker ->
        LogTrackerValueDialog(
            tracker = tracker,
            onDismiss = { loggingTracker = null },
            onSave = { v, note ->
                onLogEntry(tracker, v, note)
                loggingTracker = null
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("perfice_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Home")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Trackers & Correlations",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Custom self-tracking & automatic cross-metric insights",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Automatic Correlation Insights Section
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.AutoGraph, contentDescription = null, tint = ext.sleepViolet)
                    Text(
                        "Discovered Patterns (${state.correlations.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ext.sleepViolet.copy(alpha = 0.16f)
                ) {
                    Text(
                        "On-Device Pearson",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.sleepViolet
                    )
                }
            }
        }

        if (state.correlations.isEmpty()) {
            item {
                EmptyWellnessHintCard(
                    title = "Building your personal correlation map",
                    subtitle = "Log 3+ days across Sleep, Moodiary, Meals, Workouts, Body Scale, or Custom Trackers and Solstice will automatically discover what boosts your mood and energy."
                )
            }
        } else {
            items(state.correlations, key = { it.id }) { insight ->
                val accent = if (insight.isPositive) ext.healthMint else ext.looksGold
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.30f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    if (insight.isPositive) Icons.AutoMirrored.Rounded.TrendingUp
                                    else Icons.AutoMirrored.Rounded.TrendingDown,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    insight.headline,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = accent.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    insight.strengthLabel,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accent
                                )
                            }
                        }
                        Text(
                            insight.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Custom Trackers Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Your Custom Trackers",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Button(
                    onClick = { showCreateTracker = true },
                    modifier = Modifier.testTag("new_custom_tracker_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ext.sleepViolet,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New Tracker")
                }
            }
        }

        items(state.customTrackers, key = { "tracker_${it.id}" }) { tracker ->
            val latestEntry = state.customTrackerEntries.firstOrNull { it.trackerId == tracker.id }
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.glassStroke)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            tracker.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val latestStr = latestEntry?.let {
                            val formatted = if (it.numericValue % 1f == 0f) it.numericValue.toInt().toString() else "%.1f".format(it.numericValue)
                            "Latest: $formatted ${tracker.unit} (${it.dateKey})"
                        } ?: "No entry yet · Goal ${if (tracker.dailyGoal > 0f) tracker.dailyGoal.toInt() else "Open"} ${tracker.unit}"
                        Text(
                            latestStr.trim(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { loggingTracker = tracker },
                        modifier = Modifier.testTag("log_tracker_${tracker.id}")
                    ) {
                        Text("Log")
                    }
                    IconButton(onClick = { onDeleteTracker(tracker) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete tracker")
                    }
                }
            }
        }

        // Recent Entries
        if (state.customTrackerEntries.isNotEmpty()) {
            item {
                Text(
                    "Recent Tracker Logs",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(state.customTrackerEntries.take(12), key = { "entry_${it.id}" }) { entry ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, ext.glassStroke)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${entry.trackerName}: ${if (entry.numericValue % 1f == 0f) entry.numericValue.toInt() else entry.numericValue}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                listOfNotNull(entry.dateKey, entry.note.takeIf { it.isNotBlank() }).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteEntry(entry) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete entry")
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun CreateTrackerDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, String, Float) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("NUMBER") }
    var goal by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Custom Tracker") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tracker Name (e.g., Reading, Stress)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit (min, cups)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = goal,
                        onValueChange = { goal = it },
                        label = { Text("Daily Goal") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("NUMBER" to "Number", "SCALE_10" to "1–10 Scale", "BOOLEAN" to "Yes/No").forEach { (k, label) ->
                        FilterChip(selected = type == k, onClick = { type = k }, label = { Text(label) })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onCreate(name, unit, type, goal.toFloatOrNull() ?: 0f)
                    }
                }
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun LogTrackerValueDialog(
    tracker: CustomTrackerEntity,
    onDismiss: () -> Unit,
    onSave: (Float, String) -> Unit
) {
    var valueText by remember { mutableStateOf(if (tracker.valueType == "BOOLEAN") "1" else "") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log ${tracker.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (tracker.valueType == "BOOLEAN") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = valueText == "1", onClick = { valueText = "1" }, label = { Text("Yes (1)") })
                        FilterChip(selected = valueText == "0", onClick = { valueText = "0" }, label = { Text("No (0)") })
                    }
                } else {
                    OutlinedTextField(
                        value = valueText,
                        onValueChange = { valueText = it },
                        label = { Text("Value ${if (tracker.unit.isNotBlank()) "(${tracker.unit})" else ""}") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Context note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val v = valueText.toFloatOrNull() ?: return@Button
                    onSave(v, note)
                }
            ) { Text("Save Log") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
