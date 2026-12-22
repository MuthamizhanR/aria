package com.solstice.app.viewmodel.controllers

import android.content.Context
import com.solstice.app.data.cloud.SolsticeCloudRepository
import com.solstice.app.data.db.SolsticeDao
import com.solstice.app.domain.ZeroKnowledgeCloudSyncEngine
import com.solstice.app.service.MemoryEmbeddingBackfillWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Modular Zero-Knowledge Cloud Sync Controller extracted from SolsticeViewModel.
 * - Automatically restores encrypted chats & memories from Firestore on Google Sign-In.
 * - Debounces incremental encrypted tail-chunk uploads after chat turns so reinstalling
 *   or switching phones never loses a single message.
 * - Triggers background NIM vector embedding backfill after restores.
 */
class CloudSyncController(
    private val appContext: Context,
    private val dao: SolsticeDao,
    private val cloudRepository: SolsticeCloudRepository,
    private val scope: CoroutineScope,
    private val onStatusMessage: (String) -> Unit
) {
    private var deltaSyncJob: Job? = null

    fun autoRestoreOnSignIn(
        uid: String,
        email: String,
        profileId: String,
        customPassphrase: String
    ) {
        if (uid.isBlank()) return
        scope.launch(Dispatchers.IO) {
            val fetched = cloudRepository.fetchEncryptedSyncChunks(uid, profileId).getOrNull()
            if (fetched.isNullOrEmpty()) {
                // If cloud is empty yet local DB has history, seed cloud quietly in background
                val localCount = dao.getAllCompanionMessagesForProfile(profileId).size
                if (localCount > 0) {
                    syncFullProfileNow(uid, email, profileId, customPassphrase)
                }
                return@launch
            }
            val candidates = ZeroKnowledgeCloudSyncEngine.buildCandidatePassphrases(uid, email, customPassphrase)
            val merged = ZeroKnowledgeCloudSyncEngine.mergeDecryptedChunksIntoRoom(
                dao = dao,
                profileId = profileId,
                chunks = fetched,
                candidatePassphrases = candidates
            )
            if (merged.restoredMessages > 0 || merged.restoredMemories > 0) {
                onStatusMessage(
                    "Cloud synced: restored ${merged.restoredMessages} chats & ${merged.restoredMemories} memories automatically!"
                )
                MemoryEmbeddingBackfillWorker.scheduleBackfill(appContext, delayMinutes = 0L)
            }
        }
    }

    fun scheduleDeltaSync(
        uid: String,
        email: String,
        profileId: String,
        customPassphrase: String
    ) {
        if (uid.isBlank()) return
        deltaSyncJob?.cancel()
        deltaSyncJob = scope.launch(Dispatchers.IO) {
            delay(10_000L)
            val pass = ZeroKnowledgeCloudSyncEngine.deriveCloudSyncPassphrase(uid, email, customPassphrase)
            val messages = dao.getAllCompanionMessagesForProfile(profileId)
            val memories = dao.getAllMemoryNodesForProfile(profileId)
            val chunks = ZeroKnowledgeCloudSyncEngine.buildEncryptedChunksForProfile(
                profileId = profileId,
                messages = messages,
                memories = memories,
                passphrase = pass,
                onlyLatestChunk = true
            )
            cloudRepository.upsertEncryptedSyncChunks(uid, chunks)
        }
    }

    fun syncFullProfileAsync(
        uid: String,
        email: String,
        profileId: String,
        customPassphrase: String
    ) {
        if (uid.isBlank()) return
        scope.launch(Dispatchers.IO) {
            syncFullProfileNow(uid, email, profileId, customPassphrase)
        }
    }

    private suspend fun syncFullProfileNow(
        uid: String,
        email: String,
        profileId: String,
        customPassphrase: String
    ) {
        val pass = ZeroKnowledgeCloudSyncEngine.deriveCloudSyncPassphrase(uid, email, customPassphrase)
        val messages = dao.getAllCompanionMessagesForProfile(profileId)
        val memories = dao.getAllMemoryNodesForProfile(profileId)
        val chunks = ZeroKnowledgeCloudSyncEngine.buildEncryptedChunksForProfile(
            profileId = profileId,
            messages = messages,
            memories = memories,
            passphrase = pass,
            onlyLatestChunk = false
        )
        cloudRepository.upsertEncryptedSyncChunks(uid, chunks)
    }

    fun cancelPending() {
        deltaSyncJob?.cancel()
    }
}
