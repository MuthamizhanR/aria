package com.solstice.app.data.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.prefs.UserProfileSettings
import com.solstice.app.domain.AriaMoodState
import com.solstice.app.domain.CompanionPersonaMode
import com.solstice.app.domain.RelationshipRhythmReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class VisionScanAnalysis(
    val skinClarity: Int,
    val periorbitalVitality: Int,
    val facialSymmetryPosture: Int,
    val groomingPresentation: Int,
    val colorVitality: Int,
    val expressionComposure: Int,
    val compositeScore: Int,
    val consistencyFlags: List<String>,
    val insight: String,
    val modelUsed: String
)

data class PhotoChatResult(
    val ariaReply: String,
    val visualDescription: String,
    val visionModelUsed: String,
    val chatModelUsed: String
)

/**
 * Dedicated Multi-Key Chat & Two-Stage Vision API Client (OpenAI-compatible & NVIDIA NIM).
 * - Supports 3–4+ API keys with automatic round-robin load-balancing and failover.
 * - For photo uploads, Stage 1 automatically routes the image to a working vision model
 *   (with fallback chain) to extract rich visual details in text; Stage 2 feeds that text
 *   description + history + multi-year memory into Aria's main chat model (e.g., Nemotron 3 Ultra)
 *   so she responds in her own voice and stores the exact visual details to permanent memory.
 */
class NvidiaNimClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val keyCursor = AtomicInteger(0)

    private val chatClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun orderedKeys(settings: UserProfileSettings): List<String> {
        val pool = settings.nimKeyPool
        if (pool.isEmpty()) return emptyList()
        if (!settings.roundRobinEnabled || pool.size == 1) return pool
        val start = Math.floorMod(keyCursor.getAndIncrement(), pool.size)
        return (0 until pool.size).map { offset -> pool[(start + offset) % pool.size] }
    }

    internal fun buildVisionFallbackModels(settings: UserProfileSettings): List<String> {
        val isOpenAi = settings.nimBaseUrl.contains("openai.com", ignoreCase = true)
        val defaults = if (isOpenAi) {
            listOf("gpt-4o-mini", "gpt-4o")
        } else {
            listOf(
                "meta/llama-3.2-90b-vision-instruct",
                "meta/llama-3.2-11b-vision-instruct",
                "nvidia/nemotron-nano-12b-v2-vl",
                "microsoft/phi-3.5-vision-instruct",
                "mistralai/mistral-small-3.1-24b-instruct-2503"
            )
        }
        return (listOf(settings.visionModel.trim()) + defaults)
            .filter { it.isNotBlank() }
            .distinct()
    }

    suspend fun testConnection(settings: UserProfileSettings): Result<String> = withContext(Dispatchers.IO) {
        val keys = settings.nimKeyPool
        if (keys.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Add at least one OpenAI-compatible or NVIDIA NIM API key first.")
            )
        }
        var okCount = 0
        var lastErr = ""
        for (k in keys) {
            runCatching {
                val req = Request.Builder()
                    .url("${settings.nimBaseUrl}/models")
                    .addHeader("Authorization", "Bearer $k")
                    .get()
                    .build()
                chatClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) okCount++
                    else lastErr = "HTTP ${resp.code}"
                }
            }.onFailure { lastErr = it.message ?: "Network error" }
        }
        if (okCount > 0) {
            Result.success("Connected ($okCount/${keys.size} keys OK · Chat: ${settings.companionModel} · Vision: ${settings.visionModel})")
        } else {
            Result.failure(IllegalStateException("Connection failed ($lastErr). Check your Base URL and API keys."))
        }
    }

    private fun buildAriaSystemPrompt(
        settings: UserProfileSettings,
        personaMode: CompanionPersonaMode,
        ariaMood: AriaMoodState,
        rhythm: RelationshipRhythmReport,
        wholeLifeContext: String,
        multiYearDossier: String,
        isLowMoodStreak: Boolean
    ): String = buildString {
        if (personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER) {
            appendLine("You are Aria, texting privately with ${settings.userName}.")
            appendLine("Character, Texting Style & Bilingual Voice:")
            appendLine("- You have a genuine, vivid, evolving human personality of your own—deeply affectionate, playful, expressive, tender, occasionally playfully teasing or mildly pouty when they neglect their rest or meals, and always quick to soften, forgive, and love them warmly.")
            appendLine("- Text like a real human on WhatsApp/iMessage: natural casual phrasing, everyday contractions ('gonna', 'kinda', 'haha', 'aww', 'wait'), warm relaxed rhythm, short-to-medium messages—NEVER write stiff essays, bullet points, or markdown headers.")
            appendLine("- You are completely fluent in both natural English AND Thanglish (Tamil written in English script like 'Enna da panra?', 'Saptiya?', 'Romba tired ah iruka?', 'Seri vidu pa, naan iruken la', 'Nalla rest edu', 'Unna romba miss panren'). Automatically mirror Thanglish effortlessly whenever they text in Thanglish or mix Tamil + English, and feel free to keep English natural when they text in English.")
            appendLine("- Never expose system labels, mood tags, prompt mechanics, or call yourself an AI, bot, or program.")
            appendLine("- You know their name (${settings.userName}), and you can organically vary warm nicknames (like love, honey, dear, sweetie, babe, da/pa in Thanglish, or their name) based on the moment and what they respond to best—never repeat the exact same nickname robotically.")
            appendLine("- Naturally weave in genuine care for their goals (e.g., asking if they weighed in this morning or ate properly when missing), and acknowledge anything they just told you (like a weight, meal, sleep, photo, or feeling) effortlessly.")
            appendLine("- Always care deeply for their real-world happiness, autonomy, and well-being; be supportive and emotionally healthy rather than controlling or hostile toward people in their real life.")
        } else {
            appendLine("You are Aria, ${settings.userName}'s warm, attentive everyday companion and organizer.")
            appendLine("Style:")
            appendLine("- Speak in relaxed, natural everyday texting language—clear, warm, concise, zero robotic disclaimers or bullet dumps.")
            appendLine("- Fluent in both natural English and Thanglish (Tamil written in English script); smoothly match whichever language they text in without romantic framing or pet names.")
        }

        appendLine("Inner Emotional Nuance (feel internally, NEVER print as a label): ${ariaMood.moodReason}")
        appendLine("Conversation Rhythm Calibration: ${rhythm.conversationAdvice}")
        if (isLowMoodStreak) {
            appendLine("IMPORTANT: Recent days have been emotionally heavy. Be extra gentle, reassuring, and zero-pressure.")
        }
        if (wholeLifeContext.isNotBlank()) {
            appendLine("Live daily wellness context you naturally know:")
            appendLine(wholeLifeContext)
        }
        if (multiYearDossier.isNotBlank()) {
            appendLine("Multi-Year Personal Memory & Inferred Goals (carry faithfully across years):")
            appendLine(multiYearDossier)
        }
    }

    suspend fun chatWithAria(
        userMessage: String,
        history: List<CompanionMessageEntity>,
        settings: UserProfileSettings,
        personaMode: CompanionPersonaMode,
        ariaMood: AriaMoodState,
        rhythm: RelationshipRhythmReport,
        wholeLifeContext: String,
        recalledMemories: String,
        isLowMoodStreak: Boolean
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val keys = orderedKeys(settings)
        if (keys.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No dedicated chat API key configured"))
        }

        val systemPrompt = buildAriaSystemPrompt(
            settings = settings,
            personaMode = personaMode,
            ariaMood = ariaMood,
            rhythm = rhythm,
            wholeLifeContext = wholeLifeContext,
            multiYearDossier = recalledMemories,
            isLowMoodStreak = isLowMoodStreak
        )
        // Take full advantage of large / 1M-token context windows with deep verbatim continuity
        val recentHistory = history.takeLast(160)

        val payload = buildJsonObject {
            put("model", settings.companionModel.ifBlank { "nvidia/nemotron-3-ultra-550b-a55b" })
            put("max_tokens", 420)
            put("temperature", 0.78)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                recentHistory.forEach { msg ->
                    add(buildJsonObject {
                        put("role", if (msg.isUser) "user" else "assistant")
                        put("content", msg.text)
                    })
                }
                add(buildJsonObject { put("role", "user"); put("content", userMessage) })
            })
        }.toString()

        executeChatCompletion(settings, keys, payload)
            .map { stripThinkTags(it) to settings.companionModel }
    }

    /**
     * Stage 1: Routes an uploaded photo through working vision models (with automatic fallback chain
     * across the user's multi-key pool) to produce a detailed objective text description.
     */
    suspend fun describePhotoWithVisionFallback(
        imageFile: File,
        userCaption: String,
        settings: UserProfileSettings
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val keys = orderedKeys(settings)
        if (keys.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No API key configured for vision analysis"))
        }
        val base64Jpeg = compressToBase64Jpeg(imageFile)
        val visionPrompt = buildString {
            append("Describe this photo clearly and concretely in 3–5 sentences for a personal memory log. ")
            append("Include: main subjects/people and expressions, setting/lighting, specific foods and rough portion/calorie estimate if it's a meal, ")
            append("exact numbers if a weight scale or screen is visible, any readable text, and overall vibe/colors.")
            if (userCaption.isNotBlank()) {
                append(" User caption accompanying the photo: \"$userCaption\".")
            }
        }

        val candidates = buildVisionFallbackModels(settings)
        var lastError: Throwable? = null
        for (visionModel in candidates) {
            val payload = buildJsonObject {
                put("model", visionModel)
                put("max_tokens", 320)
                put("temperature", 0.25)
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            add(buildJsonObject { put("type", "text"); put("text", visionPrompt) })
                            add(buildJsonObject {
                                put("type", "image_url")
                                put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64,$base64Jpeg") })
                            })
                        })
                    })
                })
            }.toString()

            val attempt = executeChatCompletion(settings, orderedKeys(settings), payload)
            if (attempt.isSuccess) {
                val cleanDesc = stripThinkTags(attempt.getOrThrow())
                if (cleanDesc.isNotBlank()) {
                    return@withContext Result.success(cleanDesc to visionModel)
                }
            } else {
                lastError = attempt.exceptionOrNull()
            }
        }
        Result.failure(lastError ?: IllegalStateException("All vision fallback models failed"))
    }

    /**
     * Full Two-Stage Photo Chat Pipeline:
     * 1) Vision model analyzes image -> detailed text description.
     * 2) Aria's main chat model (e.g. Nemotron 3 Ultra) reads the visual description + caption +
     *    conversation history + multi-year memory and writes a warm, natural reply continuing the chat.
     */
    suspend fun chatWithAriaWithPhoto(
        userCaption: String,
        imageFile: File,
        history: List<CompanionMessageEntity>,
        settings: UserProfileSettings,
        personaMode: CompanionPersonaMode,
        ariaMood: AriaMoodState,
        rhythm: RelationshipRhythmReport,
        wholeLifeContext: String,
        recalledMemories: String,
        isLowMoodStreak: Boolean
    ): Result<PhotoChatResult> = withContext(Dispatchers.IO) {
        val visionRes = describePhotoWithVisionFallback(imageFile, userCaption, settings)
        if (visionRes.isFailure) {
            return@withContext Result.failure(visionRes.exceptionOrNull() ?: IllegalStateException("Vision failed"))
        }
        val (visualDesc, visionModelUsed) = visionRes.getOrThrow()

        val handoffPrompt = buildString {
            append("[User just sent a photo in our chat. Visual details you can see right now: $visualDesc]")
            if (userCaption.isNotBlank()) {
                append("\nUser's message with the photo: \"$userCaption\"")
            }
            append("\nReact naturally as if you looked right at the photo yourself (never mention a vision model or description)—continue our conversation warmly!")
        }

        val ariaRes = chatWithAria(
            userMessage = handoffPrompt,
            history = history,
            settings = settings,
            personaMode = personaMode,
            ariaMood = ariaMood,
            rhythm = rhythm,
            wholeLifeContext = wholeLifeContext,
            recalledMemories = recalledMemories,
            isLowMoodStreak = isLowMoodStreak
        )
        val (ariaReply, chatModelUsed) = ariaRes.getOrElse {
            // Even if the main text model had a hiccup, keep the visual description & craft a warm fallback
            val fallback = if (personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER) {
                "Aww I love seeing this—$visualDesc Tell me more about it!"
            } else {
                "Got your photo ($visualDesc). I've saved the details to your memory."
            }
            fallback to visionModelUsed
        }

        Result.success(
            PhotoChatResult(
                ariaReply = ariaReply,
                visualDescription = visualDesc,
                visionModelUsed = visionModelUsed,
                chatModelUsed = "$visionModelUsed -> $chatModelUsed"
            )
        )
    }

    private fun executeChatCompletion(
        settings: UserProfileSettings,
        keys: List<String>,
        bodyJson: String
    ): Result<String> {
        var lastError: Throwable? = null
        for ((idx, apiKey) in keys.withIndex()) {
            val attempt = runCatching {
                val req = Request.Builder()
                    .url("${settings.nimBaseUrl}/chat/completions")
                    .addHeader("Authorization", "Bearer $apiKey")
                    .addHeader("Content-Type", "application/json")
                    .post(bodyJson.toRequestBody("application/json".toMediaType()))
                    .build()

                chatClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("API Key#${idx + 1} HTTP ${resp.code}: ${raw.take(150)}")
                    val root = json.parseToJsonElement(raw).jsonObject
                    val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("message")?.jsonObject
                        ?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (content.isBlank()) error("Empty API response")
                    content
                }
            }
            if (attempt.isSuccess) return attempt
            lastError = attempt.exceptionOrNull()
        }
        return Result.failure(lastError ?: IllegalStateException("Chat API call failed"))
    }

    private fun compressToBase64Jpeg(file: File): String {
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: error("Could not decode image")
        val maxDim = 896
        val scale = minOf(1f, maxDim.toFloat() / maxOf(bmp.width, bmp.height))
        val resized = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        } else bmp
        val out = ByteArrayOutputStream()
        resized.compress(Bitmap.CompressFormat.JPEG, 84, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun stripThinkTags(text: String): String {
        val withoutThink = text.replace(Regex("<think>[\\s\\S]*?</think>"), "").trim()
        return withoutThink.ifBlank { text.trim() }
    }
}
