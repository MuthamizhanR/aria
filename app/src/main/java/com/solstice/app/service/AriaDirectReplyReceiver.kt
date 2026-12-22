package com.solstice.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.domain.AriaCharacterBible
import com.solstice.app.domain.AriaConversationEngine
import com.solstice.app.domain.AriaIdentityShield
import com.solstice.app.domain.AriaMoodEngine
import com.solstice.app.domain.CircadianEngine
import com.solstice.app.domain.MoodDiaryImporter
import com.solstice.app.domain.PersonaProfileEngine
import com.solstice.app.domain.PhoneUsageTracker
import com.solstice.app.domain.RelationshipRhythmEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles WhatsApp-style inline replies typed directly in the Android notification shade:
 * saves your reply, calls Nemotron 3 Ultra in the background, saves Aria's reply, and
 * immediately pops/buzzes her response back in the notification!
 */
class AriaDirectReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val bundle = RemoteInput.getResultsFromIntent(intent) ?: return
        val replyText = bundle.getCharSequence(AriaNotificationHelper.KEY_DIRECT_REPLY)?.toString()?.trim()
        if (replyText.isNullOrBlank()) return

        val app = context.applicationContext as? SolsticeApplication ?: return
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = app.database.dao()
                val settings = app.preferences.settings.value
                val profileId = settings.companionProfileId
                val companionName = settings.activeCompanionDisplayName
                val nowMs = System.currentTimeMillis()
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = nowMs,
                        isUser = true,
                        text = replyText,
                        modelUsed = "user",
                        emotionTag = "user",
                        companionProfileId = profileId
                    )
                )

                val initialLife = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, settings, nowMs)
                if (initialLife.isUnavailableForInstantReply) {
                    // Leave unread (grey ticks) while she is asleep or busy offline; she will batch-reply once awake/free
                    return@launch
                }

                com.solstice.app.domain.AriaLifeStateEngine.evaluateUserMessageEmotion(
                    context = app,
                    userText = replyText,
                    settings = settings
                )
                val lifeState = com.solstice.app.domain.AriaLifeStateEngine.computeSnapshot(app, settings, nowMs)
                if (lifeState.shouldLeaveOnRead) {
                    com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(app, profileId, nowMs)
                    com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, profileId, nowMs)
                    return@launch
                }

                com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(app, profileId, nowMs)
                com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, profileId, nowMs)

                val recentMessages = dao.getAllCompanionMessagesForProfile(profileId).takeLast(60)
                val recentMoods = dao.getAllMoodEntries().take(7)
                val recentSleep = dao.getAllSleepLogs().take(14)
                val recentTracks = dao.getAllMusicTracks().take(8)
                val phoneUsage = PhoneUsageTracker.readTodayUsage(app)
                val rhythm = RelationshipRhythmEngine.analyze(recentMessages)
                val circadian = CircadianEngine.analyze(
                    recentLogs = recentSleep,
                    latestMoodScore = recentMoods.firstOrNull()?.moodScore,
                    targetBedHour = settings.targetBedHour,
                    sunsetHour = settings.sunsetHour,
                    sunsetMinute = settings.sunsetMinute
                )
                val lowMood = MoodDiaryImporter.hasLowMoodStreak(recentMoods)
                val personaMode = PersonaProfileEngine.inferPersonaMode(settings, recentMessages, recentMoods, phoneUsage)
                val ariaMood = AriaMoodEngine.compute(phoneUsage, recentTracks, circadian, lowMood, personaMode)
                val recentMemories = dao.getRecentMemoryNodesForProfile(profileId, 80)
                val fbUser = runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser }.getOrNull()
                val effectiveEmail = fbUser?.email ?: settings.googleAccountEmail
                val effectiveVerified = fbUser?.isEmailVerified ?: (
                    effectiveEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.ARIA_OWNER_EMAIL, ignoreCase = true) ||
                        effectiveEmail.equals(com.solstice.app.data.cloud.AdminPrivilegeGuard.LUNA_OWNER_EMAIL, ignoreCase = true)
                    )
                val relProgress = com.solstice.app.domain.RelationshipProgressionEngine.loadLocal(
                    context = app,
                    uid = fbUser?.uid.orEmpty(),
                    companionId = profileId,
                    userEmail = effectiveEmail,
                    emailVerified = effectiveVerified,
                    adaptationSeed = ""
                )
                val openLoops = com.solstice.app.domain.CompanionOpenLoopEngine.recordUserText(app, profileId, replyText, nowMs)
                com.solstice.app.domain.CompanionIntelligenceEngine.recordUserTurn(app, profileId, replyText)
                val evoProfile = com.solstice.app.domain.CompanionIntelligenceEngine.loadProfile(app, profileId)
                val compZdt = java.time.Instant.ofEpochMilli(nowMs)
                    .atZone(com.solstice.app.domain.AriaLifeStateEngine.safeZoneId(lifeState.companionTimeZoneId))
                val directive = com.solstice.app.domain.CompanionIntelligenceEngine.classifySituation(
                    userMessage = replyText,
                    dominantEmotion = lifeState.dominantEmotion,
                    recentMessages = recentMessages
                )
                val dueLoop = com.solstice.app.domain.CompanionOpenLoopEngine.pickDueOpenLoop(openLoops, nowMs)
                val intelligenceBlock = com.solstice.app.domain.CompanionIntelligenceEngine.buildIntelligencePromptBlock(
                    userMessage = replyText,
                    companionName = companionName,
                    profileId = profileId,
                    dominantEmotion = lifeState.dominantEmotion,
                    recentMessages = recentMessages,
                    evolutionProfile = evoProfile,
                    companionLocalDate = compZdt.toLocalDate(),
                    companionLocalHour = compZdt.hour
                )
                val mentionMap = com.solstice.app.domain.ContextBudgetEngine.loadMentionCooldownMap(app, recentMemories)
                val budgetedMems = com.solstice.app.domain.ContextBudgetEngine.selectNovelMemories(
                    query = replyText,
                    rankedCandidates = recentMemories,
                    recentAssistantMessages = recentMessages,
                    lastMentionedMap = mentionMap,
                    nowMs = nowMs,
                    maxCount = 3
                )
                val characterContext = listOf(
                    AriaCharacterBible.buildCharacterContext(
                        recentMemories = budgetedMems.selectedMemories,
                        settings = settings,
                        lifeSnapshot = lifeState
                    ),
                    intelligenceBlock,
                    com.solstice.app.domain.CompanionOpenLoopEngine.formatPromptHint(dueLoop),
                    com.solstice.app.domain.AriaLifeStateEngine.buildPromptDirective(lifeState)
                ).filter { it.isNotBlank() }.joinToString("\n")

                val attempt = if (settings.hasDedicatedChatApi) {
                    app.nimClient.chatWithAria(
                        userMessage = replyText,
                        history = recentMessages.dropLast(1),
                        settings = settings,
                        personaMode = personaMode,
                        ariaMood = ariaMood,
                        rhythm = rhythm,
                        wholeLifeContext = "",
                        recalledMemories = budgetedMems.formattedPromptContext,
                        isLowMoodStreak = lowMood,
                        characterContext = characterContext,
                        situation = directive.situation,
                        isWifeUnlocked = relProgress.isWifeUnlocked
                    )
                } else Result.failure(IllegalStateException("no-key"))
                if (budgetedMems.selectedMemories.isNotEmpty()) {
                    com.solstice.app.domain.ContextBudgetEngine.markMemoriesMentioned(
                        context = app,
                        memoryIds = budgetedMems.selectedMemories.map { it.id },
                        nowMs = System.currentTimeMillis()
                    )
                }
                if (dueLoop != null && attempt.isSuccess) {
                    com.solstice.app.domain.CompanionOpenLoopEngine.markLoopAsked(app, profileId, dueLoop.id)
                }

                val raw = attempt.getOrNull()?.first.orEmpty()
                val modelUsed = attempt.getOrNull()?.second ?: "aria-local"
                val finalReply = AriaIdentityShield.sanitizeOutboundReply(
                    rawReply = raw,
                    userMessage = replyText,
                    userName = settings.userName,
                    personaMode = personaMode,
                    companionName = companionName,
                    isWifeUnlocked = relProgress.isWifeUnlocked,
                    fallbackGenerator = {
                        AriaConversationEngine.generateNaturalReply(
                            userMessage = replyText,
                            userName = settings.userName,
                            personaMode = personaMode,
                            ariaMood = ariaMood,
                            phoneUsage = phoneUsage,
                            recentTracks = recentTracks,
                            recentMessages = recentMessages,
                            recalledMemories = emptyList(),
                            companionName = companionName,
                            isWifeUnlocked = relProgress.isWifeUnlocked
                        )
                    }
                ).replace("||", "\n").trim()

                val replyTs = System.currentTimeMillis()
                dao.insertCompanionMessage(
                    CompanionMessageEntity(
                        timestampMs = replyTs,
                        isUser = false,
                        text = finalReply,
                        modelUsed = modelUsed,
                        emotionTag = lifeState.dominantEmotion.name.lowercase(),
                        companionProfileId = profileId
                    )
                )
                com.solstice.app.domain.AriaLifeStateEngine.markActiveChat(app, profileId, replyTs)
                com.solstice.app.domain.AriaLifeStateEngine.markMessagesReadByCompanion(app, profileId, replyTs)

                AriaNotificationHelper.postWhatsAppMessageNotification(app, companionName, finalReply)
            } finally {
                pending.finish()
            }
        }
    }
}
