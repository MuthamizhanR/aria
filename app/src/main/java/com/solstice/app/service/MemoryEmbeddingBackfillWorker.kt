package com.solstice.app.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solstice.app.SolsticeApplication
import com.solstice.app.domain.MemoryVaultEngine
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * Background Semantic Embedding Backfill Worker.
 * Silently embeds imported or older MemoryNodeEntity records that have empty `embeddingCsv`
 * in rate-limit-safe batches of 20 using NVIDIA NIM's embedding model (`nvidia/nemotron-3.5-embed-1b`),
 * unlocking true multi-year cosine similarity search across thousands of memories.
 */
class MemoryEmbeddingBackfillWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SolsticeApplication ?: return Result.success()
        val settings = app.preferences.settings.value
        if (!settings.hasAnyNimKey) return Result.success()

        val dao = app.database.dao()
        val pid = settings.companionProfileId.trim().lowercase().ifBlank { "aria" }
        val pending = dao.getUnembeddedMemoryNodes(pid, limit = 20)
        if (pending.isEmpty()) return Result.success()

        var embeddedCount = 0
        for (node in pending) {
            if (node.content.trim().length < 8) continue
            val vec = runCatching {
                app.nimClient.embedText("${node.category}: ${node.content}", settings)
            }.getOrDefault(emptyList())
            if (vec.isNotEmpty()) {
                dao.updateMemoryNode(node.copy(embeddingCsv = MemoryVaultEngine.encodeEmbeddingCsv(vec)))
                embeddedCount++
            }
            // Gentle pacing to stay well below NIM per-key RPM limits
            delay(350L)
        }

        // If more unembedded nodes remain, schedule another gentle follow-up batch
        if (embeddedCount > 0 && dao.getUnembeddedMemoryNodes(pid, limit = 1).isNotEmpty()) {
            scheduleBackfill(applicationContext, delayMinutes = 2L)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "solstice_memory_embedding_backfill_v1"

        fun scheduleBackfill(context: Context, delayMinutes: Long = 0L) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<MemoryEmbeddingBackfillWorker>()
                .setConstraints(constraints)
                .setInitialDelay(delayMinutes.coerceAtLeast(0L), TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, req)
        }
    }
}
