package com.solstice.app.data.cloud

import android.content.Context
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.solstice.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Cloud Firestore repository backed by Solstice's dedicated named Firestore database.
 * Enforces owner-scoped paths, privacy consent gating for analytics & chat adaptation samples,
 * unique per-user adaptation seeds, and strictly verified admin-only Chain-of-Thought traces.
 */
class SolsticeCloudRepository(context: Context) {

    private val appContext: Context = context.applicationContext ?: context
    private val databaseId: String = runCatching {
        appContext.getString(R.string.firestore_database_id)
    }.getOrDefault("")

    private fun dbOrNull(): FirebaseFirestore? = FirebaseSafeRuntime.firestoreOrNull(appContext, databaseId)
    private fun authOrNull() = FirebaseSafeRuntime.authOrNull(appContext)

    private fun userDocRef(db: FirebaseFirestore, uid: String) = db.collection("users").document(uid)
    private fun companionsCol(db: FirebaseFirestore, uid: String) = userDocRef(db, uid).collection("companions")
    private fun telemetryCol(db: FirebaseFirestore, uid: String) = userDocRef(db, uid).collection("telemetry_events")
    private fun chatSamplesCol(db: FirebaseFirestore, uid: String) = userDocRef(db, uid).collection("chat_samples")
    private fun adminTracesCol(db: FirebaseFirestore) = db.collection("admin_traces")

    fun observeUserProfile(uid: String): Flow<UserAccountProfileDoc?> = callbackFlow {
        val db = dbOrNull()
        if (db == null) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val ref = userDocRef(db, uid)
        val listener = ref.addSnapshotListener { snapshot, error ->
            if (error != null) {
                FirestoreErrorHandler.logAndBuildMessage(error, OperationType.GET, ref.path)
                return@addSnapshotListener
            }
            val parsed = snapshot?.takeIf { it.exists() }?.let { snap ->
                UserAccountProfileDoc(
                    id = snap.id,
                    displayName = snap.getString("displayName").orEmpty(),
                    preferredName = snap.getString("preferredName").orEmpty(),
                    adaptationSeed = snap.getString("adaptationSeed").orEmpty(),
                    adaptationFingerprint = snap.getString("adaptationFingerprint").orEmpty(),
                    analyticsConsent = snap.getBoolean("analyticsConsent") ?: false,
                    chatAdaptationConsent = snap.getBoolean("chatAdaptationConsent") ?: false,
                    consentVersion = snap.getString("consentVersion").orEmpty().ifBlank { UserAccountProfileDoc.CURRENT_CONSENT_VERSION },
                    consentReviewed = snap.getBoolean("consentReviewed") ?: false,
                    createdAt = snap.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    updatedAt = snap.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                )
            }
            trySend(parsed)
        }
        awaitClose { listener.remove() }
    }

    suspend fun ensureUserProfileInitialized(
        uid: String,
        displayName: String,
        preferredName: String
    ): Result<UserAccountProfileDoc> {
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        val ref = userDocRef(db, uid)
        return try {
            val snap = ref.get().await()
            if (snap.exists()) {
                val existing = UserAccountProfileDoc(
                    id = snap.id,
                    displayName = snap.getString("displayName").orEmpty(),
                    preferredName = snap.getString("preferredName").orEmpty(),
                    adaptationSeed = snap.getString("adaptationSeed").orEmpty(),
                    adaptationFingerprint = snap.getString("adaptationFingerprint").orEmpty(),
                    analyticsConsent = snap.getBoolean("analyticsConsent") ?: false,
                    chatAdaptationConsent = snap.getBoolean("chatAdaptationConsent") ?: false,
                    consentVersion = snap.getString("consentVersion").orEmpty().ifBlank { UserAccountProfileDoc.CURRENT_CONSENT_VERSION },
                    consentReviewed = snap.getBoolean("consentReviewed") ?: false,
                    createdAt = snap.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    updatedAt = snap.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                )
                return Result.success(existing)
            }

            val seed = UserAdaptationSeedGenerator.generateNewSeed(uid)
            val fingerprint = UserAdaptationSeedGenerator.buildFingerprint(seed)
            val safeDisplay = displayName.trim().take(80)
            val safePreferred = preferredName.trim().take(60)
            val payload = mapOf<String, Any?>(
                "displayName" to safeDisplay,
                "preferredName" to safePreferred,
                "adaptationSeed" to seed,
                "adaptationFingerprint" to fingerprint,
                "analyticsConsent" to false,
                "chatAdaptationConsent" to false,
                "consentVersion" to UserAccountProfileDoc.CURRENT_CONSENT_VERSION,
                "consentReviewed" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(
                UserAccountProfileDoc(
                    id = uid,
                    displayName = safeDisplay,
                    preferredName = safePreferred,
                    adaptationSeed = seed,
                    adaptationFingerprint = fingerprint,
                    analyticsConsent = false,
                    chatAdaptationConsent = false,
                    consentVersion = UserAccountProfileDoc.CURRENT_CONSENT_VERSION,
                    consentReviewed = false
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.WRITE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun updatePrivacyConsent(
        uid: String,
        analyticsConsent: Boolean,
        chatAdaptationConsent: Boolean
    ): Result<Unit> {
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        val ref = userDocRef(db, uid)
        return try {
            val updates = mapOf<String, Any>(
                "analyticsConsent" to analyticsConsent,
                "chatAdaptationConsent" to chatAdaptationConsent,
                "consentVersion" to UserAccountProfileDoc.CURRENT_CONSENT_VERSION,
                "consentReviewed" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun updatePreferredName(uid: String, preferredName: String): Result<Unit> {
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        val ref = userDocRef(db, uid)
        return try {
            ref.update(
                mapOf(
                    "preferredName" to preferredName.trim().take(60),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.UPDATE, ref.path)
            Result.failure(e)
        }
    }

    fun observeCompanionStates(uid: String): Flow<Map<String, CompanionRelationshipDoc>> = callbackFlow {
        val db = dbOrNull()
        if (db == null) {
            trySend(emptyMap())
            close()
            return@callbackFlow
        }
        val col = companionsCol(db, uid)
        val listener = col.addSnapshotListener { snapshot, error ->
            if (error != null) {
                FirestoreErrorHandler.logAndBuildMessage(error, OperationType.LIST, col.path)
                return@addSnapshotListener
            }
            val map = snapshot?.documents.orEmpty().associate { snap ->
                val cid = snap.getString("companionId").orEmpty().ifBlank { snap.id }
                cid to CompanionRelationshipDoc(
                    id = snap.id,
                    companionId = cid,
                    stage = snap.getString("stage").orEmpty().ifBlank { "NEW_ACQUAINTANCE" },
                    bondScore = snap.getDouble("bondScore") ?: 0.0,
                    trustScore = snap.getDouble("trustScore") ?: 15.0,
                    warmthScore = snap.getDouble("warmthScore") ?: 15.0,
                    turnsCount = snap.getLong("turnsCount") ?: 0L,
                    proposalStatus = snap.getString("proposalStatus").orEmpty().ifBlank { "NONE" },
                    uniqueTraitVariant = snap.getString("uniqueTraitVariant").orEmpty(),
                    adaptationNotes = snap.getString("adaptationNotes").orEmpty(),
                    createdAt = snap.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    updatedAt = snap.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                )
            }
            trySend(map)
        }
        awaitClose { listener.remove() }
    }

    suspend fun upsertCompanionState(
        uid: String,
        doc: CompanionRelationshipDoc
    ): Result<Unit> {
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        val cid = doc.companionId.trim().lowercase().takeIf { it in listOf("aria", "luna", "nora") } ?: "aria"
        val ref = companionsCol(db, uid).document(cid)
        return try {
            val snap = ref.get().await()
            if (!snap.exists()) {
                val payload = mapOf<String, Any>(
                    "companionId" to cid,
                    "stage" to doc.stage,
                    "bondScore" to doc.bondScore.coerceIn(0.0, 200.0),
                    "trustScore" to doc.trustScore.coerceIn(0.0, 100.0),
                    "warmthScore" to doc.warmthScore.coerceIn(0.0, 100.0),
                    "turnsCount" to doc.turnsCount.coerceIn(0L, 1_000_000L),
                    "proposalStatus" to doc.proposalStatus,
                    "uniqueTraitVariant" to doc.uniqueTraitVariant.ifBlank { "default_${cid}" }.take(160),
                    "adaptationNotes" to doc.adaptationNotes.take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
            } else {
                val updates = mapOf<String, Any>(
                    "stage" to doc.stage,
                    "bondScore" to doc.bondScore.coerceIn(0.0, 200.0),
                    "trustScore" to doc.trustScore.coerceIn(0.0, 100.0),
                    "warmthScore" to doc.warmthScore.coerceIn(0.0, 100.0),
                    "turnsCount" to doc.turnsCount.coerceIn(0L, 1_000_000L),
                    "proposalStatus" to doc.proposalStatus,
                    "adaptationNotes" to doc.adaptationNotes.take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.WRITE, ref.path)
            Result.failure(e)
        }
    }

    /**
     * Records a privacy-compliant anonymized usage telemetry event ONLY if the user explicitly opted in.
     */
    suspend fun recordUsageTelemetryIfConsented(
        uid: String,
        profile: UserAccountProfileDoc?,
        eventType: String,
        companionId: String,
        situation: String,
        voiceMode: String,
        latencyMs: Long,
        adaptationDelta: Double
    ): Result<Unit> {
        if (profile?.analyticsConsent != true) return Result.success(Unit)
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        val eventId = "evt_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val ref = telemetryCol(db, uid).document(eventId)
        val safeCid = companionId.trim().lowercase().takeIf { it in listOf("aria", "luna", "nora", "system") } ?: "system"
        return try {
            val payload = mapOf<String, Any>(
                "eventType" to eventType.trim().ifBlank { "event" }.take(48),
                "companionId" to safeCid,
                "situation" to situation.trim().take(48),
                "voiceMode" to voiceMode.trim().take(32),
                "latencyMs" to latencyMs.coerceIn(0L, 120_000L),
                "adaptationDelta" to adaptationDelta.coerceIn(-10.0, 10.0),
                "createdAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    /**
     * Records a redacted chat adaptation sample ONLY if the user explicitly opted into chat adaptation.
     */
    suspend fun recordChatSampleIfConsented(
        uid: String,
        profile: UserAccountProfileDoc?,
        companionId: String,
        rawUserText: String,
        rawReplyText: String,
        situation: String,
        relationshipStage: String
    ): Result<Unit> {
        if (profile?.chatAdaptationConsent != true) return Result.success(Unit)
        val safeUser = UserAdaptationSeedGenerator.redactSensitiveTokens(rawUserText, 480)
        val safeReply = UserAdaptationSeedGenerator.redactSensitiveTokens(rawReplyText, 780)
        if (safeUser.isBlank() || safeReply.isBlank()) return Result.success(Unit)

        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        val sampleId = "smp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val ref = chatSamplesCol(db, uid).document(sampleId)
        val safeCid = companionId.trim().lowercase().takeIf { it in listOf("aria", "luna", "nora") } ?: "aria"
        return try {
            val payload = mapOf<String, Any>(
                "companionId" to safeCid,
                "userSnippet" to safeUser,
                "replySnippet" to safeReply,
                "situation" to situation.trim().take(48),
                "relationshipStage" to relationshipStage,
                "createdAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    /** GDPR / Play Policy right-to-erasure: deletes all user-owned telemetry & chat samples. */
    suspend fun deleteUserTelemetryAndChatSamples(uid: String): Result<Int> {
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        return try {
            var deleted = 0
            val telDocs = telemetryCol(db, uid).get().await()
            telDocs.documents.forEach { it.reference.delete().await(); deleted++ }
            val sampleDocs = chatSamplesCol(db, uid).get().await()
            sampleDocs.documents.forEach { it.reference.delete().await(); deleted++ }
            Result.success(deleted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.DELETE, "users/$uid/telemetry_and_samples")
            Result.failure(e)
        }
    }

    // ── STRICT ADMIN-ONLY CHAIN-OF-THOUGHT TRACES ─────────────────────────────────────────

    fun observeAdminTraces(limit: Long = 40): Flow<List<AdminReasoningTraceDoc>> = callbackFlow {
        val db = dbOrNull()
        val user = authOrNull()?.currentUser
        if (db == null || !AdminPrivilegeGuard.isVerifiedAdmin(user)) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val query = adminTracesCol(db)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit)
        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                FirestoreErrorHandler.logAndBuildMessage(error, OperationType.LIST, "admin_traces")
                return@addSnapshotListener
            }
            val list = snapshot?.documents.orEmpty().map { snap ->
                AdminReasoningTraceDoc(
                    id = snap.id,
                    companionId = snap.getString("companionId").orEmpty(),
                    modelUsed = snap.getString("modelUsed").orEmpty(),
                    question = snap.getString("question").orEmpty(),
                    chainOfThought = snap.getString("chainOfThought").orEmpty(),
                    reply = snap.getString("reply").orEmpty(),
                    whatsappDispatched = snap.getBoolean("whatsappDispatched") ?: false,
                    dispatchStatus = snap.getString("dispatchStatus").orEmpty(),
                    createdAt = snap.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                )
            }
            trySend(list)
        }
        awaitClose { listener.remove() }
    }

    suspend fun saveAdminReasoningTrace(
        companionId: String,
        modelUsed: String,
        question: String,
        chainOfThought: String,
        reply: String,
        whatsappDispatched: Boolean,
        dispatchStatus: String
    ): Result<String> {
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        val user = authOrNull()?.currentUser
        if (!AdminPrivilegeGuard.isVerifiedAdmin(user)) {
            return Result.failure(SecurityException("Admin privilege required"))
        }
        val traceId = "cot_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val ref = adminTracesCol(db).document(traceId)
        val safeCid = companionId.trim().lowercase().takeIf { it in listOf("aria", "luna", "nora") } ?: "aria"
        return try {
            val payload = mapOf<String, Any>(
                "companionId" to safeCid,
                "modelUsed" to modelUsed.trim().ifBlank { "unknown" }.take(120),
                "question" to question.trim().ifBlank { "(empty)" }.take(2000),
                "chainOfThought" to chainOfThought.trim().take(8000),
                "reply" to reply.trim().ifBlank { "(empty)" }.take(4000),
                "whatsappDispatched" to whatsappDispatched,
                "dispatchStatus" to dispatchStatus.trim().take(120),
                "createdAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
            Result.success(traceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    // ── ZERO-KNOWLEDGE ENCRYPTED CHAT & MEMORY CLOUD SYNC ─────────────────────────────────

    private fun encryptedSyncCol(db: FirebaseFirestore, uid: String) =
        userDocRef(db, uid).collection("encrypted_sync")

    suspend fun upsertEncryptedSyncChunks(
        uid: String,
        chunks: List<com.solstice.app.domain.CloudEncryptedSyncChunkDoc>
    ): Result<Int> {
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        if (chunks.isEmpty()) return Result.success(0)
        var uploaded = 0
        return try {
            for (chunk in chunks) {
                if (chunk.cipherEnvelope.length > 740_000) continue
                val ref = encryptedSyncCol(db, uid).document(chunk.chunkId)
                val payload = mapOf<String, Any>(
                    "companionId" to chunk.companionId.trim().lowercase(),
                    "chunkType" to chunk.chunkType,
                    "itemCount" to chunk.itemCount.coerceIn(0, 500),
                    "maxTimestampMs" to chunk.maxTimestampMs.coerceAtLeast(0L),
                    "cipherEnvelope" to chunk.cipherEnvelope,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
                uploaded++
            }
            Result.success(uploaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.WRITE, "users/$uid/encrypted_sync")
            Result.failure(e)
        }
    }

    suspend fun fetchEncryptedSyncChunks(
        uid: String,
        companionId: String
    ): Result<List<com.solstice.app.domain.CloudEncryptedSyncChunkDoc>> {
        val db = dbOrNull() ?: return Result.failure(IllegalStateException("Cloud sync unavailable"))
        val cid = companionId.trim().lowercase().ifBlank { "aria" }
        return try {
            val snap = encryptedSyncCol(db, uid)
                .whereEqualTo("companionId", cid)
                .get()
                .await()
            val list = snap.documents.mapNotNull { doc ->
                val cipher = doc.getString("cipherEnvelope").orEmpty()
                if (cipher.isBlank()) return@mapNotNull null
                com.solstice.app.domain.CloudEncryptedSyncChunkDoc(
                    chunkId = doc.id,
                    companionId = doc.getString("companionId").orEmpty().ifBlank { cid },
                    chunkType = doc.getString("chunkType").orEmpty().ifBlank { "messages" },
                    itemCount = (doc.getLong("itemCount") ?: 0L).toInt(),
                    maxTimestampMs = doc.getLong("maxTimestampMs") ?: 0L,
                    cipherEnvelope = cipher
                )
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.logAndBuildMessage(e, OperationType.LIST, "users/$uid/encrypted_sync")
            Result.failure(e)
        }
    }
}
