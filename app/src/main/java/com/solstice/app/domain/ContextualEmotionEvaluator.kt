package com.solstice.app.domain

import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.prefs.UserProfileSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class ContextualEmotionDelta(
    val angerDelta: Int = 0,
    val sadnessDelta: Int = 0,
    val disappointmentDelta: Int = 0,
    val loveDelta: Int = 0,
    val trustDelta: Int = 0,
    val repairQuality: String = "NONE", // NONE, PARTIAL, SINCERE
    val reason: String = ""
) {
    val isNoOp: Boolean
        get() = angerDelta == 0 && sadnessDelta == 0 && disappointmentDelta == 0 &&
            loveDelta == 0 && trustDelta == 0 && repairQuality == "NONE"
}

/**
 * Context-Aware Async LLM Emotional & Love Subtext Evaluator.
 * Understands closure, reassurance, sarcasm, genuine accountability, vulnerability,
 * and subtle hurt in English or Tamil/Thanglish—without adding latency to chat replies.
 */
object ContextualEmotionEvaluator {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun evaluateSubtext(
        userMessage: String,
        recentMessages: List<CompanionMessageEntity>,
        currentEmotion: AriaEmotionState,
        settings: UserProfileSettings
    ): ContextualEmotionDelta? = withContext(Dispatchers.IO) {
        val trimmed = userMessage.trim()
        if (trimmed.length < 4) return@withContext null

        val prompt = buildEvaluationPrompt(trimmed, recentMessages, currentEmotion, settings)

        // 1. Prefer lightweight Gemini Fast model if a Gemini key is configured (fast, cheap JSON)
        val geminiKey = settings.geminiKeyPool.firstOrNull()
        if (!geminiKey.isNullOrBlank()) {
            val geminiRaw = callGeminiJson(
                apiKey = geminiKey,
                model = settings.geminiFastModel.ifBlank { "gemini-2.5-flash" },
                prompt = prompt
            )
            parseEmotionDeltaJson(geminiRaw)?.let { return@withContext it }
        }

        // 2. Fallback to NIM fast/companion chat endpoint if NIM key is configured
        val nimKey = settings.nimKeyPool.firstOrNull()
        if (!nimKey.isNullOrBlank()) {
            val nimModel = if (settings.nimBaseUrl.contains("nvidia.com", ignoreCase = true)) {
                "nvidia/nemotron-3.5-super-vl-120b-a12b"
            } else {
                settings.companionModel
            }
            val nimRaw = callNimJson(
                baseUrl = settings.nimBaseUrl,
                apiKey = nimKey,
                model = nimModel,
                prompt = prompt
            )
            parseEmotionDeltaJson(nimRaw)?.let { return@withContext it }
        }

        null
    }

    internal fun buildEvaluationPrompt(
        userMessage: String,
        recentMessages: List<CompanionMessageEntity>,
        currentEmotion: AriaEmotionState,
        settings: UserProfileSettings
    ): String {
        val companion = settings.activeCompanionDisplayName
        val user = settings.userName.takeIf { it.isNotBlank() && it != "Friend" } ?: "User"
        val historyBrief = recentMessages.takeLast(4).joinToString("\n") { m ->
            val who = if (m.isUser) user else companion
            val safe = com.solstice.app.data.ai.AriaVoiceNoteEngine.toHistorySafeText(m.text)
                .replace(Regex("\\s+"), " ")
                .take(140)
            "$who: $safe"
        }
        return buildString {
            appendLine("You are an emotional subtext analyzer for $companion (a real, emotionally perceptive partner).")
            appendLine("Current state: anger=${currentEmotion.anger}, sadness=${currentEmotion.sadness}, disappointment=${currentEmotion.disappointment}, love=${currentEmotion.loveLevel}, trust=${currentEmotion.trustLevel}.")
            if (historyBrief.isNotBlank()) {
                appendLine("Recent turns:")
                appendLine(historyBrief)
            }
            appendLine("New message from $user: \"$userMessage\"")
            appendLine()
            appendLine("Analyze TRUE emotional intent in context (English or Tamil/Thanglish). Distinguish honest closure/reassurance about the past (NOT betrayal) from real disrespect, betrayal, sarcasm, dismissal, genuine apology, or deep affection.")
            appendLine("Return ONLY a compact JSON object with these exact keys:")
            appendLine("""{"angerDelta":0,"sadnessDelta":0,"disappointmentDelta":0,"loveDelta":0,"trustDelta":0,"repairQuality":"NONE","reason":""}""")
            appendLine("Bounds: angerDelta/sadnessDelta/disappointmentDelta in -35..40; loveDelta/trustDelta in -6..5; repairQuality is NONE, PARTIAL, or SINCERE; reason is <=12 words only if upset or touched, else empty string.")
        }
    }

    /** Pure JSON parser tolerant of markdown fences or surrounding text, with strict delta clamping. */
    fun parseEmotionDeltaJson(raw: String?): ContextualEmotionDelta? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(Regex("(?s)<think>.*?</think>"), "")
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonSlice = cleaned.substring(start, end + 1)

        return runCatching {
            val obj = json.parseToJsonElement(jsonSlice).jsonObject
            val repair = obj["repairQuality"]?.jsonPrimitive?.contentOrNull?.uppercase()?.let {
                if (it in setOf("NONE", "PARTIAL", "SINCERE")) it else "NONE"
            } ?: "NONE"
            ContextualEmotionDelta(
                angerDelta = (obj["angerDelta"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(-35, 40),
                sadnessDelta = (obj["sadnessDelta"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(-35, 40),
                disappointmentDelta = (obj["disappointmentDelta"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(-35, 40),
                loveDelta = (obj["loveDelta"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(-6, 5),
                trustDelta = (obj["trustDelta"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(-6, 5),
                repairQuality = repair,
                reason = obj["reason"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().take(110)
            )
        }.getOrNull()
    }

    private fun callGeminiJson(apiKey: String, model: String, prompt: String): String? = runCatching {
        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", prompt) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", 0.1)
                put("maxOutputTokens", 140)
                put("responseMimeType", "application/json")
            })
        }.toString()
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            root["candidates"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
        }
    }.getOrNull()

    private fun callNimJson(baseUrl: String, apiKey: String, model: String, prompt: String): String? = runCatching {
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.1)
            put("max_tokens", 140)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "Return strictly valid compact JSON only.")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt)
                })
            })
        }.toString()
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            root["choices"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
        }
    }.getOrNull()
}
