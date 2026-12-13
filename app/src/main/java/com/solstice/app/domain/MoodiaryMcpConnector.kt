package com.solstice.app.domain

import android.content.Context
import android.net.Uri
import com.solstice.app.data.db.MoodDiaryEntryEntity
import kotlinx.coroutines.Dispatchers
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
import java.io.BufferedReader
import java.io.InputStreamReader
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Deep Connector for ZhuJHua/moodiary (`cn.yooss.moodiary`).
 * Supports:
 * 1. Direct query to Moodiary's built-in Android Local MCP Server (`http://127.0.0.1:<port>/mcp`)
 * 2. Moodiary Markdown ZIP backups (parses YAML frontmatter date/mood/weather/tags + full markdown body)
 * 3. Fallback to generic JSON/CSV/plain-text diary files
 */
object MoodiaryMcpConnector {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun syncFromLocalMcp(mcpUrl: String): Result<MoodImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "tools/call")
                put("params", buildJsonObject {
                    put("name", "search_diaries")
                    put("arguments", buildJsonObject {
                        put("limit", 50)
                    })
                })
            }.toString()

            val req = Request.Builder()
                .url(mcpUrl)
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json, text/event-stream")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Moodiary local MCP returned HTTP ${resp.code}. Enable 'Local MCP Server' inside Moodiary settings first.")
                }
                val raw = resp.body?.string().orEmpty()
                val textPayload = extractMcpText(raw)
                val parsed = MoodDiaryImporter.parseText(textPayload, "Moodiary (Local MCP)")
                if (parsed.entries.isEmpty()) {
                    error("Connected to Moodiary MCP, but no diary entries were returned.")
                }
                parsed
            }
        }
    }

    fun importMoodiaryZipOrFile(context: Context, uri: Uri): MoodImportResult {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val path = uri.toString().lowercase()

        if (mime.contains("zip") || path.endsWith(".zip")) {
            val mdEntries = mutableListOf<MoodDiaryEntryEntity>()
            resolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry = zis.nextEntry
                    var idx = 0
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name.endsWith(".md", ignoreCase = true)) {
                            val text = BufferedReader(InputStreamReader(zis)).readText()
                            parseMarkdownDiary(text, entry.name, idx)?.let { mdEntries.add(it) }
                            idx++
                        }
                        entry = zis.nextEntry
                    }
                }
            }
            if (mdEntries.isNotEmpty()) {
                return MoodImportResult(
                    sourceApp = "Moodiary (Markdown ZIP)",
                    entries = mdEntries,
                    summary = "Imported ${mdEntries.size} Moodiary entries! Tap 'Encrypted Drive Sync' to back them up to Google Drive."
                )
            }
        }

        // Otherwise delegate to universal JSON/CSV/text importer
        return MoodDiaryImporter.importFromUri(context, uri)
    }

    private fun parseMarkdownDiary(md: String, filename: String, idx: Int): MoodDiaryEntryEntity? {
        val trimmed = md.trim()
        if (trimmed.isEmpty()) return null

        var dateKey = Regex("\\d{4}-\\d{2}-\\d{2}").find(filename)?.value ?: LocalDate.now().minusDays(idx.toLong()).toString()
        var moodRaw = ""
        var tags = ""
        var body = trimmed

        if (trimmed.startsWith("---")) {
            val end = trimmed.indexOf("\n---", 3)
            if (end > 3) {
                val fm = trimmed.substring(3, end)
                body = trimmed.substring(end + 4).trim()
                fm.lines().forEach { line ->
                    val k = line.substringBefore(":").trim().lowercase()
                    val v = line.substringAfter(":", "").trim().trim('"', '\'')
                    when (k) {
                        "date", "created", "time" -> Regex("\\d{4}-\\d{2}-\\d{2}").find(v)?.value?.let { dateKey = it }
                        "mood", "emotion", "feeling" -> moodRaw = v
                        "tags", "category" -> tags = v.replace("[", "").replace("]", "")
                    }
                }
            }
        }

        val score = when {
            moodRaw.contains("happy", true) || moodRaw.contains("great", true) || moodRaw.contains("joy", true) -> 5
            moodRaw.contains("good", true) || moodRaw.contains("calm", true) -> 4
            moodRaw.contains("sad", true) || moodRaw.contains("tired", true) || moodRaw.contains("stress", true) -> 2
            moodRaw.contains("awful", true) || moodRaw.contains("angry", true) || moodRaw.contains("depress", true) -> 1
            else -> MoodDiaryImporter.parseText(body).entries.firstOrNull()?.moodScore ?: 3
        }

        val ts = runCatching {
            LocalDate.parse(dateKey).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrElse { System.currentTimeMillis() - idx * 86_400_000L }

        return MoodDiaryEntryEntity(
            timestampMs = ts,
            dateKey = dateKey,
            sourceApp = "Moodiary",
            moodScore = score,
            moodLabel = MoodDiaryImporter.labelForScore(score),
            diaryText = body.take(2500),
            tags = tags
        )
    }

    private fun extractMcpText(raw: String): String {
        val cleaned = raw.lines()
            .firstOrNull { it.startsWith("data:") }
            ?.removePrefix("data:")
            ?.trim()
            ?: raw
        return runCatching {
            val root = json.parseToJsonElement(cleaned).jsonObject
            root["result"]?.jsonObject?.get("content")?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                ?: cleaned
        }.getOrElse { cleaned }
    }
}
