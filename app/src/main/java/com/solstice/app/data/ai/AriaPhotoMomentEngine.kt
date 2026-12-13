package com.solstice.app.data.ai

import android.content.Context
import android.util.Base64
import com.solstice.app.R
import com.solstice.app.data.AriaIdentityPackManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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
 * Generates real candid lifestyle photos of Aria (or Luna) doing everyday things — triggered BOTH
 * when the user asks for a photo AND whenever Aria autonomously decides in chat to snap/send one!
 *
 * STRICT: NEVER uses Gemini API keys for image generation.
 * Pipeline:
 * 1. Free Community GPU Cluster (AI Horde `0000000000` anonymous key, Cloudflare R2 WebP delivery — verified ~10s, zero 402s!).
 * 2. Free Pollinations FLUX endpoint (`image.pollinations.ai`).
 * 3. Offline Colab Identity Pack candid scene photos (`scene_*.png`).
 * 4. Bundled realistic portrait (`R.drawable.avatar_aria_real`) if completely offline.
 */
object AriaPhotoMomentEngine {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private const val ARIA_IDENTITY_ANCHOR =
        "candid smartphone selfie photo of a warm, pretty young South Asian woman in her mid-20s with soft dark wavy hair, expressive warm brown eyes, minimal natural makeup, warm natural indoor or golden lighting, realistic phone camera photo"

    private const val LUNA_IDENTITY_ANCHOR =
        "candid smartphone selfie photo of a cute, cheerful young woman in her early 20s with soft dark hair, playful smile, cozy casual outfit, warm natural lighting, realistic phone camera photo"

    private const val NEGATIVE_PROMPT =
        "blurry, deformed, bad anatomy, extra fingers, watermark, text, logo, nsfw, nude, cartoon, 3d render"

    fun isUserAskingForPhoto(text: String): Boolean {
        val lower = text.lowercase()
        return listOf(
            "send me a pic", "send a pic", "send pic", "drop a pic", "send me a photo", "send photo",
            "send a photo", "send selfie", "send me a selfie", "selfie", "show me what you",
            "what are you wearing", "let me see you", "wanna see you", "want to see you",
            "pic of you", "photo of you", "what's in front of you", "whats in front of you",
            "how do you look", "show me your face", "photo anupu", "pic anupu", "un photo", "selfie anupu"
        ).any { lower.contains(it) }
    }

    /** Detects when Aria autonomously roleplays snapping/sending a photo in her reply! */
    fun didAriaDescribeSendingPhoto(replyText: String): Boolean {
        val lower = replyText.lowercase()
        return listOf(
            "[photo", "[image", "[selfie", "[pic",
            "snaps a ", "snaps a quick", "snapped a ", "takes a quick photo", "takes a photo",
            "takes a quick selfie", "takes a selfie", "took a quick pic", "took this pic",
            "caption appears beneath", "sending you a pic", "sending you a photo"
        ).any { lower.contains(it) }
    }

    /** Extracts Aria's exact described scene (e.g. 'messy bun, oversized hoodie, chai mug on nightstand') for the generator! */
    fun extractSceneFromAriaReply(replyText: String, fallbackActivity: String): String {
        val starMatch = Regex("\\*([^*\\n]{12,240})\\*").find(replyText)?.groupValues?.getOrNull(1).orEmpty()
        val cleanedStar = starMatch
            .replace(Regex("(?i)^(snaps|takes|sends|clicks)\\s+a\\s+(quick\\s+)?(photo|pic|selfie|picture)\\s*(without thinking)?\\s*[-—,:]*\\s*"), "")
            .trim()
        return if (cleanedStar.length >= 10) {
            cleanedStar.take(200)
        } else {
            fallbackActivity
        }
    }

    /** Removes ugly meta tags like `[PHOTO SENT]` or `*caption appears beneath it*` once the real photo is attached! */
    fun stripFakePhotoPlaceholders(replyText: String): String {
        return replyText
            .replace(Regex("(?i)\\[(photo|image|selfie|pic)\\s*(sent|attached)?]"), "")
            .replace(Regex("(?i)\\*\\s*caption appears beneath[^*]*\\*"), "")
            .replace(Regex("(?i)\\*\\s*photo (sent|attached)[^*]*\\*"), "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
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
        @Suppress("UNUSED_PARAMETER") apiKeys: List<String> = emptyList(),
        sceneDescription: String,
        companionProfileId: String = "aria"
    ): String? = withContext(Dispatchers.IO) {
        val anchor = if (companionProfileId == "luna") LUNA_IDENTITY_ANCHOR else ARIA_IDENTITY_ANCHOR
        val cleanScene = sceneDescription.replace(Regex("\\s+"), " ").trim().take(200)
        val fullPrompt = "$anchor, $cleanScene"
        val outDir = File(context.filesDir, "aria_moments").apply { mkdirs() }

        // 1. Primary: Free Community GPU Cluster (AI Horde anonymous key — verified fast & zero 402 paywalls!)
        val hordeBytes = requestAiHordeImage("$fullPrompt ### $NEGATIVE_PROMPT")
        if (hordeBytes != null && hordeBytes.size > 4000) {
            val outFile = File(outDir, "moment_${System.currentTimeMillis()}.webp")
            outFile.writeBytes(hordeBytes)
            return@withContext outFile.absolutePath
        }

        // 2. Fallback: Pollinations FLUX
        val fluxBytes = requestPollinationsImage(fullPrompt)
        if (fluxBytes != null && fluxBytes.size > 4000) {
            val outFile = File(outDir, "moment_${System.currentTimeMillis()}.jpg")
            outFile.writeBytes(fluxBytes)
            return@withContext outFile.absolutePath
        }

        // 3. Offline fallback: Colab Identity Pack candid scenes
        val pack = AriaIdentityPackManager.loadState(context)
        if (pack.isInstalled) {
            val imagesDir = File(AriaIdentityPackManager.packDir(context), "images")
            val candidates = imagesDir.listFiles()
                ?.filter { it.name.startsWith("scene_") && it.extension.lowercase() in setOf("png", "jpg", "webp") }
                .orEmpty()
            candidates.randomOrNull()?.absolutePath?.let { return@withContext it }
        }

        // 4. Ultimate offline fallback: bundled realistic portrait so a photo bubble is NEVER empty!
        runCatching {
            val fallbackRes = listOf(
                R.drawable.avatar_aria_real,
                R.drawable.avatar_aria_sunset,
                R.drawable.avatar_aria_starlight
            ).random()
            val bmp = android.graphics.BitmapFactory.decodeResource(context.resources, fallbackRes) ?: return@runCatching null
            val outFile = File(outDir, "moment_offline_${System.currentTimeMillis()}.jpg")
            outFile.outputStream().use { out ->
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
            }
            if (outFile.length() > 1000L) outFile.absolutePath else null
        }.getOrNull()
    }

    private suspend fun requestAiHordeImage(promptWithNegative: String): ByteArray? {
        val jobId = runCatching {
            val payload = buildJsonObject {
                put("prompt", promptWithNegative)
                put("nsfw", false)
                put("censor_nsfw", true)
                put("r2", true)
                put("params", buildJsonObject {
                    put("sampler_name", "k_euler_a")
                    put("cfg_scale", 6.5)
                    put("width", 512)
                    put("height", 512)
                    put("steps", 18)
                    put("n", 1)
                })
            }.toString()
            val req = Request.Builder()
                .url("https://aihorde.net/api/v2/generate/async")
                .header("apikey", "0000000000")
                .header("Client-Agent", "SolsticeAria:1.0:android")
                .header("User-Agent", "Mozilla/5.0")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                root["id"]?.jsonPrimitive?.contentOrNull
            }
        }.getOrNull() ?: return null

        // Poll up to ~26 seconds (typically completes in 8–12s!)
        repeat(14) {
            delay(1850L)
            val imgRef = runCatching {
                val sReq = Request.Builder()
                    .url("https://aihorde.net/api/v2/generate/status/$jobId")
                    .header("Client-Agent", "SolsticeAria:1.0:android")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                client.newCall(sReq).execute().use { sr ->
                    if (!sr.isSuccessful) return@runCatching null
                    val st = json.parseToJsonElement(sr.body?.string().orEmpty()).jsonObject
                    val done = st["done"]?.jsonPrimitive?.contentOrNull == "true"
                    if (!done) return@runCatching null
                    st["generations"]?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("img")?.jsonPrimitive?.contentOrNull
                }
            }.getOrNull()

            if (!imgRef.isNullOrBlank()) {
                return runCatching {
                    if (imgRef.startsWith("http")) {
                        val dReq = Request.Builder()
                            .url(imgRef)
                            .header("User-Agent", "Mozilla/5.0")
                            .build()
                        client.newCall(dReq).execute().use { dr ->
                            if (dr.isSuccessful) dr.body?.bytes() else null
                        }
                    } else {
                        Base64.decode(imgRef, Base64.DEFAULT)
                    }
                }.getOrNull()
            }
        }
        return null
    }

    private fun requestPollinationsImage(prompt: String): ByteArray? = runCatching {
        val encoded = URLEncoder.encode(prompt.take(320), "UTF-8")
        val seed = Random.nextInt(1000, 999999)
        val url = "https://image.pollinations.ai/prompt/$encoded?width=512&height=640&nologo=true&seed=$seed"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0.0.0 Mobile Safari/537.36")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val ct = resp.header("Content-Type").orEmpty()
            if (!ct.startsWith("image/")) return@runCatching null
            resp.body?.bytes()
        }
    }.getOrNull()
}
