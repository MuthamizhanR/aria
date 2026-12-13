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

@Composable
fun SettingsDialog(
    settings: UserProfileSettings,
    onDismiss: () -> Unit,
    onSave: ((UserProfileSettings) -> UserProfileSettings) -> Unit,
    onTestChatApi: () -> Unit,
    onSyncDriveApi: () -> Unit,
    onRestoreDriveApi: () -> Unit,
    onGoogleAccountSelected: (String, String) -> Unit
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current

    var userName by remember(settings) { mutableStateOf(settings.userName) }
    var chatBaseUrl by remember(settings) { mutableStateOf(settings.nimBaseUrl) }
    var chatModel by remember(settings) { mutableStateOf(settings.companionModel) }
    var visionModel by remember(settings) { mutableStateOf(settings.visionModel) }
    var chatApiKeys by remember(settings) { mutableStateOf(settings.nimApiKeysRaw) }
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

    fun applySave() {
        onSave {
            it.copy(
                userName = userName.ifBlank { "Friend" },
                darkTheme = darkTheme,
                nimBaseUrl = UserProfileSettings.sanitizeNimBaseUrl(chatBaseUrl),
                companionModel = chatModel.trim().ifBlank { "nvidia/nemotron-3-ultra-550b-a55b" },
                visionModel = visionModel.trim().ifBlank { "meta/llama-3.2-90b-vision-instruct" },
                nimApiKeysRaw = chatApiKeys.trim(),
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
                fractureSite = fractureSite.ifBlank { "Operated Fracture Limb" }
            )
        }
    }

    val lastSyncLabel = remember(settings.lastDriveSyncMs) {
        if (settings.lastDriveSyncMs <= 0L) "Not synced yet"
        else "Last synced ${SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(settings.lastDriveSyncMs))}"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Solstice · Chat API, Drive & Goals") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Dedicated Chat-Only AI API (OpenAI or NVIDIA NIM compatible)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ext.companionRose, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Dedicated Chat API (Aria Only)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Powers Aria's chat & whole-life context. All trackers stay 100% local.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = chatBaseUrl.contains("openai.com", ignoreCase = true),
                                onClick = {
                                    chatBaseUrl = UserProfileSettings.OPENAI_BASE_URL
                                    if (chatModel.contains("nvidia/")) chatModel = "gpt-4o-mini"
                                    if (visionModel.contains("meta/") || visionModel.contains("nvidia/")) visionModel = "gpt-4o-mini"
                                },
                                label = { Text("OpenAI") }
                            )
                            FilterChip(
                                selected = chatBaseUrl.contains("nvidia.com", ignoreCase = true),
                                onClick = {
                                    chatBaseUrl = UserProfileSettings.DEFAULT_NIM_BASE_URL
                                    if (chatModel.startsWith("gpt-")) chatModel = "nvidia/nemotron-3-ultra-550b-a55b"
                                    if (visionModel.startsWith("gpt-")) visionModel = "meta/llama-3.2-90b-vision-instruct"
                                },
                                label = { Text("NVIDIA NIM") }
                            )
                        }

                        OutlinedTextField(
                            value = chatBaseUrl,
                            onValueChange = { chatBaseUrl = it },
                            label = { Text("OpenAI-Compatible Base URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = chatModel,
                            onValueChange = { chatModel = it },
                            label = { Text("Main Chat Model (e.g. Nemotron 3 Ultra)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = visionModel,
                            onValueChange = { visionModel = it },
                            label = { Text("Photo Vision Model (auto-fallback enabled)") },
                            supportingText = { Text("Describes uploaded photos in text for Aria + saves to memory") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val keyCount = remember(chatApiKeys) {
                            chatApiKeys.split("\n", ",", ";", " ").map { it.trim() }.filter { it.isNotBlank() }.distinct().size
                        }
                        OutlinedTextField(
                            value = chatApiKeys,
                            onValueChange = { chatApiKeys = it },
                            label = { Text("API Keys (paste 1 per line · $keyCount loaded)") },
                            supportingText = { Text("Paste 3–4+ keys for automatic round-robin & failover. Keystore encrypted.") },
                            leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dedicated_chat_api_key_input")
                        )
                        SettingsToggleRow("Round-Robin Across All API Keys", roundRobinEnabled) { roundRobinEnabled = it }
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

                // 2. Google Drive Primary Encrypted Storage + Daily Auto-Backup
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AccountCircle, contentDescription = null, tint = ext.healthMint, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (settings.isGoogleSignedIn) settings.googleAccountEmail else "Google Drive Encrypted Storage",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (settings.isGoogleSignedIn) lastSyncLabel else "Sign in to back up all 17 trackers to Drive",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = {
                                if (settings.isGoogleSignedIn) {
                                    onGoogleAccountSelected("", "")
                                } else {
                                    val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                                        .requestEmail()
                                        .requestScopes(Scope("https://www.googleapis.com/auth/drive.appdata"))
                                        .build()
                                    val client = GoogleSignIn.getClient(context, gso)
                                    googleSignInLauncher.launch(client.signInIntent)
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (settings.isGoogleSignedIn) "Switch / Sign Out Google" else "Sign in with Google Drive")
                        }

                        SettingsToggleRow("Daily Automatic Drive Backup", driveAutoBackup) { driveAutoBackup = it }

                        OutlinedTextField(
                            value = vaultPassphrase,
                            onValueChange = { vaultPassphrase = it },
                            label = { Text("AES-256-GCM Vault Passphrase (min 6 chars)") },
                            leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (settings.isGoogleSignedIn) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        applySave()
                                        onSyncDriveApi()
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sync Now")
                                }
                                OutlinedButton(
                                    onClick = {
                                        applySave()
                                        onRestoreDriveApi()
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Restore")
                                }
                            }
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
