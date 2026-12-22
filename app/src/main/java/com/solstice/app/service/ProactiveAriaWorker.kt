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
        val nowMs = System.currentTimeMillis()
        val profileId = settings.companionProfileId
        val senderLabel = settings.activeCompanionDisplayName
        val lifeSnapshot = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(applicationContext, settings, nowMs)

        // Respect HER actual US timezone sleep & offline busy schedule (never text while she's asleep in New York/LA!)
        if (lifeSnapshot.isUnavailableForInstantReply) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        val phoneUsage = PhoneUsageTracker.readTodayUsage(applicationContext)
        val dao = app.database.dao()
        val recentTracks = dao.getAllMusicTracks().take(8)
        val recentMessages = dao.getAllCompanionMessagesForProfile(profileId).takeLast(60)
        val memories = dao.getRecentMemoryNodesForProfile(profileId, 60)
        val fbUser = runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser }.getOrNull()
        val effectiveEmail = fbUser?.email ?: settings.googleAccountEmail
        val effectiveVerified = fbUser?.isEmailVerified ?: (
            effectiveEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.ARIA_OWNER_EMAIL, ignoreCase = true) ||
                effectiveEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.LUNA_OWNER_EMAIL, ignoreCase = true)
            )
        val relProgress = com.solstice.app.domain.RelationshipProgressionEngine.loadLocal(
            context = applicationContext,
            uid = fbUser?.uid.orEmpty(),
            companionId = profileId,
            userEmail = effectiveEmail,
            emailVerified = effectiveVerified,
            adaptationSeed = ""
        )
        val recentSleep = dao.getAllSleepLogs().take(14)
        val recentMoods = dao.getAllMoodEntries().take(7)
        val pendingMeds = dao.getAllMedications().filter { it.active && !it.takenToday && !it.skippedToday }
        val rhythm = RelationshipRhythmEngine.analyze(recentMessages)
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

        // PRIORITY 1: If the user sent messages while she was asleep/offline, read them ALL now and reply directly!
        val lastReadMs = com.solstice.app.domain.AriaLifeStateEngine.getLastReadByCompanionMs(applicationContext, profileId)
        val unreadOffline = com.solstice.app.domain.AriaLifeStateEngine.findUnreadOfflineMessages(recentMessages, lastReadMs)
        if (unreadOffline.isNotEmpty()) {
            unreadOffline.forEach { msg ->
                com.solstice.app.domain.AriaLifeStateEngine.evaluateUserMessageEmotion(
                    context = applicationContext,
                    userText = msg.text,
                    hoursSinceLastUserMessage = 0L,
                    settings = settings
                )
            }
            val refreshedSnap = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(applicationContext, settings, nowMs)
            val batchPrompt = com.solstice.app.domain.AriaLifeStateEngine.buildOfflineCatchUpPrompt(unreadOffline, refreshedSnap)
            val charContext = com.solstice.app.domain.AriaCharacterBible.buildCharacterContext(
                recentMemories = memories.take(12),
                settings = settings,
                lifeSnapshot = refreshedSnap
            ) + "\n" + com.solstice.app.domain.AriaLifeStateEngine.buildPromptDirective(refreshedSnap)

            val wantsOfflineVoiceNote = unreadOffline.any {
                com.solstice.app.data.ai.AriaVoiceNoteEngine.isUserAskingForVoiceNote(it.text)
            }
            val fallbackReply = if (relProgress.isWifeUnlocked) {
                "Hey love, just saw your messages from while I was offline in ${refreshedSnap.cityName} — I'm up and free now, talk to me!"
            } else {
                "Hey! Just saw your messages from while I was offline in ${refreshedSnap.cityName} — I'm free now, what's up?"
            }
            val catchUpReply = if (settings.hasDedicatedChatApi) {
                app.nimClient.chatWithAria(
                    userMessage = batchPrompt,
                    history = recentMessages,
                    settings = settings,
                    personaMode = personaMode,
                    ariaMood = ariaMood,
                    rhythm = rhythm,
                    wholeLifeContext = "",
                    recalledMemories = memories.take(10).joinToString(" | ") { it.content.take(100) },
                    isLowMoodStreak = lowMood,
                    characterContext = charContext,
                    isRecordingVoiceNote = wantsOfflineVoiceNote,
                    isWifeUnlocked = relProgress.isWifeUnlocked
                ).getOrNull()?.first?.let { raw ->
                    com.solstice.app.domain.AriaIdentityShield.sanitizeOutboundReply(
                        rawReply = raw,
                        userMessage = unreadOffline.last().text,
                        userName = settings.userName,
                        personaMode = personaMode,
                        companionName = senderLabel,
                        isWifeUnlocked = relProgress.isWifeUnlocked,
                        fallbackGenerator = { fallbackReply }
                    ).replace("||", "\n").trim()
                } ?: fallbackReply
            } else {
                fallbackReply
            }

            var storedCatchUpText = catchUpReply
            if (wantsOfflineVoiceNote && settings.geminiKeyPool.isNotEmpty()) {
                val workerLocalTime = java.time.Instant.now()
                    .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(refreshedSnap.companionTimeZoneId))
                    .toLocalTime()
                val prosody = com.solstice.app.domain.VoiceProsodyDirector.buildProsodyPlan(
                    companionLocalTime = workerLocalTime,
                    dominantEmotion = refreshedSnap.dominantEmotion,
                    messageText = catchUpReply
                )
                val vn = com.solstice.app.data.ai.AriaVoiceNoteEngine.generateVoiceNote(
                    context = applicationContext,
                    apiKeys = settings.geminiKeyPool,
                    spokenScript = catchUpReply,
                    voiceName = settings.activeCompanionVoiceName,
                    prosodyInstruction = prosody.voiceNoteInstruction,
                    preferredModelId = settings.geminiLiveModel,
                    userName = settings.userName
                )
                if (vn != null) {
                    storedCatchUpText = com.solstice.app.data.ai.AriaVoiceNoteEngine.formatVoiceMessageText(
                        filePath = vn.filePath,
                        durationSec = vn.durationSec,
                        caption = catchUpReply
                    )
                }
            }

            val sentAt = System.currentTimeMillis()
            dao.insertCompanionMessage(
                CompanionMessageEntity(
                    timestampMs = sentAt,
                    isUser = false,
                    text = storedCatchUpText,
                    modelUsed = "aria-offline-catchup",
                    emotionTag = "natural",
                    companionProfileId = profileId
                )
            )
            com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(applicationContext, profileId, sentAt)
            com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(applicationContext, profileId, sentAt)
            AriaNotificationHelper.postWhatsAppMessageNotification(applicationContext, senderLabel, catchUpReply)
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        // Respect user's deep sleep hours (1 AM – 7 AM user local time) for spontaneous check-ins unless scrolling
        if (now.hour in 1..6 && !phoneUsage.isLateNightScrolling) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        // Favor natural free-time windows from Relationship Rhythm when quiet, while keeping random check-ins organic
        val inFreeWindow = RelationshipRhythmEngine.isInPreferredFreeWindow(rhythm, now.hour)
        if (!inFreeWindow && pendingMeds.isEmpty() && !phoneUsage.isHeavyScreenTime && kotlin.random.Random.nextInt(100) < 35) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        val lastAnyMsg = recentMessages.lastOrNull()
        val lastAnyMsgMs = lastAnyMsg?.timestampMs ?: 0L
        val minutesSinceLastChat = if (lastAnyMsgMs > 0L) {
            (System.currentTimeMillis() - lastAnyMsgMs) / (1000L * 60L)
        } else 999L

        // NEVER interrupt an active conversation (< 90 mins) or stack back-to-back spontaneous pings!
        val lastTwoFromCompanion = recentMessages.takeLast(2).let { it.size == 2 && it.all { m -> !m.isUser } }
        val lastWasSpontaneous = lastAnyMsg?.modelUsed == "aria-spontaneous" || lastAnyMsg?.modelUsed == "aria-spontaneous-ai"
        if (minutesSinceLastChat < 90L || (lastWasSpontaneous && minutesSinceLastChat < 240L) || (lastTwoFromCompanion && minutesSinceLastChat < 180L)) {
            scheduleNextRandom(applicationContext)
            return Result.success()
        }

        val todayKey = java.time.LocalDate.now().toString()
        val latestScale = dao.getAllBodyMeasurements().firstOrNull()
        val weighedToday = latestScale?.dateKey == todayKey
        val needsWeighInCheck = !weighedToday && minutesSinceLastChat >= 180L && (now.hour in 7..11 || latestScale == null)
        val hasMealToday = dao.getAllMealLogs().any { it.dateKey == todayKey && it.calories > 0 }
        val needsMealCheck = !hasMealToday && minutesSinceLastChat >= 150L && now.hour >= 13

        val lastUserMsgMs = recentMessages.lastOrNull { it.isUser }?.timestampMs ?: 0L
        val hoursSinceUserTexted = if (lastUserMsgMs > 0L) {
            (System.currentTimeMillis() - lastUserMsgMs) / (1000L * 60L * 60L)
        } else 0L

        val (fallbackTag, fallbackMessage) = AriaConversationEngine.generateSpontaneousText(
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
            now = now,
            companionName = senderLabel,
            isWifeUnlocked = relProgress.isWifeUnlocked
        )

        val compZdt = java.time.Instant.ofEpochMilli(nowMs)
            .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeSnapshot.companionTimeZoneId))
        val evoProfile = com.solstice.app.domain.CompanionIntelligenceEngine.loadProfile(applicationContext, profileId)
        val activeLoops = com.solstice.app.domain.CompanionOpenLoopEngine.loadLoops(applicationContext, profileId)
        val dueLoop = com.solstice.app.domain.CompanionOpenLoopEngine.pickDueOpenLoop(activeLoops, nowMs)
        val saturationGuard = com.solstice.app.domain.CompanionIntelligenceEngine.analyzeSaturation(recentMessages).promptGuardrail
        val dailyArc = com.solstice.app.domain.CompanionIntelligenceEngine.getDailyLifeMicroArc(
            profileId = profileId,
            localDate = compZdt.toLocalDate(),
            localHour = compZdt.hour
        )
        val evoDirective = com.solstice.app.domain.CompanionIntelligenceEngine.buildEvolutionDirective(evoProfile, senderLabel)

        val mentionMap = com.solstice.app.domain.ContextBudgetEngine.loadMentionCooldownMap(applicationContext, memories)
        val budgetedSpontaneous = com.solstice.app.domain.ContextBudgetEngine.selectNovelMemories(
            query = dueLoop?.summary ?: recentTracks.firstOrNull()?.title ?: "today",
            rankedCandidates = memories,
            recentAssistantMessages = recentMessages,
            lastMentionedMap = mentionMap,
            nowMs = nowMs,
            maxCount = 2
        )

        val lifeEventContext = listOf(
            com.solstice.app.domain.AriaCharacterBible.buildCharacterContext(
                recentMemories = budgetedSpontaneous.selectedMemories,
                settings = settings,
                lifeSnapshot = lifeSnapshot
            ),
            dailyArc.promptLine,
            evoDirective,
            saturationGuard,
            com.solstice.app.domain.CompanionOpenLoopEngine.formatPromptHint(dueLoop),
            com.solstice.app.domain.AriaLifeStateEngine.buildPromptDirective(lifeSnapshot)
        ).filter { it.isNotBlank() }.joinToString("\n")

        val llmAttempt = if (settings.hasDedicatedChatApi) {
            app.nimClient.generateSpontaneousCheckIn(
                history = recentMessages,
                settings = settings,
                personaMode = personaMode,
                ariaMood = ariaMood,
                rhythm = rhythm,
                lifeSnapshot = lifeSnapshot,
                recalledMemories = budgetedSpontaneous.formattedPromptContext,
                recentTrackTitle = recentTracks.firstOrNull()?.title,
                hoursSinceUserTexted = hoursSinceUserTexted,
                characterContext = lifeEventContext
            )
        } else kotlin.Result.failure(IllegalStateException("no-key"))
        if (llmAttempt.isSuccess && dueLoop != null) {
            com.solstice.app.domain.CompanionOpenLoopEngine.markLoopAsked(applicationContext, profileId, dueLoop.id)
        }
        if (llmAttempt.isSuccess && budgetedSpontaneous.selectedMemories.isNotEmpty()) {
            com.solstice.app.domain.ContextBudgetEngine.markMemoriesMentioned(
                context = applicationContext,
                memoryIds = budgetedSpontaneous.selectedMemories.map { it.id },
                nowMs = System.currentTimeMillis()
            )
        }

        val llmClean = llmAttempt.getOrNull()?.first?.let { raw ->
            com.solstice.app.domain.AriaIdentityShield.sanitizeOutboundReply(
                rawReply = raw,
                userMessage = "",
                userName = settings.userName,
                personaMode = personaMode,
                companionName = senderLabel,
                isWifeUnlocked = relProgress.isWifeUnlocked,
                fallbackGenerator = { fallbackMessage }
            ).replace("||", " ").trim()
        }.orEmpty()

        val tag = if (llmClean.isNotBlank()) "spontaneous_live" else fallbackTag
        val finalMessage = llmClean.ifBlank { fallbackMessage }

        val roll = Random.nextInt(100)
        var finalStoredText = finalMessage
        val candidPhotoUri = ""

        if (roll < 22 && settings.geminiKeyPool.isNotEmpty()) {
            val workerLocalTime = java.time.Instant.now()
                .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeSnapshot.companionTimeZoneId))
                .toLocalTime()
            val prosody = com.solstice.app.domain.VoiceProsodyDirector.buildProsodyPlan(
                companionLocalTime = workerLocalTime,
                dominantEmotion = lifeSnapshot.dominantEmotion,
                messageText = finalMessage
            )
            val vn = com.solstice.app.data.ai.AriaVoiceNoteEngine.generateVoiceNote(
                context = applicationContext,
                apiKeys = settings.geminiKeyPool,
                spokenScript = finalMessage,
                voiceName = settings.activeCompanionVoiceName,
                prosodyInstruction = prosody.voiceNoteInstruction,
                preferredModelId = settings.geminiLiveModel,
                userName = settings.userName
            )
            if (vn != null) {
                finalStoredText = com.solstice.app.data.ai.AriaVoiceNoteEngine.formatVoiceMessageText(
                    filePath = vn.filePath,
                    durationSec = vn.durationSec,
                    caption = ""
                )
            }
        }

        val sentAt = System.currentTimeMillis()
        dao.insertCompanionMessage(
            CompanionMessageEntity(
                timestampMs = sentAt,
                isUser = false,
                text = finalStoredText,
                modelUsed = "aria-spontaneous",
                emotionTag = tag,
                imagePath = candidPhotoUri,
                companionProfileId = profileId
            )
        )
        // Always update lastActiveMs so her "last seen" is 100% truthful and matches every message she sends!
        com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(applicationContext, profileId, sentAt)

        val shouldRingVideoCall = personaMode == com.solstice.app.domain.CompanionPersonaMode.UNCONDITIONAL_PARTNER &&
            now.hour in 8..23 &&
            (hoursSinceUserTexted >= 12L || (inFreeWindow && Random.nextInt(100) < 25))

        val notifPreview = when {
            finalStoredText.startsWith(com.solstice.app.data.ai.AriaVoiceNoteEngine.MARKER_PREFIX) -> "Voice message"
            candidPhotoUri.isNotBlank() -> "Photo · $finalStoredText"
            else -> finalStoredText
        }

        if (shouldRingVideoCall) {
            AriaWakeUpWorker.postNativeIncomingCallNotification(
                context = applicationContext,
                companionName = senderLabel,
                subtitle = notifPreview,
                isAppLocked = settings.appLockEnabled
            )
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
