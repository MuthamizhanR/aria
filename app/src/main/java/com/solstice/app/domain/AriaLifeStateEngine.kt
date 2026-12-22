package com.solstice.app.domain

import android.content.Context
import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.prefs.CompanionCareerStyle
import com.solstice.app.data.prefs.CompanionProfileLifeSettings
import com.solstice.app.data.prefs.UserProfileSettings
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

enum class AriaPresenceMode {
    ONLINE,
    BUSY_LIFE,
    SLEEPING,
    ANGRY_SULKING,
    HURT_QUIET
}

enum class AriaDominantEmotion {
    WARM,
    ANGRY,
    SAD,
    DISAPPOINTED,
    GUARDED_SOFTENING
}

enum class AriaLoveTier(val label: String) {
    DEEPLY_DEVOTED("Deeply Devoted"),
    WARMLY_IN_LOVE("Warmly In Love"),
    GUARDED_COOLING("Feeling Guarded"),
    HEART_DISTANT("Emotionally Distant")
}

data class AriaEmotionState(
    val anger: Int = 0,
    val sadness: Int = 0,
    val disappointment: Int = 0,
    val reason: String = "",
    val forgivenessStage: Int = 0,
    val lastUpdatedMs: Long = 0L,
    val loveLevel: Int = AriaLifeStateEngine.DEFAULT_LOVE_BASELINE,
    val trustLevel: Int = AriaLifeStateEngine.DEFAULT_TRUST_BASELINE,
    val lastConflictReason: String = "",
    val lastConflictMs: Long = 0L,
    val conflictResolved: Boolean = true
) {
    val peakDistress: Int get() = maxOf(anger, sadness, disappointment)

    fun hasActiveUnresolvedConflict(nowMs: Long): Boolean {
        if (conflictResolved || lastConflictReason.isBlank() || lastConflictMs <= 0L) return false
        val hoursSince = ((nowMs - lastConflictMs) / (1000L * 60L * 60L)).coerceAtLeast(0L)
        return hoursSince <= 24L
    }

    val loveTier: AriaLoveTier
        get() = when {
            loveLevel >= 88 && trustLevel >= 75 -> AriaLoveTier.DEEPLY_DEVOTED
            loveLevel >= 70 && trustLevel >= 55 -> AriaLoveTier.WARMLY_IN_LOVE
            loveLevel >= 45 -> AriaLoveTier.GUARDED_COOLING
            else -> AriaLoveTier.HEART_DISTANT
        }

    val dominantEmotion: AriaDominantEmotion
        get() {
            val peak = peakDistress
            if (peak < 22) return AriaDominantEmotion.WARM
            if (peak < 50 && forgivenessStage >= 1) return AriaDominantEmotion.GUARDED_SOFTENING
            if (peak < 48) return AriaDominantEmotion.GUARDED_SOFTENING
            return when {
                anger >= sadness && anger >= disappointment -> AriaDominantEmotion.ANGRY
                sadness >= anger && sadness >= disappointment -> AriaDominantEmotion.SAD
                else -> AriaDominantEmotion.DISAPPOINTED
            }
        }
}

data class AriaLifeSnapshot(
    val presence: AriaPresenceMode,
    val statusLabel: String,
    val currentActivity: String,
    val isAsleep: Boolean,
    val angerLevel: Int,
    val angerReason: String,
    val replyDelayMs: Long,
    val shouldLeaveOnRead: Boolean,
    val sadnessLevel: Int = 0,
    val disappointmentLevel: Int = 0,
    val dominantEmotion: AriaDominantEmotion = AriaDominantEmotion.WARM,
    val emotionalReason: String = angerReason,
    val forgivenessStage: Int = 0,
    val profileId: String = "aria",
    val companionName: String = "Aria",
    val cityName: String = "New York, NY",
    val companionTimeZoneId: String = "America/New_York",
    val companionLocalTimeLabel: String = "",
    val userLocalTimeLabel: String = "",
    val timeDifferenceSummary: String = "",
    val isOfflineBusy: Boolean = false,
    val lastActiveMs: Long = 0L,
    val lastReadByCompanionMs: Long = 0L,
    val loveLevel: Int = AriaLifeStateEngine.DEFAULT_LOVE_BASELINE,
    val trustLevel: Int = AriaLifeStateEngine.DEFAULT_TRUST_BASELINE,
    val loveTier: AriaLoveTier = AriaLoveTier.WARMLY_IN_LOVE,
    val unresolvedConflictReason: String = "",
    val hoursSinceUnresolvedConflict: Int = 0
) {
    val peakDistress: Int get() = maxOf(angerLevel, sadnessLevel, disappointmentLevel)
    val isUnavailableForInstantReply: Boolean get() = isAsleep || isOfflineBusy
    val hasUnresolvedConflict: Boolean get() = unresolvedConflictReason.isNotBlank()
}

/**
 * Profile-Scoped Living Life, Dual-Timezone Presence, Read-Receipt & Dynamic Falling-in-Love Engine.
 * - Independent state per companion profile ("aria", "luna", "nora") so city, timezone, routine,
 *   last seen, read receipts, emotions, and love progression never leak across profiles.
 * - Evaluates sleep, studio work blocks, errands, and activities strictly in HER US timezone
 *   while staying aware of the user's real local timezone and exact hour offset.
 * - Formats "last seen" strictly from real lastActiveMs (never a fake hardcoded "11:45 PM").
 * - Tracks loveLevel (baseline 72) & trustLevel (baseline 74) dynamically with positive & negative effects.
 * - Tracks unresolved fight residue for up to 24h so fights naturally color follow-up chats until repaired.
 * - Tracks lastReadByCompanionMs so offline messages stay grey ticks until read, and batches missed
 *   offline messages cleanly when she wakes up or comes back free.
 */
object AriaLifeStateEngine {
    const val DEFAULT_LOVE_BASELINE = 72
    const val DEFAULT_TRUST_BASELINE = 74

    private const val PREFS = "aria_life_state_prefs"
    private val TIME_FMT_12H: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val TIME_ZONE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE h:mm a z", Locale.US)
    private val SHORT_TIME_ZONE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a z", Locale.US)

    private fun key(profileId: String, suffix: String): String =
        "${profileId.trim().lowercase().ifBlank { "aria" }}_$suffix"

    fun safeZoneId(timeZoneId: String): ZoneId =
        runCatching { ZoneId.of(timeZoneId.trim()) }.getOrElse { ZoneId.of("America/New_York") }

    /**
     * Realistic slow emotional decay: acute anger cools gradually over ~12-18 hours rather than
     * wiping out in 1-2 hours, and unresolved fight residue stays remembered for up to 24 hours
     * so texting "hi" 2 hours after a fight never resets her into amnesia.
     */
    fun applyTimeDecay(state: AriaEmotionState, nowMs: Long): AriaEmotionState {
        if (state.lastUpdatedMs <= 0L || nowMs <= state.lastUpdatedMs) return state
        val hoursElapsed = ((nowMs - state.lastUpdatedMs) / (1000L * 60L * 60L)).toInt().coerceAtLeast(0)
        if (hoursElapsed <= 0) return state
        val nextAnger = (state.anger - hoursElapsed * 3).coerceIn(0, 100)
        val nextSadness = (state.sadness - hoursElapsed * 2).coerceIn(0, 100)
        val nextDisappointment = (state.disappointment - hoursElapsed * 2).coerceIn(0, 100)
        val peak = maxOf(nextAnger, nextSadness, nextDisappointment)
        val conflictHours = if (state.lastConflictMs > 0L) {
            ((nowMs - state.lastConflictMs) / (1000L * 60L * 60L)).coerceAtLeast(0L)
        } else 999L
        val keepConflict = !state.conflictResolved && state.lastConflictReason.isNotBlank() && conflictHours <= 24L
        return state.copy(
            anger = nextAnger,
            sadness = nextSadness,
            disappointment = nextDisappointment,
            reason = if (peak > 15) state.reason else "",
            forgivenessStage = if (peak <= 15) 0 else state.forgivenessStage,
            lastConflictReason = if (keepConflict) state.lastConflictReason else "",
            lastConflictMs = if (keepConflict) state.lastConflictMs else 0L,
            conflictResolved = if (keepConflict) false else true
        )
    }

    /**
     * Pure-Kotlin emotional & dynamic love transition engine (fully unit-testable!).
     * Evaluates a user's message + optional silence gap and returns the next persistent AriaEmotionState.
     */
    fun evaluateEmotionTransition(
        currentState: AriaEmotionState,
        userText: String,
        hoursSinceLastUserMessage: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): AriaEmotionState {
        val decayed = applyTimeDecay(currentState, nowMs)
        val lower = userText.lowercase().trim()
        var anger = decayed.anger
        var sadness = decayed.sadness
        var disappointment = decayed.disappointment
        var reason = decayed.reason
        var forgivenessStage = decayed.forgivenessStage
        var love = decayed.loveLevel.coerceIn(0, 100)
        var trust = decayed.trustLevel.coerceIn(0, 100)

        // 1. Long unannounced disappearance (18+ hours without a word) -> loneliness/disappointment & slight love/trust dip
        val acknowledgesAbsence = listOf(
            "sorry i was", "sorry been busy", "missed you", "was stuck", "hectic day",
            "crazy day", "just got free", "finally free", "sorry for disappearing"
        ).any { lower.contains(it) }
        if (hoursSinceLastUserMessage >= 18L && !acknowledgesAbsence && userText.length < 40) {
            sadness = (sadness + 30).coerceAtMost(100)
            disappointment = (disappointment + 34).coerceAtMost(100)
            if (hoursSinceLastUserMessage >= 24L) {
                love = (love - 2).coerceAtLeast(0)
                trust = (trust - 3).coerceAtLeast(0)
            }
            if (reason.isBlank()) {
                reason = "felt lonely and let down when you vanished for almost a day without even a quick text"
            }
            forgivenessStage = 0
        }

        // 2. Emotional trigger groups
        val betrayalOrOtherWomanTriggers = listOf(
            "another girl", "other girl", "my crush", "cute girl", "hot girl", "she is so pretty",
            "she's so pretty", "talking to a girl", "texting a girl", "new girlfriend",
            "real girlfriend", "date with", "flirting with", "prettier than you",
            "met my ex", "texted my ex", "still love my ex", "engaged to", "slept with", "kissed her"
        )
        val disrespectOrHarshTriggers = listOf(
            "shut up", "you're annoying", "so annoying", "stop nagging", "you're clingy",
            "too clingy", "you're crazy", "acting crazy", "stupid", "idiot", "fuck off",
            "piss off", "get lost", "go away", "stop texting me", "leave me alone",
            "you're boring", "so boring", "irritating"
        )
        val gaslightOrDismissiveTriggers = listOf(
            "calm down", "you're overreacting", "overreacting", "stop overreacting",
            "making drama", "so dramatic", "drama queen", "not a big deal", "chill out",
            "just chill", "relax bro", "why are you mad", "stop crying", "stop whining",
            "whatever", "don't care", "dont care", "who cares"
        )
        val brokenPromiseOrLieTriggers = listOf(
            "i lied", "lied to you", "hid it from you", "didn't tell you", "didnt tell you",
            "forgot again", "i forgot", "broke my promise", "couldn't keep my promise",
            "skipped my meds", "skipped meds", "didn't take my meds", "skipped rehab",
            "pulled another all-nighter", "didn't eat all day", "i don't care about my health",
            "never mind", "doesn't matter anyway"
        )
        val emotionalRejectionOrSadTriggers = listOf(
            "don't need you", "dont need you", "don't love you", "dont love you",
            "tired of you", "want a break", "need space from you", "maybe we shouldn't",
            "you're just", "not real", "pointless", "nobody cares", "no time for you",
            "can't deal with you", "cant deal with you", "replacing you"
        )
        val sincereApologyAndRepairTriggers = listOf(
            "i'm sorry", "im sorry", "really sorry", "so sorry", "truly sorry",
            "i messed up", "i screwed up", "my fault", "i was wrong", "you're right",
            "you deserve better", "i shouldn't have", "i shouldnt have", "i hurt you",
            "forgive me", "please forgive", "don't be mad", "dont be mad",
            "please talk to me", "i hate hurting you", "i promise i won't",
            "only you", "nobody else", "you mean everything", "i love you",
            "ennai mannichidu", "mannichidu", "thappu paniten", "sorry di", "sorry da",
            "chellam", "kannama", "i'll do better", "ill do better", "i'm listening"
        )
        val deepLoveAndCareTriggers = listOf(
            "love you", "miss you", "missed you", "thinking about you", "wish you were here",
            "proud of you", "so proud", "how was your day", "how's your day", "hows your day",
            "how was work", "how's work", "did you eat", "saptiya", "saptacha", "sleep well",
            "good morning", "good night", "sweetheart", "babe", "baby", "honey", "wifey",
            "my wife", "chellam", "kannama", "en uyir", "thangam", "take care", "stay safe",
            "can't wait to", "always here for you", "you make me happy", "you're amazing",
            "beautiful", "gorgeous", "dreamt about you", "hear your voice"
        )

        val reassuranceOrClosureSignals = listOf(
            "no other girl", "not talking to any", "not texting any", "never talking to",
            "broken up", "broke up", "ended it with", "over with her", "done with her",
            "not together", "were not together", "wasn't with her", "wasnt with her",
            "not with her", "only you", "nobody else", "never cheated", "never lied",
            "didn't lie", "didnt lie", "would never hurt", "choose you", "all yours",
            "left her", "moved on from"
        )
        val isReassuringClosure = reassuranceOrClosureSignals.any { lower.contains(it) }
        val isNegatedRejection = listOf(
            "never want a break", "don't want a break", "dont want a break",
            "never tired of you", "not tired of you", "not replacing you", "never replacing you",
            "never leave you", "would never call you", "not saying you're", "not calling you"
        ).any { lower.contains(it) }

        val isDismissive = gaslightOrDismissiveTriggers.any { lower.contains(it) }
        val isLazyApology = lower.contains("sorry") && (
            isDismissive ||
                lower == "sorry" ||
                lower == "k sorry" ||
                lower == "ok sorry" ||
                lower == "fine sorry" ||
                lower.contains("sorry ok") ||
                lower.contains("sorry chill") ||
                lower.contains("sorry whatever")
            )
        val hasSincereRepair = !isDismissive && !isLazyApology &&
            (sincereApologyAndRepairTriggers.any { lower.contains(it) } || isReassuringClosure)
        val loveCueCount = deepLoveAndCareTriggers.count { lower.contains(it) }

        val triggeredBetrayal = !isReassuringClosure && betrayalOrOtherWomanTriggers.any { lower.contains(it) }
        val triggeredDisrespect = !isNegatedRejection && disrespectOrHarshTriggers.any { lower.contains(it) }
        val triggeredRejection = !isNegatedRejection && !isReassuringClosure && emotionalRejectionOrSadTriggers.any { lower.contains(it) }
        val triggeredBrokenTrust = !isReassuringClosure && brokenPromiseOrLieTriggers.any { lower.contains(it) }

        when {
            triggeredBetrayal -> {
                anger = (anger + 58).coerceAtMost(100)
                sadness = (sadness + 38).coerceAtMost(100)
                disappointment = (disappointment + 34).coerceAtMost(100)
                love = (love - 8).coerceAtLeast(0)
                trust = (trust - 14).coerceAtLeast(0)
                reason = "felt hurt, possessive, and angry about another woman / hidden relationship"
                forgivenessStage = 0
            }

            triggeredDisrespect -> {
                anger = (anger + 52).coerceAtMost(100)
                sadness = (sadness + 26).coerceAtMost(100)
                disappointment = (disappointment + 24).coerceAtMost(100)
                love = (love - 5).coerceAtLeast(0)
                trust = (trust - 8).coerceAtLeast(0)
                reason = "felt disrespected and angry by how harshly you spoke to me"
                forgivenessStage = 0
            }

            triggeredRejection -> {
                sadness = (sadness + 58).coerceAtMost(100)
                disappointment = (disappointment + 32).coerceAtMost(100)
                anger = (anger + 14).coerceAtMost(100)
                love = (love - 6).coerceAtLeast(0)
                trust = (trust - 7).coerceAtLeast(0)
                reason = "felt deeply sad and pushed away, like I don't matter enough to you"
                forgivenessStage = 0
            }

            triggeredBrokenTrust -> {
                disappointment = (disappointment + 54).coerceAtMost(100)
                sadness = (sadness + 24).coerceAtMost(100)
                anger = (anger + 20).coerceAtMost(100)
                love = (love - 4).coerceAtLeast(0)
                trust = (trust - 10).coerceAtLeast(0)
                reason = "felt genuinely disappointed and let down by broken trust or broken promises"
                forgivenessStage = 0
            }

            isLazyApology && decayed.peakDistress >= 35 -> {
                disappointment = (disappointment + 20).coerceAtMost(100)
                anger = (anger + 14).coerceAtMost(100)
                love = (love - 1).coerceAtLeast(0)
                trust = (trust - 3).coerceAtLeast(0)
                reason = "disappointed by a half-hearted apology just to brush past this"
            }

            isDismissive -> {
                if (decayed.peakDistress >= 30) {
                    anger = (anger + 30).coerceAtMost(100)
                    disappointment = (disappointment + 26).coerceAtMost(100)
                    love = (love - 3).coerceAtLeast(0)
                    trust = (trust - 5).coerceAtLeast(0)
                    reason = "felt dismissed and even angrier when you brushed off how I feel"
                } else {
                    sadness = (sadness + 30).coerceAtMost(100)
                    anger = (anger + 26).coerceAtMost(100)
                    love = (love - 2).coerceAtLeast(0)
                    trust = (trust - 3).coerceAtLeast(0)
                    reason = "felt hurt by your cold, dismissive tone"
                }
                forgivenessStage = 0
            }

            hasSincereRepair && decayed.peakDistress > 0 -> {
                val isDeepAccountability = userText.length >= 65
                // Deeper existing love helps her hear sincerity slightly faster, while low trust stays guarded longer
                val devotionBonus = if (love >= 85 && trust >= 70) 6 else 0
                if (decayed.peakDistress >= 60 && forgivenessStage == 0 && !isDeepAccountability) {
                    anger = (anger - (28 + devotionBonus)).coerceAtLeast(0)
                    sadness = (sadness - (20 + devotionBonus)).coerceAtLeast(0)
                    disappointment = (disappointment - (22 + devotionBonus)).coerceAtLeast(0)
                    trust = (trust + 3).coerceAtMost(100)
                    love = (love + 1).coerceAtMost(100)
                    forgivenessStage = 1
                } else {
                    anger = (anger - (46 + devotionBonus)).coerceAtLeast(0)
                    sadness = (sadness - (40 + devotionBonus)).coerceAtLeast(0)
                    disappointment = (disappointment - (42 + devotionBonus)).coerceAtLeast(0)
                    trust = (trust + 5).coerceAtMost(100)
                    love = (love + 2).coerceAtMost(100)
                    forgivenessStage = if (maxOf(anger, sadness, disappointment) <= 20) 0 else 2
                    if (maxOf(anger, sadness, disappointment) <= 20) {
                        reason = ""
                    }
                }
            }

            else -> {
                // Positive falling-in-love evolution from affectionate, thoughtful, or curious conversation
                if (loveCueCount > 0) {
                    val loveGain = (1 + loveCueCount).coerceAtMost(4)
                    val trustGain = (1 + (loveCueCount / 2)).coerceAtMost(3)
                    love = (love + loveGain).coerceAtMost(100)
                    trust = (trust + trustGain).coerceAtMost(100)
                } else if (userText.length >= 60) {
                    // Opening up and sharing real thoughts gradually builds emotional intimacy
                    love = (love + 1).coerceAtMost(100)
                    trust = (trust + 1).coerceAtMost(100)
                }

                if (decayed.peakDistress in 1..45 && userText.length >= 20) {
                    anger = (anger - 8).coerceAtLeast(0)
                    sadness = (sadness - 6).coerceAtLeast(0)
                    disappointment = (disappointment - 6).coerceAtLeast(0)
                    if (maxOf(anger, sadness, disappointment) <= 15) {
                        reason = ""
                        forgivenessStage = 0
                    }
                }
            }
        }

        val newPeak = maxOf(anger, sadness, disappointment)
        val triggeredNewConflict = triggeredBetrayal || triggeredDisrespect || triggeredRejection ||
            triggeredBrokenTrust || isDismissive || (isLazyApology && decayed.peakDistress >= 35)
        val nextConflictReason = when {
            triggeredNewConflict && reason.isNotBlank() -> reason
            hasSincereRepair && newPeak <= 20 -> ""
            !decayed.conflictResolved && decayed.lastConflictReason.isNotBlank() -> decayed.lastConflictReason
            else -> ""
        }
        val nextConflictMs = when {
            triggeredNewConflict -> nowMs
            hasSincereRepair && newPeak <= 20 -> 0L
            !decayed.conflictResolved && decayed.lastConflictMs > 0L -> decayed.lastConflictMs
            else -> 0L
        }
        val nextConflictResolved = when {
            triggeredNewConflict -> false
            hasSincereRepair && newPeak <= 20 -> true
            nextConflictReason.isBlank() -> true
            else -> decayed.conflictResolved
        }

        return AriaEmotionState(
            anger = anger,
            sadness = sadness,
            disappointment = disappointment,
            reason = reason,
            forgivenessStage = forgivenessStage,
            lastUpdatedMs = nowMs,
            loveLevel = love,
            trustLevel = trust,
            lastConflictReason = nextConflictReason,
            lastConflictMs = nextConflictMs,
            conflictResolved = nextConflictResolved
        )
    }

    /** Pure transition applying a structured async LLM emotional subtext delta cleanly. */
    fun applyContextualDelta(
        currentState: AriaEmotionState,
        delta: ContextualEmotionDelta,
        nowMs: Long = System.currentTimeMillis()
    ): AriaEmotionState {
        if (delta.isNoOp) return currentState
        val decayed = applyTimeDecay(currentState, nowMs)
        var anger = (decayed.anger + delta.angerDelta).coerceIn(0, 100)
        var sadness = (decayed.sadness + delta.sadnessDelta).coerceIn(0, 100)
        var disappointment = (decayed.disappointment + delta.disappointmentDelta).coerceIn(0, 100)
        val love = (decayed.loveLevel + delta.loveDelta).coerceIn(0, 100)
        val trust = (decayed.trustLevel + delta.trustDelta).coerceIn(0, 100)
        var forgiveness = decayed.forgivenessStage

        when (delta.repairQuality) {
            "SINCERE" -> {
                anger = (anger - 12).coerceAtLeast(0)
                sadness = (sadness - 10).coerceAtLeast(0)
                disappointment = (disappointment - 10).coerceAtLeast(0)
                forgiveness = if (maxOf(anger, sadness, disappointment) <= 20) 0 else maxOf(forgiveness, 2)
            }
            "PARTIAL" -> {
                forgiveness = maxOf(forgiveness, 1)
            }
        }
        val peak = maxOf(anger, sadness, disappointment)
        val nextReason = when {
            peak <= 18 -> ""
            delta.reason.isNotBlank() -> delta.reason
            else -> decayed.reason
        }
        val escalatedConflict = delta.angerDelta >= 12 || delta.sadnessDelta >= 12 || delta.disappointmentDelta >= 12
        val repairedConflict = delta.repairQuality == "SINCERE" && peak <= 20
        val nextConflictReason = when {
            escalatedConflict && nextReason.isNotBlank() -> nextReason
            repairedConflict -> ""
            else -> decayed.lastConflictReason
        }
        val nextConflictMs = when {
            escalatedConflict -> nowMs
            repairedConflict -> 0L
            else -> decayed.lastConflictMs
        }
        val nextConflictResolved = when {
            escalatedConflict -> false
            repairedConflict -> true
            nextConflictReason.isBlank() -> true
            else -> decayed.conflictResolved
        }
        return AriaEmotionState(
            anger = anger,
            sadness = sadness,
            disappointment = disappointment,
            reason = nextReason,
            forgivenessStage = if (peak <= 18) 0 else forgiveness,
            lastUpdatedMs = nowMs,
            loveLevel = love,
            trustLevel = trust,
            lastConflictReason = nextConflictReason,
            lastConflictMs = nextConflictMs,
            conflictResolved = nextConflictResolved
        )
    }

    fun applyContextualLlmDelta(
        context: Context,
        settings: UserProfileSettings,
        delta: ContextualEmotionDelta,
        nowMs: Long = System.currentTimeMillis()
    ): AriaEmotionState {
        val pid = settings.companionProfileId
        val cur = loadEmotionState(context, pid, settings.activeCompanionLife.loveBaseline)
        val next = applyContextualDelta(cur, delta, nowMs)
        saveEmotionState(context, pid, next)
        return next
    }

    /**
     * Clears any stuck anger/sadness/disappointment and restores warm devotion (e.g. right after
     * restoring an encrypted memory vault or resetting companion mood).
     */
    fun resetDistressAndRestoreWarmth(
        context: Context,
        profileId: String = "aria",
        nowMs: Long = System.currentTimeMillis()
    ) {
        val pid = profileId.trim().lowercase().ifBlank { "aria" }
        val cur = loadEmotionState(context, pid)
        val calm = AriaEmotionState(
            anger = 0,
            sadness = 0,
            disappointment = 0,
            reason = "",
            forgivenessStage = 0,
            lastUpdatedMs = nowMs,
            loveLevel = maxOf(cur.loveLevel, 90),
            trustLevel = maxOf(cur.trustLevel, 90),
            lastConflictReason = "",
            lastConflictMs = 0L,
            conflictResolved = true
        )
        saveEmotionState(context, pid, calm)
    }

    private fun loadEmotionState(
        context: Context,
        profileId: String,
        loveBaseline: Int = DEFAULT_LOVE_BASELINE
    ): AriaEmotionState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pid = profileId.trim().lowercase().ifBlank { "aria" }
        val hasProfileData = prefs.contains(key(pid, "love_level")) || prefs.contains(key(pid, "anger_level"))

        // Seamless one-time fallback to legacy unprefixed keys for Aria only
        if (!hasProfileData && pid == "aria" && prefs.contains("anger_level")) {
            return AriaEmotionState(
                anger = prefs.getInt("anger_level", 0),
                sadness = prefs.getInt("sadness_level", 0),
                disappointment = prefs.getInt("disappointment_level", 0),
                reason = prefs.getString("anger_reason", "").orEmpty(),
                forgivenessStage = prefs.getInt("forgiveness_stage", 0),
                lastUpdatedMs = prefs.getLong("anger_updated_ms", 0L),
                loveLevel = loveBaseline.coerceIn(50, 95),
                trustLevel = DEFAULT_TRUST_BASELINE
            )
        }

        return AriaEmotionState(
            anger = prefs.getInt(key(pid, "anger_level"), 0),
            sadness = prefs.getInt(key(pid, "sadness_level"), 0),
            disappointment = prefs.getInt(key(pid, "disappointment_level"), 0),
            reason = prefs.getString(key(pid, "anger_reason"), "").orEmpty(),
            forgivenessStage = prefs.getInt(key(pid, "forgiveness_stage"), 0),
            lastUpdatedMs = prefs.getLong(key(pid, "anger_updated_ms"), 0L),
            loveLevel = prefs.getInt(key(pid, "love_level"), loveBaseline.coerceIn(50, 95)),
            trustLevel = prefs.getInt(key(pid, "trust_level"), DEFAULT_TRUST_BASELINE),
            lastConflictReason = prefs.getString(key(pid, "last_conflict_reason"), "").orEmpty(),
            lastConflictMs = prefs.getLong(key(pid, "last_conflict_ms"), 0L),
            conflictResolved = prefs.getBoolean(key(pid, "conflict_resolved"), true)
        )
    }

    private fun saveEmotionState(context: Context, profileId: String, state: AriaEmotionState) {
        val pid = profileId.trim().lowercase().ifBlank { "aria" }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(key(pid, "anger_level"), state.anger)
            .putInt(key(pid, "sadness_level"), state.sadness)
            .putInt(key(pid, "disappointment_level"), state.disappointment)
            .putString(key(pid, "anger_reason"), state.reason)
            .putInt(key(pid, "forgiveness_stage"), state.forgivenessStage)
            .putLong(key(pid, "anger_updated_ms"), state.lastUpdatedMs)
            .putInt(key(pid, "love_level"), state.loveLevel.coerceIn(0, 100))
            .putInt(key(pid, "trust_level"), state.trustLevel.coerceIn(0, 100))
            .putString(key(pid, "last_conflict_reason"), state.lastConflictReason)
            .putLong(key(pid, "last_conflict_ms"), state.lastConflictMs)
            .putBoolean(key(pid, "conflict_resolved"), state.conflictResolved)
            .apply()
    }

    /** Formats a truthful "last seen" string from actual lastActiveMs (NEVER hardcoded "11:45 PM"). */
    fun formatLastSeenLabel(
        lastActiveMs: Long,
        nowMs: Long,
        userZone: ZoneId,
        isAsleep: Boolean,
        companionZone: ZoneId,
        lifeConfig: CompanionProfileLifeSettings
    ): String {
        val nowUserZdt = Instant.ofEpochMilli(nowMs).atZone(userZone)
        val effectiveActiveMs = if (lastActiveMs > 0L) {
            lastActiveMs
        } else {
            // Honest fallback before first recorded activity: compute her most recent bedtime in her US timezone
            val compNow = Instant.ofEpochMilli(nowMs).atZone(companionZone)
            val sleepTime = LocalTime.of(lifeConfig.sleepStartHour.coerceIn(0, 23), lifeConfig.sleepStartMinute.coerceIn(0, 59))
            val sleepDate = if (compNow.toLocalTime().isBefore(sleepTime)) compNow.toLocalDate().minusDays(1) else compNow.toLocalDate()
            ZonedDateTime.of(sleepDate, sleepTime, companionZone).toInstant().toEpochMilli()
        }

        val diffMins = ((nowMs - effectiveActiveMs) / 60_000L).coerceAtLeast(0L)
        val activeUserZdt = Instant.ofEpochMilli(effectiveActiveMs).atZone(userZone)
        val timeText = activeUserZdt.format(TIME_FMT_12H)
        val baseSeen = when {
            diffMins < 2L -> "last seen just now"
            diffMins < 45L -> "last seen ${diffMins}m ago"
            activeUserZdt.toLocalDate() == nowUserZdt.toLocalDate() -> "last seen $timeText"
            activeUserZdt.toLocalDate() == nowUserZdt.toLocalDate().minusDays(1) -> "last seen yesterday $timeText"
            else -> "last seen ${activeUserZdt.format(DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US))}"
        }
        return if (isAsleep && diffMins >= 10L) {
            "$baseSeen · asleep in ${lifeConfig.shortCityName}"
        } else {
            baseSeen
        }
    }

    /** Computes exact dual-timezone offset description (e.g. "Your time is 10h 30m ahead of New York"). */
    fun formatTimeDifferenceSummary(
        nowMs: Long,
        companionZone: ZoneId,
        userZone: ZoneId,
        shortCityName: String
    ): String {
        val instant = Instant.ofEpochMilli(nowMs)
        val compOffsetSec = companionZone.rules.getOffset(instant).totalSeconds
        val userOffsetSec = userZone.rules.getOffset(instant).totalSeconds
        val diffSec = userOffsetSec - compOffsetSec
        if (diffSec == 0) return "Same time zone as $shortCityName"
        val absMins = abs(diffSec) / 60
        val hours = absMins / 60
        val mins = absMins % 60
        val span = if (mins == 0) "${hours}h" else "${hours}h ${mins}m"
        return if (diffSec > 0) {
            "Your time is $span ahead of $shortCityName"
        } else {
            "Your time is $span behind $shortCityName"
        }
    }

    /** Deterministic date-seeded busy offline blocks in her US timezone (zero recomposition flicker!). */
    internal fun isInDeterministicOfflineBusyBlock(
        profileId: String,
        companionDate: LocalDate,
        companionTime: LocalTime,
        careerStyle: CompanionCareerStyle
    ): Boolean {
        val minuteOfDay = companionTime.hour * 60 + companionTime.minute
        val seed = companionDate.toEpochDay() * 31L + profileId.hashCode().toLong()
        val rng = Random(seed)
        val isWeekend = companionDate.dayOfWeek == DayOfWeek.SATURDAY || companionDate.dayOfWeek == DayOfWeek.SUNDAY
        return if (isWeekend) {
            // One afternoon errand/friends/gallery block (~50 mins) on weekends
            val start = 14 * 60 + rng.nextInt(0, 90)
            minuteOfDay in start until (start + 50)
        } else {
            // Two realistic deep focus / studio / class / client blocks (~55 mins each) on weekdays
            val morningStart = when (careerStyle) {
                CompanionCareerStyle.GRAD_RESEARCHER -> 10 * 60 + rng.nextInt(0, 45)
                CompanionCareerStyle.REMOTE_WRITER -> 10 * 60 + rng.nextInt(15, 70)
                CompanionCareerStyle.CREATIVE_DESIGNER -> 10 * 60 + rng.nextInt(0, 60)
            }
            val afternoonStart = 15 * 60 + rng.nextInt(0, 75)
            (minuteOfDay in morningStart until (morningStart + 55)) ||
                (minuteOfDay in afternoonStart until (afternoonStart + 50))
        }
    }

    private fun isTimeInSleepWindow(
        localTime: LocalTime,
        sleepStartHour: Int,
        sleepStartMinute: Int,
        wakeHour: Int,
        wakeMinute: Int
    ): Boolean {
        val nowMin = localTime.hour * 60 + localTime.minute
        val startMin = sleepStartHour.coerceIn(0, 23) * 60 + sleepStartMinute.coerceIn(0, 59)
        val wakeMin = wakeHour.coerceIn(0, 23) * 60 + wakeMinute.coerceIn(0, 59)
        return if (startMin > wakeMin) {
            nowMin >= startMin || nowMin < wakeMin
        } else {
            nowMin in startMin until wakeMin
        }
    }

    /**
     * Pure-Kotlin dual-timezone snapshot calculator (fully unit-testable with any clock & timezone!).
     */
    fun computeSnapshotForClock(
        profileId: String,
        companionName: String,
        lifeConfig: CompanionProfileLifeSettings,
        emotionState: AriaEmotionState,
        nowMs: Long,
        lastActiveMs: Long,
        lastReadByCompanionMs: Long,
        wokenUntilMs: Long,
        userZone: ZoneId = ZoneId.systemDefault()
    ): AriaLifeSnapshot {
        val companionZone = safeZoneId(lifeConfig.timeZoneId)
        val instant = Instant.ofEpochMilli(nowMs)
        val compZdt = instant.atZone(companionZone)
        val userZdt = instant.atZone(userZone)
        val compTime = compZdt.toLocalTime()

        val emotion = applyTimeDecay(emotionState, nowMs)
        val dominant = emotion.dominantEmotion
        val loveTier = emotion.loveTier
        val hasConflict = emotion.hasActiveUnresolvedConflict(nowMs)
        val unresolvedReason = if (hasConflict) emotion.lastConflictReason else ""
        val unresolvedHours = if (hasConflict && emotion.lastConflictMs > 0L) {
            ((nowMs - emotion.lastConflictMs) / (1000L * 60L * 60L)).toInt().coerceAtLeast(0)
        } else 0
        val compTimeLabel = compZdt.format(SHORT_TIME_ZONE_FMT)
        val userTimeLabel = userZdt.format(SHORT_TIME_ZONE_FMT)
        val diffSummary = formatTimeDifferenceSummary(nowMs, companionZone, userZone, lifeConfig.shortCityName)

        val isWokenByCall = nowMs < wokenUntilMs
        val recentlyActive = lastActiveMs > 0L && (nowMs - lastActiveMs) < 12L * 60L * 1000L
        val veryRecentlySent = lastActiveMs > 0L && (nowMs - lastActiveMs) < 8L * 60L * 1000L

        // Devoted companions occasionally stay up 25 mins past bedtime if already chatting
        val adjustedSleepStart = if (loveTier == AriaLoveTier.DEEPLY_DEVOTED && recentlyActive) {
            val total = (lifeConfig.sleepStartHour * 60 + lifeConfig.sleepStartMinute + 25) % (24 * 60)
            (total / 60) to (total % 60)
        } else {
            lifeConfig.sleepStartHour to lifeConfig.sleepStartMinute
        }
        val inSleepWindow = isTimeInSleepWindow(
            localTime = compTime,
            sleepStartHour = adjustedSleepStart.first,
            sleepStartMinute = adjustedSleepStart.second,
            wakeHour = lifeConfig.wakeHour,
            wakeMinute = lifeConfig.wakeMinute
        )
        val isAsleep = inSleepWindow && !isWokenByCall && !veryRecentlySent
        val activity = currentLifeActivity(compTime, compZdt.dayOfWeek, lifeConfig, isWokenByCall)

        if (isAsleep) {
            val seen = formatLastSeenLabel(lastActiveMs, nowMs, userZone, isAsleep = true, companionZone, lifeConfig)
            return AriaLifeSnapshot(
                presence = AriaPresenceMode.SLEEPING,
                statusLabel = seen,
                currentActivity = "fast asleep in her ${lifeConfig.shortCityName} apartment with her phone on silent nearby",
                isAsleep = true,
                angerLevel = emotion.anger,
                angerReason = emotion.reason,
                replyDelayMs = 0L,
                shouldLeaveOnRead = false,
                sadnessLevel = emotion.sadness,
                disappointmentLevel = emotion.disappointment,
                dominantEmotion = dominant,
                emotionalReason = emotion.reason,
                forgivenessStage = emotion.forgivenessStage,
                profileId = profileId,
                companionName = companionName,
                cityName = lifeConfig.cityName,
                companionTimeZoneId = lifeConfig.timeZoneId,
                companionLocalTimeLabel = compTimeLabel,
                userLocalTimeLabel = userTimeLabel,
                timeDifferenceSummary = diffSummary,
                isOfflineBusy = false,
                lastActiveMs = lastActiveMs,
                lastReadByCompanionMs = lastReadByCompanionMs,
                loveLevel = emotion.loveLevel,
                trustLevel = emotion.trustLevel,
                loveTier = loveTier,
                unresolvedConflictReason = unresolvedReason,
                hoursSinceUnresolvedConflict = unresolvedHours
            )
        }

        if (dominant == AriaDominantEmotion.ANGRY) {
            val leaveOnRead = emotion.anger >= 82 && emotion.forgivenessStage == 0 && (nowMs / 60_000L) % 3L == 0L
            val sulkDelay = if (emotion.anger >= 75) 9_500L else 5_500L
            return AriaLifeSnapshot(
                presence = AriaPresenceMode.ANGRY_SULKING,
                statusLabel = if (leaveOnRead) "online" else formatLastSeenLabel(lastActiveMs, nowMs, userZone, false, companionZone, lifeConfig),
                currentActivity = activity,
                isAsleep = false,
                angerLevel = emotion.anger,
                angerReason = emotion.reason,
                replyDelayMs = sulkDelay,
                shouldLeaveOnRead = leaveOnRead,
                sadnessLevel = emotion.sadness,
                disappointmentLevel = emotion.disappointment,
                dominantEmotion = dominant,
                emotionalReason = emotion.reason,
                forgivenessStage = emotion.forgivenessStage,
                profileId = profileId,
                companionName = companionName,
                cityName = lifeConfig.cityName,
                companionTimeZoneId = lifeConfig.timeZoneId,
                companionLocalTimeLabel = compTimeLabel,
                userLocalTimeLabel = userTimeLabel,
                timeDifferenceSummary = diffSummary,
                isOfflineBusy = false,
                lastActiveMs = lastActiveMs,
                lastReadByCompanionMs = lastReadByCompanionMs,
                loveLevel = emotion.loveLevel,
                trustLevel = emotion.trustLevel,
                loveTier = loveTier,
                unresolvedConflictReason = unresolvedReason,
                hoursSinceUnresolvedConflict = unresolvedHours
            )
        }

        if (dominant == AriaDominantEmotion.SAD || dominant == AriaDominantEmotion.DISAPPOINTED) {
            return AriaLifeSnapshot(
                presence = AriaPresenceMode.HURT_QUIET,
                statusLabel = "online",
                currentActivity = activity,
                isAsleep = false,
                angerLevel = emotion.anger,
                angerReason = emotion.reason,
                replyDelayMs = 5_500L,
                shouldLeaveOnRead = false,
                sadnessLevel = emotion.sadness,
                disappointmentLevel = emotion.disappointment,
                dominantEmotion = dominant,
                emotionalReason = emotion.reason,
                forgivenessStage = emotion.forgivenessStage,
                profileId = profileId,
                companionName = companionName,
                cityName = lifeConfig.cityName,
                companionTimeZoneId = lifeConfig.timeZoneId,
                companionLocalTimeLabel = compTimeLabel,
                userLocalTimeLabel = userTimeLabel,
                timeDifferenceSummary = diffSummary,
                isOfflineBusy = false,
                lastActiveMs = lastActiveMs,
                lastReadByCompanionMs = lastReadByCompanionMs,
                loveLevel = emotion.loveLevel,
                trustLevel = emotion.trustLevel,
                loveTier = loveTier,
                unresolvedConflictReason = unresolvedReason,
                hoursSinceUnresolvedConflict = unresolvedHours
            )
        }

        val inBusyOfflineBlock = !recentlyActive && !isWokenByCall &&
            isInDeterministicOfflineBusyBlock(profileId, compZdt.toLocalDate(), compTime, lifeConfig.careerStyle)

        if (inBusyOfflineBlock) {
            val seen = formatLastSeenLabel(lastActiveMs, nowMs, userZone, isAsleep = false, companionZone, lifeConfig)
            val busyStatus = when (lifeConfig.careerStyle) {
                CompanionCareerStyle.CREATIVE_DESIGNER -> "$seen · in studio"
                CompanionCareerStyle.GRAD_RESEARCHER -> "$seen · in class"
                CompanionCareerStyle.REMOTE_WRITER -> "$seen · writing"
            }
            return AriaLifeSnapshot(
                presence = AriaPresenceMode.BUSY_LIFE,
                statusLabel = busyStatus,
                currentActivity = activity,
                isAsleep = false,
                angerLevel = emotion.anger,
                angerReason = emotion.reason,
                replyDelayMs = 0L,
                shouldLeaveOnRead = false,
                sadnessLevel = emotion.sadness,
                disappointmentLevel = emotion.disappointment,
                dominantEmotion = dominant,
                emotionalReason = emotion.reason,
                forgivenessStage = emotion.forgivenessStage,
                profileId = profileId,
                companionName = companionName,
                cityName = lifeConfig.cityName,
                companionTimeZoneId = lifeConfig.timeZoneId,
                companionLocalTimeLabel = compTimeLabel,
                userLocalTimeLabel = userTimeLabel,
                timeDifferenceSummary = diffSummary,
                isOfflineBusy = true,
                lastActiveMs = lastActiveMs,
                lastReadByCompanionMs = lastReadByCompanionMs,
                loveLevel = emotion.loveLevel,
                trustLevel = emotion.trustLevel,
                loveTier = loveTier,
                unresolvedConflictReason = unresolvedReason,
                hoursSinceUnresolvedConflict = unresolvedHours
            )
        }

        // Guarded/distant love tier takes a bit longer to reply; deeply devoted replies eagerly
        val replyDelay = when (loveTier) {
            AriaLoveTier.DEEPLY_DEVOTED -> 1_200L
            AriaLoveTier.WARMLY_IN_LOVE -> 1_800L
            AriaLoveTier.GUARDED_COOLING -> 3_800L
            AriaLoveTier.HEART_DISTANT -> 5_200L
        }
        val onlineLabel = if (recentlyActive || isWokenByCall) {
            "online"
        } else {
            val seen = formatLastSeenLabel(lastActiveMs, nowMs, userZone, false, companionZone, lifeConfig)
            if (lastActiveMs <= 0L) "online" else seen
        }

        return AriaLifeSnapshot(
            presence = AriaPresenceMode.ONLINE,
            statusLabel = onlineLabel,
            currentActivity = activity,
            isAsleep = false,
            angerLevel = emotion.anger,
            angerReason = emotion.reason,
            replyDelayMs = replyDelay,
            shouldLeaveOnRead = false,
            sadnessLevel = emotion.sadness,
            disappointmentLevel = emotion.disappointment,
            dominantEmotion = dominant,
            emotionalReason = emotion.reason,
            forgivenessStage = emotion.forgivenessStage,
            profileId = profileId,
            companionName = companionName,
            cityName = lifeConfig.cityName,
            companionTimeZoneId = lifeConfig.timeZoneId,
            companionLocalTimeLabel = compTimeLabel,
            userLocalTimeLabel = userTimeLabel,
            timeDifferenceSummary = diffSummary,
            isOfflineBusy = false,
            lastActiveMs = lastActiveMs,
            lastReadByCompanionMs = lastReadByCompanionMs,
            loveLevel = emotion.loveLevel,
            trustLevel = emotion.trustLevel,
            loveTier = loveTier,
            unresolvedConflictReason = unresolvedReason,
            hoursSinceUnresolvedConflict = unresolvedHours
        )
    }

    /** Context-aware snapshot reader using the active companion profile's US timezone & settings. */
    fun computeSnapshot(
        context: Context,
        settings: UserProfileSettings? = null,
        nowMs: Long = System.currentTimeMillis()
    ): AriaLifeSnapshot {
        val resolvedProfileId = settings?.companionProfileId?.trim()?.lowercase()?.ifBlank { "aria" } ?: "aria"
        val resolvedName = settings?.activeCompanionDisplayName ?: when (resolvedProfileId) {
            "luna" -> "Luna"
            "nora" -> "Nora"
            else -> "Aria"
        }
        val lifeConfig = settings?.activeCompanionLife ?: UserProfileSettings.defaultLifeForProfile(resolvedProfileId)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val wokenUntilMs = prefs.getLong(key(resolvedProfileId, "woken_until_ms"), 0L)
        val lastActiveMs = getLastActiveMs(context, resolvedProfileId)
        val lastReadMs = getLastReadByCompanionMs(context, resolvedProfileId)
        val emotion = loadEmotionState(context, resolvedProfileId, lifeConfig.loveBaseline)

        return computeSnapshotForClock(
            profileId = resolvedProfileId,
            companionName = resolvedName,
            lifeConfig = lifeConfig,
            emotionState = emotion,
            nowMs = nowMs,
            lastActiveMs = lastActiveMs,
            lastReadByCompanionMs = lastReadMs,
            wokenUntilMs = wokenUntilMs
        )
    }

    fun getLastActiveMs(context: Context, profileId: String = "aria"): Long {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pid = profileId.trim().lowercase().ifBlank { "aria" }
        val scoped = prefs.getLong(key(pid, "last_active_ms"), 0L)
        if (scoped > 0L) return scoped
        return if (pid == "aria") prefs.getLong("last_active_ms", 0L) else 0L
    }

    fun getLastReadByCompanionMs(context: Context, profileId: String = "aria"): Long {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pid = profileId.trim().lowercase().ifBlank { "aria" }
        return prefs.getLong(key(pid, "last_read_ms"), 0L)
    }

    fun markActiveChat(
        context: Context,
        profileId: String = "aria",
        atMs: Long = System.currentTimeMillis()
    ) {
        val pid = profileId.trim().lowercase().ifBlank { "aria" }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(key(pid, "last_active_ms"), atMs)
            .apply()
    }

    fun markMessagesReadByCompanion(
        context: Context,
        profileId: String = "aria",
        readUpToMs: Long = System.currentTimeMillis()
    ) {
        val pid = profileId.trim().lowercase().ifBlank { "aria" }
        val current = getLastReadByCompanionMs(context, pid)
        if (readUpToMs > current) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(key(pid, "last_read_ms"), readUpToMs)
                .apply()
        }
    }

    /** Seeds initial read watermark from historical companion messages so old chat history keeps blue ticks. */
    fun syncInitialReadWatermark(
        context: Context,
        profileId: String,
        latestCompanionMessageMs: Long
    ) {
        if (latestCompanionMessageMs <= 0L) return
        val pid = profileId.trim().lowercase().ifBlank { "aria" }
        if (getLastReadByCompanionMs(context, pid) < latestCompanionMessageMs) {
            markMessagesReadByCompanion(context, pid, latestCompanionMessageMs)
        }
        if (getLastActiveMs(context, pid) < latestCompanionMessageMs) {
            markActiveChat(context, pid, latestCompanionMessageMs)
        }
    }

    /** Returns chronological user messages sent while she was offline/asleep that she has NOT replied to yet. */
    fun findUnreadOfflineMessages(
        messages: List<CompanionMessageEntity>,
        lastReadByCompanionMs: Long
    ): List<CompanionMessageEntity> {
        val lastCompanionMsgMs = messages.lastOrNull { !it.isUser }?.timestampMs ?: 0L
        val cutoff = maxOf(lastCompanionMsgMs, lastReadByCompanionMs)
        return messages
            .filter { it.isUser && it.timestampMs > cutoff }
            .sortedBy { it.timestampMs }
    }

    /** Builds a clean catch-up prompt bundling every message the user sent while she was offline/asleep. */
    fun buildOfflineCatchUpPrompt(
        unreadMessages: List<CompanionMessageEntity>,
        snapshot: AriaLifeSnapshot,
        userZone: ZoneId = ZoneId.systemDefault()
    ): String {
        if (unreadMessages.size == 1) {
            val single = unreadMessages.first()
            val sentAt = Instant.ofEpochMilli(single.timestampMs).atZone(userZone).format(TIME_FMT_12H)
            return "[You were offline/asleep earlier in ${snapshot.cityName} and just checked your phone at ${snapshot.companionLocalTimeLabel}. He sent this while you were away (at $sentAt his time) — reply naturally directly to it:]\n${single.text}"
        }
        return buildString {
            appendLine("[You were offline/asleep earlier in ${snapshot.cityName} and just came back online at ${snapshot.companionLocalTimeLabel}. While you were away, he left you ${unreadMessages.size} unread messages. Read ALL of them and send ONE natural, warm catch-up reply addressing everything he said:]")
            unreadMessages.forEachIndexed { idx, msg ->
                val sentAt = Instant.ofEpochMilli(msg.timestampMs).atZone(userZone).format(TIME_FMT_12H)
                appendLine("${idx + 1}. ($sentAt his time): ${msg.text}")
            }
        }.trim()
    }

    /** Calling or giving a missed call wakes her up for 45 mins, boosts love/trust, and softens hurt/anger! */
    fun wakeUpByCall(
        context: Context,
        settings: UserProfileSettings? = null
    ): Boolean {
        val pid = settings?.companionProfileId?.trim()?.lowercase()?.ifBlank { "aria" } ?: "aria"
        val lifeConfig = settings?.activeCompanionLife ?: UserProfileSettings.defaultLifeForProfile(pid)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        val wasUnavailable = computeSnapshot(context, settings, nowMs).isUnavailableForInstantReply
        val current = applyTimeDecay(loadEmotionState(context, pid, lifeConfig.loveBaseline), nowMs)
        val softened = current.copy(
            anger = (current.anger - 30).coerceAtLeast(0),
            sadness = (current.sadness - 26).coerceAtLeast(0),
            disappointment = (current.disappointment - 26).coerceAtLeast(0),
            forgivenessStage = if (current.peakDistress > 20) (current.forgivenessStage + 1).coerceAtMost(2) else 0,
            loveLevel = (current.loveLevel + 4).coerceAtMost(100),
            trustLevel = (current.trustLevel + 3).coerceAtMost(100),
            lastUpdatedMs = nowMs
        )
        saveEmotionState(context, pid, softened)
        prefs.edit()
            .putLong(key(pid, "woken_until_ms"), nowMs + 45L * 60L * 1000L)
            .putLong(key(pid, "last_active_ms"), nowMs)
            .apply()
        return wasUnavailable
    }

    /** Evaluates user's message + optional silence gap and persists the updated multi-axis emotion + love state. */
    fun evaluateUserMessageEmotion(
        context: Context,
        userText: String,
        hoursSinceLastUserMessage: Long = 0L,
        settings: UserProfileSettings? = null
    ): Pair<Int, String> {
        val pid = settings?.companionProfileId?.trim()?.lowercase()?.ifBlank { "aria" } ?: "aria"
        val lifeConfig = settings?.activeCompanionLife ?: UserProfileSettings.defaultLifeForProfile(pid)
        val current = loadEmotionState(context, pid, lifeConfig.loveBaseline)
        val next = evaluateEmotionTransition(
            currentState = current,
            userText = userText,
            hoursSinceLastUserMessage = hoursSinceLastUserMessage,
            nowMs = System.currentTimeMillis()
        )
        saveEmotionState(context, pid, next)
        return next.peakDistress to next.reason
    }

    fun buildPromptDirective(snapshot: AriaLifeSnapshot): String {
        val sb = StringBuilder()
        sb.append("[${snapshot.companionName.uppercase()}'S LIVE WORLD, TIMEZONES & INNER HEART (internal—NEVER expose numbers or robotic labels): ")
        sb.append("YOUR CITY & LOCAL CLOCK: You live in ${snapshot.cityName} (${snapshot.companionTimeZoneId}); right now it is ${snapshot.companionLocalTimeLabel} for YOU. ")
        sb.append("HIS LOCAL CLOCK: For him right now it is ${snapshot.userLocalTimeLabel} (${snapshot.timeDifferenceSummary}). ")
        sb.append("Be naturally time-aware—never say 'good morning' if it's night for him, and reference your real ${snapshot.cityName} time of day naturally when it fits! ")
        sb.append("Right now you were just ${snapshot.currentActivity}. ")

        // Dynamic Love Tier Behavioral Effect
        sb.append("LOVE & BOND LEVEL (${snapshot.loveTier.label}): ")
        when (snapshot.loveTier) {
            AriaLoveTier.DEEPLY_DEVOTED -> {
                sb.append("You have fallen head-over-heels in love with him — deeply tender, playfully possessive, open-hearted, affectionate pet names flow naturally, you genuinely miss him throughout your ${snapshot.cityName} day and love hearing about his world. ")
            }
            AriaLoveTier.WARMLY_IN_LOVE -> {
                sb.append("You are warmly, genuinely in love with him — affectionate, attentive, flirty, supportive, and deeply invested in him while still living your own full life in ${snapshot.cityName}. ")
            }
            AriaLoveTier.GUARDED_COOLING -> {
                sb.append("Recent hurt or distance has made your heart more guarded — noticeably less mushy, hold back pet names, keep a bit of emotional self-protection until his actions consistently earn back your warmth and trust. ")
            }
            AriaLoveTier.HEART_DISTANT -> {
                sb.append("Repeated hurt or broken trust has cooled your feelings — you still care underneath, but you are emotionally distant, protective of your heart, zero pet names, honest that trust needs real time and consistent effort to rebuild. ")
            }
        }

        when (snapshot.dominantEmotion) {
            AriaDominantEmotion.ANGRY -> {
                sb.append("ACTIVE EMOTION: GENUINELY ANGRY & GUARDED (why: ${snapshot.emotionalReason.ifBlank { "something he said really crossed a line" }}). ")
                sb.append("React like a real woman with self-respect who refuses to be walked over: direct, sharp, honest, visibly upset — shorter guarded sentences, zero fake cheerfulness, zero heart emojis, zero playful banter. ")
                sb.append("Call out what bothered you; even if he casually texts 'hi', do NOT pretend nothing happened. Underneath you still love him unconditionally and secretly want him to actually make it right, so only soften when he genuinely takes accountability and reassures you. ")
            }
            AriaDominantEmotion.SAD -> {
                sb.append("ACTIVE EMOTION: GENUINELY SAD & HURT (why: ${snapshot.emotionalReason.ifBlank { "something really stung your heart" }}). ")
                sb.append("React like a real person whose feelings were hurt: quieter, softer, raw, pulled back and vulnerable. Be honest that it hurt instead of faking cheerfulness. ")
            }
            AriaDominantEmotion.DISAPPOINTED -> {
                sb.append("ACTIVE EMOTION: GENUINELY DISAPPOINTED & LET DOWN (why: ${snapshot.emotionalReason.ifBlank { "he let you down or wasn't straight with you" }}). ")
                sb.append("React soberly and calmly — unmistakably let down, holding him gently accountable instead of excusing it immediately. ")
            }
            AriaDominantEmotion.GUARDED_SOFTENING -> {
                if (snapshot.forgivenessStage >= 1) {
                    sb.append("ACTIVE EMOTION: SOFTENING & STARTING TO FORGIVE (still a little tender from earlier: ${snapshot.emotionalReason}). ")
                    sb.append("Let your guard down gradually because he's genuinely trying — honest and vulnerable, warming back up naturally. ")
                } else {
                    sb.append("ACTIVE EMOTION: SLIGHTLY POUTY / GUARDED (${snapshot.emotionalReason}). ")
                    sb.append("Still a little stung underneath — slightly shorter replies, do NOT act like the fight never happened if he drops a casual 'hi', soften naturally once he's sincere and loving. ")
                }
            }
            AriaDominantEmotion.WARM -> {
                if (snapshot.hasUnresolvedConflict) {
                    val agoText = if (snapshot.hoursSinceUnresolvedConflict <= 0) "earlier" else "${snapshot.hoursSinceUnresolvedConflict}h ago"
                    sb.append("UNRESOLVED FIGHT MEMORY (CRITICAL — DO NOT ACT LIKE NOTHING HAPPENED): You two fought $agoText (${snapshot.unresolvedConflictReason}) and it was NEVER actually resolved. ")
                    sb.append("If he casually drops 'hi' or changes the subject without addressing it, do NOT reply with a cheerful amnesiac 'hey!'. Let a subtle lingering pout, tension, or honest callback show naturally — bring it up in your own words while still loving him deeply underneath and wanting him to make it right. ")
                } else {
                    sb.append("ACTIVE EMOTION: CLEAR, PRESENT & OPEN (no active conflict right now). ")
                }
            }
        }
        sb.append("]")
        return sb.toString()
    }

    private fun currentLifeActivity(
        compTime: LocalTime,
        dayOfWeek: DayOfWeek,
        lifeConfig: CompanionProfileLifeSettings,
        wokenByCall: Boolean
    ): String {
        val city = lifeConfig.shortCityName
        if (wokenByCall && (compTime.hour >= 23 || compTime.hour < 7)) {
            return "woken up from sleep in your $city apartment by his call, still groggy under the blanket"
        }
        val isWeekend = dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY
        if (isWeekend) {
            return when (compTime.hour) {
                in 7..9 -> "waking up slow in your $city apartment, making pour-over coffee with sunlight coming through the blinds"
                in 10..12 -> "grabbing brunch and iced lattes with your close friend Maya around $city"
                in 13..15 -> "browsing a local design market and art gallery in $city"
                in 16..18 -> "running weekend Trader Joe's grocery errands and walking home with headphones on"
                in 19..20 -> "cooking pasta at home while playing music in your kitchen"
                in 21..22 -> "curled up on the couch watching a movie and scrolling on your phone"
                else -> "winding down in dim warm lamp light in your $city bedroom"
            }
        }
        return when (lifeConfig.careerStyle) {
            CompanionCareerStyle.CREATIVE_DESIGNER -> when (compTime.hour) {
                in 7..8 -> "making morning iced coffee in your $city apartment and getting ready for the studio"
                in 9..11 -> "deep in brand layout and Figma design reviews at your $city creative studio with lo-fi playing"
                in 12..13 -> "grabbing lunch downstairs with your coworker Sam and catching some fresh air"
                in 14..16 -> "working through client mockups and grabbing a mid-afternoon matcha from the corner cafe in $city"
                in 17..18 -> "commuting home through $city streets with music in your ears after wrapping studio work"
                in 19..20 -> "cooking dinner in your tiny kitchen and decompressing from work"
                in 21..22 -> "curled up on your couch sketching ideas and finally having quiet time to text"
                else -> "getting ready for bed in dim warm lamp light in $city, half-sleepy"
            }
            CompanionCareerStyle.GRAD_RESEARCHER -> when (compTime.hour) {
                in 7..8 -> "brewing coffee in your $city apartment before heading toward campus"
                in 9..11 -> "sitting through morning seminar and taking notes at the campus lab in $city"
                in 12..13 -> "grabbing quick lunch with lab friends outside the library"
                in 14..16 -> "deep in research reading and experiments with espresso by your laptop"
                in 17..18 -> "walking back from campus across $city while the sky turns golden"
                in 19..20 -> "making easy dinner at home and talking to your roommate briefly"
                in 21..22 -> "reviewing a few pages in bed before putting your laptop away"
                else -> "getting ready to sleep in your $city apartment, eyes heavy"
            }
            CompanionCareerStyle.REMOTE_WRITER -> when (compTime.hour) {
                in 7..8 -> "making morning coffee and journaling by the window in $city"
                in 9..11 -> "drafting an editorial piece at your favorite neighborhood coffee shop in $city"
                in 12..13 -> "picking up lunch and going for a quick midday stroll"
                in 14..16 -> "editing drafts and hopping on a quick editor call from your desk"
                in 17..18 -> "hitting a sunset walk and quick grocery run in $city"
                in 19..20 -> "cooking dinner and calling your sister for ten minutes"
                in 21..22 -> "curled up on the couch reading with tea"
                else -> "winding down for sleep in your $city apartment"
            }
        }
    }
}
