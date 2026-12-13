package com.solstice.app.domain

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.solstice.app.data.db.MemoryNodeEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

data class DocumentMarker(
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val lineCount: Int,
    val preview: String
)

data class SharedDocumentAttachment(
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val lineCount: Int,
    val previewText: String,
    val aiDigest: String,
    val memoryNodes: List<MemoryNodeEntity>
)

/**
 * Full-file streaming document & chat-export importer (supports 1.5 MB – 15 MB .txt / WhatsApp / ChatGPT / JSON exports).
 *
 * Key upgrades:
 * - Reads the ENTIRE file via chunked streaming (no single-buffer 16 KB or 512 KB truncation!).
 * - Saves a full local copy under `filesDir/shared_docs` so the user can open & search all lines in-app anytime.
 * - Builds an intelligent Whole-File AI Digest (opening + evenly-spaced chronological middle slices + full recent tail)
 *   so Aria understands the entire timeline including the very end of multi-year exports.
 */
object ExternalChatMemoryImporter {

    const val DOC_MARKER_PREFIX = "[DOC_ATTACHMENT:"
    private const val MAX_FILE_BYTES = 15 * 1024 * 1024 // 15 MB safety ceiling
    private const val MAX_DIRECT_FULL_CHARS = 42_000
    private val DOC_MARKER_REGEX = Regex("""^\[DOC_ATTACHMENT:([^|\]]+)\|([^|\]]+)\|(\d+)\|(\d+)]\s*([\s\S]*)$""")
    private val INLINE_DOC_MARKER_REGEX = Regex("""\[DOC_ATTACHMENT:[^\]]+]""")
    private val DATE_LINE_REGEX = Regex("""^(\[?\d{1,4}[/\-.]\d{1,2}[/\-.]\d{2,4}[^\n]{0,20})""")

    fun formatSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
        }
    }

    fun formatDocumentMessage(
        filePath: String,
        fileName: String,
        sizeBytes: Long,
        lineCount: Int,
        preview: String
    ): String {
        val safePath = filePath.replace("|", "_").replace("]", "_")
        val safeName = fileName.replace("|", "_").replace("]", "_").replace("\n", " ").trim()
            .ifBlank { "document.txt" }
        val cleanPreview = preview.trim().take(280)
        return if (cleanPreview.isBlank()) {
            "$DOC_MARKER_PREFIX$safePath|$safeName|$sizeBytes|$lineCount]"
        } else {
            "$DOC_MARKER_PREFIX$safePath|$safeName|$sizeBytes|$lineCount]\n$cleanPreview"
        }
    }

    fun parseDocumentMarker(rawText: String): DocumentMarker? {
        val trimmed = rawText.trim()
        if (!trimmed.startsWith(DOC_MARKER_PREFIX)) return null
        val match = DOC_MARKER_REGEX.find(trimmed) ?: return null
        val path = match.groupValues[1].trim()
        val name = match.groupValues[2].trim().ifBlank { "document.txt" }
        val size = match.groupValues[3].toLongOrNull() ?: 0L
        val lines = match.groupValues[4].toIntOrNull() ?: 0
        val preview = match.groupValues[5].trim()
        if (path.isBlank()) return null
        return DocumentMarker(
            filePath = path,
            fileName = name,
            sizeBytes = size,
            lineCount = lines,
            preview = preview
        )
    }

    /**
     * Converts document markers into clean natural-language summaries for LLM conversation history
     * so internal `/data/user/0/...` file paths are NEVER leaked to the LLM!
     */
    fun toHistorySafeText(rawText: String): String {
        val doc = parseDocumentMarker(rawText)
        if (doc != null) {
            val previewPart = if (doc.preview.isNotBlank()) " — excerpt: ${doc.preview.take(220)}" else ""
            return "(shared document \"${doc.fileName}\", ${formatSize(doc.sizeBytes)}, ${doc.lineCount} lines$previewPart)"
        }
        return rawText.replace(INLINE_DOC_MARKER_REGEX, "(shared document)").trim()
    }

    /**
     * Reads an entire file from a ContentResolver URI via chunked streaming (up to 15 MB),
     * saves a local copy for the in-app Document Reader, and builds a whole-file AI digest + memory nodes.
     */
    suspend fun importSharedDocument(context: Context, uri: Uri): Result<SharedDocumentAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            val (resolvedName, _) = queryFileMetadata(context, uri)
            val bytes = readAllBytesSafely(context, uri)
            if (bytes.isEmpty()) error("Selected file is empty.")

            val fullText = decodeTextCleanly(bytes)
            if (fullText.isBlank()) error("No readable text found in \"$resolvedName\".")

            val docsDir = File(context.filesDir, "shared_docs").apply { mkdirs() }
            val safeDiskName = resolvedName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(64).ifBlank { "document.txt" }
            val localFile = File(docsDir, "doc_${System.currentTimeMillis()}_$safeDiskName")
            localFile.writeText(fullText, Charsets.UTF_8)

            val lines = fullText.lines()
            val previewText = lines
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .take(4)
                .joinToString("\n")
                .take(260)

            val (aiDigest, memoryNodes) = buildWholeFileDigest(
                fullText = fullText,
                fileName = resolvedName,
                sizeBytes = bytes.size.toLong()
            )

            SharedDocumentAttachment(
                filePath = localFile.absolutePath,
                fileName = resolvedName,
                sizeBytes = bytes.size.toLong(),
                lineCount = lines.size,
                previewText = previewText,
                aiDigest = aiDigest,
                memoryNodes = memoryNodes
            )
        }
    }

    /**
     * Pure Kotlin whole-file digest builder:
     * - Files <= 42,000 chars are passed verbatim so nothing is lost.
     * - Large files (e.g. 1.5 MB / 30,000+ lines) preserve:
     *   1. Accurate metadata & chronological date span
     *   2. Opening excerpt (~6,000 chars)
     *   3. 6 evenly-spaced middle timeline slices (~12,000 chars total)
     *   4. Full most-recent tail (~24,000 chars) so the end of a chat export is completely readable by Aria!
     */
    fun buildWholeFileDigest(
        fullText: String,
        fileName: String,
        sizeBytes: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<String, List<MemoryNodeEntity>> {
        val lines = fullText.lines()
        val nonBlankLines = lines.map { it.trim() }.filter { it.isNotBlank() }
        val firstDate = nonBlankLines.firstNotNullOfOrNull { DATE_LINE_REGEX.find(it)?.groupValues?.getOrNull(1)?.take(22) }
        val lastDate = nonBlankLines.asReversed().firstNotNullOfOrNull { DATE_LINE_REGEX.find(it)?.groupValues?.getOrNull(1)?.take(22) }
        val dateSpan = if (firstDate != null && lastDate != null && firstDate != lastDate) {
            " · Timeline: $firstDate -> $lastDate"
        } else ""

        val header = "[ATTACHED FILE: \"$fileName\" · ${formatSize(sizeBytes)} · ${lines.size} lines$dateSpan]"

        val digest = if (fullText.length <= MAX_DIRECT_FULL_CHARS) {
            "$header\n$fullText"
        } else {
            val sb = StringBuilder()
            sb.appendLine(header)
            sb.appendLine("NOTE: This is a large file (${formatSize(sizeBytes)}, ${lines.size} lines). Below is the opening, evenly-spaced chronological sections across the entire middle, and the full recent ending:")
            sb.appendLine()
            sb.appendLine("--- BEGINNING OF FILE ---")
            sb.appendLine(fullText.take(6_000).trim())
            sb.appendLine()

            val middleFractions = listOf(0.18, 0.30, 0.42, 0.54, 0.66, 0.78)
            val sliceLen = 2_000
            middleFractions.forEach { frac ->
                val startIdx = (fullText.length * frac).toInt().coerceIn(6_000, (fullText.length - 24_000).coerceAtLeast(6_000))
                val lineBreakStart = fullText.indexOf('\n', startIdx).let { if (it in startIdx..(startIdx + 300)) it + 1 else startIdx }
                val endIdx = (lineBreakStart + sliceLen).coerceAtMost(fullText.length)
                val pct = (frac * 100).toInt()
                sb.appendLine("--- TIMELINE EXCERPT (~$pct% THROUGH FILE) ---")
                sb.appendLine(fullText.substring(lineBreakStart, endIdx).trim())
                sb.appendLine()
            }

            val tailStartRaw = (fullText.length - 24_000).coerceAtLeast(0)
            val tailStart = fullText.indexOf('\n', tailStartRaw).let { if (it in tailStartRaw..(tailStartRaw + 300)) it + 1 else tailStartRaw }
            sb.appendLine("--- MOST RECENT / ENDING OF FILE ---")
            sb.appendLine(fullText.substring(tailStart).trim())
            sb.toString()
        }

        val memoryNodes = extractMemoriesAcrossFullFile(
            nonBlankLines = nonBlankLines,
            fileName = fileName,
            nowMs = nowMs,
            category = "IMPORTED_DOCUMENT",
            tags = "imported_document,${fileName.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").take(24)}"
        )

        return digest to memoryNodes
    }

    suspend fun importFromUri(context: Context, uri: Uri): Result<List<MemoryNodeEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val (resolvedName, _) = queryFileMetadata(context, uri)
            val bytes = readAllBytesSafely(context, uri)
            if (bytes.isEmpty()) error("Selected file is empty.")
            val raw = decodeTextCleanly(bytes)
            if (raw.isBlank()) error("No readable text found in export.")

            val nonBlankLines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
            val nodes = extractMemoriesAcrossFullFile(
                nonBlankLines = nonBlankLines,
                fileName = resolvedName,
                nowMs = System.currentTimeMillis(),
                category = "IMPORTED_MEMORY",
                tags = "imported,external_ai"
            )
            if (nodes.isEmpty()) error("No readable text found in export.")
            nodes
        }
    }

    private fun extractMemoriesAcrossFullFile(
        nonBlankLines: List<String>,
        fileName: String,
        nowMs: Long,
        category: String,
        tags: String
    ): List<MemoryNodeEntity> {
        val personalCues = listOf(
            "i am ", "i'm ", "my ", "i love ", "i like ", "i hate ", "i work ",
            "my goal", "birthday", "favorite", "prefer", "study", "college",
            "family", "friend", "engaged", "engagement", "broke up", "breakup",
            "accident", "surgery", "hospital", "salary", "job", "promise",
            "ennakku", "enaku", "naan ", "nan "
        )
        val candidates = nonBlankLines
            .asSequence()
            .filter { it.length in 18..320 }
            .filterNot { it.startsWith("{") || it.startsWith("}") || it.startsWith("[") || it.startsWith("]") }
            .map { line ->
                line.replace(Regex("^\"text\"\\s*:\\s*\"(.*)\",?$"), "$1").trim()
            }
            .filter { clean ->
                val lower = clean.lowercase(Locale.US)
                clean.length >= 16 && personalCues.any { lower.contains(it) }
            }
            .toList()

        val selected = if (candidates.size <= 35) {
            candidates
        } else {
            // Evenly sample across the entire file from start to finish so recent & old memories are both saved!
            val step = candidates.size.toDouble() / 35.0
            (0 until 35).map { i -> candidates[(i * step).toInt().coerceAtMost(candidates.lastIndex)] }.distinct()
        }

        val nodes = selected.mapIndexed { idx, line ->
            MemoryNodeEntity(
                timestampMs = nowMs - (selected.size - idx) * 1000L,
                category = category,
                content = "[From $fileName] ${line.take(220)}",
                tags = tags,
                importance = 8
            )
        }.toMutableList()

        if (nodes.isEmpty() && nonBlankLines.isNotEmpty()) {
            val step = (nonBlankLines.size / 12).coerceAtLeast(1)
            nonBlankLines.filterIndexed { i, _ -> i % step == 0 }.take(12).forEachIndexed { idx, chunk ->
                val cleaned = chunk.replace(Regex("\\s+"), " ").trim().take(220)
                if (cleaned.length >= 16) {
                    nodes += MemoryNodeEntity(
                        timestampMs = nowMs - idx * 1000L,
                        category = category,
                        content = "[From $fileName] $cleaned",
                        tags = tags,
                        importance = 7
                    )
                }
            }
        }
        return nodes
    }

    private fun queryFileMetadata(context: Context, uri: Uri): Pair<String, Long> {
        var displayName: String? = null
        var size = -1L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        val cleanName = displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
            ?: "shared_document.txt"
        return cleanName to size
    }

    private fun readAllBytesSafely(context: Context, uri: Uri): ByteArray {
        return context.contentResolver.openInputStream(uri)?.use { rawStream ->
            BufferedInputStream(rawStream, 64 * 1024).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(32 * 1024)
                var total = 0
                while (total < MAX_FILE_BYTES) {
                    val toRead = minOf(buf.size, MAX_FILE_BYTES - total)
                    val n = input.read(buf, 0, toRead)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                }
                out.toByteArray()
            }
        } ?: ByteArray(0)
    }

    private fun decodeTextCleanly(bytes: ByteArray): String {
        val raw = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> String(bytes, Charsets.UTF_8)
        }
        return raw.replace("\r\n", "\n").replace("\r", "\n")
    }
}
