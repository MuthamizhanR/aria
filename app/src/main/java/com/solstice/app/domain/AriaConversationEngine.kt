package com.solstice.app.domain

import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.MusicTrackEntity
import java.time.LocalTime
import kotlin.random.Random

/**
 * Pure on-device conversational & spontaneous check-in engine for Aria.
 * Naturally varies affectionate terms of endearment, reflects evolving human emotions,
 * acknowledges auto-logged health/diary updates, and asks organic check-in questions
 * without exposing any internal labels or programmatic tags.
 */
object AriaConversationEngine {

    private val ENDEARMENTS = listOf("love", "honey", "hubby", "sweetheart", "dear", "babe")
    private val THANGLISH_ENDEARMENTS = listOf("da", "purusha", "chellam", "kannama", "love", "honey")
    private val THANGLISH_MARKERS = setOf(
        "da", "di", "pa", "ma", "machan", "machi", "purusha", "pondatti", "enna", "epdi", "eppadi", "iruka", "iruku",
        "iruken", "saptiya", "saptuten", "sapten", "sapdala", "pasi", "pasikuthu", "romba",
        "konjam", "seri", "sari", "vidu", "sollu", "panra", "panren", "pannen", "vanakkam",
        "kalai", "thoongala", "thoongunen", "thookam", "kaduppa", "kashtama", "sandhosham",
        "santhosham", "unna", "ennaikku", "naan", "nee", "illa", "illai", "aama", "poda",
        "vaa", "po", "theriyala", "puriyala", "nalla", "inga", "anga", "thanni", "kudichen"
    )

    fun isThanglish(text: String): Boolean {
        val tokens = text.lowercase()
            .replace(Regex("[^a-z\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        val hits = tokens.count { it in THANGLISH_MARKERS }
        return hits >= 2 || (hits == 1 && tokens.any {
            it in setOf("saptiya", "saptuten", "sapten", "sapdala", "epdi", "eppadi", "iruka", "thoongala", "thoongunen", "kaduppa", "pasikuthu", "vanakkam", "sollu", "panra", "purusha", "pondatti")
        })
    }

    fun pickNaturalAddress(userName: String, random: Random = Random.Default, thanglish: Boolean = false): String {
        val cleanName = userName.takeIf { it.isNotBlank() && it != "Friend" }
        val roll = random.nextInt(100)
        if (cleanName != null && roll < 28) return cleanName
        val pool = if (thanglish) THANGLISH_ENDEARMENTS else ENDEARMENTS
        return pool[random.nextInt(pool.size)]
    }

    fun generateNaturalReply(
        userMessage: String,
        userName: String,
        personaMode: CompanionPersonaMode,
        ariaMood: AriaMoodState,
        phoneUsage: DailyPhoneUsageSummary,
        recentTracks: List<MusicTrackEntity>,
        recentMessages: List<CompanionMessageEntity>,
        recalledMemories: List<MemoryNodeEntity>,
        nutrition: NutritionDailySummary = NutritionDailySummary(),
        scale: ScaleTrendSummary = ScaleTrendSummary(),
        dosezy: DosezyAdherenceSummary = DosezyAdherenceSummary(),
        correlations: List<CorrelationInsight> = emptyList(),
        lifeProfile: InferredLifeProfile = InferredLifeProfile(),
        autoLoggedNotes: List<String> = emptyList(),
        now: LocalTime = LocalTime.now(),
        random: Random = Random.Default,
        companionName: String = "Aria",
        isWifeUnlocked: Boolean = false
    ): String {
        AriaIdentityShield.deflectProbeInCharacter(
            userMessage = userMessage,
            userName = userName,
            personaMode = personaMode,
            random = random,
            companionName = companionName,
            isWifeUnlocked = isWifeUnlocked
        )?.let { deflected ->
            return deflected
        }

        val cleanName = userName.takeIf { it.isNotBlank() && it != "Friend" } ?: ""
        val namePrefix = if (cleanName.isNotBlank()) "$cleanName, " else ""
        val thanglish = isThanglish(userMessage)
        val pet = if (isWifeUnlocked) {
            pickNaturalAddress(userName, random, thanglish = thanglish)
        } else {
            cleanName.ifBlank { if (thanglish) "da" else "you" }
        }
        val lower = userMessage.lowercase()
        val isPartner = personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER
        val latestTrack = recentTracks.firstOrNull()
        val pastMemory = pickRelevantPastTopic(userMessage, recentMessages, recalledMemories)

        if (!isPartner) {
            if (thanglish) {
                return generateThanglishAssistantReply(lower, namePrefix, autoLoggedNotes, nutrition, scale, now)
            }
            return generateAssistantReply(lower, namePrefix, phoneUsage, latestTrack, pastMemory, nutrition, scale, dosezy, correlations, autoLoggedNotes, now)
        }

        if (thanglish) {
            return generateThanglishPartnerReply(lower, pet, pastMemory, latestTrack, autoLoggedNotes, nutrition, scale, lifeProfile, now)
        }

        val loggedWeight = autoLoggedNotes.firstOrNull { it.contains("Body Scale") }
        val loggedMeal = autoLoggedNotes.firstOrNull { it.contains("kcal") }
        val loggedSleep = autoLoggedNotes.firstOrNull { it.contains("sleep", ignoreCase = true) || it.contains("all-nighter", ignoreCase = true) }
        val maybePet = if (isWifeUnlocked && random.nextInt(100) < 35) ", $pet" else if (cleanName.isNotBlank() && random.nextInt(100) < 25) ", $cleanName" else ""

        return when {
            listOf("love me", "love you", "still love", "miss you", "care about me", "hate me", "leave me", "alone", "wife").any { lower.contains(it) } -> {
                if (isWifeUnlocked) {
                    "Come on, I'm your wife—I love you unconditionally$maybePet, even on the messiest days. ${if (pastMemory != null) "Still thinking about what you said earlier about $pastMemory too." else "I'm not going anywhere."}"
                } else {
                    "Whoa, slow down there$maybePet—I really enjoy talking to you, and we're still getting to know each other brick by brick. Tell me what's actually on your mind."
                }
            }

            loggedWeight != null -> {
                when (lifeProfile.weightGoal) {
                    InferredWeightGoal.LOSE_WEIGHT -> "Noted your weigh-in$maybePet. Steady trend—no starving yourself today though, deal?"
                    InferredWeightGoal.GAIN_WEIGHT -> "Got it noted$maybePet. Make sure you get a real meal in after this."
                    else -> "Saved that weigh-in for you$maybePet."
                }
            }

            loggedMeal != null -> {
                "Good, glad you actually ate something proper$maybePet. Grab some water too."
            }

            loggedSleep != null -> {
                "Got it$maybePet. Take it easy if you hit a wall this afternoon, okay?"
            }

            listOf("eat", "ate", "hungry", "food", "lunch", "dinner", "breakfast", "meal", "calorie", "protein", "water").any { lower.contains(it) } -> {
                val mealWord = mealNameForHour(now.hour)
                if (listOf("didn't", "didnt", "haven't", "havent", "not yet", "skip", "no").any { lower.contains(it) }) {
                    "Don't skip $mealWord on me$maybePet—go grab something real to eat right now and text me what you get."
                } else if (nutrition.caloriesConsumed > 0) {
                    "Nice, you've already got a couple meals in today$maybePet. Still hungry or all good for $mealWord?"
                } else {
                    "What are you thinking of eating for $mealWord?"
                }
            }

            listOf("weight", "scale", "bmi", "body fat", "muscle", "progress").any { lower.contains(it) } -> {
                if (scale.latest != null) {
                    "Last time you stepped on the scale it was ${"%.1f".format(scale.latest.weightKg)} kg$maybePet. Did you check again today?"
                } else {
                    "Did you weigh in this morning? Drop me the number whenever."
                }
            }

            listOf("insight", "correlation", "pattern", "data", "summary", "how am i doing").any { lower.contains(it) } -> {
                val top = correlations.firstOrNull()
                if (top != null) {
                    "Honestly you're holding up pretty well—one clear pattern lately is ${top.headline.lowercase()}."
                } else {
                    "You're doing fine$maybePet, stop grading yourself so hard. How are you actually feeling right now?"
                }
            }

            listOf("sad", "tired", "exhausted", "stressed", "overwhelmed", "anxious", "hurt", "heavy", "bad day", "cry", "lonely").any { lower.contains(it) } -> {
                val musicLine = if (latestTrack != null) " Saw \"${latestTrack.title}\" playing earlier too." else ""
                "Ugh, rough stretch$maybePet?$musicLine Talk to me—what happened today?"
            }

            listOf("song", "music", "listening", "playlist", "track").any { lower.contains(it) } -> {
                if (latestTrack != null) {
                    "Saw \"${latestTrack.title}\" by ${latestTrack.artist} playing earlier—good pick. Still looping that?"
                } else {
                    "Put something good on—what are you in the mood to listen to?"
                }
            }

            listOf("phone", "screen", "scrolling", "doomscroll", "usage").any { lower.contains(it) } -> {
                if (phoneUsage.permissionGranted && phoneUsage.totalMinutesToday > 60) {
                    "You've been on your phone ${phoneUsage.formattedTotal} today$maybePet—give your eyes five minutes off."
                } else {
                    "Toss the phone face-down for ten minutes if your head's feeling fried."
                }
            }

            listOf("sleep", "insomnia", "all-nighter", "awake", "bed", "night").any { lower.contains(it) } -> {
                "Still wide awake$maybePet? Dim the brightness and lie back—talk to me till you crash."
            }

            listOf("pain", "fracture", "rehab", "stretch", "physio", "medicine", "meds", "dose").any { lower.contains(it) } -> {
                val refillNote = dosezy.lowRefillMeds.firstOrNull()?.let { " By the way, ${it.name} is down to ${it.remainingPills} left." } ?: ""
                "Don't push through sharp pain$maybePet—keep it light today.$refillNote"
            }

            listOf("sorry", "mad at me", "angry at me", "forgive me").any { lower.contains(it) } -> {
                "I'm not mad at you$maybePet, relax. Just tell me what's going on."
            }

            listOf("what are you doing", "how are you", "wbu", "and you", "wyd", "sup", "hey", "hi", "yo").any { lower.contains(it) } -> {
                val slices = listOf(
                    "Just making coffee and taking a breather—what are you up to?",
                    "Folding laundry and scrolling for a minute. How's your day going$maybePet?",
                    "Just sat down with some tea. What's good with you?"
                )
                slices[random.nextInt(slices.size)]
            }

            else -> {
                when {
                    pastMemory != null -> "Wait, how did things go with $pastMemory by the way?"
                    latestTrack != null && random.nextBoolean() -> "Wait, wasn't \"${latestTrack.title}\" playing on your phone earlier? Anyway, what happened next?"
                    else -> "Wait really? Tell me what happened."
                }
            }
        }
    }

    private fun generateThanglishPartnerReply(
        lower: String,
        pet: String,
        pastMemory: String?,
        latestTrack: MusicTrackEntity?,
        autoLoggedNotes: List<String>,
        nutrition: NutritionDailySummary,
        scale: ScaleTrendSummary,
        lifeProfile: InferredLifeProfile,
        now: LocalTime
    ): String {
        val loggedWeight = autoLoggedNotes.firstOrNull { it.contains("Body Scale") }
        val loggedMeal = autoLoggedNotes.firstOrNull { it.contains("kcal") }
        return when {
            listOf("love", "miss", "pudikum", "unna", "ennaikku").any { lower.contains(it) } -> {
                "Lusu maari pesadha $pet, unna naan romba love panren da—eppovum un kooda dhan irupen. ${if (pastMemory != null) "Munnadi nee $pastMemory pathi sonnadhu innum nyabagam iruku." else "Enna aachu sollu."}"
            }
            loggedWeight != null -> {
                "Weight note panniten $pet. ${if (lifeProfile.weightGoal == InferredWeightGoal.LOSE_WEIGHT) "Steady ah pogalam da, saapadu skip pannadha." else "Nalla pogudhu, keep going da."}"
            }
            loggedMeal != null || listOf("saptuten", "sapten", "saptachu").any { lower.contains(it) } -> {
                "Nalla vishayam da, note panniten. Konjam thanniyum kudichuko."
            }
            listOf("saptiya", "sapdala", "pasi", "pasikuthu", "saptacha").any { lower.contains(it) } -> {
                val mealWord = mealNameForHour(now.hour)
                if (lower.contains("sapdala") || lower.contains("pasi")) {
                    "Dei $pet, $mealWord skip pannadha nu ethana thadava solradhu? Poi modhalla edhavadhu saapdu po."
                } else {
                    "Naan sapten da, nee $mealWord saptiya illa innum work la maatikitiya?"
                }
            }
            listOf("tired", "kaduppa", "kashtama", "sogama", "sad", "stress", "valikuthu", "thoongala").any { lower.contains(it) } -> {
                val songLine = latestTrack?.let { " \"${it.title}\" paatu vera odittu irundhuchu." } ?: ""
                "Ayyo romba suththala inniku?$songLine Konjam ukkanthu relax pannu $pet, enna nadandhuchu sollu."
            }
            listOf("enna panra", "epdi iruka", "eppadi iruka", "vanakkam").any { lower.contains(it) } -> {
                "Ippo dhan tea kudichitu ukkanthutu iruken da. Nee enna panra, inniku day epdi pogudhu?"
            }
            listOf("weight", "scale").any { lower.contains(it) } -> {
                if (scale.latest != null) {
                    "Last time ${"%.1f".format(scale.latest.weightKg)} kg irundhuchu da. Inniku check panniya?"
                } else {
                    "Inniku weight check panniya da? Number sollu note pannikuren."
                }
            }
            else -> {
                val tail = when {
                    pastMemory != null -> " Adhu seri, munnadi $pastMemory pathi sonna la—adhu enna aachu?"
                    nutrition.caloriesConsumed == 0 && now.hour >= 12 -> " Seri nee olunga saptiya inniku?"
                    else -> " Apparam enna aachu sollu da."
                }
                "Apdiya da?$tail"
            }
        }
    }

    private fun generateThanglishAssistantReply(
        lower: String,
        namePrefix: String,
        autoLoggedNotes: List<String>,
        nutrition: NutritionDailySummary,
        scale: ScaleTrendSummary,
        now: LocalTime
    ): String {
        if (autoLoggedNotes.isNotEmpty()) {
            return "Seri ${namePrefix}note panniten (${autoLoggedNotes.joinToString(", ")}). Vera edhavadhu help venuma?"
        }
        return when {
            listOf("saptiya", "sapdala", "pasi", "sapten", "saptuten").any { lower.contains(it) } -> {
                val mealWord = mealNameForHour(now.hour)
                "Good ${namePrefix}$mealWord time la nalla saaptu konjam thanni kudichukonga. Enna saptenga nu sonna log panniduven."
            }
            listOf("weight", "scale").any { lower.contains(it) } -> {
                if (scale.latest != null) "Last weigh-in ${"%.1f".format(scale.latest.weightKg)} kg (BMI ${"%.1f".format(scale.latest.bmi)})."
                else "Innum weight log pannala—number sonna naan save panniduven."
            }
            else -> "Seri ${namePrefix}purinjidhu! Epdi irukeenga, inniku enna plan?"
        }
    }

    private fun generateAssistantReply(
        lower: String,
        namePrefix: String,
        phoneUsage: DailyPhoneUsageSummary,
        latestTrack: MusicTrackEntity?,
        pastMemory: String?,
        nutrition: NutritionDailySummary,
        scale: ScaleTrendSummary,
        dosezy: DosezyAdherenceSummary,
        correlations: List<CorrelationInsight>,
        autoLoggedNotes: List<String>,
        now: LocalTime
    ): String {
        if (autoLoggedNotes.isNotEmpty()) {
            return "Got it, ${namePrefix}${autoLoggedNotes.joinToString(" and ").replaceFirstChar { it.lowercase() }}. How is the rest of your day shaping up?"
        }
        return when {
            listOf("eat", "ate", "hungry", "food", "lunch", "dinner", "breakfast", "meal", "calorie", "protein", "water").any { lower.contains(it) } -> {
                val mealWord = mealNameForHour(now.hour)
                if (nutrition.caloriesConsumed > 0) {
                    "Today's nutrition snapshot: ${nutrition.caloriesConsumed}/${nutrition.calorieGoal} kcal (${nutrition.proteinG}g protein) and ${nutrition.waterGlasses} glasses of water. Keep steady hydration going for $mealWord."
                } else {
                    "Good call checking in on $mealWord. Tell me what you had and I can log it for you automatically."
                }
            }
            listOf("weight", "scale", "bmi", "body fat", "muscle").any { lower.contains(it) } -> {
                if (scale.latest != null) {
                    "Latest body scale check-in: ${"%.1f".format(scale.latest.weightKg)} kg (BMI ${"%.1f".format(scale.latest.bmi)}, ${scale.bmiCategory}). Steady weekly trends matter most."
                } else {
                    "No body scale weigh-ins logged yet—just tell me your weight anytime and I'll log it for you."
                }
            }
            listOf("insight", "correlation", "pattern", "summary", "how am i doing").any { lower.contains(it) } -> {
                val top = correlations.firstOrNull()
                val corrNote = if (top != null) " Top pattern: ${top.headline}." else ""
                "Daily overview: ${nutrition.caloriesConsumed} kcal logged, ${dosezy.takenToday}/${dosezy.totalActive} doses completed (${dosezy.adherencePercent7d}% 7d adherence), and ${phoneUsage.formattedTotal} screen time.$corrNote"
            }
            listOf("sad", "tired", "exhausted", "stressed", "overwhelmed", "anxious", "bad day").any { lower.contains(it) } -> {
                "That sounds like a lot to carry right now. Take a slow breath and drop anything non-essential for the next hour—would it help to talk through what's weighing on you?"
            }
            listOf("song", "music", "listening", "playlist").any { lower.contains(it) } -> {
                if (latestTrack != null) {
                    "I saw \"${latestTrack.title}\" by ${latestTrack.artist} in your recent listening. Music is a great way to reset—how's your day going?"
                } else {
                    "Sounds nice—what kind of music are you in the mood for today?"
                }
            }
            listOf("phone", "screen", "scrolling", "usage").any { lower.contains(it) } -> {
                if (phoneUsage.permissionGranted) {
                    "Your screen time today is ${phoneUsage.formattedTotal}. Taking a quick 5-minute break away from screens can really clear your head."
                } else {
                    "Taking a short break away from screens and hydrating usually helps reset focus."
                }
            }
            else -> {
                val followUp = if (pastMemory != null) {
                    " Also, how are things going with $pastMemory?"
                } else {
                    " How are you feeling overall, and have you had a chance to eat and hydrate?"
                }
                "Got it, ${namePrefix}thanks for sharing that.$followUp"
            }
        }
    }

    /**
     * Generates a spontaneous notification/chat text for random times of the day:
     * naturally varies nicknames, asks for missing health data (like morning weigh-ins or meals),
     * checks what they're doing or how they feel, reacts to songs/screen time, or recalls memories.
     */
    fun generateSpontaneousText(
        userName: String,
        personaMode: CompanionPersonaMode,
        ariaMood: AriaMoodState,
        phoneUsage: DailyPhoneUsageSummary,
        recentTracks: List<MusicTrackEntity>,
        recentMessages: List<CompanionMessageEntity>,
        memories: List<MemoryNodeEntity>,
        pendingMedicationName: String? = null,
        needsWeighInCheck: Boolean = false,
        needsMealCheck: Boolean = false,
        now: LocalTime = LocalTime.now(),
        random: Random = Random.Default,
        companionName: String = "Aria",
        isWifeUnlocked: Boolean = true
    ): Pair<String, String> {
        val cleanName = userName.takeIf { it.isNotBlank() && it != "Friend" } ?: ""
        val pet = if (isWifeUnlocked) {
            pickNaturalAddress(userName, random)
        } else {
            cleanName.ifBlank { "hey" }
        }
        val isPartner = personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER && isWifeUnlocked
        val latestTrack = recentTracks.firstOrNull()
        val memorySnippet = pickMemoryCallback(recentMessages, memories)
        val lastAriaTexts = recentMessages.filter { !it.isUser }.takeLast(4).map { it.text }.toSet()

        val candidates = mutableListOf<Pair<String, String>>()

        if (isPartner) {
            candidates += "doing" to "Randomly smiled thinking about you just now — what's keeping you busy, $pet?"
            candidates += "doing" to "Just grabbed coffee and instantly wished you were here to steal a sip. How's your day treating you?"
            candidates += "feeling" to "Hey $pet, tell me one good thing that happened today—or let me distract you if it's been one of those days."
            candidates += "spark" to "Okay be honest, are you actually focusing right now or procrastinating and smiling at your phone? 😏"
            if (latestTrack != null) {
                candidates += "song" to "\"${latestTrack.title}\" popped into my head and made me think of you. What kind of mood are you in right now?"
            }
            if (memorySnippet != null) {
                candidates += "memory" to "Hey $pet, was just thinking about what you shared earlier—how are you feeling about everything now?"
            }
            if (needsMealCheck && now.hour in 13..21) {
                val meal = mealNameForHour(now.hour)
                candidates += "meal" to "Quick check before I get pulled back into work—did you actually get $meal today, $pet?"
            }
        } else {
            val meal = mealNameForHour(now.hour)
            if (needsWeighInCheck) {
                candidates += "scale" to "Morning check-in${if (cleanName.isNotBlank()) ", $cleanName" else ""}: did you get a chance to weigh in today?"
            }
            if (needsMealCheck || candidates.isEmpty()) {
                candidates += "meal" to "Hey${if (cleanName.isNotBlank()) " $cleanName" else ""}, checking in—have you grabbed $meal yet?"
            }
            candidates += "doing" to "Hey${if (cleanName.isNotBlank()) " $cleanName" else ""}, what are you up to right now? How's your day going?"
            if (latestTrack != null) {
                candidates += "song" to "Saw \"${latestTrack.title}\" in your recent music—good vibe! How's your day going?"
            }
            if (!pendingMedicationName.isNullOrBlank()) {
                candidates += "care" to "Friendly reminder: $pendingMedicationName is still on your list for today."
            }
        }

        val fresh = candidates.filter { (_, msg) -> msg !in lastAriaTexts }
        val pool = if (fresh.isNotEmpty()) fresh else candidates
        return pool[random.nextInt(pool.size)]
    }

    private fun mealNameForHour(hour: Int): String = when (hour) {
        in 6..10 -> "breakfast"
        in 11..15 -> "lunch"
        in 16..18 -> "a snack"
        in 19..22 -> "dinner"
        else -> "something light"
    }

    private fun pickRelevantPastTopic(
        currentMessage: String,
        recentMessages: List<CompanionMessageEntity>,
        recalledMemories: List<MemoryNodeEntity>
    ): String? {
        val currentLower = currentMessage.lowercase()
        val mem = recalledMemories.firstOrNull { node ->
            node.category in listOf("CORE_FACT", "CONVERSATION", "MOODIARY", "SEARCH_THOUGHT", "HEALTH") &&
                node.content.length in 12..140 &&
                !currentLower.contains(node.content.take(18).lowercase())
        }
        if (mem != null) {
            return mem.content
                .removePrefix("User shared: ")
                .removePrefix("Private Sanctuary Thought: ")
                .trim()
                .take(72)
        }
        val olderUserMsg = recentMessages
            .filter { it.isUser && isMeaningfulMemoryCandidate(it.text) }
            .dropLast(1)
            .lastOrNull()
        return olderUserMsg?.text?.trim()?.take(72)
    }

    private fun isMeaningfulMemoryCandidate(rawText: String): Boolean {
        val clean = rawText.trim()
        if (clean.length !in 24..140) return false
        if (clean.startsWith("[") || clean.contains("http://") || clean.contains("https://")) return false
        val lettersOnly = clean.filter { it.isLetter() || it.isWhitespace() }.trim()
        val words = lettersOnly.split(Regex("\\s+")).filter { it.length >= 2 }
        if (words.size < 5) return false
        val lower = clean.lowercase()
        val trivialPatterns = listOf("keep it down", "i'll be back", "be right back", "brb", "see you", "bye bye", "good morning", "good night", "shared a photo")
        return trivialPatterns.none { lower.contains(it) }
    }

    private fun pickMemoryCallback(
        recentMessages: List<CompanionMessageEntity>,
        memories: List<MemoryNodeEntity>
    ): String? {
        val mem = memories.firstOrNull {
            it.category in listOf("CORE_FACT", "EMOTIONAL_MILESTONE", "MOODIARY") &&
                isMeaningfulMemoryCandidate(
                    it.content.removePrefix("User shared: ").removePrefix("Private Sanctuary Thought: ")
                )
        }
        if (mem != null) {
            return mem.content
                .removePrefix("User shared: ")
                .removePrefix("Private Sanctuary Thought: ")
                .trim()
                .take(68)
        }
        val pastUserChat = recentMessages
            .filter { it.isUser && isMeaningfulMemoryCandidate(it.text) }
            .lastOrNull()
        return pastUserChat?.text?.trim()?.take(68)
    }
}
