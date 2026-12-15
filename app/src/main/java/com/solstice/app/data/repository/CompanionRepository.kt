package com.solstice.app.data.repository

import com.solstice.app.data.ai.NvidiaNimClient
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.SolsticeDao
import com.solstice.app.data.prefs.UserProfileSettings
import com.solstice.app.domain.MemoryVaultEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest

/**
 * Dedicated Companion Data Repository abstracting Room DAO access for:
 * - Windowed paginated chat observation (prevents loading thousands of rows into Compose RAM).
 * - Full-archive hybrid semantic + lexical memory recall and near-duplicate consolidation.
 */
class CompanionRepository(
    private val dao: SolsticeDao,
    private val nimClient: NvidiaNimClient
) {
    companion object {
        const val DEFAULT_PAGE_SIZE = 80
        const val MAX_WINDOW_SIZE = 4_000

        /** Computes the next expanded chat window size when scrolling upward into older history. */
        fun computeNextWindowSize(currentWindow: Int, totalCount: Int, pageSize: Int = DEFAULT_PAGE_SIZE): Int {
            val safeTotal = totalCount.coerceAtLeast(0)
            if (currentWindow >= safeTotal) return currentWindow
            return (currentWindow + pageSize).coerceAtMost(minOf(safeTotal, MAX_WINDOW_SIZE))
        }

        /** Pure helper toggling an emoji reaction inside a comma-separated reaction string. */
        fun toggleReactionCsv(currentCsv: String, emoji: String): String {
            val cleanEmoji = emoji.trim()
            if (cleanEmoji.isBlank()) return currentCsv
            val items = currentCsv.split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .toMutableList()
            if (cleanEmoji in items) {
                items.remove(cleanEmoji)
            } else {
                items.add(cleanEmoji)
            }
            return items.distinct().take(6).joinToString(",")
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observePaginatedMessages(windowSizeFlow: StateFlow<Int>): Flow<List<CompanionMessageEntity>> =
        windowSizeFlow.flatMapLatest { limit ->
            dao.observeRecentCompanionMessages(limit.coerceIn(DEFAULT_PAGE_SIZE, MAX_WINDOW_SIZE))
        }

    fun observeMessageCount(): Flow<Int> = dao.observeCompanionMessageCount()

    fun observePinnedMessages(): Flow<List<CompanionMessageEntity>> = dao.observePinnedCompanionMessages()

    fun observeStarredMessages(): Flow<List<CompanionMessageEntity>> = dao.observeStarredCompanionMessages()

    fun observeAllMemories(): Flow<List<MemoryNodeEntity>> = dao.observeAllMemoryNodes()

    suspend fun getAllMessages(): List<CompanionMessageEntity> = dao.getAllCompanionMessages()

    suspend fun getAllMemories(): List<MemoryNodeEntity> = dao.getAllMemoryNodes()

    suspend fun insertMessage(msg: CompanionMessageEntity): Long = dao.insertCompanionMessage(msg)

    suspend fun toggleMessageReaction(message: CompanionMessageEntity, emoji: String) {
        val next = toggleReactionCsv(message.reactionsCsv, emoji)
        dao.updateCompanionMessageReactions(message.id, next)
    }

    suspend fun setMessagePinned(id: Long, pinned: Boolean) = dao.updateCompanionMessagePinned(id, pinned)

    suspend fun setMessageStarred(id: Long, starred: Boolean) = dao.updateCompanionMessageStarred(id, starred)

    suspend fun searchMessages(query: String): List<CompanionMessageEntity> =
        if (query.trim().length < 2) emptyList() else dao.searchCompanionMessages(query.trim())

    suspend fun deleteMessage(msg: CompanionMessageEntity) = dao.deleteCompanionMessage(msg)

    suspend fun clearMessages() = dao.clearCompanionMessages()

    suspend fun saveMemoryWithDedup(
        settings: UserProfileSettings,
        category: String,
        content: String,
        tags: String = "",
        importance: Int = 5
    ) {
        MemoryVaultEngine.remember(
            dao = dao,
            nimClient = nimClient,
            settings = settings,
            category = category,
            content = content,
            tags = tags,
            importance = importance
        )
    }

    suspend fun recallHybridMemories(
        query: String,
        settings: UserProfileSettings,
        topK: Int = 24
    ): Pair<List<MemoryNodeEntity>, List<MemoryNodeEntity>> {
        val allMemories = dao.getAllMemoryNodes()
        val recalled = MemoryVaultEngine.recallRelevant(
            query = query,
            allMemories = allMemories,
            nimClient = nimClient,
            settings = settings,
            topK = topK
        )
        return allMemories to recalled
    }
}
