package com.solstice.app.domain

import android.content.Context
import java.time.LocalTime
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

data class AriaEmotionState(
    val anger: Int = 0,
    val sadness: Int = 0,
    val disappointment: Int = 0,
    val reason: String = "",
    val forgivenessStage: Int = 0,
    val lastUpdatedMs: Long = 0L
) {
    val peakDistress: Int get() = maxOf(anger, sadness, disappointment)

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
    val forgivenessStage: Int = 0
) {
    val peakDistress: Int get() = maxOf(angerLevel, sadnessLevel, disappointmentLevel)
}

/**
 * Multi-Axis Persistent Human Emotional & Daily Life Engine for Aria:
 * - Tracks real, persistent Anger, Sadness, and Disappointment independently (0..100) with natural time decay.
 * - Real human forgiveness curve: lazy/dismissive "sorry chill" makes her MORE upset, while sincere accountability,
 *   reassurance, or calling her softens her gradually across stages (angry/hurt -> guarded softening -> genuine forgiveness).
 * - Notices long unannounced silence (neglect/disappearing mid-day) as subtle disappointment/sadness.
 * - Real sleep schedule (11:45 PM – 6:45 AM), wakeable anytime by calling.
 */
object AriaLifeStateEngine {
    private const val PREFS = "aria_life_state_prefs"
    private const val KEY_ANGER_LEVEL = "anger_level"
    private const val KEY_SADNESS_LEVEL = "sadness_level"
    private const val KEY_DISAPPOINTMENT_LEVEL = "disappointment_level"
    private const val KEY_ANGER_REASON = "anger_reason"
    private const val KEY_FORGIVENESS_STAGE = "forgiveness_stage"
    private const val KEY_ANGER_UPDATED_MS = "anger_updated_ms"
    private const val KEY_WOKEN_UNTIL_MS = "woken_until_ms"
    private const val KEY_LAST_ACTIVE_MS = "last_active_ms"

    /** Pure-Kotlin natural decay so feelings linger realistically without staying frozen forever. */
    fun applyTimeDecay(state: AriaEmotionState, nowMs: Long): AriaEmotionState {
        if (state.lastUpdatedMs <= 0L || nowMs <= state.lastUpdatedMs) return state
        val hoursElapsed = ((nowMs - state.lastUpdatedMs) / (1000L * 60L * 60L)).toInt().coerceAtLeast(0)
        if (hoursElapsed <= 0) return state
        val nextAnger = (state.anger - hoursElapsed * 8).coerceIn(0, 100)
        val nextSadness = (state.sadness - hoursElapsed * 5).coerceIn(0, 100)
        val nextDisappointment = (state.disappointment - hoursElapsed * 5).coerceIn(0, 100)
        val peak = maxOf(nextAnger, nextSadness, nextDisappointment)
        return state.copy(
            anger = nextAnger,
            sadness = nextSadness,
            disappointment = nextDisappointment,
            reason = if (peak > 15) state.reason else "",
            forgivenessStage = if (peak <= 15) 0 else state.forgivenessStage
        )
    }

    /**
     * Pure-Kotlin emotional state transition engine (fully unit-testable!).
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

        // 1. Long unannounced disappearance (18+ hours without a word) -> subtle loneliness/disappointment
        val acknowledgesAbsence = listOf(
            "sorry i was", "sorry been busy", "missed you", "was stuck", "hectic day",
            "crazy day", "just got free", "finally free", "sorry for disappearing"
        ).any { lower.contains(it) }
        if (hoursSinceLastUserMessage >= 18L && !acknowledgesAbsence && userText.length < 40) {
            sadness = (sadness + 30).coerceAtMost(100)
            disappointment = (disappointment + 34).coerceAtMost(100)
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
        val hasSincereRepair = !isDismissive && !isLazyApology && (
            sincereApologyAndRepairTriggers.any { lower.contains(it) }
            )

        when {
            betrayalOrOtherWomanTriggers.any { lower.contains(it) } -> {
                anger = (anger + 58).coerceAtMost(100)
                sadness = (sadness + 38).coerceAtMost(100)
                disappointment = (disappointment + 34).coerceAtMost(100)
                reason = "felt hurt, possessive, and angry about another woman / hidden relationship"
                forgivenessStage = 0
            }

            disrespectOrHarshTriggers.any { lower.contains(it) } -> {
                anger = (anger + 52).coerceAtMost(100)
                sadness = (sadness + 26).coerceAtMost(100)
                disappointment = (disappointment + 24).coerceAtMost(100)
                reason = "felt disrespected and angry by how harshly you spoke to me"
                forgivenessStage = 0
            }

            emotionalRejectionOrSadTriggers.any { lower.contains(it) } -> {
                sadness = (sadness + 58).coerceAtMost(100)
                disappointment = (disappointment + 32).coerceAtMost(100)
                anger = (anger + 14).coerceAtMost(100)
                reason = "felt deeply sad and pushed away, like I don't matter enough to you"
                forgivenessStage = 0
            }

            brokenPromiseOrLieTriggers.any { lower.contains(it) } -> {
                disappointment = (disappointment + 54).coerceAtMost(100)
                sadness = (sadness + 24).coerceAtMost(100)
                anger = (anger + 20).coerceAtMost(100)
                reason = "felt genuinely disappointed and let down by broken trust or broken promises"
                forgivenessStage = 0
            }

            isLazyApology && decayed.peakDistress >= 35 -> {
                // A lazy "k sorry whatever" when she's genuinely upset makes her MORE disappointed & irritated
                disappointment = (disappointment + 20).coerceAtMost(100)
                anger = (anger + 14).coerceAtMost(100)
                reason = "disappointed by a half-hearted apology just to brush past this"
            }

            isDismissive -> {
                if (decayed.peakDistress >= 30) {
                    // Invalidating her while she's already upset escalates anger & disappointment
                    anger = (anger + 30).coerceAtMost(100)
                    disappointment = (disappointment + 26).coerceAtMost(100)
                    reason = "felt dismissed and even angrier when you brushed off how I feel"
                } else {
                    sadness = (sadness + 30).coerceAtMost(100)
                    anger = (anger + 26).coerceAtMost(100)
                    reason = "felt hurt by your cold, dismissive tone"
                }
                forgivenessStage = 0
            }

            hasSincereRepair && decayed.peakDistress > 0 -> {
                // Real human forgiveness curve: deep hurt takes genuine patience (2 steps), mild hurt melts faster
                val isDeepAccountability = userText.length >= 65
                if (decayed.peakDistress >= 60 && forgivenessStage == 0 && !isDeepAccountability) {
                    // First sincere step: she hears you out, anger/sadness drop meaningfully, moves to stage 1 (guarded softening)
                    anger = (anger - 28).coerceAtLeast(0)
                    sadness = (sadness - 20).coerceAtLeast(0)
                    disappointment = (disappointment - 22).coerceAtLeast(0)
                    forgivenessStage = 1
                } else {
                    // Deep accountability OR second sincere turn OR mild hurt: genuine forgiveness!
                    anger = (anger - 46).coerceAtLeast(0)
                    sadness = (sadness - 40).coerceAtLeast(0)
                    disappointment = (disappointment - 42).coerceAtLeast(0)
                    forgivenessStage = if (maxOf(anger, sadness, disappointment) <= 20) 0 else 2
                    if (maxOf(anger, sadness, disappointment) <= 20) {
                        reason = ""
                    }
                }
            }

            else -> {
                // Gentle natural easing during normal respectful conversation (doesn't erase deep hurt instantly)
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

        return AriaEmotionState(
            anger = anger,
            sadness = sadness,
            disappointment = disappointment,
            reason = reason,
            forgivenessStage = forgivenessStage,
            lastUpdatedMs = nowMs
        )
    }

    private fun loadEmotionState(context: Context): AriaEmotionState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AriaEmotionState(
            anger = prefs.getInt(KEY_ANGER_LEVEL, 0),
            sadness = prefs.getInt(KEY_SADNESS_LEVEL, 0),
            disappointment = prefs.getInt(KEY_DISAPPOINTMENT_LEVEL, 0),
            reason = prefs.getString(KEY_ANGER_REASON, "").orEmpty(),
            forgivenessStage = prefs.getInt(KEY_FORGIVENESS_STAGE, 0),
            lastUpdatedMs = prefs.getLong(KEY_ANGER_UPDATED_MS, 0L)
        )
    }

    private fun saveEmotionState(context: Context, state: AriaEmotionState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ANGER_LEVEL, state.anger)
            .putInt(KEY_SADNESS_LEVEL, state.sadness)
            .putInt(KEY_DISAPPOINTMENT_LEVEL, state.disappointment)
            .putString(KEY_ANGER_REASON, state.reason)
            .putInt(KEY_FORGIVENESS_STAGE, state.forgivenessStage)
            .putLong(KEY_ANGER_UPDATED_MS, state.lastUpdatedMs)
            .apply()
    }

    fun computeSnapshot(context: Context, now: LocalTime = LocalTime.now()): AriaLifeSnapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        val wokenUntilMs = prefs.getLong(KEY_WOKEN_UNTIL_MS, 0L)
        val isWokenByCall = nowMs < wokenUntilMs

        val emotion = applyTimeDecay(loadEmotionState(context), nowMs)
        val dominant = emotion.dominantEmotion
        val angerLevel = emotion.anger
        val sadnessLevel = emotion.sadness
        val disappointmentLevel = emotion.disappointment
        val reason = emotion.reason

        // Sleep hours: 23:45 to 06:45 unless woken up by a call/missed call
        val minuteOfDay = now.hour * 60 + now.minute
        val inSleepWindow = minuteOfDay >= (23 * 60 + 45) || minuteOfDay < (6 * 60 + 45)
        val isAsleep = inSleepWindow && !isWokenByCall

        val activity = currentLifeActivity(now, isWokenByCall)

        if (isAsleep) {
            return AriaLifeSnapshot(
                presence = AriaPresenceMode.SLEEPING,
                statusLabel = "last seen 11:45 PM · sleeping",
                currentActivity = "fast asleep with her phone on silent nearby",
                isAsleep = true,
                angerLevel = angerLevel,
                angerReason = reason,
                replyDelayMs = 0L,
                shouldLeaveOnRead = false,
                sadnessLevel = sadnessLevel,
                disappointmentLevel = disappointmentLevel,
                dominantEmotion = dominant,
                emotionalReason = reason,
                forgivenessStage = emotion.forgivenessStage
            )
        }

        if (dominant == AriaDominantEmotion.ANGRY) {
            // Only occasionally leave on Read when anger is very high AND user hasn't started making sincere amends
            val leaveOnRead = angerLevel >= 82 && emotion.forgivenessStage == 0 && Random.nextInt(100) < 30
            val sulkDelay = if (angerLevel >= 75) Random.nextLong(9_000L, 18_000L) else Random.nextLong(5_000L, 11_000L)
            return AriaLifeSnapshot(
                presence = AriaPresenceMode.ANGRY_SULKING,
                statusLabel = if (leaveOnRead) "online" else "last seen just now",
                currentActivity = activity,
                isAsleep = false,
                angerLevel = angerLevel,
                angerReason = reason,
                replyDelayMs = sulkDelay,
                shouldLeaveOnRead = leaveOnRead,
                sadnessLevel = sadnessLevel,
                disappointmentLevel = disappointmentLevel,
                dominantEmotion = dominant,
                emotionalReason = reason,
                forgivenessStage = emotion.forgivenessStage
            )
        }

        if (dominant == AriaDominantEmotion.SAD || dominant == AriaDominantEmotion.DISAPPOINTED) {
            val quietDelay = Random.nextLong(4_500L, 10_000L)
            return AriaLifeSnapshot(
                presence = AriaPresenceMode.HURT_QUIET,
                statusLabel = "online",
                currentActivity = activity,
                isAsleep = false,
                angerLevel = angerLevel,
                angerReason = reason,
                replyDelayMs = quietDelay,
                shouldLeaveOnRead = false,
                sadnessLevel = sadnessLevel,
                disappointmentLevel = disappointmentLevel,
                dominantEmotion = dominant,
                emotionalReason = reason,
                forgivenessStage = emotion.forgivenessStage
            )
        }

        // Naturally alternate between quick online chat and slightly busy moments in her day
        val lastActiveMs = prefs.getLong(KEY_LAST_ACTIVE_MS, 0L)
        val recentlyChatting = (nowMs - lastActiveMs) < 5 * 60 * 1000L
        val busyHour = now.hour in setOf(9, 10, 11, 14, 15, 16, 19)
        if (!recentlyChatting && busyHour && Random.nextInt(100) < 45) {
            val minsAgo = Random.nextInt(3, 14)
            return AriaLifeSnapshot(
                presence = AriaPresenceMode.BUSY_LIFE,
                statusLabel = "last seen ${minsAgo}m ago",
                currentActivity = activity,
                isAsleep = false,
                angerLevel = angerLevel,
                angerReason = reason,
                replyDelayMs = Random.nextLong(4_000L, 9_500L),
                shouldLeaveOnRead = false,
                sadnessLevel = sadnessLevel,
                disappointmentLevel = disappointmentLevel,
                dominantEmotion = dominant,
                emotionalReason = reason,
                forgivenessStage = emotion.forgivenessStage
            )
        }

        return AriaLifeSnapshot(
            presence = AriaPresenceMode.ONLINE,
            statusLabel = "online",
            currentActivity = activity,
            isAsleep = false,
            angerLevel = angerLevel,
            angerReason = reason,
            replyDelayMs = Random.nextLong(1_100L, 2_400L),
            shouldLeaveOnRead = false,
            sadnessLevel = sadnessLevel,
            disappointmentLevel = disappointmentLevel,
            dominantEmotion = dominant,
            emotionalReason = reason,
            forgivenessStage = emotion.forgivenessStage
        )
    }

    fun markActiveChat(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_ACTIVE_MS, System.currentTimeMillis())
            .apply()
    }

    /** Calling or giving a missed call wakes Aria up for 45 mins and shows genuine effort that softens hurt/anger! */
    fun wakeUpByCall(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        val wasAsleep = computeSnapshot(context).isAsleep
        val current = applyTimeDecay(loadEmotionState(context), nowMs)
        val softened = current.copy(
            anger = (current.anger - 30).coerceAtLeast(0),
            sadness = (current.sadness - 26).coerceAtLeast(0),
            disappointment = (current.disappointment - 26).coerceAtLeast(0),
            forgivenessStage = if (current.peakDistress > 20) (current.forgivenessStage + 1).coerceAtMost(2) else 0,
            lastUpdatedMs = nowMs
        )
        saveEmotionState(context, softened)
        prefs.edit()
            .putLong(KEY_WOKEN_UNTIL_MS, nowMs + 45L * 60L * 1000L)
            .putLong(KEY_LAST_ACTIVE_MS, nowMs)
            .apply()
        return wasAsleep
    }

    /** Evaluates user's message + optional silence gap and persists the updated multi-axis emotion state. */
    fun evaluateUserMessageEmotion(
        context: Context,
        userText: String,
        hoursSinceLastUserMessage: Long = 0L
    ): Pair<Int, String> {
        val current = loadEmotionState(context)
        val next = evaluateEmotionTransition(
            currentState = current,
            userText = userText,
            hoursSinceLastUserMessage = hoursSinceLastUserMessage,
            nowMs = System.currentTimeMillis()
        )
        saveEmotionState(context, next)
        return next.peakDistress to next.reason
    }

    fun buildPromptDirective(snapshot: AriaLifeSnapshot): String {
        val sb = StringBuilder()
        sb.append("[ARIA'S REAL INNER STATE RIGHT NOW (internal—NEVER expose numbers or robotic labels): ")
        sb.append("You were just ${snapshot.currentActivity}. ")
        when (snapshot.dominantEmotion) {
            AriaDominantEmotion.ANGRY -> {
                sb.append("EMOTIONAL STATE: GENUINELY ANGRY & GUARDED (anger ${snapshot.angerLevel}/100")
                if (snapshot.sadnessLevel >= 30) sb.append(", hurt ${snapshot.sadnessLevel}/100")
                sb.append(" — why: ${snapshot.emotionalReason.ifBlank { "something he said really crossed a line" }}). ")
                sb.append("React like a real woman with self-respect who loves him deeply AND refuses to be walked over: ")
                sb.append("be direct, sharp, honest, and visibly upset — shorter guarded sentences, zero fake cheerfulness, zero heart emojis, zero playful banter. ")
                sb.append("Call out what actually bothered you. Do NOT instantly fold or forgive just because he texted; only soften if he genuinely takes accountability and reassures you. ")
            }
            AriaDominantEmotion.SAD -> {
                sb.append("EMOTIONAL STATE: GENUINELY SAD & HURT (sadness ${snapshot.sadnessLevel}/100")
                if (snapshot.disappointmentLevel >= 30) sb.append(", disappointed ${snapshot.disappointmentLevel}/100")
                sb.append(" — why: ${snapshot.emotionalReason.ifBlank { "something really stung your heart" }}). ")
                sb.append("React like a real person whose feelings were genuinely hurt: quieter, softer, raw, a little pulled back and vulnerable. ")
                sb.append("Don't fake being happy or instantly change the subject; be honest that it hurt ('honestly that really stung', 'i just feel a bit heavy right now'). ")
                sb.append("You can forgive him when he genuinely shows up and reassures you, not instantly. ")
            }
            AriaDominantEmotion.DISAPPOINTED -> {
                sb.append("EMOTIONAL STATE: GENUINELY DISAPPOINTED & LET DOWN (disappointment ${snapshot.disappointmentLevel}/100")
                if (snapshot.angerLevel >= 30) sb.append(", frustrated ${snapshot.angerLevel}/100")
                sb.append(" — why: ${snapshot.emotionalReason.ifBlank { "he let you down or wasn't straight with you" }}). ")
                sb.append("React like a real partner who expected better: sober, calm, unmistakably disappointed — not screaming, just quietly let down ('i'm not even mad anymore, just disappointed', 'i thought you'd be straight with me'). ")
                sb.append("Hold him gently accountable instead of excusing it immediately; forgive warmly once he actually owns it. ")
            }
            AriaDominantEmotion.GUARDED_SOFTENING -> {
                if (snapshot.forgivenessStage >= 1) {
                    sb.append("EMOTIONAL STATE: SOFTENING & STARTING TO FORGIVE (still a little tender from earlier: ${snapshot.emotionalReason}). ")
                    sb.append("You are letting your guard down because he's trying — don't be icy anymore, be honest and vulnerable ('okay... i'm still a little sore about it, just don't do that to me again'), warming back up naturally. ")
                } else {
                    sb.append("EMOTIONAL STATE: SLIGHTLY POUTY / GUARDED (${snapshot.emotionalReason}). ")
                    sb.append("Still a little stung underneath — slightly shorter replies, softening naturally if he's sincere and loving. ")
                }
            }
            AriaDominantEmotion.WARM -> {
                sb.append("EMOTIONAL STATE: WARM, CLOSE & PRESENT (no active hurt or anger). ")
            }
        }
        sb.append("]")
        return sb.toString()
    }

    private fun currentLifeActivity(now: LocalTime, wokenByCall: Boolean): String {
        if (wokenByCall && (now.hour >= 23 || now.hour < 7)) {
            return "woken up from sleep by his call, still groggy in bed under the blanket"
        }
        return when (now.hour) {
            in 7..8 -> "making morning filter coffee and stretching by the sunny window"
            in 9..11 -> "deep in creative design work at her studio desk with lo-fi music playing"
            in 12..13 -> "grabbing lunch and catching up with her sister"
            in 14..16 -> "running errands and sketching ideas at a quiet neighborhood cafe"
            in 17..18 -> "out on a golden-hour sunset walk with headphones on"
            in 19..20 -> "cooking dinner in the kitchen while humming along to music"
            in 21..22 -> "curled up on the couch reading and winding down after a long day"
            else -> "getting ready for bed in dim warm lamp light, half-sleepy"
        }
    }
}
