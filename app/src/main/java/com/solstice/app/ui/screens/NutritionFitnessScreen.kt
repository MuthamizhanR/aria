package com.solstice.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.solstice.app.data.db.MealLogEntity
import com.solstice.app.data.db.WorkoutLogEntity
import com.solstice.app.domain.QuickMealPreset
import com.solstice.app.domain.WellnessSummariesEngine
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState
import java.io.File

@Composable
fun NutritionFitnessScreen(
    state: SolsticeUiState,
    onBack: () -> Unit,
    onLogQuickPreset: (QuickMealPreset) -> Unit,
    onLogCustomMeal: (String, String, Int, Int, Int, Int, Int, Uri?, String) -> Unit,
    onLogWaterGlass: () -> Unit,
    onDeleteMeal: (MealLogEntity) -> Unit,
    onLogWorkout: (String, Int, Int, String, String) -> Unit,
    onDeleteWorkout: (WorkoutLogEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalSolsticeColors.current
    val n = state.nutritionToday
    var showAddMeal by remember { mutableStateOf(false) }
    var showAddWorkout by remember { mutableStateOf(false) }

    if (showAddMeal) {
        AddMealDialog(
            onDismiss = { showAddMeal = false },
            onSave = { type, name, kcal, p, c, f, photo, notes ->
                onLogCustomMeal(type, name, kcal, p, c, f, 0, photo, notes)
                showAddMeal = false
            }
        )
    }

    if (showAddWorkout) {
        AddWorkoutDialog(
            onDismiss = { showAddWorkout = false },
            onSave = { activity, mins, kcal, intensity, notes ->
                onLogWorkout(activity, mins, kcal, intensity, notes)
                showAddWorkout = false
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
                    modifier = Modifier.testTag("nutrition_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Home")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Nutrition & Fitness",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Privacy-first food diary, hydration & workouts",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Hero Calorie & Macro Card
        item {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.healthMint.copy(alpha = 0.28f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    ext.healthMint.copy(alpha = 0.14f),
                                    MaterialTheme.colorScheme.surfaceContainer
                                )
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(92.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            val progressColor = ext.healthMint
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawArc(
                                    color = trackColor,
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
                                )
                                drawArc(
                                    color = progressColor,
                                    startAngle = -90f,
                                    sweepAngle = 360f * n.calorieProgress,
                                    useCenter = false,
                                    style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "${n.netCalories}",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "net kcal",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                if (n.remainingCalories >= 0) "${n.remainingCalories} kcal left today"
                                else "${-n.remainingCalories} kcal over target",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Eaten ${n.caloriesConsumed} · Burned ${n.caloriesBurned} · Goal ${n.calorieGoal}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                MacroPill("P", "${n.proteinG}g", ext.healthMint)
                                MacroPill("C", "${n.carbsG}g", ext.looksGold)
                                MacroPill("F", "${n.fatG}g", ext.companionRose)
                            }
                        }
                    }

                    // Water Progress Bar
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.WaterDrop,
                                    contentDescription = "Hydration",
                                    tint = ext.mindSky,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    "Hydration: ${n.waterMl} / ${n.waterGoalMl} ml (${n.waterGlasses} glasses)",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            TextButton(
                                onClick = onLogWaterGlass,
                                modifier = Modifier.testTag("add_water_glass_button")
                            ) {
                                Text("+250ml")
                            }
                        }
                        LinearProgressIndicator(
                            progress = { n.waterProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = ext.mindSky,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    }

                    // Primary Action Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { showAddMeal = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("log_meal_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.healthMint,
                                contentColor = Color(0xFF062017)
                            )
                        ) {
                            Icon(Icons.Rounded.Restaurant, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Log Meal")
                        }
                        OutlinedButton(
                            onClick = { showAddWorkout = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("log_workout_button")
                        ) {
                            Icon(Icons.Rounded.FitnessCenter, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Log Workout")
                        }
                    }
                }
            }
        }

        // Quick Regional Meal Presets (FitBuddy / Chompass inspired)
        item {
            Text(
                "Quick Regional Meals (1-Tap Log)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(WellnessSummariesEngine.REGIONAL_MEAL_PRESETS) { preset ->
                    Card(
                        onClick = { onLogQuickPreset(preset) },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        border = BorderStroke(1.dp, ext.glassStroke),
                        modifier = Modifier.testTag("meal_preset_${preset.name.take(8).lowercase().replace(" ", "_")}")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                preset.region,
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.looksGold
                            )
                            Text(
                                preset.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${preset.calories} kcal · ${preset.proteinG}g protein",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Today's Logged Meals
        item {
            Text(
                "Recent Food & Hydration Log",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.mealLogs.isEmpty()) {
            item {
                EmptyWellnessHintCard(
                    title = "No meals logged yet",
                    subtitle = "Tap any regional preset above or log a custom meal with optional photo so Aria can track your daily energy & protein."
                )
            }
        } else {
            items(state.mealLogs.take(15), key = { "meal_${it.id}" }) { meal ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, ext.glassStroke)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (meal.photoPath.isNotBlank() && File(meal.photoPath).exists()) {
                            AsyncImage(
                                model = File(meal.photoPath),
                                contentDescription = meal.foodName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        (if (meal.waterMl > 0 && meal.calories == 0) ext.mindSky else ext.healthMint)
                                            .copy(alpha = 0.16f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (meal.waterMl > 0 && meal.calories == 0) Icons.Rounded.WaterDrop else Icons.Rounded.Restaurant,
                                    contentDescription = null,
                                    tint = if (meal.waterMl > 0 && meal.calories == 0) ext.mindSky else ext.healthMint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                meal.foodName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (meal.calories > 0) {
                                    "${meal.mealType} · ${meal.calories} kcal · P${meal.proteinG}g C${meal.carbsG}g F${meal.fatG}g · ${meal.dateKey}"
                                } else {
                                    "Hydration · +${meal.waterMl} ml · ${meal.dateKey}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteMeal(meal) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete meal",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Workouts Section
        item {
            Text(
                "Workouts & Movement (${n.workoutMinutesToday}m today)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.workoutLogs.isEmpty()) {
            item {
                EmptyWellnessHintCard(
                    title = "No workouts recorded yet",
                    subtitle = "Log walks, strength, yoga, or mobility sessions to balance your net calories and fuel Perfice correlations."
                )
            }
        } else {
            items(state.workoutLogs.take(10), key = { "workout_${it.id}" }) { w ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, ext.glassStroke)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(ext.looksGold.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.FitnessCenter, contentDescription = null, tint = ext.looksGold)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${w.activityType} · ${w.durationMinutes} min",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "${w.caloriesBurned} kcal burned · ${w.intensity} · ${w.dateKey}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteWorkout(w) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete workout")
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun MacroPill(label: String, value: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.15f)
    ) {
        Text(
            "$label $value",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
internal fun EmptyWellnessHintCard(title: String, subtitle: String) {
    val ext = LocalSolsticeColors.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, ext.glassStroke)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AddMealDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, Int, Int, Int, Int, Uri?, String) -> Unit
) {
    var mealType by remember { mutableStateOf("Lunch") }
    var foodName by remember { mutableStateOf("") }
    var calories by remember { mutableStateOf("450") }
    var protein by remember { mutableStateOf("25") }
    var carbs by remember { mutableStateOf("45") }
    var fat by remember { mutableStateOf("14") }
    var notes by remember { mutableStateOf("") }
    var selectedPhoto by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) selectedPhoto = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Meal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("Breakfast", "Lunch", "Dinner", "Snack")) { t ->
                        FilterChip(selected = mealType == t, onClick = { mealType = t }, label = { Text(t) })
                    }
                }
                OutlinedTextField(
                    value = foodName,
                    onValueChange = { foodName = it },
                    label = { Text("Food / Dish name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = calories,
                        onValueChange = { calories = it.filter(Char::isDigit) },
                        label = { Text("kcal") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = protein,
                        onValueChange = { protein = it.filter(Char::isDigit) },
                        label = { Text("Protein g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = carbs,
                        onValueChange = { carbs = it.filter(Char::isDigit) },
                        label = { Text("Carbs g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fat,
                        onValueChange = { fat = it.filter(Char::isDigit) },
                        label = { Text("Fat g") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (selectedPhoto != null) "Meal photo attached" else "Attach Meal Photo (Optional)")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        mealType,
                        foodName.ifBlank { "$mealType plate" },
                        calories.toIntOrNull() ?: 0,
                        protein.toIntOrNull() ?: 0,
                        carbs.toIntOrNull() ?: 0,
                        fat.toIntOrNull() ?: 0,
                        selectedPhoto,
                        notes
                    )
                }
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save Meal")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AddWorkoutDialog(
    onDismiss: () -> Unit,
    onSave: (String, Int, Int, String, String) -> Unit
) {
    var activity by remember { mutableStateOf("Walking") }
    var minutes by remember { mutableStateOf("30") }
    var kcal by remember { mutableStateOf("180") }
    var intensity by remember { mutableStateOf("Moderate") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Workout") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("Walking", "Strength", "Mobility", "Cardio", "Yoga", "Cycling")) { act ->
                        FilterChip(selected = activity == act, onClick = { activity = act }, label = { Text(act) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minutes,
                        onValueChange = { minutes = it.filter(Char::isDigit) },
                        label = { Text("Minutes") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = kcal,
                        onValueChange = { kcal = it.filter(Char::isDigit) },
                        label = { Text("kcal burned") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Light", "Moderate", "Intense").forEach { level ->
                        FilterChip(selected = intensity == level, onClick = { intensity = level }, label = { Text(level) })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(activity, minutes.toIntOrNull() ?: 20, kcal.toIntOrNull() ?: 120, intensity, "")
                }
            ) { Text("Save Workout") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
