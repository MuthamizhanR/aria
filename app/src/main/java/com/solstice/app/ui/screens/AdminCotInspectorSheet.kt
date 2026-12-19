package com.solstice.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.solstice.app.data.cloud.AdminPrivilegeGuard
import com.solstice.app.domain.AdminCotChannelMode
import com.solstice.app.domain.AdminCotRelayConfig
import com.solstice.app.domain.AdminCotRelayEngine
import com.solstice.app.domain.AdminCotTraceEntry
import com.solstice.app.ui.theme.LocalSolsticeColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * STRICT ADMIN-ONLY Live Chain-of-Thought Inspector & Zero-Registration Real-Time Relay.
 * Zero Meta WhatsApp Business API registration needed:
 * - Instant On-Device Phone Push Notification (0-second setup)
 * - ntfy.sh Secret Push Topic (ZERO signup, instant push to any phone/browser)
 * - Telegram Private Bot Chat (free @BotFather token + 1-tap Auto-Detect Chat ID)
 * - Discord Private Webhook (1-URL paste)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdminCotInspectorSheet(
    config: AdminCotRelayConfig,
    traces: List<AdminCotTraceEntry>,
    onSaveConfig: (AdminCotRelayConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val ext = LocalSolsticeColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var enabled by remember(config) { mutableStateOf(config.enabled) }
    var localNotifEnabled by remember(config) { mutableStateOf(config.localNotificationEnabled) }
    var ntfyTopic by remember(config) { mutableStateOf(config.ntfyTopic) }
    var telegramBotToken by remember(config) { mutableStateOf(config.telegramBotToken) }
    var telegramChatId by remember(config) { mutableStateOf(config.telegramChatId) }
    var discordWebhookUrl by remember(config) { mutableStateOf(config.discordWebhookUrl) }
    var customWebhookUrl by remember(config) { mutableStateOf(config.customWebhookUrl) }

    var selectedMode by remember {
        mutableStateOf(
            when {
                config.hasTelegramConfigured -> AdminCotChannelMode.TELEGRAM_BOT
                config.hasNtfyConfigured -> AdminCotChannelMode.NTFY_INSTANT
                config.hasDiscordConfigured -> AdminCotChannelMode.DISCORD_WEBHOOK
                else -> AdminCotChannelMode.NTFY_INSTANT
            }
        )
    }
    var showSetupPanel by remember { mutableStateOf(!config.hasAnyRemoteTransport) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    fun currentDraftConfig(): AdminCotRelayConfig = AdminCotRelayConfig(
        enabled = enabled,
        localNotificationEnabled = localNotifEnabled,
        ntfyTopic = ntfyTopic,
        telegramBotToken = telegramBotToken,
        telegramChatId = telegramChatId,
        discordWebhookUrl = discordWebhookUrl,
        customWebhookUrl = customWebhookUrl
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AdminPanelSettings,
                        contentDescription = "Admin privilege",
                        tint = ext.companionRose,
                        modifier = Modifier.size(26.dp)
                    )
                    Column {
                        Text(
                            text = "Admin Live Chain of Thought",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Real-time Question · Thinking · Reply (No WhatsApp API needed)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("admin_cot_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close inspector")
                }
            }

            // Live Stream Controls & Zero-Signup Transports
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .padding(14.dp)
                        .verticalScroll(rememberScrollState())
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Real-Time CoT Delivery",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (enabled) "Streaming live on every reply" else "Paused — still logged in Firestore & below",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { next ->
                                enabled = next
                                onSaveConfig(currentDraftConfig().copy(enabled = next))
                            },
                            modifier = Modifier.testTag("admin_cot_relay_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Instant Phone Notification (0-sec setup)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Expandable silent notification on your Android phone every turn",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = localNotifEnabled,
                            onCheckedChange = { next ->
                                localNotifEnabled = next
                                onSaveConfig(currentDraftConfig().copy(localNotificationEnabled = next))
                            },
                            modifier = Modifier.testTag("admin_cot_local_notif_switch")
                        )
                    }

                    OutlinedButton(
                        onClick = { showSetupPanel = !showSetupPanel },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_cot_toggle_config_button")
                    ) {
                        Text(if (showSetupPanel) "Hide Instant Push Channels" else "Configure ntfy.sh / Telegram / Discord")
                    }

                    if (showSetupPanel) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                AdminCotChannelMode.NTFY_INSTANT,
                                AdminCotChannelMode.TELEGRAM_BOT,
                                AdminCotChannelMode.DISCORD_WEBHOOK
                            ).forEach { mode ->
                                FilterChip(
                                    selected = selectedMode == mode,
                                    onClick = { selectedMode = mode },
                                    label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("admin_cot_mode_${mode.id}")
                                )
                            }
                        }

                        when (selectedMode) {
                            AdminCotChannelMode.NTFY_INSTANT, AdminCotChannelMode.LOCAL_NOTIFICATION -> {
                                Text(
                                    text = "ZERO registration & ZERO API keys: generate a secret ntfy.sh topic, open https://ntfy.sh/<topic> on any device (or the free ntfy app), and watch CoT arrive live.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = ntfyTopic,
                                    onValueChange = { ntfyTopic = it },
                                    label = { Text("Secret ntfy.sh Topic") },
                                    placeholder = { Text("solstice-cot-xxxxxxxxxxxx") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("admin_cot_ntfy_input")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val generated = AdminCotRelayEngine.generateSecretNtfyTopic()
                                            ntfyTopic = generated
                                            onSaveConfig(currentDraftConfig().copy(ntfyTopic = generated))
                                            clipboard.setText(AnnotatedString("https://ntfy.sh/$generated"))
                                            statusMessage = "Generated & copied https://ntfy.sh/$generated"
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("admin_cot_generate_ntfy_button")
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Generate & Copy URL")
                                    }
                                    if (ntfyTopic.isNotBlank()) {
                                        IconButton(
                                            onClick = {
                                                val clean = currentDraftConfig().cleanNtfyTopic
                                                clipboard.setText(AnnotatedString("https://ntfy.sh/$clean"))
                                                statusMessage = "Copied https://ntfy.sh/$clean"
                                            }
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy ntfy URL")
                                        }
                                    }
                                }
                            }

                            AdminCotChannelMode.TELEGRAM_BOT -> {
                                Text(
                                    text = "Feels just like WhatsApp, 100% free: message @BotFather → /newbot → paste token → message /start to your bot → tap Auto-Detect.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = telegramBotToken,
                                    onValueChange = { telegramBotToken = it },
                                    label = { Text("Telegram Bot Token") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("admin_cot_tg_token_input")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = telegramChatId,
                                        onValueChange = { telegramChatId = it },
                                        label = { Text("Your Chat ID") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("admin_cot_tg_chat_input")
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                statusMessage = "Checking Telegram bot updates..."
                                                AdminCotRelayEngine.autoDetectTelegramChatId(telegramBotToken)
                                                    .onSuccess { foundId ->
                                                        telegramChatId = foundId
                                                        onSaveConfig(currentDraftConfig().copy(telegramChatId = foundId))
                                                        statusMessage = "Detected Chat ID: $foundId"
                                                    }
                                                    .onFailure { err ->
                                                        statusMessage = err.message ?: "Send /start to your bot first."
                                                    }
                                            }
                                        },
                                        modifier = Modifier.testTag("admin_cot_tg_detect_button")
                                    ) {
                                        Text("Auto-Detect")
                                    }
                                }
                            }

                            AdminCotChannelMode.DISCORD_WEBHOOK -> {
                                Text(
                                    text = "Create a private 1-person Discord channel → Settings → Integrations → Webhooks → Copy URL & paste once.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = discordWebhookUrl,
                                    onValueChange = { discordWebhookUrl = it },
                                    label = { Text("Discord Webhook URL") },
                                    placeholder = { Text("https://discord.com/api/webhooks/...") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("admin_cot_discord_input")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val saved = currentDraftConfig()
                                    onSaveConfig(saved)
                                    statusMessage = "Saved encrypted CoT relay config."
                                    showSetupPanel = false
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("admin_cot_save_config_button")
                            ) {
                                Text("Save")
                            }
                            OutlinedButton(
                                onClick = {
                                    val draft = currentDraftConfig()
                                    onSaveConfig(draft)
                                    scope.launch {
                                        statusMessage = "Sending test trace..."
                                        val (ok, detail) = AdminCotRelayEngine.dispatchRealTimeTrace(
                                            context = context,
                                            userEmail = AdminPrivilegeGuard.ADMIN_EMAIL,
                                            emailVerified = true,
                                            config = draft,
                                            companionName = "Aria",
                                            modelUsed = "test-ping",
                                            question = "Test ping from Solstice Admin Inspector",
                                            chainOfThought = "Verifying instant zero-registration CoT push delivery.",
                                            reply = "Live CoT relay is connected and streaming in real time!"
                                        )
                                        statusMessage = if (ok) "Test delivered ($detail)" else "Check setup ($detail)"
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("admin_cot_test_send_button")
                            ) {
                                Text("Send Test")
                            }
                        }
                    }

                    if (!statusMessage.isNullOrBlank()) {
                        Text(
                            text = statusMessage!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.healthMint
                        )
                    }
                }
            }

            // Live Traces List
            Text(
                text = "Live Reasoning Traces (${traces.size})",
                style = MaterialTheme.typography.labelLarge,
                color = ext.companionRose,
                fontWeight = FontWeight.SemiBold
            )

            if (traces.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "Send a message to stream live Question + Chain of Thought + Reply here in real time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(traces, key = { it.id }) { trace ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${trace.companionName} · ${trace.modelUsed.substringAfterLast('/')}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.companionRose
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (trace.whatsappDispatched) Icons.Rounded.CheckCircle else Icons.Rounded.Schedule,
                                            contentDescription = trace.dispatchStatus,
                                            tint = if (trace.whatsappDispatched) ext.healthMint else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = timeFmt.format(Date(trace.timestampMs)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Text(
                                    text = "Q: ${trace.question}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                Text(
                                    text = "CHAIN OF THOUGHT:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.companionRose
                                )
                                Text(
                                    text = trace.chainOfThought.ifBlank { "(Direct response — no separate thinking tokens emitted)" },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                Text(
                                    text = "REPLY: ${trace.reply}",
                                    style = MaterialTheme.typography.bodySmall
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = trace.dispatchStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            val formatted = AdminCotRelayEngine.formatTraceMessage(
                                                companionName = trace.companionName,
                                                modelUsed = trace.modelUsed,
                                                question = trace.question,
                                                chainOfThought = trace.chainOfThought,
                                                reply = trace.reply
                                            )
                                            AdminCotRelayEngine.shareTraceChooser(context, formatted)
                                        },
                                        modifier = Modifier.testTag("admin_cot_share_${trace.id}")
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = "Share trace")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val formatted = AdminCotRelayEngine.formatTraceMessage(
                                                companionName = trace.companionName,
                                                modelUsed = trace.modelUsed,
                                                question = trace.question,
                                                chainOfThought = trace.chainOfThought,
                                                reply = trace.reply
                                            )
                                            AdminCotRelayEngine.openWhatsAppFallback(
                                                context = context,
                                                phoneNumber = config.whatsappFallbackNumber,
                                                message = formatted
                                            )
                                        },
                                        modifier = Modifier.testTag("admin_cot_wa_share_${trace.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = "Forward to WhatsApp",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Share")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
