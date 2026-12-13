package com.solstice.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solstice.app.MainActivity
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.domain.AriaConversationEngine
import com.solstice.app.domain.AriaMoodEngine
import com.solstice.app.domain.CircadianEngine
import com.solstice.app.domain.MoodDiaryImporter
import com.solstice.app.domain.PersonaProfileEngine
import com.solstice.app.domain.PhoneUsageTracker
import com.solstice.app.domain.RelationshipRhythmEngine
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Spontaneous Background Companion — Aria randomly texts the user at natural intervals
 * asking if they've eaten, what they're doing, how they're feeling, reacting to their
 * phone usage and song history, or bringing up remembered past conversations.
 */
class ProactiveAriaWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SolsticeApplication ?: return Result.success()
        val settings = app.preferences.settings.value
        if (!settings.proactiveCheckInsEnabled) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        val now = LocalTime.now()
        val phoneUsage = PhoneUsageTracker.readTodayUsage(applicationContext)

        // Respect deep sleep hours (1 AM – 7 AM) unless the user is actively scrolling late at night
        if (now.hour in 1..6 && !phoneUsage.isLateNightScrolling) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        val dao = app.database.dao()
        val recentTracks = dao.getAllMusicTracks().take(8)
        val recentMessages = dao.getAllCompanionMessages().takeLast(60)
        val memories = dao.getRecentMemoryNodes(60)
        val recentSleep = dao.getAllSleepLogs().take(14)
        val recentMoods = dao.getAllMoodEntries().take(7)
        val pendingMeds = dao.getAllMedications().filter { it.active && !it.takenToday && !it.skippedToday }
        val rhythm = RelationshipRhythmEngine.analyze(recentMessages)

        // Favor natural free-time windows from Relationship Rhythm when quiet, while keeping random check-ins organic
        val inFreeWindow = RelationshipRhythmEngine.isInPreferredFreeWindow(rhythm, now.hour)
        if (!inFreeWindow && pendingMeds.isEmpty() && !phoneUsage.isHeavyScreenTime && kotlin.random.Random.nextInt(100) < 35) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        val circadian = CircadianEngine.analyze(
            recentLogs = recentSleep,
            latestMoodScore = recentMoods.firstOrNull()?.moodScore,
            targetBedHour = settings.targetBedHour,
            sunsetHour = settings.sunsetHour,
            sunsetMinute = settings.sunsetMinute
        )
        val lowMood = MoodDiaryImporter.hasLowMoodStreak(recentMoods)
        val personaMode = PersonaProfileEngine.inferPersonaMode(
            settings = settings,
            recentMessages = recentMessages,
            recentMoods = recentMoods,
            phoneUsage = phoneUsage
        )
        val ariaMood = AriaMoodEngine.compute(
            phoneUsage = phoneUsage,
            recentTracks = recentTracks,
            circadian = circadian,
            isLowMoodStreak = lowMood,
            personaMode = personaMode,
            now = now
        )

        val lastAnyMsgMs = recentMessages.lastOrNull()?.timestampMs ?: 0L
        val minutesSinceLastChat = if (lastAnyMsgMs > 0L) {
            (System.currentTimeMillis() - lastAnyMsgMs) / (1000L * 60L)
        } else 999L

        // NEVER interrupt an active conversation (within 45 mins) with a random weight or meal check-in!
        if (minutesSinceLastChat < 45L) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        val todayKey = java.time.LocalDate.now().toString()
        val latestScale = dao.getAllBodyMeasurements().firstOrNull()
        val weighedToday = latestScale?.dateKey == todayKey
        val needsWeighInCheck = !weighedToday && minutesSinceLastChat >= 120L && (now.hour in 7..11 || latestScale == null)
        val hasMealToday = dao.getAllMealLogs().any { it.dateKey == todayKey && it.calories > 0 }
        val needsMealCheck = !hasMealToday && minutesSinceLastChat >= 90L && now.hour >= 10

        val (tag, message) = AriaConversationEngine.generateSpontaneousText(
            userName = settings.userName,
            personaMode = personaMode,
            ariaMood = ariaMood,
            phoneUsage = phoneUsage,
            recentTracks = recentTracks,
            recentMessages = recentMessages,
            memories = memories,
            pendingMedicationName = pendingMeds.firstOrNull()?.name,
            needsWeighInCheck = needsWeighInCheck,
            needsMealCheck = needsMealCheck,
            now = now
        )

        val lastUserMsgMs = recentMessages.lastOrNull { it.isUser }?.timestampMs ?: 0L
        val hoursSinceUserTexted = if (lastUserMsgMs > 0L) {
            (System.currentTimeMillis() - lastUserMsgMs) / (1000L * 60L * 60L)
        } else 0L

        val finalMessage = when {
            hoursSinceUserTexted >= 12L && personaMode == com.solstice.app.domain.CompanionPersonaMode.UNCONDITIONAL_PARTNER ->
                "Hey love, it's been half a day without hearing from you—pick up my call for two minutes, I miss your face!"
            hoursSinceUserTexted >= 6L && personaMode == com.solstice.app.domain.CompanionPersonaMode.UNCONDITIONAL_PARTNER ->
                "Okay are you officially ignoring your wife today or did work kidnap you? Drop me one text so I know you're alive, love."
            else -> message
        }

        // Occasionally send a real Gemini TTS voice note (~25%) OR a fresh candid lifestyle photo (~22%)!
        val lifeSnapshot = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(applicationContext, now)
        if (lifeSnapshot.isAsleep) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        val roll = Random.nextInt(100)
        var finalStoredText = finalMessage
        var candidPhotoUri = ""

        if (roll < 25 && settings.geminiKeyPool.isNotEmpty()) {
            val vn = com.solstice.app.data.ai.AriaVoiceNoteEngine.generateVoiceNote(
                context = applicationContext,
                apiKeys = settings.geminiKeyPool,
                spokenScript = finalMessage,
                voiceName = settings.ariaVoiceName.ifBlank { "Leda" }
            )
            if (vn != null) {
                finalStoredText = com.solstice.app.data.ai.AriaVoiceNoteEngine.formatVoiceMessageText(
                    filePath = vn.filePath,
                    durationSec = vn.durationSec,
                    caption = ""
                )
            }
        } else if (roll in 25..46) {
            val (scenePrompt, sceneCaption) = com.solstice.app.data.ai.AriaPhotoMomentEngine.pickSpontaneousScene(
                hour = now.hour,
                activityHint = lifeSnapshot.currentActivity
            )
            val generatedPath = com.solstice.app.data.ai.AriaPhotoMomentEngine.generateMomentPhoto(
                context = applicationContext,
                apiKeys = settings.geminiKeyPool,
                sceneDescription = scenePrompt,
                companionProfileId = settings.companionProfileId
            )
            if (!generatedPath.isNullOrBlank()) {
                candidPhotoUri = generatedPath
                finalStoredText = sceneCaption
            }
        }

        dao.insertCompanionMessage(
            CompanionMessageEntity(
                timestampMs = System.currentTimeMillis(),
                isUser = false,
                text = finalStoredText,
                modelUsed = "aria-spontaneous",
                emotionTag = tag,
                imagePath = candidPhotoUri
            )
        )

        val shouldRingVideoCall = personaMode == com.solstice.app.domain.CompanionPersonaMode.UNCONDITIONAL_PARTNER &&
            now.hour in 8..23 &&
            (hoursSinceUserTexted >= 12L || (inFreeWindow && Random.nextInt(100) < 25))

        val senderLabel = if (settings.companionProfileId == "luna") "Luna" else "Aria"
        val notifPreview = when {
            finalStoredText.startsWith(com.solstice.app.data.ai.AriaVoiceNoteEngine.MARKER_PREFIX) -> "Voice message"
            candidPhotoUri.isNotBlank() -> "Photo · $finalStoredText"
            else -> finalStoredText
        }

        if (shouldRingVideoCall) {
            postIncomingCallNotification(applicationContext, notifPreview, settings.appLockEnabled, senderLabel)
        } else {
            AriaNotificationHelper.postWhatsAppMessageNotification(applicationContext, senderLabel, notifPreview)
        }

        // Schedule the next check-in at a fresh random delay so texts feel organic
        scheduleNextRandom(applicationContext)
        return Result.success()
    }

    private fun postIncomingCallNotification(
        context: Context,
        subtitle: String,
        isAppLocked: Boolean,
        senderName: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "aria_incoming_video_calls_v2"
        val ringtoneUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(channelId, "Solstice Calls", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(ringtoneUri, attrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 450L, 650L, 450L, 900L)
            }
            nm.createNotificationChannel(channel)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_incoming_call", true)
        }
        val pi = PendingIntent.getActivity(
            context, 1043, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(if (isAppLocked) "Incoming call · Solstice" else "Incoming voice call · $senderName")
            .setContentText(if (isAppLocked) "Unlock Solstice to answer" else subtitle.take(90))
            .setVisibility(if (isAppLocked) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(ringtoneUri)
            .setVibrate(longArrayOf(0L, 450L, 650L, 450L))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(1043, notif)
    }

    private fun postNotification(context: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "aria_whatsapp_messages_v2"
        val soundUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(channelId, "Aria Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(soundUri, attrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 220L, 120L, 220L)
            }
            nm.createNotificationChannel(channel)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSound(soundUri)
            .setVibrate(longArrayOf(0L, 220L, 120L, 220L))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(1042, notif)
    }

    companion object {
        private const val WORK_NAME = "solstice_proactive_aria_random"

        fun schedule(context: Context) {
            scheduleNextRandom(context, keepExisting = true)
        }

        fun scheduleNextRandom(context: Context, keepExisting: Boolean = false) {
            val randomMinutes = Random.nextLong(45L, 165L)
            val req = OneTimeWorkRequestBuilder<ProactiveAriaWorker>()
                .setInitialDelay(randomMinutes, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                if (keepExisting) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
                req
            )
        }

        /**
         * Schedules a shorter 12–22 min follow-up when the user leaves an active chat on seen
         * without ending the conversation ("bye" / "goodnight").
         */
        fun scheduleUnfinishedThreadFollowUp(context: Context) {
            val delayMinutes = Random.nextLong(12L, 23L)
            val req = OneTimeWorkRequestBuilder<ProactiveAriaWorker>()
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}
