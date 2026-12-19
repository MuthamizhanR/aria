package com.solstice.app.domain

import com.solstice.app.data.ai.NvidiaNimClient
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.SolsticeDao
import com.solstice.app.data.prefs.UserProfileSettings
import java.util.Locale
import kotlin.math.sqrt

/**
 * Hybrid Semantic + Lexical Digital Mind Memory Engine with Deduplication & Consolidation.
 * - Searches the FULL durable memory archive (no 250-item blind spot).
 * - Persists compact dense embeddings into `embeddingCsv` when NIM embeddings are available.
 * - Scores recall via hybrid cosine similarity + stopword-filtered/stem-aware lexical overlap +
 *   recency decay + importance + core identity boost.
 * - Consolidates near-duplicate memories in place (refreshing recency & bumping importance)
 *   so repeated facts strengthen memory instead of crowding out older milestones.
 */
object MemoryVaultEngine {

    private val STOP_WORDS = setOf(
        "the", "and", "for", "that", "this", "with", "from", "have", "has", "had",
        "was", "were", "are", "you", "your", "about", "just", "like", "what", "when",
        "where", "they", "them", "there", "their", "been", "being", "into", "very",
        "really", "some", "more", "also", "then", "than", "here", "will", "would",
        "could", "should", "user", "shared", "said", "told"
    )

    suspend fun remember(
        dao: SolsticeDao,
        nimClient: NvidiaNimClient,
        settings: UserProfileSettings,
        category: String,
        content: String,
        tags: String = "",
        importance: Int = 5
    ) {
        val clean = content.trim().take(1500)
        if (clean.length < 4) return

        val embedding = if (settings.hasAnyNimKey && clean.length >= 10) {
            runCatching { nimClient.embedText(clean, settings) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val embCsv = encodeEmbeddingCsv(embedding)
        val now = System.currentTimeMillis()
        val pid = settings.companionProfileId.trim().lowercase().ifBlank { "aria" }
        val existing = dao.getAllMemoryNodesForProfile(pid)
        val dup = findDuplicateCandidate(
            newContent = clean,
            newCategory = category,
            newEmbedding = embedding,
            existingMemories = existing
        )

        if (dup != null) {
            val mergedContent = if (clean.length > dup.content.length + 12) clean else dup.content
            val mergedTags = (dup.tags.split(",") + tags.split(","))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(",")
            val bumpedImportance = maxOf(dup.importance, importance).let { base ->
                if (now - dup.timestampMs > 60_000L) (base + 1).coerceAtMost(10) else base.coerceIn(1, 10)
            }
            dao.updateMemoryNode(
                dup.copy(
                    timestampMs = now,
                    content = mergedContent,
                    tags = mergedTags,
                    importance = bumpedImportance,
                    embeddingCsv = dup.embeddingCsv.ifBlank { embCsv },
                    companionProfileId = pid
                )
            )
        } else {
            dao.insertMemoryNode(
                MemoryNodeEntity(
                    timestampMs = now,
                    category = category,
                    content = clean,
                    tags = tags,
                    importance = importance.coerceIn(1, 10),
                    embeddingCsv = embCsv,
                    companionProfileId = pid
                )
            )
        }
    }

    /**
     * Pure helper locating a near-duplicate memory node via cosine similarity (>= 0.86)
     * or high normalized lexical overlap (>= 0.80) so repeated memories consolidate cleanly.
     */
    fun findDuplicateCandidate(
        newContent: String,
        newCategory: String,
        newEmbedding: List<Float>,
        existingMemories: List<MemoryNodeEntity>
    ): MemoryNodeEntity? {
        if (existingMemories.isEmpty()) return null
        val normNew = normalizeForComparison(newContent)
        val newTokens = tokenize(newContent)
        var bestMatch: MemoryNodeEntity? = null
        var bestScore = 0f

        for (node in existingMemories) {
            val normOld = normalizeForComparison(node.content)
            if (normNew == normOld) return node

            val lexical = symmetricJaccard(newTokens, tokenize(node.content))
            val sameCategoryBonus = if (node.category.equals(newCategory, ignoreCase = true)) 0.04f else 0f
            val semantic = if (newEmbedding.isNotEmpty() && node.embeddingCsv.isNotBlank()) {
                cosineSimilarity(newEmbedding, decodeEmbeddingCsv(node.embeddingCsv))
            } else {
                0f
            }

            val isDup = semantic >= 0.86f || (lexical + sameCategoryBonus) >= 0.80f
            val candidateScore = maxOf(semantic, lexical + sameCategoryBonus)
            if (isDup && candidateScore > bestScore) {
                bestScore = candidateScore
                bestMatch = node
            }
        }
        return bestMatch
    }

    suspend fun recallRelevant(
        query: String,
        allMemories: List<MemoryNodeEntity>,
        nimClient: NvidiaNimClient,
        settings: UserProfileSettings,
        topK: Int = 8
    ): List<MemoryNodeEntity> {
        if (allMemories.isEmpty()) return emptyList()

        val hasAnyStoredEmbeddings = allMemories.any { it.embeddingCsv.isNotBlank() }
        val queryEmbedding = if (hasAnyStoredEmbeddings && settings.hasAnyNimKey && query.trim().length >= 4) {
            runCatching { nimClient.embedText(query.trim(), settings) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        return rankMemoriesHybrid(
            query = query,
            queryEmbedding = queryEmbedding,
            allMemories = allMemories,
            topK = topK
        )
    }

    /**
     * Pure-Kotlin hybrid ranking over the FULL memory archive (no 250-item cap) combining
     * dense semantic cosine similarity, stem-aware multilingual lexical overlap, recency decay,
     * importance, and core-fact priority, with top-K deduplication diversity.
     */
    fun rankMemoriesHybrid(
        query: String,
        queryEmbedding: List<Float>,
        allMemories: List<MemoryNodeEntity>,
        topK: Int = 8,
        nowMs: Long = System.currentTimeMillis()
    ): List<MemoryNodeEntity> {
        if (allMemories.isEmpty()) return emptyList()

        val queryTokens = tokenize(query)
        val scored = allMemories.map { node ->
            val nodeTokens = tokenize("${node.content} ${node.tags} ${node.category}")
            val lexical = weightedLexicalOverlap(queryTokens, nodeTokens)
            val ageDays = ((nowMs - node.timestampMs).coerceAtLeast(0L)) / 86_400_000f
            val recencyBoost = 1f / (1f + ageDays * 0.05f)
            val importanceBoost = node.importance.coerceIn(1, 10) / 10f
            val identityBonus = when (node.category) {
                "IDENTITY_FACT", "CORE_FACT" -> 0.16f
                else -> 0f
            }

            val nodeEmb = if (queryEmbedding.isNotEmpty() && node.embeddingCsv.isNotBlank()) {
                decodeEmbeddingCsv(node.embeddingCsv)
            } else {
                emptyList()
            }

            val total = if (queryEmbedding.isNotEmpty() && nodeEmb.isNotEmpty()) {
                val semantic = cosineSimilarity(queryEmbedding, nodeEmb).coerceIn(0f, 1f)
                (semantic * 0.45f) + (lexical * 0.30f) + (recencyBoost * 0.15f) + (importanceBoost * 0.10f) + identityBonus
            } else {
                (lexical * 0.65f) + (recencyBoost * 0.20f) + (importanceBoost * 0.15f) + identityBonus
            }
            node to total
        }.sortedByDescending { it.second }

        val selected = mutableListOf<MemoryNodeEntity>()
        val selectedTokenSets = mutableListOf<Set<String>>()
        for ((node, _) in scored) {
            if (selected.size >= topK) break
            val tokens = tokenize(node.content)
            val tooSimilarToSelected = selectedTokenSets.any { prev -> symmetricJaccard(tokens, prev) >= 0.82f }
            if (!tooSimilarToSelected) {
                selected.add(node)
                selectedTokenSets.add(tokens)
            }
        }
        return selected
    }

    fun formatRecalledForPrompt(memories: List<MemoryNodeEntity>): String {
        if (memories.isEmpty()) return ""
        return memories.joinToString("\n") { m ->
            "- ${m.content.removePrefix("User shared: ").trim().take(220)}"
        }
    }

    fun encodeEmbeddingCsv(vector: List<Float>): String {
        if (vector.isEmpty()) return ""
        return vector.joinToString(",") { v -> String.format(Locale.US, "%.4f", v) }
    }

    fun decodeEmbeddingCsv(csv: String): List<Float> {
        if (csv.isBlank()) return emptyList()
        return csv.split(',').mapNotNull { it.trim().toFloatOrNull() }
    }

    fun cosineSimilarity(a: List<Float>, b: List<Float>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val n = minOf(a.size, b.size)
        var dot = 0f
        var magA = 0f
        var magB = 0f
        for (i in 0 until n) {
            val va = a[i]
            val vb = b[i]
            dot += va * vb
            magA += va * va
            magB += vb * vb
        }
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom > 1e-6f) (dot / denom).coerceIn(-1f, 1f) else 0f
    }

    private fun normalizeForComparison(text: String): String =
        text.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    internal fun tokenize(text: String): Set<String> =
        text.lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()

    private fun weightedLexicalOverlap(queryTokens: Set<String>, docTokens: Set<String>): Float {
        if (queryTokens.isEmpty() || docTokens.isEmpty()) return 0f
        var hits = 0f
        for (q in queryTokens) {
            when {
                q in docTokens -> hits += 1.0f
                q.length >= 4 && docTokens.any { d -> d.startsWith(q.take(4)) || q.startsWith(d.take(4)) } -> hits += 0.65f
            }
        }
        return (hits / queryTokens.size.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    }

    private fun symmetricJaccard(a: Set<String>, b: Set<String>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val inter = a.intersect(b).size
        val union = a.union(b).size
        return if (union == 0) 0f else inter.toFloat() / union.toFloat()
    }
}
