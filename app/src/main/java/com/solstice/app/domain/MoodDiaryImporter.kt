package com.solstice.app.domain

import android.content.Context
import android.net.Uri
import com.solstice.app.data.db.MoodDiaryEntryEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.InputStreamReader
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipInputStream

data class MoodImportResult(
    val sourceApp: String,
    val entries: List<MoodDiaryEntryEntity>,
    val summary: String
)

/**
 * Multi-format F-Droid Mood Diary Connector.
 * Supports backups/exports from:
 * - Daily You (F-Droid JSON / ZIP)
 * - Pixels (F-Droid JSON)
 * - StoryPad (F-Droid JSON)
 * - Daylio / Generic Mood CSV
 * - Plain text / Markdown shared diary notes
 */
object MoodDiaryImporter {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun importFromUri(context: Context, uri: Uri): MoodImportResult {
        val rawText = readContentFromUri(context, uri)
        return parseText(rawText)
    }

    fun parseText(rawText: String, explicitSource: String? = null): MoodImportResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return MoodImportResult("Empty", emptyList(), "No readable diary entries found.")
        }

        // 1. Try JSON (Daily You, Pixels, StoryPad, generic mood JSON)
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            runCatching {
                val elem = json.parseToJsonElement(trimmed)
                val parsed = parseJsonMoodData(elem, explicitSource)
                if (parsed.entries.isNotEmpty()) return parsed
            }
        }

        // 2. Try CSV (Daylio / Mood Tracker / Spreadsheet export)
        if (trimmed.contains(",") && trimmed.lines().size >= 2) {
            val csvEntries = parseCsvMoodData(trimmed)
            if (csvEntries.isNotEmpty()) {
                return MoodImportResult(
                    sourceApp = explicitSource ?: "F-Droid / CSV Mood Diary",
                    entries = csvEntries,
                    summary = "Imported ${csvEntries.size} mood entries from CSV."
                )
            }
        }

        // 3. Fallback: Shared diary note / plain text entry
        val score = inferMoodScoreFromText(trimmed)
        val today = LocalDate.now().toString()
        val entry = MoodDiaryEntryEntity(
            timestampMs = System.currentTimeMillis(),
            dateKey = today,
            sourceApp = explicitSource ?: "Shared Diary Note",
            moodScore = score,
            moodLabel = labelForScore(score),
            diaryText = trimmed.take(2000),
            tags = "shared-note"
        )
        return MoodImportResult(
            sourceApp = entry.sourceApp,
            entries = listOf(entry),
            summary = "Imported 1 shared diary note (${entry.moodLabel})."
        )
    }

    fun hasLowMoodStreak(entries: List<MoodDiaryEntryEntity>): Boolean {
        val recent3 = entries.take(3)
        return recent3.size >= 3 && recent3.all { it.moodScore < 3 }
    }

    private fun readContentFromUri(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val path = uri.toString().lowercase()
        if (mime.contains("zip") || path.endsWith(".zip")) {
            resolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && (entry.name.endsWith(".json") || entry.name.endsWith(".csv") || entry.name.endsWith(".txt"))) {
                            return BufferedReader(InputStreamReader(zis)).readText()
                        }
                        entry = zis.nextEntry
                    }
                }
            }
        }
        return resolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream)).readText()
        }.orEmpty()
    }

    private fun parseJsonMoodData(root: JsonElement, explicitSource: String?): MoodImportResult {
        val items = mutableListOf<JsonObject>()
        var detectedSource = explicitSource ?: "F-Droid Mood Diary"

        when (root) {
            is JsonArray -> root.forEach { if (it is JsonObject) items.add(it) }
            is JsonObject -> {
                val keys = root.keys
                detectedSource = when {
                    explicitSource != null -> explicitSource
                    keys.any { it.contains("logs", true) || it.contains("daily", true) } -> "Daily You (F-Droid)"
                    keys.any { it.contains("pixels", true) || it.contains("entries", true) } -> "Pixels / StoryPad (F-Droid)"
                    else -> "F-Droid Mood Diary (JSON)"
                }
                val arrayKey = listOf("logs", "entries", "records", "stories", "moods", "data", "items")
                    .firstOrNull { root[it] is JsonArray }
                if (arrayKey != null) {
                    (root[arrayKey] as JsonArray).forEach { if (it is JsonObject) items.add(it) }
                } else {
                    items.add(root)
                }
            }
            else -> Unit
        }

        val results = items.mapIndexedNotNull { idx, obj ->
            val rawMood = obj["mood"]?.jsonPrimitive?.contentOrNull
                ?: obj["score"]?.jsonPrimitive?.contentOrNull
                ?: obj["rating"]?.jsonPrimitive?.contentOrNull
                ?: obj["mood_score"]?.jsonPrimitive?.contentOrNull
                ?: obj["feeling"]?.jsonPrimitive?.contentOrNull

            val text = obj["text"]?.jsonPrimitive?.contentOrNull
                ?: obj["note"]?.jsonPrimitive?.contentOrNull
                ?: obj["body"]?.jsonPrimitive?.contentOrNull
                ?: obj["content"]?.jsonPrimitive?.contentOrNull
                ?: obj["diary"]?.jsonPrimitive?.contentOrNull
                ?: obj["description"]?.jsonPrimitive?.contentOrNull
                ?: ""

            if (rawMood == null && text.isBlank()) return@mapIndexedNotNull null

            val score = normalizeMoodScore(rawMood, text)
            val dateStr = obj["date"]?.jsonPrimitive?.contentOrNull
                ?: obj["time_create"]?.jsonPrimitive?.contentOrNull
                ?: obj["created_at"]?.jsonPrimitive?.contentOrNull
                ?: obj["timestamp"]?.jsonPrimitive?.contentOrNull
                ?: LocalDate.now().minusDays(idx.toLong()).toString()

            val ts = parseTimestamp(dateStr, idx)
            val dateKey = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate().toString()
            val tags = obj["tags"]?.toString()?.replace("[", "")?.replace("]", "")?.replace("\"", "") ?: ""

            MoodDiaryEntryEntity(
                timestampMs = ts,
                dateKey = dateKey,
                sourceApp = detectedSource,
                moodScore = score,
                moodLabel = labelForScore(score),
                diaryText = text.ifBlank { "Mood logged: ${labelForScore(score)}" },
                tags = tags
            )
        }

        return MoodImportResult(
            sourceApp = detectedSource,
            entries = results,
            summary = "Synced ${results.size} entries from $detectedSource."
        )
    }

    private fun parseCsvMoodData(csv: String): List<MoodDiaryEntryEntity> {
        val lines = csv.lines().filter { it.isNotBlank() }
        if (lines.size < 2) return emptyList()
        val header = lines.first().lowercase().split(",").map { it.trim().trim('"') }
        val dateIdx = header.indexOfFirst { it.contains("date") || it.contains("time") }.coerceAtLeast(0)
        val moodIdx = header.indexOfFirst { it.contains("mood") || it.contains("score") || it.contains("feel") }
        val noteIdx = header.indexOfFirst { it.contains("note") || it.contains("text") || it.contains("diary") }
        val actIdx = header.indexOfFirst { it.contains("activit") || it.contains("tag") }

        return lines.drop(1).mapIndexedNotNull { idx, line ->
            val cols = splitCsvLine(line)
            if (cols.isEmpty()) return@mapIndexedNotNull null
            val dateRaw = cols.getOrNull(dateIdx).orEmpty()
            val moodRaw = if (moodIdx >= 0) cols.getOrNull(moodIdx) else null
            val noteRaw = if (noteIdx >= 0) cols.getOrNull(noteIdx).orEmpty() else ""
            val tagsRaw = if (actIdx >= 0) cols.getOrNull(actIdx).orEmpty() else ""
            val score = normalizeMoodScore(moodRaw, noteRaw)
            val ts = parseTimestamp(dateRaw, idx)
            val dateKey = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate().toString()
            MoodDiaryEntryEntity(
                timestampMs = ts,
                dateKey = dateKey,
                sourceApp = "F-Droid / CSV Mood Diary",
                moodScore = score,
                moodLabel = labelForScore(score),
                diaryText = noteRaw.ifBlank { "Mood entry: ${moodRaw ?: labelForScore(score)}" },
                tags = tagsRaw
            )
        }
    }

    private fun splitCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (c in line) {
            when {
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    out.add(sb.toString().trim())
                    sb.clear()
                }
                else -> sb.append(c)
            }
        }
        out.add(sb.toString().trim())
        return out
    }

    private fun normalizeMoodScore(raw: String?, fallbackText: String): Int {
        val cleaned = raw?.trim()?.lowercase().orEmpty()
        cleaned.toIntOrNull()?.let { n ->
            return when {
                n in -2..2 -> (n + 3).coerceIn(1, 5) // Daily You uses -2..+2
                n in 1..5 -> n
                n in 0..10 -> ((n / 2.0).toInt().coerceIn(1, 5))
                else -> 3
            }
        }
        return when {
            cleaned.contains("rad") || cleaned.contains("great") || cleaned.contains("amazing") || cleaned.contains("happy") -> 5
            cleaned.contains("good") || cleaned.contains("calm") || cleaned.contains("okay") -> 4
            cleaned.contains("meh") || cleaned.contains("neutral") || cleaned.contains("tired") -> 3
            cleaned.contains("bad") || cleaned.contains("stressed") || cleaned.contains("sad") || cleaned.contains("anxious") -> 2
            cleaned.contains("awful") || cleaned.contains("terrible") || cleaned.contains("drained") || cleaned.contains("overwhelmed") -> 1
            else -> inferMoodScoreFromText(fallbackText)
        }
    }

    private fun inferMoodScoreFromText(text: String): Int {
        val l = text.lowercase()
        return when {
            listOf("exhausted", "drained", "burnout", "helpless", "awful", "crying", "all-nighter").any { l.contains(it) } -> 1
            listOf("stressed", "tired", "sad", "pain", "fracture", "anxious", "uncertain").any { l.contains(it) } -> 2
            listOf("great", "sunset", "proud", "energized", "happy", "peaceful").any { l.contains(it) } -> 5
            listOf("better", "good", "calm", "progress").any { l.contains(it) } -> 4
            else -> 3
        }
    }

    private fun parseTimestamp(raw: String, fallbackOffsetDays: Int): Long {
        raw.toLongOrNull()?.let { epoch ->
            return if (epoch > 1_000_000_000_000L) epoch else epoch * 1000L
        }
        runCatching {
            return Instant.parse(raw).toEpochMilli()
        }
        runCatching {
            val d = LocalDate.parse(raw.take(10))
            return d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        return System.currentTimeMillis() - fallbackOffsetDays * 86_400_000L
    }

    fun labelForScore(score: Int): String = when (score.coerceIn(1, 5)) {
        1 -> "Drained"
        2 -> "Heavy"
        3 -> "Steady"
        4 -> "Good"
        else -> "Radiant"
    }
}
