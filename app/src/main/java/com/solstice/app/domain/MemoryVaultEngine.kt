package com.solstice.app.domain

import com.solstice.app.data.ai.NvidiaNimClient
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.SolsticeDao
import com.solstice.app.data.prefs.UserProfileSettings

/**
 * Pure On-Device Digital Mind Memory Engine.
 * Stores conversations, music vibes, moods, and health milestones locally and recalls
 * the most relevant memories using fast lexical + recency + importance scoring.
 */
object MemoryVaultEngine {

    suspend fun remember(
        dao: SolsticeDao,
        @Suppress("UNUSED_PARAMETER") nimClient: NvidiaNimClient,
        @Suppress("UNUSED_PARAMETER") settings: UserProfileSettings,
        category: String,
        content: String,
        tags: String = "",
        importance: Int = 5
    ) {
        val clean = content.trim()
        if (clean.length < 4) return
        dao.insertMemoryNode(
            MemoryNodeEntity(
                timestampMs = System.currentTimeMillis(),
                category = category,
                content = clean.take(1500),
                tags = tags,
                importance = importance.coerceIn(1, 10),
                embeddingCsv = ""
            )
        )
    }

    suspend fun recallRelevant(
        query: String,
        allMemories: List<MemoryNodeEntity>,
        @Suppress("UNUSED_PARAMETER") nimClient: NvidiaNimClient,
        @Suppress("UNUSED_PARAMETER") settings: UserProfileSettings,
        topK: Int = 8
    ): List<MemoryNodeEntity> {
        if (allMemories.isEmpty()) return emptyList()

        val candidates = allMemories.take(250)
        val queryTokens = tokenize(query)
        val now = System.currentTimeMillis()

        val scored = candidates.map { node ->
            val lexical = jaccardOverlap(queryTokens, tokenize("${node.content} ${node.tags} ${node.category}"))
            val ageDays = ((now - node.timestampMs).coerceAtLeast(0L)) / 86_400_000f
            val recencyBoost = 1f / (1f + ageDays * 0.08f)
            val importanceBoost = node.importance / 10f
            val identityBonus = if (node.category == "IDENTITY_FACT") 0.35f else 0f

            val total = (lexical * 2.1f) + (recencyBoost * 0.55f) + (importanceBoost * 0.4f) + identityBonus
            node to total
        }

        return scored
            .sortedByDescending { it.second }
            .take(topK)
            .map { it.first }
    }

    fun formatRecalledForPrompt(memories: List<MemoryNodeEntity>): String {
        if (memories.isEmpty()) return ""
        return memories.joinToString("\n") { m ->
            "- ${m.content.removePrefix("User shared: ").trim().take(220)}"
        }
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .toSet()

    private fun jaccardOverlap(a: Set<String>, b: Set<String>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val inter = a.intersect(b).size
        return inter.toFloat() / a.size.coerceAtLeast(1).toFloat()
    }
}
