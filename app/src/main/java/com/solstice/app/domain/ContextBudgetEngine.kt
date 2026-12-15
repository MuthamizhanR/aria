package com.solstice.app.domain

import android.content.Context
import com.solstice.app.data.ai.AriaVoiceNoteEngine
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.db.MemoryNodeEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class BudgetedHistoryResult(
    val workingHistory: List<CompanionMessageEntity>,
    val episodeDigest: String,
    val estimatedHistoryTokens: Int
)

data class BudgetedMemoryResult(
    val selectedMemories: List<MemoryNodeEntity>,
    val formattedPromptContext: String
)

/**
 * Nemotron 3 Ultra Context-Window & Non-Repetitive Memory Budgeter.
 *
 * Prevents context crowding and repetitive memory dumps by:
 * 1. Packing recent turns cleanly into a high-signal working window (14–22 messages) +
 *    a compact 3-line rolling digest of older turns (instead of dumping 80 raw turns).
 * 2. Enforcing a per-memory mention cooldown & recent-assistant overlap filter so memories
 *    stay sharp and accessible without being recycled in back-to-back conversations.
 * 3. Capping injected memories to 0–5 genuinely relevant facts tailored to the exact turn.
 */
object ContextBudgetEngine {

    private const val PREFS_NAME = "memory_novelty_prefs"
    private const val COOLDOWN_MS = 45L * 60L * 1000L // 45-minute soft cooldown on repeating the same memory
    private val inMemoryMentions = ConcurrentHashMap<Long, Long>()

    fun estimateTokens(text: String): Int = ((text.length + 3) / 4).coerceAtLeast(1)

    /**
     * Packs conversation history into an exact high-fidelity working window within `maxHistoryTokens`
     * plus a compact rolling digest of older turns outside the window.
     */
    fun packHistory(
        filteredHistory: List<CompanionMessageEntity>,
        maxHistoryTokens: Int = 2_400,
        maxRecentTurns: Int = 20,
        minRecentTurns: Int = 8
    ): BudgetedHistoryResult {
        if (filteredHistory.isEmpty()) {
            return BudgetedHistoryResult(emptyList(), "", 0)
        }

        val selectedReversed = mutableListOf<CompanionMessageEntity>()
        var tokenSum = 0

        for (msg in filteredHistory.asReversed()) {
            if (selectedReversed.size >= maxRecentTurns) break
            val safe = AriaVoiceNoteEngine.toHistorySafeText(msg.text)
            val cost = estimateTokens(safe) + 6
            if (selectedReversed.size >= minRecentTurns && tokenSum + cost > maxHistoryTokens) {
                break
            }
            selectedReversed.add(msg)
            tokenSum += cost
        }

        val working = selectedReversed.asReversed()
        val droppedCount = (filteredHistory.size - working.size).coerceAtLeast(0)
        val digest = if (droppedCount >= 4) {
            buildEpisodeDigest(filteredHistory.take(droppedCount).takeLast(24))
        } else ""

        return BudgetedHistoryResult(
            workingHistory = working,
            episodeDigest = digest,
            estimatedHistoryTokens = tokenSum + estimateTokens(digest)
        )
    }

    /** Condenses older out-of-window turns into a compact 3-line continuity digest. */
    fun buildEpisodeDigest(olderTurns: List<CompanionMessageEntity>): String {
        if (olderTurns.isEmpty()) return ""
        val userHighlights = olderTurns
            .filter { it.isUser }
            .map { AriaVoiceNoteEngine.toHistorySafeText(it.text).replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 16 }
            .takeLast(3)
            .map { it.take(90) }
        val assistantHighlights = olderTurns
            .filter { !it.isUser }
            .map { AriaVoiceNoteEngine.toHistorySafeText(it.text).replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 20 }
            .takeLast(2)
            .map { it.take(80) }

        if (userHighlights.isEmpty() && assistantHighlights.isEmpty()) return ""
        return buildString {
            append("EARLIER THREAD SUMMARY (already discussed — do NOT re-introduce from scratch): ")
            if (userHighlights.isNotEmpty()) {
                append("He mentioned: ${userHighlights.joinToString(" / ")}.")
            }
            if (assistantHighlights.isNotEmpty()) {
                append(" You replied about: ${assistantHighlights.joinToString(" / ")}.")
            }
        }.trim().take(420)
    }

    /**
     * Surgically selects 0–5 genuinely relevant, non-repetitive memories for this exact user message.
     * Applies a cooldown penalty to memories recently mentioned or already echoed in the last 10
     * assistant replies unless the user directly queries that topic right now.
     */
    fun selectNovelMemories(
        query: String,
        rankedCandidates: List<MemoryNodeEntity>,
        recentAssistantMessages: List<CompanionMessageEntity>,
        lastMentionedMap: Map<Long, Long> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
        maxCount: Int = 4
    ): BudgetedMemoryResult {
        if (rankedCandidates.isEmpty()) {
            return BudgetedMemoryResult(emptyList(), "")
        }

        val cleanQuery = query.trim()
        val queryTokens = MemoryVaultEngine.tokenize(cleanQuery)
        val isTinyPing = cleanQuery.length <= 18 && queryTokens.size <= 1

        // Tiny casual pings ("hey", "haha", "wyd") should receive at most 1 lightweight anchor
        val effectiveCap = if (isTinyPing) minOf(1, maxCount) else maxCount.coerceIn(1, 5)

        val recentAssistantTokenBag = recentAssistantMessages
            .filter { !it.isUser }
            .takeLast(10)
            .flatMap { MemoryVaultEngine.tokenize(AriaVoiceNoteEngine.toHistorySafeText(it.text)) }
            .toSet()

        val scored = rankedCandidates.mapIndexed { rankIdx, node ->
            val cleanContent = node.content.removePrefix("User shared: ").trim()
            if (cleanContent.contains("User wants to rebuild looks, nutrition, body metrics", ignoreCase = true)) {
                return@mapIndexed node to -10f
            }
            val nodeTokens = MemoryVaultEngine.tokenize("$cleanContent ${node.tags}")
            val directQueryHits = if (queryTokens.isEmpty() || nodeTokens.isEmpty()) {
                0f
            } else {
                val matched = queryTokens.count { q ->
                    q in nodeTokens || (q.length >= 4 && nodeTokens.any { d -> d.startsWith(q.take(4)) })
                }
                matched.toFloat() / queryTokens.size.toFloat()
            }

            // Preserve base hybrid rank signal from MemoryVaultEngine (rank 0 = highest)
            val baseRankScore = 1f - (rankIdx.toFloat() / rankedCandidates.size.coerceAtLeast(1).toFloat()) * 0.45f

            // Cooldown penalty: strongly demote memories referenced in the last 45m unless directly asked
            val lastUsed = lastMentionedMap[node.id] ?: 0L
            val onTimeCooldown = lastUsed > 0L && (nowMs - lastUsed) < COOLDOWN_MS
            val timePenalty = if (onTimeCooldown && directQueryHits < 0.35f) 0.55f else 0f

            // Recent chat echo penalty: demote memories whose key terms already appeared in last 10 assistant replies
            val assistantOverlap = if (nodeTokens.isEmpty() || recentAssistantTokenBag.isEmpty()) {
                0f
            } else {
                nodeTokens.count { it in recentAssistantTokenBag }.toFloat() / nodeTokens.size.coerceAtLeast(1).toFloat()
            }
            val echoPenalty = if (assistantOverlap >= 0.42f && directQueryHits < 0.35f) 0.45f else 0f

            val importanceLift = (node.importance.coerceIn(1, 10) / 10f) * 0.14f
            val finalScore = baseRankScore * 0.45f + directQueryHits * 0.65f + importanceLift - timePenalty - echoPenalty
            node to finalScore
        }

        val threshold = if (isTinyPing) 0.36f else 0.28f
        val selected = scored
            .filter { it.second >= threshold }
            .sortedByDescending { it.second }
            .take(effectiveCap)
            .map { it.first }

        val dateFmt = SimpleDateFormat("MMM d", Locale.US)
        val formatted = if (selected.isEmpty()) {
            ""
        } else {
            selected.joinToString("\n") { node ->
                val tagDate = dateFmt.format(Date(node.timestampMs))
                "- [$tagDate] ${node.content.removePrefix("User shared: ").trim().take(150)}"
            }
        }

        return BudgetedMemoryResult(
            selectedMemories = selected,
            formattedPromptContext = formatted
        )
    }

    /** Records when selected memories were injected so back-to-back turns stay fresh and non-repetitive. */
    fun markMemoriesMentioned(
        context: Context,
        memoryIds: List<Long>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (memoryIds.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        memoryIds.forEach { id ->
            if (id > 0L) {
                inMemoryMentions[id] = nowMs
                editor.putLong("mem_$id", nowMs)
            }
        }
        editor.apply()
    }

    fun loadMentionCooldownMap(context: Context, candidates: List<MemoryNodeEntity>): Map<Long, Long> {
        if (candidates.isEmpty()) return emptyMap()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = HashMap<Long, Long>(candidates.size)
        candidates.forEach { node ->
            val memVal = inMemoryMentions[node.id]
            val stored = memVal ?: prefs.getLong("mem_${node.id}", 0L)
            if (stored > 0L) {
                map[node.id] = stored
                inMemoryMentions[node.id] = stored
            }
        }
        return map
    }
}
