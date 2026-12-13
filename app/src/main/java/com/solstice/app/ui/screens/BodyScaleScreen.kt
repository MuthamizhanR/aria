package com.solstice.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MonitorWeight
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.solstice.app.data.db.BodyMeasurementEntity
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState

@Composable
fun BodyScaleScreen(
    state: SolsticeUiState,
    onBack: () -> Unit,
    onLogMeasurement: (Float, Float, Float, Float, Float, String, String) -> Unit,
    onDeleteMeasurement: (BodyMeasurementEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalSolsticeColors.current
    val context = LocalContext.current
    val summary = state.scaleSummary
    var showAddDialog by remember { mutableStateOf(false) }
    var chartMetric by remember { mutableStateOf("WEIGHT") }
    var bleStatus by remember { mutableStateOf<String?>(null) }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val ok = granted.values.all { it }
        if (ok) {
            bleStatus = probePairedSmartScales(context)
        } else {
            bleStatus = "Bluetooth permission declined — you can still log weigh-ins manually anytime."
        }
    }

    if (showAddDialog) {
        AddMeasurementDialog(
            initialWeight = summary.latest?.weightKg?.let { "%.1f".format(it) } ?: "70.0",
            onDismiss = { showAddDialog = false },
            onSave = { w, fat, muscle, water, waist, notes ->
                onLogMeasurement(w, fat, muscle, water, waist, "manual", notes)
                showAddDialog = false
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
                    modifier = Modifier.testTag("scale_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Home")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Body Scale & Metrics",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Weight, BMI, body composition & smart scale trends",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Hero Body Composition Card
        item {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.mindSky.copy(alpha = 0.30f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(ext.mindSky.copy(alpha = 0.14f), MaterialTheme.colorScheme.surfaceContainer)
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                summary.latest?.let { "${"%.1f".format(it.weightKg)} kg" } ?: "--.- kg",
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                summary.latest?.let { "BMI ${"%.1f".format(it.bmi)} · ${summary.bmiCategory}" }
                                    ?: "Step on a scale or log your first baseline",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        summary.weightDelta7dKg?.let { delta ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = ext.mindSky.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    "${if (delta >= 0) "+" else ""}${delta} kg (7d)",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ext.mindSky
                                )
                            }
                        }
                    }

                    summary.latest?.let { latest ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScaleMiniChip("Body Fat", if (latest.bodyFatPercent > 0f) "${"%.1f".format(latest.bodyFatPercent)}%" else "—", ext.looksGold, Modifier.weight(1f))
                            ScaleMiniChip("Muscle", if (latest.musclePercent > 0f) "${"%.1f".format(latest.musclePercent)}%" else "—", ext.healthMint, Modifier.weight(1f))
                            ScaleMiniChip("Water", if (latest.waterPercent > 0f) "${"%.1f".format(latest.waterPercent)}%" else "—", ext.mindSky, Modifier.weight(1f))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { showAddDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("log_weigh_in_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.mindSky,
                                contentColor = Color(0xFF061B29)
                            )
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Log Weigh-In")
                        }
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    blePermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.BLUETOOTH_SCAN,
                                            Manifest.permission.BLUETOOTH_CONNECT
                                        )
                                    )
                                } else {
                                    bleStatus = probePairedSmartScales(context)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("scan_ble_scale_button")
                        ) {
                            Icon(Icons.Rounded.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("BLE Scale")
                        }
                    }

                    if (bleStatus != null) {
                        Text(
                            bleStatus.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ext.looksGold
                        )
                    }
                }
            }
        }

        // Interactive Trend Sparkline Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.glassStroke)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Trend Chart", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("WEIGHT" to "Weight", "FAT" to "Fat %", "MUSCLE" to "Muscle %").forEach { (key, label) ->
                                FilterChip(
                                    selected = chartMetric == key,
                                    onClick = { chartMetric = key },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    val points = remember(state.bodyMeasurements, chartMetric) {
                        state.bodyMeasurements
                            .sortedBy { it.timestampMs }
                            .takeLast(14)
                            .mapNotNull { m ->
                                val v = when (chartMetric) {
                                    "FAT" -> m.bodyFatPercent
                                    "MUSCLE" -> m.musclePercent
                                    else -> m.weightKg
                                }
                                if (v > 0f) v else null
                            }
                    }

                    if (points.size < 2) {
                        Text(
                            "Log at least 2 weigh-ins to draw your smooth trend curve.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    } else {
                        val lineColor = when (chartMetric) {
                            "FAT" -> ext.looksGold
                            "MUSCLE" -> ext.healthMint
                            else -> ext.mindSky
                        }
                        ScaleTrendCanvas(
                            values = points,
                            lineColor = lineColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp)
                        )
                    }
                }
            }
        }

        // Measurement History
        item {
            Text(
                "Measurement History (${state.bodyMeasurements.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.bodyMeasurements.isEmpty()) {
            item {
                EmptyWellnessHintCard(
                    title = "No scale measurements yet",
                    subtitle = "Log your weight and optional body composition metrics—Aria and Perfice will automatically track trends and correlations."
                )
            }
        } else {
            items(state.bodyMeasurements.take(20), key = { "scale_${it.id}" }) { m ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, ext.glassStroke)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.MonitorWeight, contentDescription = null, tint = ext.mindSky)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${"%.1f".format(m.weightKg)} kg · BMI ${"%.1f".format(m.bmi)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            val extras = buildList {
                                if (m.bodyFatPercent > 0f) add("Fat ${"%.1f".format(m.bodyFatPercent)}%")
                                if (m.musclePercent > 0f) add("Muscle ${"%.1f".format(m.musclePercent)}%")
                                if (m.waistCm > 0f) add("Waist ${"%.0f".format(m.waistCm)}cm")
                                add(m.dateKey)
                            }.joinToString(" · ")
                            Text(
                                extras,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteMeasurement(m) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete measurement")
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ScaleMiniChip(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = color.copy(alpha = 0.12f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ScaleTrendCanvas(
    values: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    Canvas(modifier = modifier) {
        val minVal = (values.minOrNull() ?: 0f) - 0.5f
        val maxVal = (values.maxOrNull() ?: 1f) + 0.5f
        val range = (maxVal - minVal).coerceAtLeast(0.5f)
        val padH = 12.dp.toPx()
        val padV = 12.dp.toPx()
        val w = size.width - padH * 2
        val h = size.height - padV * 2

        // Subtle horizontal guide lines
        for (i in 0..2) {
            val y = padV + h * (i / 2f)
            drawLine(gridColor, Offset(padH, y), Offset(size.width - padH, y), strokeWidth = 1.dp.toPx())
        }

        val stepX = if (values.size > 1) w / (values.size - 1) else 0f
        val path = Path()
        val pts = values.mapIndexed { idx, v ->
            val x = padH + idx * stepX
            val y = padV + h - ((v - minVal) / range) * h
            Offset(x, y)
        }
        pts.forEachIndexed { idx, pt ->
            if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
        }
        drawPath(path, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
        pts.forEach { pt ->
            drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = pt)
        }
    }
}

@SuppressLint("MissingPermission")
private fun probePairedSmartScales(context: Context): String = runCatching {
    val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = bm?.adapter
    if (adapter == null) return "Bluetooth hardware is unavailable on this device."
    if (!adapter.isEnabled) return "Turn on Bluetooth to detect Xiaomi, Renpho, Wyze, or Mi Body smart scales."
    val scaleKeywords = listOf("scale", "mibfs", "mi body", "renpho", "wyze", "eufy", "yunmai", "beurer", "fitindex")
    val matched = adapter.bondedDevices.orEmpty().filter { dev ->
        val n = dev.name.orEmpty().lowercase()
        scaleKeywords.any { n.contains(it) }
    }
    if (matched.isNotEmpty()) {
        "Detected paired smart scale(s): ${matched.joinToString { it.name ?: "Smart Scale" }}. Step on to sync or log manually."
    } else {
        "Bluetooth ready — no paired smart scale found yet. Pair your scale in Android Bluetooth Settings or log manually."
    }
}.getOrElse { "Bluetooth scan unavailable (${it.message}). You can log measurements manually anytime." }

@Composable
private fun AddMeasurementDialog(
    initialWeight: String,
    onDismiss: () -> Unit,
    onSave: (Float, Float, Float, Float, Float, String) -> Unit
) {
    var weight by remember { mutableStateOf(initialWeight) }
    var bodyFat by remember { mutableStateOf("") }
    var muscle by remember { mutableStateOf("") }
    var water by remember { mutableStateOf("") }
    var waist by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Body Scale Measurement") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = weight,
                    onValueChange = { weight = it },
                    label = { Text("Weight (kg) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = bodyFat,
                        onValueChange = { bodyFat = it },
                        label = { Text("Body Fat %") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = muscle,
                        onValueChange = { muscle = it },
                        label = { Text("Muscle %") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = water,
                        onValueChange = { water = it },
                        label = { Text("Water %") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = waist,
                        onValueChange = { waist = it },
                        label = { Text("Waist cm") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val w = weight.toFloatOrNull() ?: return@Button
                    onSave(
                        w,
                        bodyFat.toFloatOrNull() ?: 0f,
                        muscle.toFloatOrNull() ?: 0f,
                        water.toFloatOrNull() ?: 0f,
                        waist.toFloatOrNull() ?: 0f,
                        notes
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
