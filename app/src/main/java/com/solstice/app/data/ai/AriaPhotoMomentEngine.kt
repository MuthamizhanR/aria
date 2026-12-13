package com.solstice.app.data.ai

import android.content.Context
import com.solstice.app.data.AriaIdentityPackManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Generates candid lifestyle photos of Aria (or Luna) doing real-world things — both randomly
 * in background check-ins and on demand when the user asks for a picture.
 *
 * STRICT: NEVER uses Gemini API keys for image generation (Gemini keys are reserved strictly for
 * live voice calls & voice notes).
 * Pipeline:
 * 1. Free zero-key FLUX endpoint (`image.pollinations.ai`).
 * 2. Offline Colab Identity Pack candid scene photos (`scene_*.png`).
 */
object AriaPhotoMomentEngine {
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
        @Suppress("UNUSED_PARAMETER") apiKeys: List<String> = emptyList(),
        sceneDescription: String,
        companionProfileId: String = "aria"
    ): String? = withContext(Dispatchers.IO) {
        val anchor = if (companionProfileId == "luna") LUNA_IDENTITY_ANCHOR else ARIA_IDENTITY_ANCHOR
        val fullPrompt = "$anchor, $sceneDescription"
        val outDir = File(context.filesDir, "aria_moments").apply { mkdirs() }
        val outFile = File(outDir, "moment_${System.currentTimeMillis()}.jpg")

        // 1. Free zero-key FLUX via Pollinations (never touches Gemini API keys!)
        val fluxBytes = requestPollinationsImage(fullPrompt)
        if (fluxBytes != null && fluxBytes.size > 4000) {
            outFile.writeBytes(fluxBytes)
            return@withContext outFile.absolutePath
        }

        // 2. Offline fallback: Colab Identity Pack candid scenes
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
