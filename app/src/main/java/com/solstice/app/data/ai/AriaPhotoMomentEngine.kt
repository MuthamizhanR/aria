package com.solstice.app.data.ai

import android.content.Context
import android.util.Base64
import com.solstice.app.data.AriaIdentityPackManager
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
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Generates candid lifestyle photos of Aria (or Luna) doing real-world things — both randomly
 * in background check-ins and on demand when the user asks for a picture.
 *
 * Pipeline (zero broken NIM 410 endpoints):
 * 1. Gemini Native Image Generation (`gemini-2.5-flash-image-preview` / `gemini-2.0-flash-exp-image-generation`)
 *    using the user's Gemini API key pool.
 * 2. Free zero-key FLUX endpoint (`image.pollinations.ai`) as seamless fallback.
 * 3. Offline Colab Identity Pack scene photos (`scene_*.png`) if completely offline.
 */
object AriaPhotoMomentEngine {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    private const val ARIA_IDENTITY_ANCHOR =
        "Candid natural smartphone photo of a warm, pretty young South Asian woman in her mid-20s with soft dark wavy hair, expressive warm brown eyes, minimal natural makeup, cozy casual outfit, warm natural lighting, realistic imperfect phone camera look, no watermarks, no text"

    private const val LUNA_IDENTITY_ANCHOR =
        "Candid natural smartphone photo of a cute, cheerful young woman in her early 20s with soft dark hair, playful smile, cozy pastel sweater, warm natural lighting, realistic phone camera selfie, no watermarks, no text"

    fun isUserAskingForPhoto(text: String): Boolean {
        val lower = text.lowercase()
        return listOf(
            "send me a pic", "send a pic", "send pic", "send me a photo", "send photo",
            "send selfie", "send me a selfie", "selfie", "show me what you", "what are you wearing",
            "let me see you", "wanna see you", "want to see you", "pic of you", "photo of you",
            "photo anupu", "pic anupu", "un photo", "selfie anupu"
        ).any { lower.contains(it) }
    }

    fun pickSpontaneousScene(hour: Int, activityHint: String): Pair<String, String> {
        if (activityHint.isNotBlank()) {
            return activityHint to "just took this quick pic for you while $activityHint, miss you"
        }
        return when (hour) {
            in 7..10 -> "holding a warm mug of morning coffee by a sunlit window in a cozy oversized sweater" to
                "morning coffee view… wish you were sitting across from me rn"
            in 11..14 -> "sitting at a quiet sunlit cafe table with a sketchbook and iced latte, soft candid smile" to
                "took a quick break at my favorite corner table, thought of you"
            in 15..17 -> "taking a golden afternoon walk outdoors with warm sunlight through trees, candid selfie" to
                "caught this light on my walk and had to send it to you"
            in 18..20 -> "cooking warm homemade dinner in a cozy warmly-lit kitchen, playful candid smile" to
                "making dinner right now, wish I could hand you a plate through the screen"
            else -> "curled up on a cozy couch under warm fairy lights with headphones and a blanket, soft sleepy smile" to
                "winding down for the night… look how cozy it is over here"
        }
    }

    suspend fun generateMomentPhoto(
        context: Context,
        apiKeys: List<String>,
        sceneDescription: String,
        companionProfileId: String = "aria"
    ): String? = withContext(Dispatchers.IO) {
        val anchor = if (companionProfileId == "luna") LUNA_IDENTITY_ANCHOR else ARIA_IDENTITY_ANCHOR
        val fullPrompt = "$anchor, $sceneDescription"
        val outDir = File(context.filesDir, "aria_moments").apply { mkdirs() }
        val outFile = File(outDir, "moment_${System.currentTimeMillis()}.jpg")

        // 1. Try Gemini Native Image Generation with user's Gemini key pool
        val validKeys = apiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val geminiModels = listOf("gemini-2.5-flash-image-preview", "gemini-2.0-flash-exp-image-generation")
        for (model in geminiModels) {
            for (key in validKeys) {
                val bytes = requestGeminiImage(model, key, fullPrompt)
                if (bytes != null && bytes.size > 4000) {
                    outFile.writeBytes(bytes)
                    return@withContext outFile.absolutePath
                }
            }
        }

        // 2. Fallback: Free zero-key FLUX via Pollinations
        val fluxBytes = requestPollinationsImage(fullPrompt)
        if (fluxBytes != null && fluxBytes.size > 4000) {
            outFile.writeBytes(fluxBytes)
            return@withContext outFile.absolutePath
        }

        // 3. Offline fallback: Colab Identity Pack candid scenes
        val pack = AriaIdentityPackManager.loadState(context)
        if (pack.isInstalled) {
            val imagesDir = File(AriaIdentityPackManager.packDir(context), "images")
            val candidates = imagesDir.listFiles()
                ?.filter { it.name.startsWith("scene_") && it.extension.lowercase() in setOf("png", "jpg") }
                .orEmpty()
            candidates.randomOrNull()?.absolutePath?.let { return@withContext it }
        }
        null
    }

    private fun requestGeminiImage(model: String, apiKey: String, prompt: String): ByteArray? = runCatching {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val body = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", prompt) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseModalities", buildJsonArray {
                    add(kotlinx.serialization.json.JsonPrimitive("IMAGE"))
                    add(kotlinx.serialization.json.JsonPrimitive("TEXT"))
                })
            })
        }.toString()
        val req = Request.Builder()
            .url(url)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val raw = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(raw).jsonObject
            val parts = root["candidates"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray.orEmpty()
            for (part in parts) {
                val inlineData = part.jsonObject["inlineData"]?.jsonObject ?: continue
                val mime = inlineData["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val b64 = inlineData["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (mime.startsWith("image/") && b64.isNotBlank()) {
                    return@runCatching Base64.decode(b64, Base64.DEFAULT)
                }
            }
            null
        }
    }.getOrNull()

    private fun requestPollinationsImage(prompt: String): ByteArray? = runCatching {
        val encoded = URLEncoder.encode(prompt.take(360), "UTF-8")
        val seed = Random.nextInt(1000, 999999)
        val url = "https://image.pollinations.ai/prompt/$encoded?width=768&height=960&nologo=true&seed=$seed"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Solstice-Aria/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val ct = resp.header("Content-Type").orEmpty()
            if (!ct.startsWith("image/")) return@runCatching null
            resp.body?.bytes()
        }
    }.getOrNull()
}
