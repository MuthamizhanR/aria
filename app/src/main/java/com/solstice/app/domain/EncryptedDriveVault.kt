package com.solstice.app.domain

import android.content.Context
import android.net.Uri
import java.util.Base64
import com.solstice.app.data.db.BodyMeasurementEntity
import com.solstice.app.data.db.BodyScanEntity
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.db.CustomTrackerEntity
import com.solstice.app.data.db.CustomTrackerEntryEntity
import com.solstice.app.data.db.DailyHabitEntity
import com.solstice.app.data.db.FeedPostEntity
import com.solstice.app.data.db.FocusSessionEntity
import com.solstice.app.data.db.MealLogEntity
import com.solstice.app.data.db.MedicationEntity
import com.solstice.app.data.db.MedicationLogEntity
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.MoodDiaryEntryEntity
import com.solstice.app.data.db.MusicTrackEntity
import com.solstice.app.data.db.RehabSessionEntity
import com.solstice.app.data.db.SleepLogEntity
import com.solstice.app.data.db.SolsticeDao
import com.solstice.app.data.db.WorkoutLogEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class SyncedProfileConfig(
    val userName: String = "Friend",
    val nimBaseUrl: String = "https://integrate.api.nvidia.com/v1",
    val nimApiKey: String = "",
    val nimApiKeys: String = "",
    val geminiApiKeys: String = "",
    val companionModel: String = SmartNimModelRouter.DEFAULT_PRIMARY_MODEL,
    val visionModel: String = SmartNimModelRouter.DEFAULT_VISION_MODEL,
    val smartModelRoutingEnabled: Boolean = false,
    val roundRobinEnabled: Boolean = true,
    val profileLifeConfigs: Map<String, com.solstice.app.data.prefs.CompanionProfileLifeSettings> = emptyMap(),
    val updateRepoSlug: String = ""
)

@Serializable
data class SolsticeVaultSnapshot(
    val version: Int = 5,
    val exportedAtMs: Long,
    val memories: List<MemoryNodeEntity> = emptyList(),
    val moodEntries: List<MoodDiaryEntryEntity> = emptyList(),
    val musicTracks: List<MusicTrackEntity> = emptyList(),
    val scans: List<BodyScanEntity> = emptyList(),
    val medications: List<MedicationEntity> = emptyList(),
    val medicationLogs: List<MedicationLogEntity> = emptyList(),
    val rehabSessions: List<RehabSessionEntity> = emptyList(),
    val sleepLogs: List<SleepLogEntity> = emptyList(),
    val focusSessions: List<FocusSessionEntity> = emptyList(),
    val habits: List<DailyHabitEntity> = emptyList(),
    val messages: List<CompanionMessageEntity> = emptyList(),
    val feedPosts: List<FeedPostEntity> = emptyList(),
    val meals: List<MealLogEntity> = emptyList(),
    val workouts: List<WorkoutLogEntity> = emptyList(),
    val bodyMeasurements: List<BodyMeasurementEntity> = emptyList(),
    val customTrackers: List<CustomTrackerEntity> = emptyList(),
    val customTrackerEntries: List<CustomTrackerEntryEntity> = emptyList(),
    val syncedConfig: SyncedProfileConfig? = null
)

@Serializable
private data class EncryptedEnvelope(
    val alg: String = "AES-256-GCM-PBKDF2",
    val saltB64: String,
    val ivB64: String,
    val cipherB64: String
)

class VaultPassphraseRequiredException(
    message: String = "This encrypted backup uses a custom passphrase or a different email. Enter the passphrase or Gmail you used when backing it up."
) : Exception(message)

data class VaultRestoreOutcome(
    val summary: String,
    val matchedPassphrase: String,
    val restoredMessagesCount: Int,
    val restoredMemoriesCount: Int,
    val restoredMoodsCount: Int,
    val decryptedWithEmail: String? = null
)

/**
 * Zero-Knowledge AES-256-GCM Encrypted Google Drive Vault covering ALL Solstice
 * wellness modules, Aria Chat History, Memories, AND Encrypted API Keys/Model Settings
 * for seamless cross-device sync (e.g., Tablet <-> OnePlus Nord 5).
 */
object EncryptedDriveVault {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }
    private val http = OkHttpClient()

    fun isEncryptedVaultJson(rawText: String): Boolean {
        val cleaned = rawText.trimStart('\uFEFF').trim()
        if (!cleaned.startsWith("{")) return false
        return cleaned.contains("\"cipherB64\"") && cleaned.contains("\"saltB64\"") && cleaned.contains("\"ivB64\"")
    }

    fun isPlaintextVaultSnapshotJson(rawText: String): Boolean {
        val cleaned = rawText.trimStart('\uFEFF').trim()
        if (!cleaned.startsWith("{")) return false
        return cleaned.contains("\"exportedAtMs\"") && (cleaned.contains("\"memories\"") || cleaned.contains("\"messages\""))
    }

    suspend fun exportEncryptedJson(
        dao: SolsticeDao,
        passphrase: String,
        settings: com.solstice.app.data.prefs.UserProfileSettings? = null
    ): String = withContext(Dispatchers.IO) {
        require(passphrase.length >= 6) { "Vault passphrase must be at least 6 characters." }
        val config = settings?.let {
            SyncedProfileConfig(
                userName = it.userName,
                nimBaseUrl = it.nimBaseUrl,
                nimApiKey = "",
                nimApiKeys = it.nimApiKeysRaw,
                geminiApiKeys = it.geminiApiKeysRaw,
                companionModel = it.companionModel,
                visionModel = it.visionModel,
                smartModelRoutingEnabled = it.smartModelRoutingEnabled,
                roundRobinEnabled = it.roundRobinEnabled,
                profileLifeConfigs = it.profileLifeConfigs,
                updateRepoSlug = it.updateRepoSlug
            )
        }
        val snapshot = SolsticeVaultSnapshot(
            version = 5,
            exportedAtMs = System.currentTimeMillis(),
            memories = dao.getAllMemoryNodes(),
            moodEntries = dao.getAllMoodEntries(),
            musicTracks = dao.getAllMusicTracks(),
            scans = dao.getAllBodyScans(),
            medications = dao.getAllMedications(),
            medicationLogs = dao.getAllMedicationLogs(),
            rehabSessions = dao.getAllRehabSessions(),
            sleepLogs = dao.getAllSleepLogs(),
            focusSessions = dao.getAllFocusSessions(),
            habits = dao.getAllDailyHabits(),
            messages = dao.getAllCompanionMessages(),
            feedPosts = dao.getAllFeedPosts(),
            meals = dao.getAllMealLogs(),
            workouts = dao.getAllWorkoutLogs(),
            bodyMeasurements = dao.getAllBodyMeasurements(),
            customTrackers = dao.getAllCustomTrackers(),
            customTrackerEntries = dao.getAllCustomTrackerEntries(),
            syncedConfig = config
        )
        val plainBytes = json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
        encryptEnvelope(plainBytes, passphrase)
    }

    suspend fun importEncryptedJson(
        dao: SolsticeDao,
        encryptedJson: String,
        passphrase: String,
        onRestoreConfig: ((SyncedProfileConfig) -> Unit)? = null
    ): String = importEncryptedJsonWithRecovery(
        dao = dao,
        rawContent = encryptedJson,
        candidatePassphrases = listOf(passphrase),
        defaultProfileId = "aria",
        onRestoreConfig = onRestoreConfig
    ).summary

    /**
     * Resilient vault restore that tries every candidate passphrase (custom, email-derived, legacy defaults)
     * AND gracefully handles unencrypted JSON vault exports, normalizing missing companionProfileId fields
     * from older v4/v5 backups so restored chats & memories appear immediately.
     */
    suspend fun importEncryptedJsonWithRecovery(
        dao: SolsticeDao,
        rawContent: String,
        candidatePassphrases: List<String>,
        defaultProfileId: String = "aria",
        onRestoreConfig: ((SyncedProfileConfig) -> Unit)? = null
    ): VaultRestoreOutcome = withContext(Dispatchers.IO) {
        val cleaned = rawContent.trimStart('\uFEFF').trim()
        require(cleaned.isNotBlank()) { "Selected backup file is empty." }

        val targetProfile = defaultProfileId.trim().lowercase().ifBlank { "aria" }
        var matchedPass = ""
        val plainJsonText: String = if (isEncryptedVaultJson(cleaned)) {
            val expandedCandidates = linkedSetOf<String>()
            candidatePassphrases.forEach { rawCand ->
                val trimmed = rawCand.trim()
                if (rawCand.length >= 6) expandedCandidates += rawCand
                if (trimmed.length >= 6) expandedCandidates += trimmed
                // If the user typed a Gmail address directly into recovery, also try its auto-derived vault key
                if (trimmed.contains("@") && !trimmed.startsWith("aria-drive-")) {
                    expandedCandidates += "aria-drive-${trimmed.lowercase()}"
                }
            }
            if (expandedCandidates.isEmpty()) {
                throw VaultPassphraseRequiredException()
            }

            // Parse JSON envelope & Base64-decode ONCE before trying candidate passphrases
            // to prevent 5x-10x memory spikes on large 10 MB+ vaults.
            val env = json.decodeFromString<EncryptedEnvelope>(cleaned)
            val b64Dec = Base64.getDecoder()
            val salt = b64Dec.decode(env.saltB64)
            val iv = b64Dec.decode(env.ivB64)
            val cipherBytes = b64Dec.decode(env.cipherB64)

            var decryptedBytes: ByteArray? = null
            var lastCryptoError: Throwable? = null
            for (candidate in expandedCandidates) {
                try {
                    decryptedBytes = decryptRawBytes(salt, iv, cipherBytes, candidate)
                    matchedPass = candidate
                    break
                } catch (e: Throwable) {
                    lastCryptoError = e
                }
            }
            if (decryptedBytes == null) {
                throw VaultPassphraseRequiredException(
                    "Could not decrypt this vault with saved keys (${lastCryptoError?.javaClass?.simpleName ?: "wrong passphrase"}). Enter the passphrase or Gmail address you used when saving this backup."
                )
            }
            decryptedBytes.toString(Charsets.UTF_8)
        } else if (isPlaintextVaultSnapshotJson(cleaned)) {
            cleaned
        } else {
            throw IllegalArgumentException("This file is not a Solstice vault backup. Use 'Import Memory' for plain chat/text exports.")
        }

        val snapshot = json.decodeFromString<SolsticeVaultSnapshot>(plainJsonText)

        val decryptedEmail = if (matchedPass.startsWith("aria-drive-") && matchedPass.contains("@")) {
            matchedPass.removePrefix("aria-drive-").trim().lowercase()
        } else null

        // Determine accurate target profile so Aria's legacy vaults are NEVER misfiled under Nora on fresh installs!
        val effectiveTargetProfile = when {
            decryptedEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.ARIA_OWNER_EMAIL, ignoreCase = true) -> "aria"
            decryptedEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.LUNA_OWNER_EMAIL, ignoreCase = true) -> "luna"
            matchedPass.startsWith("aria-solstice-auto-sync") -> "aria"
            else -> targetProfile
        }

        // Ensure every v4/v5 restored memory & message has a valid companionProfileId so it is NEVER hidden by profile filtering!
        val normalizedMemories = snapshot.memories.map { mem ->
            val pid = mem.companionProfileId.trim().lowercase().ifBlank { effectiveTargetProfile }
            mem.copy(companionProfileId = pid)
        }
        val normalizedMessages = snapshot.messages.map { msg ->
            val pid = msg.companionProfileId.trim().lowercase().ifBlank { effectiveTargetProfile }
            msg.copy(companionProfileId = pid)
        }

        // Batch-insert in chunks so restoring 10,000+ messages completes in <1 second without blocking UI/Room
        normalizedMemories.chunked(500).forEach { dao.insertMemoryNodes(it) }
        snapshot.moodEntries.chunked(500).forEach { dao.insertMoodEntries(it) }
        if (snapshot.musicTracks.isNotEmpty()) dao.insertMusicTracks(snapshot.musicTracks)
        if (snapshot.scans.isNotEmpty()) dao.insertBodyScans(snapshot.scans)
        if (snapshot.medications.isNotEmpty()) dao.insertMedications(snapshot.medications)
        if (snapshot.medicationLogs.isNotEmpty()) dao.insertMedicationLogs(snapshot.medicationLogs)
        if (snapshot.rehabSessions.isNotEmpty()) dao.insertRehabSessions(snapshot.rehabSessions)
        if (snapshot.sleepLogs.isNotEmpty()) dao.insertSleepLogs(snapshot.sleepLogs)
        if (snapshot.focusSessions.isNotEmpty()) dao.insertFocusSessions(snapshot.focusSessions)
        if (snapshot.habits.isNotEmpty()) dao.insertDailyHabits(snapshot.habits)
        normalizedMessages.chunked(500).forEach { dao.insertCompanionMessages(it) }
        if (snapshot.feedPosts.isNotEmpty()) dao.insertFeedPosts(snapshot.feedPosts)
        if (snapshot.meals.isNotEmpty()) dao.insertMealLogs(snapshot.meals)
        if (snapshot.workouts.isNotEmpty()) dao.insertWorkoutLogs(snapshot.workouts)
        if (snapshot.bodyMeasurements.isNotEmpty()) dao.insertBodyMeasurements(snapshot.bodyMeasurements)
        if (snapshot.customTrackers.isNotEmpty()) dao.insertCustomTrackers(snapshot.customTrackers)
        if (snapshot.customTrackerEntries.isNotEmpty()) dao.insertCustomTrackerEntries(snapshot.customTrackerEntries)

        val keysRestored = if (snapshot.syncedConfig != null && onRestoreConfig != null) {
            onRestoreConfig(snapshot.syncedConfig)
            " + API keys & model settings"
        } else ""

        val summary = "Restored ${normalizedMessages.size} chats, ${normalizedMemories.size} memories, ${snapshot.moodEntries.size} diary notes$keysRestored!"
        VaultRestoreOutcome(
            summary = summary,
            matchedPassphrase = matchedPass,
            restoredMessagesCount = normalizedMessages.size,
            restoredMemoriesCount = normalizedMemories.size,
            restoredMoodsCount = snapshot.moodEntries.size,
            decryptedWithEmail = decryptedEmail
        )
    }

    fun encryptRawSnapshotForTest(snapshot: SolsticeVaultSnapshot, passphrase: String): String {
        val plainBytes = json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
        return encryptEnvelope(plainBytes, passphrase)
    }

    fun decryptRawSnapshotForTest(encryptedJson: String, passphrase: String): SolsticeVaultSnapshot {
        val plainBytes = decryptEnvelope(encryptedJson, passphrase)
        return json.decodeFromString(plainBytes.toString(Charsets.UTF_8))
    }

    suspend fun writeEncryptedToUri(
        context: Context,
        uri: Uri,
        dao: SolsticeDao,
        passphrase: String,
        settings: com.solstice.app.data.prefs.UserProfileSettings? = null
    ): String =
        withContext(Dispatchers.IO) {
            val encrypted = exportEncryptedJson(dao, passphrase, settings)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(encrypted.toByteArray(Charsets.UTF_8))
            } ?: error("Could not open Drive/file output stream")
            "Synced encrypted vault (chats, memories & API keys · ${(encrypted.length / 1024).coerceAtLeast(1)} KB)!"
        }

    suspend fun restoreEncryptedFromUri(
        context: Context,
        uri: Uri,
        dao: SolsticeDao,
        passphrase: String,
        onRestoreConfig: ((SyncedProfileConfig) -> Unit)? = null
    ): String = restoreEncryptedFromUriWithRecovery(
        context = context,
        uri = uri,
        dao = dao,
        candidatePassphrases = listOf(passphrase),
        defaultProfileId = "aria",
        onRestoreConfig = onRestoreConfig
    ).summary

    suspend fun restoreEncryptedFromUriWithRecovery(
        context: Context,
        uri: Uri,
        dao: SolsticeDao,
        candidatePassphrases: List<String>,
        defaultProfileId: String = "aria",
        onRestoreConfig: ((SyncedProfileConfig) -> Unit)? = null
    ): VaultRestoreOutcome = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("Could not read encrypted vault file")
        importEncryptedJsonWithRecovery(
            dao = dao,
            rawContent = raw,
            candidatePassphrases = candidatePassphrases,
            defaultProfileId = defaultProfileId,
            onRestoreConfig = onRestoreConfig
        )
    }

    suspend fun exportChatTranscriptToUri(
        context: Context,
        uri: Uri,
        dao: SolsticeDao,
        userName: String
    ): String = withContext(Dispatchers.IO) {
        val messages = dao.getAllCompanionMessages().sortedBy { it.timestampMs }
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        val displayUser = userName.takeIf { it.isNotBlank() && it != "Friend" } ?: "Me"
        val transcript = buildString {
            appendLine("=== Aria & $displayUser — Chat Export (${messages.size} messages) ===")
            appendLine()
            messages.forEach { msg ->
                val ts = fmt.format(java.util.Date(msg.timestampMs))
                val sender = if (msg.isUser) displayUser else "Aria"
                appendLine("[$ts] $sender: ${msg.text}")
            }
        }
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(transcript.toByteArray(Charsets.UTF_8))
        } ?: error("Could not save chat export")
        "Exported ${messages.size} messages to chat transcript!"
    }

    data class LinkedVaultInfo(
        val isReachable: Boolean,
        val fileName: String,
        val providerLabel: String,
        val sizeBytes: Long
    )

    /**
     * Inspects a linked SAF document URI and verifies whether it is actually readable/persisted,
     * returning its real display name, file size, and whether it lives on Google Drive vs Device Storage.
     */
    fun inspectLinkedVaultUri(context: Context, uriString: String): LinkedVaultInfo {
        if (uriString.isBlank()) {
            return LinkedVaultInfo(false, "", "", 0L)
        }
        return runCatching {
            val uri = Uri.parse(uriString)
            val authority = uri.authority.orEmpty().lowercase()
            val providerLabel = when {
                authority.contains("docs.storage") || authority.contains("google") -> "Google Drive"
                authority.contains("externalstorage") || authority.contains("downloads") -> "Device Storage"
                else -> "Cloud / Storage"
            }
            var fileName = ""
            var sizeBytes = 0L
            var queried = false
            context.contentResolver.query(
                uri,
                arrayOf(
                    android.provider.OpenableColumns.DISPLAY_NAME,
                    android.provider.OpenableColumns.SIZE
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    queried = true
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) fileName = cursor.getString(nameIdx).orEmpty()
                    val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                }
            }
            val cleanName = fileName.ifBlank {
                uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "aria_sync_vault.json"
            }
            LinkedVaultInfo(
                isReachable = queried,
                fileName = cleanName,
                providerLabel = providerLabel,
                sizeBytes = sizeBytes
            )
        }.getOrElse {
            LinkedVaultInfo(false, "", "", 0L)
        }
    }

    suspend fun uploadToGoogleDriveApi(
        dao: SolsticeDao,
        passphrase: String,
        oauthToken: String,
        settings: com.solstice.app.data.prefs.UserProfileSettings? = null
    ): Result<String> =
        withContext(Dispatchers.IO) {
            if (oauthToken.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Google Drive OAuth token missing — authorize Drive or link a Drive file.")
                )
            }
            runCatching {
                val encrypted = exportEncryptedJson(dao, passphrase, settings)
                val existingId = findExistingVaultFileId(oauthToken)
                val req = if (existingId != null) {
                    Request.Builder()
                        .url("https://www.googleapis.com/upload/drive/v3/files/$existingId?uploadType=media")
                        .addHeader("Authorization", "Bearer $oauthToken")
                        .patch(encrypted.toRequestBody("application/octet-stream".toMediaType()))
                        .build()
                } else {
                    val metadata = """{"name":"solstice_digital_mind.vault","parents":["appDataFolder"]}"""
                    val body = MultipartBody.Builder()
                        .setType("multipart/related".toMediaType())
                        .addPart(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .addPart(encrypted.toRequestBody("application/octet-stream".toMediaType()))
                        .build()
                    Request.Builder()
                        .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
                        .addHeader("Authorization", "Bearer $oauthToken")
                        .post(body)
                        .build()
                }

                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Google Drive HTTP ${resp.code}: ${resp.message}")
                    "Synced encrypted Solstice Vault to Google Drive Cloud (${(encrypted.length / 1024).coerceAtLeast(1)} KB)."
                }
            }
        }

    suspend fun downloadFromGoogleDriveApi(
        dao: SolsticeDao,
        passphrase: String,
        oauthToken: String,
        onRestoreConfig: ((SyncedProfileConfig) -> Unit)? = null
    ): Result<String> = downloadFromGoogleDriveApiWithRecovery(
        dao = dao,
        candidatePassphrases = listOf(passphrase),
        oauthToken = oauthToken,
        defaultProfileId = "aria",
        onRestoreConfig = onRestoreConfig
    ).map { it.summary }

    suspend fun downloadFromGoogleDriveApiWithRecovery(
        dao: SolsticeDao,
        candidatePassphrases: List<String>,
        oauthToken: String,
        defaultProfileId: String = "aria",
        onRestoreConfig: ((SyncedProfileConfig) -> Unit)? = null
    ): Result<VaultRestoreOutcome> =
        withContext(Dispatchers.IO) {
            if (oauthToken.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Google Drive OAuth token missing — authorize Drive or restore a Drive file.")
                )
            }
            runCatching {
                val fileId = findExistingVaultFileId(oauthToken)
                    ?: error("No Solstice vault found in Google Drive appDataFolder yet.")
                val dlReq = Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
                    .addHeader("Authorization", "Bearer $oauthToken")
                    .get()
                    .build()
                val encrypted = http.newCall(dlReq).execute().use { resp ->
                    if (!resp.isSuccessful) error("Google Drive download HTTP ${resp.code}")
                    resp.body?.string().orEmpty()
                }
                importEncryptedJsonWithRecovery(
                    dao = dao,
                    rawContent = encrypted,
                    candidatePassphrases = candidatePassphrases,
                    defaultProfileId = defaultProfileId,
                    onRestoreConfig = onRestoreConfig
                )
            }
        }

    private fun findExistingVaultFileId(oauthToken: String): String? {
        val listReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=(name='solstice_digital_mind.vault'%20or%20name='aria_sync_vault.json')%20and%20trashed=false&orderBy=modifiedTime%20desc&pageSize=1")
            .addHeader("Authorization", "Bearer $oauthToken")
            .get()
            .build()
        return http.newCall(listReq).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            root["files"]?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 65536, 256)
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    private fun encryptEnvelope(plain: ByteArray, passphrase: String): String {
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plain)
        val b64Enc = Base64.getEncoder()
        return json.encodeToString(
            EncryptedEnvelope(
                saltB64 = b64Enc.encodeToString(salt),
                ivB64 = b64Enc.encodeToString(iv),
                cipherB64 = b64Enc.encodeToString(encrypted)
            )
        )
    }

    private fun decryptRawBytes(
        salt: ByteArray,
        iv: ByteArray,
        cipherBytes: ByteArray,
        passphrase: String
    ): ByteArray {
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherBytes)
    }

    private fun decryptEnvelope(envelopeJson: String, passphrase: String): ByteArray {
        val env = json.decodeFromString<EncryptedEnvelope>(envelopeJson)
        val b64Dec = Base64.getDecoder()
        return decryptRawBytes(
            salt = b64Dec.decode(env.saltB64),
            iv = b64Dec.decode(env.ivB64),
            cipherBytes = b64Dec.decode(env.cipherB64),
            passphrase = passphrase
        )
    }
}
