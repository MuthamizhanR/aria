package com.solstice.app.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.domain.AriaIdentityShield
import com.solstice.app.domain.SmartNimModelRouter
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
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Background Life-Story Evolution Engine for Aria.
 * Uses one key from the user's NVIDIA NIM pool every ~6 hours to evolve Aria's own daily life
 * (apartment moments, work/creative projects, coffee/chai rituals, weather, funny errands) so
 * she genuinely has a unique, evolving life of her own and no two users ever share the same story.
 */
class AriaLifeStoryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    override suspend fun doWork(): Result {
        val app = applicationContext as? SolsticeApplication ?: return Result.success()
        val settings = app.preferences.settings.value
        val keys = settings.nimKeyPool
        if (keys.isEmpty()) return Result.success()

        // Prefer a secondary key from the pool if available so the primary chat key stays uncontested
        val chosenKey = if (keys.size >= 2) keys.last() else keys.first()
        val profileId = settings.companionProfileId
        val companionName = settings.activeCompanionDisplayName
        val lifeConfig = settings.activeCompanionLife
        val companionZone = com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeConfig.timeZoneId)
        val compNow = java.time.Instant.now().atZone(companionZone)
        val profileCategory = "LIFE_EVENT_${profileId.uppercase()}"

        val dao = app.database.dao()
        val prevEvents = dao.getAllMemoryNodes()
            .filter {
                it.category == profileCategory ||
                    (profileId == "aria" && it.category == "ARIA_LIFE_EVENT")
            }
            .sortedByDescending { it.timestampMs }
            .take(3)
            .map { it.content }

        val nowLabel = compNow.format(DateTimeFormatter.ofPattern("EEEE, MMM d, h:mm a z", Locale.US))
        val systemPrompt = "Given current local date/time in ${lifeConfig.cityName} and ${companionName}'s last 3 life events, write ONE vivid 1-2 sentence slice-of-life update from her real American day as a ${lifeConfig.careerStyle.displayName} (${lifeConfig.careerStyle.routineSummary}): her apartment, studio/work project, coffee/matcha run, local weather, friend Maya/Sam/Chloe, or a funny city errand. Make it specific, evolving, and uniquely today — no repetition, no generic summaries, no asterisks."
        val userPrompt = buildString {
            appendLine("Current local time in ${lifeConfig.cityName}: $nowLabel")
            if (prevEvents.isNotEmpty()) {
                appendLine("Previous events (do not repeat):")
                prevEvents.forEach { appendLine("- $it") }
            }
            appendLine("Write one fresh life update for $companionName in ${lifeConfig.cityName} right now:")
        }

        val models = listOf(
            "nvidia/nemotron-3.5-lightning-30b-a3b",
            SmartNimModelRouter.DEFAULT_FAST_SWITCH_MODEL
        )
        for (modelId in models) {
            val payload = buildJsonObject {
                put("model", modelId)
                put("max_tokens", 1024)
                put("temperature", 0.9)
                put("messages", buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                    add(buildJsonObject { put("role", "user"); put("content", userPrompt) })
                })
            }.toString()

            val generated = runCatching {
                val req = Request.Builder()
                    .url("${settings.nimBaseUrl}/chat/completions")
                    .addHeader("Authorization", "Bearer $chosenKey")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val raw = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
                    AriaIdentityShield.stripThinkingTraces(raw).trim()
                }
            }.getOrNull()

            if (!generated.isNullOrBlank()) {
                dao.insertMemoryNodes(
                    listOf(
                        MemoryNodeEntity(
                            timestampMs = System.currentTimeMillis(),
                            category = profileCategory,
                            content = generated.take(260),
                            tags = "companion_life,$profileId,evolving_story",
                            importance = 6,
                            companionProfileId = profileId
                        )
                    )
                )
                break
            }
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "solstice_aria_life_story_periodic"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<AriaLifeStoryWorker>(6L, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
