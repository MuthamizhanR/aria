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
    fun observePaginatedMessages(
        profileIdFlow: Flow<String>,
        windowSizeFlow: StateFlow<Int>
    ): Flow<List<CompanionMessageEntity>> =
        kotlinx.coroutines.flow.combine(profileIdFlow, windowSizeFlow) { profileId, limit ->
            profileId.trim().lowercase().ifBlank { "aria" } to limit.coerceIn(DEFAULT_PAGE_SIZE, MAX_WINDOW_SIZE)
        }.flatMapLatest { (profileId, limit) ->
            dao.observeRecentCompanionMessagesForProfile(profileId, limit)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeMessageCount(profileIdFlow: Flow<String>): Flow<Int> =
        profileIdFlow.flatMapLatest { profileId ->
            dao.observeCompanionMessageCountForProfile(profileId.trim().lowercase().ifBlank { "aria" })
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observePinnedMessages(profileIdFlow: Flow<String>): Flow<List<CompanionMessageEntity>> =
        profileIdFlow.flatMapLatest { profileId ->
            dao.observePinnedCompanionMessagesForProfile(profileId.trim().lowercase().ifBlank { "aria" })
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeStarredMessages(profileIdFlow: Flow<String>): Flow<List<CompanionMessageEntity>> =
        profileIdFlow.flatMapLatest { profileId ->
            dao.observeStarredCompanionMessagesForProfile(profileId.trim().lowercase().ifBlank { "aria" })
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeAllMemories(profileIdFlow: Flow<String>): Flow<List<MemoryNodeEntity>> =
        profileIdFlow.flatMapLatest { profileId ->
            dao.observeAllMemoryNodesForProfile(profileId.trim().lowercase().ifBlank { "aria" })
        }

    suspend fun getAllMessages(profileId: String = "aria"): List<CompanionMessageEntity> =
        dao.getAllCompanionMessagesForProfile(profileId.trim().lowercase().ifBlank { "aria" })

    suspend fun getAllMemories(profileId: String = "aria"): List<MemoryNodeEntity> =
        dao.getAllMemoryNodesForProfile(profileId.trim().lowercase().ifBlank { "aria" })

    suspend fun insertMessage(msg: CompanionMessageEntity): Long = dao.insertCompanionMessage(msg)

    suspend fun toggleMessageReaction(message: CompanionMessageEntity, emoji: String) {
        val next = toggleReactionCsv(message.reactionsCsv, emoji)
        dao.updateCompanionMessageReactions(message.id, next)
    }

    suspend fun setMessagePinned(id: Long, pinned: Boolean) = dao.updateCompanionMessagePinned(id, pinned)

    suspend fun setMessageStarred(id: Long, starred: Boolean) = dao.updateCompanionMessageStarred(id, starred)

    suspend fun searchMessages(profileId: String, query: String): List<CompanionMessageEntity> =
        if (query.trim().length < 2) emptyList()
        else dao.searchCompanionMessagesForProfile(profileId.trim().lowercase().ifBlank { "aria" }, query.trim())

    suspend fun deleteMessage(msg: CompanionMessageEntity) = dao.deleteCompanionMessage(msg)

    suspend fun clearMessages(profileId: String) =
        dao.clearCompanionMessagesForProfile(profileId.trim().lowercase().ifBlank { "aria" })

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
        val pid = settings.companionProfileId.trim().lowercase().ifBlank { "aria" }
        val allMemories = dao.getAllMemoryNodesForProfile(pid)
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
