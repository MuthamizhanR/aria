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
data class SolsticeVaultSnapshot(
    val version: Int = 4,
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
    val customTrackerEntries: List<CustomTrackerEntryEntity> = emptyList()
)

@Serializable
private data class EncryptedEnvelope(
    val alg: String = "AES-256-GCM-PBKDF2",
    val saltB64: String,
    val ivB64: String,
    val cipherB64: String
)

/**
 * Zero-Knowledge AES-256-GCM Encrypted Google Drive Vault covering ALL Solstice
 * wellness modules (Meals, Workouts, openScale, Dosezy, Moodiary, Perfice, Sleep,
 * Rehab, Scans, Songs, Memories, and Aria Chat History).
 */
object EncryptedDriveVault {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val http = OkHttpClient()

    suspend fun exportEncryptedJson(dao: SolsticeDao, passphrase: String): String = withContext(Dispatchers.IO) {
        require(passphrase.length >= 6) { "Vault passphrase must be at least 6 characters." }
        val snapshot = SolsticeVaultSnapshot(
            version = 4,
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
            customTrackerEntries = dao.getAllCustomTrackerEntries()
        )
        val plainBytes = json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
        encryptEnvelope(plainBytes, passphrase)
    }

    suspend fun importEncryptedJson(dao: SolsticeDao, encryptedJson: String, passphrase: String): String =
        withContext(Dispatchers.IO) {
            require(passphrase.length >= 6) { "Enter your vault passphrase (min 6 chars) to decrypt." }
            val plainBytes = decryptEnvelope(encryptedJson, passphrase)
            val snapshot = json.decodeFromString<SolsticeVaultSnapshot>(plainBytes.toString(Charsets.UTF_8))

            dao.insertMemoryNodes(snapshot.memories)
            dao.insertMoodEntries(snapshot.moodEntries)
            snapshot.musicTracks.forEach { dao.insertMusicTrack(it) }
            snapshot.scans.forEach { dao.insertBodyScan(it) }
            snapshot.medications.forEach { dao.insertMedication(it) }
            snapshot.medicationLogs.forEach { dao.insertMedicationLog(it) }
            snapshot.rehabSessions.forEach { dao.insertRehabSession(it) }
            snapshot.sleepLogs.forEach { dao.insertSleepLog(it) }
            snapshot.focusSessions.forEach { dao.insertFocusSession(it) }
            snapshot.habits.forEach { dao.insertDailyHabit(it) }
            snapshot.messages.forEach { dao.insertCompanionMessage(it) }
            snapshot.feedPosts.forEach { dao.insertFeedPost(it) }
            snapshot.meals.forEach { dao.insertMealLog(it) }
            snapshot.workouts.forEach { dao.insertWorkoutLog(it) }
            snapshot.bodyMeasurements.forEach { dao.insertBodyMeasurement(it) }
            snapshot.customTrackers.forEach { dao.insertCustomTracker(it) }
            snapshot.customTrackerEntries.forEach { dao.insertCustomTrackerEntry(it) }

            "Restored ${snapshot.messages.size} chats, ${snapshot.meals.size} meals, ${snapshot.bodyMeasurements.size} weigh-ins, ${snapshot.moodEntries.size} diary notes & ${snapshot.memories.size} memories."
        }

    fun encryptRawSnapshotForTest(snapshot: SolsticeVaultSnapshot, passphrase: String): String {
        val plainBytes = json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
        return encryptEnvelope(plainBytes, passphrase)
    }

    fun decryptRawSnapshotForTest(encryptedJson: String, passphrase: String): SolsticeVaultSnapshot {
        val plainBytes = decryptEnvelope(encryptedJson, passphrase)
        return json.decodeFromString(plainBytes.toString(Charsets.UTF_8))
    }

    suspend fun writeEncryptedToUri(context: Context, uri: Uri, dao: SolsticeDao, passphrase: String): String =
        withContext(Dispatchers.IO) {
            val encrypted = exportEncryptedJson(dao, passphrase)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(encrypted.toByteArray(Charsets.UTF_8))
            } ?: error("Could not open Drive/file output stream")
            "Encrypted AES-256-GCM Solstice Vault saved! (${(encrypted.length / 1024).coerceAtLeast(1)} KB)"
        }

    suspend fun restoreEncryptedFromUri(context: Context, uri: Uri, dao: SolsticeDao, passphrase: String): String =
        withContext(Dispatchers.IO) {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: error("Could not read encrypted vault file")
            importEncryptedJson(dao, raw, passphrase)
        }

    suspend fun uploadToGoogleDriveApi(dao: SolsticeDao, passphrase: String, oauthToken: String): Result<String> =
        withContext(Dispatchers.IO) {
            if (oauthToken.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Connect Google Drive OAuth in Settings or use 'Save Vault to Drive (SAF)'.")
                )
            }
            runCatching {
                val encrypted = exportEncryptedJson(dao, passphrase)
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
                    "Synced encrypted Solstice Vault to Google Drive (${(encrypted.length / 1024).coerceAtLeast(1)} KB)."
                }
            }
        }

    suspend fun downloadFromGoogleDriveApi(dao: SolsticeDao, passphrase: String, oauthToken: String): Result<String> =
        withContext(Dispatchers.IO) {
            if (oauthToken.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Connect Google Drive OAuth in Settings or use 'Restore Vault (SAF)'.")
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
                importEncryptedJson(dao, encrypted, passphrase)
            }
        }

    private fun findExistingVaultFileId(oauthToken: String): String? {
        val listReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=name='solstice_digital_mind.vault'&orderBy=modifiedTime%20desc&pageSize=1")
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

    private fun decryptEnvelope(envelopeJson: String, passphrase: String): ByteArray {
        val env = json.decodeFromString<EncryptedEnvelope>(envelopeJson)
        val b64Dec = Base64.getDecoder()
        val salt = b64Dec.decode(env.saltB64)
        val iv = b64Dec.decode(env.ivB64)
        val cipherBytes = b64Dec.decode(env.cipherB64)
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherBytes)
    }
}
