package com.solstice.app.domain

import android.content.Context
import android.net.Uri
import com.solstice.app.data.db.MemoryNodeEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Imports chat & memory exports from other AI apps (ChatGPT conversations.json, Gemini/Claude exports,
 * WhatsApp .txt chats, or personal notes) and extracts high-signal personal facts into Aria's permanent vault.
 */
object ExternalChatMemoryImporter {

    suspend fun importFromUri(context: Context, uri: Uri): Result<List<MemoryNodeEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = ByteArray(512 * 1024) // read up to 512 KB safely on-device
                val read = stream.read(bytes)
                if (read > 0) String(bytes, 0, read, Charsets.UTF_8) else ""
            }.orEmpty()
            if (raw.isBlank()) error("Selected file is empty.")

            val now = System.currentTimeMillis()
            val lines = raw.lineSequence()
                .map { it.trim() }
                .filter { it.length in 18..280 }
                .filterNot { it.startsWith("{") || it.startsWith("}") || it.startsWith("[") || it.startsWith("]") }
                .take(40)
                .toList()

            val nodes = mutableListOf<MemoryNodeEntity>()
            val personalCues = listOf("i am ", "i'm ", "my ", "i love ", "i like ", "i hate ", "i work ", "my goal", "birthday", "favorite", "prefer", "study", "college", "family", "friend")
            lines.forEachIndexed { idx, line ->
                val clean = line
                    .replace(Regex("^\\[[^]]+]\\s*[^:]+:\\s*"), "")
                    .replace(Regex("^\"text\"\\s*:\\s*\"(.*)\",?$"), "$1")
                    .trim()
                if (clean.length >= 16 && personalCues.any { clean.lowercase().contains(it) }) {
                    nodes += MemoryNodeEntity(
                        timestampMs = now - idx * 1000L,
                        category = "IMPORTED_MEMORY",
                        content = clean.take(240),
                        tags = "imported,external_ai",
                        importance = 8
                    )
                }
            }
            if (nodes.isEmpty()) {
                // Save compact chunks so the user's export is still remembered even without explicit "I am" lines
                raw.chunked(240).take(12).forEachIndexed { idx, chunk ->
                    val cleaned = chunk.replace(Regex("\\s+"), " ").trim()
                    if (cleaned.length >= 20) {
                        nodes += MemoryNodeEntity(
                            timestampMs = now - idx * 1000L,
                            category = "IMPORTED_MEMORY",
                            content = cleaned,
                            tags = "imported,external_ai",
                            importance = 7
                        )
                    }
                }
            }
            if (nodes.isEmpty()) error("No readable text found in export.")
            nodes.take(25)
        }
    }
}
