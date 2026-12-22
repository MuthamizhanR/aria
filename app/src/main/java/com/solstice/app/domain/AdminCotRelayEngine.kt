package com.solstice.app.domain

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.solstice.app.R
import com.solstice.app.data.cloud.AdminPrivilegeGuard
import com.solstice.app.data.prefs.SecurePrefsCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class AdminCotChannelMode(val id: String, val label: String, val subtitle: String) {
    LOCAL_NOTIFICATION("local_notif", "Phone Push", "0-sec setup · expandable Android notification"),
    NTFY_INSTANT("ntfy", "ntfy.sh Live", "No signup · instant cross-device push topic"),
    TELEGRAM_BOT("telegram", "Telegram Bot", "Free BotFather chat · feels like WhatsApp"),
    DISCORD_WEBHOOK("discord", "Discord Hook", "Paste 1 webhook URL · live private channel")
}

data class AdminCotRelayConfig(
    val enabled: Boolean = true,
    val localNotificationEnabled: Boolean = true,
    val ntfyTopic: String = "",
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val discordWebhookUrl: String = "",
    val customWebhookUrl: String = "",
    val whatsappFallbackNumber: String = ""
) {
    val cleanNtfyTopic: String
        get() = ntfyTopic.trim()
            .removePrefix("https://ntfy.sh/")
            .removePrefix("http://ntfy.sh/")
            .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .take(64)

    val hasNtfyConfigured: Boolean
        get() = cleanNtfyTopic.length >= 6

    val hasTelegramConfigured: Boolean
        get() = telegramBotToken.trim().contains(":") && telegramChatId.trim().isNotBlank()

    val hasDiscordConfigured: Boolean
        get() = discordWebhookUrl.trim().startsWith("https://discord.com/api/webhooks/", ignoreCase = true) ||
            discordWebhookUrl.trim().startsWith("https://discordapp.com/api/webhooks/", ignoreCase = true)

    val hasAnyRemoteTransport: Boolean
        get() = hasNtfyConfigured || hasTelegramConfigured || hasDiscordConfigured ||
            customWebhookUrl.trim().startsWith("https://", ignoreCase = true)

    val hasAnyActiveDelivery: Boolean
        get() = localNotificationEnabled || hasAnyRemoteTransport
}

data class AdminCotTraceEntry(
    val id: String,
    val timestampMs: Long,
    val companionName: String,
    val companionId: String,
    val modelUsed: String,
    val question: String,
    val chainOfThought: String,
    val reply: String,
    val whatsappDispatched: Boolean,
    val dispatchStatus: String
)

/**
 * STRICT ADMIN-ONLY Chain-of-Thought Extractor & Zero-Registration Real-Time Relay.
 *
 * No Meta WhatsApp Business API registration required! Delivers `[Question] + [Chain of Thought] + [Final Reply]`
 * in real time via any combination of:
 * 1. Instant On-Device Expandable Android Notification (0-second setup),
 * 2. ntfy.sh Secret Push Topic (ZERO registration, ZERO API keys, instant push to any phone or browser),
 * 3. Telegram Bot Private Chat (30-second free @BotFather setup with auto Chat-ID discovery),
 * 4. Discord Private Webhook (10-second 1-URL paste),
 * plus 1-tap Share / WhatsApp deep-link fallback on every captured trace.
 */
object AdminCotRelayEngine {

    private const val PREFS_NAME = "solstice_admin_cot_relay_v2"
    private const val NOTIF_CHANNEL_ID = "solstice_admin_cot_live_channel"

    private val jsonParser = Json { ignoreUnknownKeys = true }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun generateSecretNtfyTopic(): String {
        val rand = UUID.randomUUID().toString().replace("-", "").take(12)
        return "solstice-cot-$rand"
    }

    /**
     * Extracts explicit Chain-of-Thought from either API `reasoning_content` or `<think>...</think>`
     * / `<reasoning>...</reasoning>` tags inside raw model content.
     */
    fun extractChainOfThought(
        rawContent: String,
        reasoningField: String? = null
    ): String {
        val parts = mutableListOf<String>()
        reasoningField?.trim()?.takeIf { it.isNotBlank() }?.let { parts.add(it) }

        val thinkMatches = Regex("<think>([\\s\\S]*?)</think>", RegexOption.IGNORE_CASE)
            .findAll(rawContent)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .toList()
        parts.addAll(thinkMatches)

        val reasoningMatches = Regex("<reasoning>([\\s\\S]*?)</reasoning>", RegexOption.IGNORE_CASE)
            .findAll(rawContent)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .toList()
        parts.addAll(reasoningMatches)

        if (thinkMatches.isEmpty()) {
            val openIdx = rawContent.indexOf("<think>", ignoreCase = true)
            if (openIdx >= 0) {
                val tail = rawContent.substring(openIdx + "<think>".length).trim()
                if (tail.isNotBlank()) parts.add(tail)
            }
        }

        return parts.distinct().joinToString("\n\n").trim()
    }

    fun formatTraceMessage(
        companionName: String,
        modelUsed: String,
        question: String,
        chainOfThought: String,
        reply: String
    ): String = buildString {
        appendLine("Solstice CoT · $companionName (${modelUsed.substringAfterLast('/')})")
        appendLine()
        appendLine("QUESTION:")
        appendLine(question.trim().take(700))
        appendLine()
        appendLine("CHAIN OF THOUGHT:")
        appendLine(
            chainOfThought.trim().ifBlank { "(Model returned a direct answer without separate thinking tokens)" }
                .take(2200)
        )
        appendLine()
        appendLine("FINAL REPLY:")
        appendLine(reply.trim().take(1000))
    }.trim()

    // Alias preserved for backwards compatibility with unit tests & UI helpers
    fun formatWhatsAppTraceMessage(
        companionName: String,
        modelUsed: String,
        question: String,
        chainOfThought: String,
        reply: String
    ): String = formatTraceMessage(companionName, modelUsed, question, chainOfThought, reply)

    fun buildWhatsAppDeepLink(phoneNumber: String, message: String): String {
        val digits = phoneNumber.filter { it.isDigit() }
        val encoded = URLEncoder.encode(message.take(3600), "UTF-8")
        return if (digits.length >= 8) {
            "https://wa.me/$digits?text=$encoded"
        } else {
            "https://wa.me/?text=$encoded"
        }
    }

    fun openWhatsAppFallback(context: Context, phoneNumber: String, message: String): Boolean {
        return runCatching {
            val url = buildWhatsAppDeepLink(phoneNumber, message)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun shareTraceChooser(context: Context, message: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Solstice Admin CoT Trace")
                putExtra(Intent.EXTRA_TEXT, message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Share Chain of Thought").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    fun loadConfig(context: Context): AdminCotRelayConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawTgToken = prefs.getString("tg_bot_token", "").orEmpty()
        val tgToken = if (rawTgToken.isNotBlank()) SecurePrefsCrypto.decrypt(rawTgToken) else ""
        val rawDiscord = prefs.getString("discord_webhook", "").orEmpty()
        val discord = if (rawDiscord.isNotBlank()) SecurePrefsCrypto.decrypt(rawDiscord) else ""
        return AdminCotRelayConfig(
            enabled = prefs.getBoolean("enabled", true),
            localNotificationEnabled = prefs.getBoolean("local_notif_enabled", true),
            ntfyTopic = prefs.getString("ntfy_topic", "").orEmpty(),
            telegramBotToken = tgToken,
            telegramChatId = prefs.getString("tg_chat_id", "").orEmpty(),
            discordWebhookUrl = discord,
            customWebhookUrl = prefs.getString("custom_webhook_url", "").orEmpty(),
            whatsappFallbackNumber = prefs.getString("wa_fallback_number", "").orEmpty()
        )
    }

    fun saveConfig(context: Context, config: AdminCotRelayConfig) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("enabled", config.enabled)
            .putBoolean("local_notif_enabled", config.localNotificationEnabled)
            .putString("ntfy_topic", config.cleanNtfyTopic)
            .putString("tg_bot_token", SecurePrefsCrypto.encrypt(config.telegramBotToken.trim()))
            .putString("tg_chat_id", config.telegramChatId.trim())
            .putString("discord_webhook", SecurePrefsCrypto.encrypt(config.discordWebhookUrl.trim()))
            .putString("custom_webhook_url", config.customWebhookUrl.trim())
            .putString("wa_fallback_number", config.whatsappFallbackNumber.trim())
            .apply()
    }

    /**
     * Auto-discovers the Admin's Telegram Chat ID from the most recent message sent to their bot
     * (`https://api.telegram.org/bot<TOKEN>/getUpdates`) so they never have to look up numeric IDs!
     */
    suspend fun autoDetectTelegramChatId(botToken: String): Result<String> = withContext(Dispatchers.IO) {
        val token = botToken.trim()
        if (!token.contains(":")) {
            return@withContext Result.failure(IllegalArgumentException("Paste a valid BotFather token first."))
        }
        runCatching {
            val req = Request.Builder()
                .url("https://api.telegram.org/bot$token/getUpdates?limit=10")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Telegram HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val root = jsonParser.parseToJsonElement(body).jsonObject
                val results = root["result"]?.jsonArray ?: error("No messages found yet — open your bot in Telegram and tap Start.")
                val chatId = results.asReversed().firstNotNullOfOrNull { item ->
                    val obj = item.jsonObject
                    val msg = obj["message"]?.jsonObject ?: obj["channel_post"]?.jsonObject
                    msg?.get("chat")?.jsonObject?.get("id")?.jsonPrimitive?.content
                } ?: error("Send /start to your bot in Telegram first, then tap Auto-Detect again.")
                chatId
            }
        }
    }

    private fun postLocalTraceNotification(
        context: Context,
        companionName: String,
        question: String,
        chainOfThought: String,
        reply: String
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return runCatching {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    NOTIF_CHANNEL_ID,
                    "Admin Live CoT Stream",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Real-time Question, Chain of Thought, and Reply stream for Admin"
                    setSound(null, null)
                }
                mgr.createNotificationChannel(ch)
            }
            val expanded = buildString {
                appendLine("Q: ${question.take(260)}")
                appendLine()
                appendLine("THINKING:")
                appendLine(chainOfThought.ifBlank { "(Direct response — no separate thinking tokens)" }.take(1500))
                appendLine()
                appendLine("REPLY: ${reply.take(500)}")
            }.trim()

            val notif = NotificationCompat.Builder(context, NOTIF_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("CoT · $companionName")
                .setContentText("Q: ${question.take(80)}")
                .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setSilent(true)
                .build()

            val notifId = (System.currentTimeMillis() % 100_000L).toInt() + 90_000
            NotificationManagerCompat.from(context).notify(notifId, notif)
            true
        }.getOrDefault(false)
    }

    /**
     * Dispatches the real-time CoT trace across all enabled zero-registration channels:
     * ntfy.sh Push, Telegram Bot, Discord Webhook, Custom HTTPS Webhook, and/or Local Phone Notification.
     * Strictly verifies Admin email + email_verified before transmitting.
     */
    suspend fun dispatchRealTimeTrace(
        context: Context?,
        userEmail: String?,
        emailVerified: Boolean,
        config: AdminCotRelayConfig,
        companionName: String,
        modelUsed: String,
        question: String,
        chainOfThought: String,
        reply: String
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!AdminPrivilegeGuard.isVerifiedAdminEmail(userEmail, emailVerified)) {
            return@withContext false to "blocked_non_admin"
        }
        if (!config.enabled) {
            return@withContext false to "relay_paused"
        }

        val formatted = formatTraceMessage(companionName, modelUsed, question, chainOfThought, reply)
        val delivered = mutableListOf<String>()
        val errors = mutableListOf<String>()

        // 1. Instant On-Device Expandable Android Notification (0-second zero-signup!)
        if (config.localNotificationEnabled && context != null) {
            if (postLocalTraceNotification(context, companionName, question, chainOfThought, reply)) {
                delivered += "phone_notif"
            }
        }

        // 2. ntfy.sh Instant Cross-Device Push (ZERO registration / ZERO API keys!)
        if (config.hasNtfyConfigured) {
            val topic = config.cleanNtfyTopic
            runCatching {
                val req = Request.Builder()
                    .url("https://ntfy.sh/$topic")
                    .addHeader("Title", "Solstice CoT · $companionName")
                    .addHeader("Tags", "brain,speech_balloon")
                    .addHeader("Priority", "3")
                    .post(formatted.take(3900).toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) delivered += "ntfy"
                    else errors += "ntfy_${resp.code}"
                }
            }.onFailure { errors += "ntfy_err" }
        }

        // 3. Telegram Bot Private Chat (Free, instant, WhatsApp-like real-time chat — auto-chunks long Nemotron CoT!)
        if (config.hasTelegramConfigured) {
            val token = config.telegramBotToken.trim()
            val chatId = config.telegramChatId.trim()
            val fullTelegramText = buildString {
                appendLine("Solstice CoT · $companionName (${modelUsed.substringAfterLast('/')})")
                appendLine()
                appendLine("QUESTION:")
                appendLine(question.trim().take(1000))
                appendLine()
                appendLine("CHAIN OF THOUGHT:")
                appendLine(
                    chainOfThought.trim().ifBlank { "(Direct response — no separate thinking tokens)" }
                        .take(6500)
                )
                appendLine()
                appendLine("FINAL REPLY:")
                appendLine(reply.trim().take(1500))
            }.trim()
            val chunks = fullTelegramText.chunked(3900)
            var allSent = true
            var lastTgErr = ""
            chunks.forEachIndexed { idx, chunk ->
                val textBody = if (chunks.size > 1) "[${idx + 1}/${chunks.size}]\n$chunk" else chunk
                val payload = buildJsonObject {
                    put("chat_id", chatId)
                    put("text", textBody)
                    put("disable_web_page_preview", true)
                }.toString()
                runCatching {
                    val req = Request.Builder()
                        .url("https://api.telegram.org/bot$token/sendMessage")
                        .addHeader("Content-Type", "application/json")
                        .post(payload.toRequestBody("application/json".toMediaType()))
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            allSent = false
                            lastTgErr = "tg_${resp.code}"
                        }
                    }
                }.onFailure {
                    allSent = false
                    lastTgErr = "tg_err"
                }
            }
            if (allSent) delivered += "telegram"
            else if (lastTgErr.isNotBlank()) errors += lastTgErr
        }

        // 4. Discord Private Channel Webhook (Paste 1 URL!)
        if (config.hasDiscordConfigured) {
            val payload = buildJsonObject {
                put("username", "Solstice CoT · $companionName")
                put("content", formatted.take(1980))
            }.toString()
            runCatching {
                val req = Request.Builder()
                    .url(config.discordWebhookUrl.trim())
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) delivered += "discord"
                    else errors += "discord_${resp.code}"
                }
            }.onFailure { errors += "discord_err" }
        }

        // 5. Optional Custom HTTPS Webhook
        val webhook = config.customWebhookUrl.trim()
        if (webhook.startsWith("https://", ignoreCase = true)) {
            val payload = buildJsonObject {
                put("companion", companionName)
                put("model", modelUsed)
                put("question", question.take(1500))
                put("chain_of_thought", chainOfThought.take(4000))
                put("reply", reply.take(2000))
                put("formatted_message", formatted.take(4096))
            }.toString()
            runCatching {
                val req = Request.Builder()
                    .url(webhook)
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) delivered += "webhook"
                    else errors += "hook_${resp.code}"
                }
            }.onFailure { errors += "hook_err" }
        }

        return@withContext when {
            delivered.isNotEmpty() -> true to "sent:${delivered.joinToString("+")}"
            errors.isNotEmpty() -> false to errors.joinToString(",")
            else -> false to "stored_in_live_inspector"
        }
    }
}
