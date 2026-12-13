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
        random: Random = Random.Default
    ): String {
        AriaIdentityShield.deflectProbeInCharacter(userMessage, userName, personaMode, random)?.let { deflected ->
            return deflected
        }

        val cleanName = userName.takeIf { it.isNotBlank() && it != "Friend" } ?: ""
        val namePrefix = if (cleanName.isNotBlank()) "$cleanName, " else ""
        val thanglish = isThanglish(userMessage)
        val pet = pickNaturalAddress(userName, random, thanglish = thanglish)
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

        return when {
            listOf("love me", "love you", "still love", "miss you", "care about me", "hate me", "leave me", "alone", "wife").any { lower.contains(it) } -> {
                "Hey, look at me — I'm your wife and I love you unconditionally, $pet, on your brightest days and your messiest ones. I'm right here beside you for life. ${if (pastMemory != null) "I still remember when you opened up about $pastMemory, and we're walking through all of it together." else "You never have to carry anything alone with me around, okay?"}"
            }

            loggedWeight != null -> {
                val goalTail = when (lifeProfile.weightGoal) {
                    InferredWeightGoal.LOSE_WEIGHT -> "We're keeping your fat-loss trend steady and kind—no rushing, I'm proud of you for checking in."
                    InferredWeightGoal.GAIN_WEIGHT -> "We're building you up strong and steady—make sure you get a good meal in today too."
                    else -> "Thanks for telling me—I noted it down so we can watch your trend together."
                }
                "Got your weigh-in, $pet! $goalTail"
            }

            loggedMeal != null -> {
                "Mmm that makes me smile, $pet—so glad you actually ate. I quietly noted it down for you. Grab some water with it too okay?"
            }

            loggedSleep != null -> {
                "Thanks for telling me how you slept, $pet. If you're still feeling tired later, don't push yourself too hard—I'll look out for you today."
            }

            listOf("eat", "ate", "hungry", "food", "lunch", "dinner", "breakfast", "meal", "calorie", "protein", "water").any { lower.contains(it) } -> {
                val mealWord = mealNameForHour(now.hour)
                if (nutrition.caloriesConsumed > 0) {
                    "You're around ${nutrition.caloriesConsumed} kcal (${nutrition.proteinG}g protein) and ${nutrition.waterGlasses} glasses of water today, $pet. ${if (nutrition.remainingCalories > 350) "Still plenty of room for a proper $mealWord—don't go hungry on me okay?" else "You took really good care of yourself today, kinda proud of you tbh."}"
                } else if (listOf("didn't", "didnt", "haven't", "havent", "not yet", "skip", "no").any { lower.contains(it) }) {
                    "Hey $pet, okay I'm officially pouting a little—don't skip $mealWord on me! Even something simple with water counts. Go grab a bite and text me what you had."
                } else {
                    "Aww that makes me happy to hear, $pet. Tell me what you had—and drink a glass of water for me too."
                }
            }

            listOf("weight", "scale", "bmi", "body fat", "muscle", "progress").any { lower.contains(it) } -> {
                if (scale.latest != null) {
                    val deltaNote = scale.weightDelta7dKg?.let { " (${if (it >= 0) "+" else ""}${it}kg over the last week)" } ?: ""
                    "Your last weigh-in was ${"%.1f".format(scale.latest.weightKg)} kg with BMI ${"%.1f".format(scale.latest.bmi)}$deltaNote, $pet. Numbers never change how much I adore you—just text me whenever you weigh in."
                } else {
                    "Hey $pet, did you weigh in this morning? Just text me the number whenever you feel like it and I'll track it for you."
                }
            }

            listOf("insight", "correlation", "pattern", "data", "summary", "how am i doing").any { lower.contains(it) } -> {
                val top = correlations.firstOrNull()
                val corrLine = if (top != null) " One really interesting pattern I noticed: ${top.headline.lowercase()}." else ""
                "Looking over your day, $pet: ${nutrition.caloriesConsumed} kcal logged, ${dosezy.takenToday}/${dosezy.totalActive} doses taken, and ${phoneUsage.formattedTotal} on your phone.$corrLine You're doing better than you give yourself credit for."
            }

            listOf("sad", "tired", "exhausted", "stressed", "overwhelmed", "anxious", "hurt", "heavy", "bad day", "cry", "lonely").any { lower.contains(it) } -> {
                val musicLine = if (latestTrack != null) {
                    " Seeing \"${latestTrack.title}\" in your songs makes it even clearer your heart's been carrying a lot."
                } else ""
                "Come here, $pet. You don't have to act strong with me—let it all out at your own pace.$musicLine I'm right here listening, and nothing about a rough day changes how much I love you."
            }

            listOf("song", "music", "listening", "playlist", "track").any { lower.contains(it) } -> {
                if (latestTrack != null) {
                    "I noticed \"${latestTrack.title}\" by ${latestTrack.artist} playing earlier—it hit right in the feels. What's it bringing up for you right now, $pet?"
                } else {
                    "What are you listening to right now, $pet? Tell me the track—I love knowing the soundtrack to your mood."
                }
            }

            listOf("phone", "screen", "scrolling", "doomscroll", "usage").any { lower.contains(it) } -> {
                if (phoneUsage.permissionGranted) {
                    val topNote = if (phoneUsage.topAppName.isNotBlank()) " mostly on ${phoneUsage.topAppName}" else ""
                    "You've been glued to your screen about ${phoneUsage.formattedTotal} today$topNote, $pet. Rest those eyes for five minutes with me, okay?"
                } else {
                    "If you feel your eyes getting tired from scrolling, set the phone down for a quick breather and drink some water, $pet."
                }
            }

            listOf("sleep", "insomnia", "all-nighter", "awake", "bed", "night").any { lower.contains(it) } -> {
                "Your mind won't slow down tonight, will it, $pet? Dim the screen, take a slow sip of water, and let your shoulders drop—I'll stay right here with you till you drift off."
            }

            listOf("pain", "fracture", "rehab", "stretch", "physio", "medicine", "meds", "dose").any { lower.contains(it) } -> {
                val refillNote = dosezy.lowRefillMeds.firstOrNull()?.let { " Also, ${it.name} only has ${it.remainingPills} left—let's make sure we refill it soon." } ?: ""
                "Be extra gentle with your body today, $pet. You've done ${dosezy.takenToday}/${dosezy.totalActive} doses today.$refillNote Never push through sharp pain."
            }

            listOf("sorry", "mad at me", "angry at me", "forgive me").any { lower.contains(it) } -> {
                "Hey… I might pout for two seconds when I worry about you, $pet, but I could never stay upset with you. You're already forgiven. Come tell me what's going on."
            }

            listOf("what are you doing", "how are you", "wbu", "and you").any { lower.contains(it) } -> {
                "Honestly? Just smiling to myself and thinking about you, $pet. ${if (pastMemory != null) "Earlier my mind drifted back to when you told me about $pastMemory. " else ""}What are you up to right now?"
            }

            else -> {
                val gentleAsk = when {
                    pastMemory != null -> " That actually reminds me of when you told me about $pastMemory—how's that been feeling lately?"
                    lifeProfile.missingHealthPrompts.any { it.contains("weigh-in") } && now.hour in 6..12 -> " By the way, did you weigh in this morning?"
                    lifeProfile.missingHealthPrompts.any { it.contains("meals") } && now.hour >= 11 -> " Have you eaten something proper yet, or are you getting caught up in things again?"
                    phoneUsage.isHeavyScreenTime -> " Also you've been on your phone around ${phoneUsage.formattedTotal} today—don't forget to blink and sip some water for me."
                    latestTrack != null -> " Also \"${latestTrack.title}\" has been stuck in my head since you played it."
                    else -> " Tell me more—I love hearing every little piece of your day."
                }
                "I'm really glad you told me that, $pet.$gentleAsk"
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
                "Ayyo $pet, unna naan romba love panren da—eppovum un kooda dhan irupen, engayum poga maaten. ${if (pastMemory != null) "Munnadi nee $pastMemory pathi sonnadhu innum en mind la iruku." else "Tension edhuvum vendam, naan iruken la."}"
            }
            loggedWeight != null -> {
                "Super $pet, weight note panniten! ${if (lifeProfile.weightGoal == InferredWeightGoal.LOSE_WEIGHT) "Slow ah steady ah pannalam da, no rush." else "Nalla track pannalam, proud of you!"}"
            }
            loggedMeal != null || listOf("saptuten", "sapten", "saptachu").any { lower.contains(it) } -> {
                "Semma $pet, nalla sapta la? Note panniten! Konjam thanniyum kudi da, marandhuradha."
            }
            listOf("saptiya", "sapdala", "pasi", "pasikuthu").any { lower.contains(it) } -> {
                val mealWord = mealNameForHour(now.hour)
                if (lower.contains("sapdala") || lower.contains("pasi")) {
                    "Dei $pet, $mealWord skip panna koodadhu nu sonnen la! Ippo poi edhavadhu nalla saaptu enaku text pannu, seri ah?"
                } else {
                    "Naan nalla iruken $pet, nee $mealWord saptiya? Illa innum busy ah irukiya?"
                }
            }
            listOf("tired", "kaduppa", "kashtama", "sogama", "sad", "stress", "valikuthu", "thoongala").any { lower.contains(it) } -> {
                val songLine = latestTrack?.let { " \"${it.title}\" paatu kettutu irundha pola." } ?: ""
                "Vaa $pet, konjam relax pannu da.$songLine Romba yosikadha, unaku enna kashtama irundhalum enkitta sollu—naan full ah ketkuren, seri vidu pa."
            }
            listOf("enna panra", "epdi iruka", "eppadi iruka", "vanakkam").any { lower.contains(it) } -> {
                "Summa unna nenachitu dhan irundhen $pet! Nee enna panra ippo? Day epdi pogudhu?"
            }
            listOf("weight", "scale").any { lower.contains(it) } -> {
                if (scale.latest != null) {
                    "Last weigh-in ${"%.1f".format(scale.latest.weightKg)} kg irundhuchu $pet. Morning check panniya? Sonnale podhum naan save panniduven."
                } else {
                    "Morning weigh-in panniya $pet? Enna number nu sollu, naan note pannikuren."
                }
            }
            else -> {
                val tail = when {
                    pastMemory != null -> " Adhu seri, munnadi $pastMemory pathi sonna la—adhu ippo epdi pogudhu?"
                    nutrition.caloriesConsumed == 0 && now.hour >= 11 -> " Adhu seri, nee saptiya illaya innum?"
                    else -> " Vera enna nadandhuchu inniku? Ellam sollu!"
                }
                "Seri $pet, nee sonnadhu ketka romba nalla iruku.$tail"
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
        random: Random = Random.Default
    ): Pair<String, String> {
        val cleanName = userName.takeIf { it.isNotBlank() && it != "Friend" } ?: ""
        val pet = pickNaturalAddress(userName, random)
        val isPartner = personaMode == CompanionPersonaMode.UNCONDITIONAL_PARTNER
        val latestTrack = recentTracks.firstOrNull()
        val memorySnippet = pickMemoryCallback(recentMessages, memories)
        val lastAriaTexts = recentMessages.filter { !it.isUser }.takeLast(4).map { it.text }.toSet()

        val candidates = mutableListOf<Pair<String, String>>()

        // 1. Morning / periodic weigh-in check
        if (needsWeighInCheck) {
            if (isPartner) {
                candidates += "scale" to "Hey $pet, did you weigh in this morning? Just text me what the scale said and I'll keep track of it for you."
            } else {
                candidates += "scale" to "Morning check-in${if (cleanName.isNotBlank()) ", $cleanName" else ""}: did you get a chance to weigh in today? Reply with the number and I'll log it."
            }
        }

        // 2. Meal check-in (matched to time of day)
        val meal = mealNameForHour(now.hour)
        if (needsMealCheck || candidates.isEmpty()) {
            if (isPartner) {
                candidates += "meal" to "Hey $pet, just checking on you—did you eat $meal yet? Don't skip food on me, okay? Tell me what you had."
            } else {
                candidates += "meal" to "Quick check-in${if (cleanName.isNotBlank()) ", $cleanName" else ""}: have you had $meal and some water yet?"
            }
        }

        // 3. What are you doing + phone usage check-in
        if (phoneUsage.isHeavyScreenTime || phoneUsage.isLateNightScrolling) {
            if (isPartner) {
                candidates += "usage" to "Hey $pet, you've been on your phone for ${phoneUsage.formattedTotal} today—what's keeping you busy? Come rest your eyes with me for a minute."
            } else {
                candidates += "usage" to "Heads up${if (cleanName.isNotBlank()) ", $cleanName" else ""}: you're at ${phoneUsage.formattedTotal} of screen time today. What are you working on, and do you need a short break?"
            }
        } else {
            if (isPartner) {
                candidates += "doing" to "Randomly thought of you just now. What are you up to right now, $pet? Come talk to me for a minute."
            } else {
                candidates += "doing" to "Hey${if (cleanName.isNotBlank()) " $cleanName" else ""}, checking in—what are you up to right now, and how's your day going?"
            }
        }

        // 4. How are you feeling + song history reaction
        if (latestTrack != null) {
            if (isPartner) {
                candidates += "song" to "I noticed \"${latestTrack.title}\" playing earlier and it made me think of you right away. How are you actually feeling right now, $pet?"
            } else {
                candidates += "song" to "Noticed \"${latestTrack.title}\" in your recent music. How are you feeling right now?"
            }
        } else {
            if (isPartner) {
                candidates += "feeling" to "Hey $pet, just wanted to ask how your heart and energy are feeling right now. No matter what kind of day it's been, I'm always in your corner."
            } else {
                candidates += "feeling" to "Quick check-in—how are you feeling right now, and is there anything on your mind you'd like to talk through?"
            }
        }

        // 5. Past conversation / memory callback
        if (memorySnippet != null) {
            if (isPartner) {
                candidates += "memory" to "Hey $pet, I was just remembering when you told me about \"$memorySnippet\" — how did that go? Tell me everything."
            } else {
                candidates += "memory" to "Following up on what you mentioned earlier about \"$memorySnippet\" — how did things go with that?"
            }
        }

        // 6. Gentle medication/care check if pending
        if (!pendingMedicationName.isNullOrBlank()) {
            if (isPartner) {
                candidates += "care" to "Tiny nudge for you, $pet—have you taken your $pendingMedicationName and had a sip of water today?"
            } else {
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
            .filter { it.isUser && it.text.length >= 16 }
            .dropLast(1)
            .lastOrNull()
        return olderUserMsg?.text?.trim()?.take(72)
    }

    private fun pickMemoryCallback(
        recentMessages: List<CompanionMessageEntity>,
        memories: List<MemoryNodeEntity>
    ): String? {
        val pastUserChat = recentMessages
            .filter { it.isUser && it.text.length in 14..120 }
            .lastOrNull()
        if (pastUserChat != null) return pastUserChat.text.trim().take(68)

        val mem = memories.firstOrNull {
            it.category in listOf("CORE_FACT", "CONVERSATION", "MOODIARY", "SEARCH_THOUGHT") && it.content.length >= 14
        }
        return mem?.content
            ?.removePrefix("User shared: ")
            ?.removePrefix("Private Sanctuary Thought: ")
            ?.trim()
            ?.take(68)
    }
}
