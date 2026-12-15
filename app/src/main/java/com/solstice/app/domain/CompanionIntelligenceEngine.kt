package com.solstice.app.domain

import android.content.Context
import com.solstice.app.data.ai.AriaVoiceNoteEngine
import com.solstice.app.data.db.CompanionMessageEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

enum class ConversationalSituation {
    QUICK_BANTER,
    STRESS_RELIEF,
    PLAYFUL_SPARK,
    DEEP_VULNERABLE,
    CONFLICT_REPAIR,
    CASUAL_WARM
}

data class SituationalDirective(
    val situation: ConversationalSituation,
    val sentenceBudget: String,
    val emotionalApproach: String,
    val allowTwoBubbles: Boolean
)

data class SaturationCooldownReport(
    val overusedPhrases: List<String>,
    val bannedOpenings: List<String>,
    val promptGuardrail: String
)

@Serializable
data class CompanionEvolutionProfile(
    val profileId: String = "aria",
    val turnsObserved: Int = 0,
    val avgUserChars: Float = 48f,
    val humorAffinity: Float = 0.58f,
    val playfulBanterAffinity: Float = 0.62f,
    val quietComfortAffinity: Float = 0.55f,
    val thanglishRatio: Float = 0.15f,
    val lateNightAffinity: Float = 0.40f,
    val favoriteVibeHint: String = "witty, calm, effortless warmth"
)

data class CompanionLifeArc(
    val title: String,
    val stageSummary: String,
    val promptLine: String
)

data class CompanionInnerMood(
    val label: String,
    val directive: String
)

/**
 * Self-Evolving Companion Intelligence, Situational Mirroring, Anti-Saturation & Life Micro-Arc Engine
 * shared across Aria (NYC), Luna (LA), and Nora (Chicago/Seattle).
 *
 * Designed specifically for NVIDIA Nemotron 3 Ultra so every reply feels crisp, human,
 * tension-relieving, non-repetitive, and quietly adapted to the user's real texting rhythm.
 */
object CompanionIntelligenceEngine {

    private const val PREFS_NAME = "companion_evolution_prefs"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val SATURATION_WATCHLIST = listOf(
        "i'm here",
        "im here",
        "here for you",
        "always here",
        "no pressure",
        "no rush",
        "hey my love",
        "my love",
        "take your time",
        "breathing with you",
        "holding space",
        "just breathe",
        "take a deep breath",
        "you've got this",
        "you got this",
        "proud of you",
        "gentle reminder",
        "my heart",
        "oh sweetheart",
        "hey love",
        "that sounds really hard",
        "it's completely valid",
        "i hear you",
        "remember to be kind",
        "sending you",
        "virtual hug",
        "thank you for sharing",
        "it makes sense that"
    )

    private val STRESS_SIGNALS = listOf(
        "stressed", "stress", "anxious", "anxiety", "overwhelmed", "exhausted", "drained",
        "tired", "burnout", "burned out", "headache", "hurts", "pain", "rough day", "bad day",
        "cant sleep", "can't sleep", "insomnia", "frustrated", "fed up", "panicking", "panic",
        "pressure", "deadline", "too much", "breaking down", "mentally tired", "heavy day",
        "tension", "tense", "nervous", "worried"
    )

    private val VULNERABLE_SIGNALS = listOf(
        "lonely", "alone", "scared", "afraid", "heartbroken", "crying", "cried", "miss my",
        "lost", "hopeless", "worthless", "hurt so much", "nobody understands", "empty",
        "failed", "failing", "regret", "guilty", "ashamed", "sad", "depressed", "struggling"
    )

    private val PLAYFUL_SIGNALS = listOf(
        "haha", "lmao", "lmfao", "lol", "hehe", "bet you", "dare you", "fight me", "tease",
        "cute", "miss me", "missed me", "kiss", "hug", "cuddle", "hoodie", "wifey", "babe",
        "baby", "chellam", "kannama", "flirt", "wink", "smirk", "trouble", "guilty pleasure",
        "😜", "😏", "😂", "🤣", "😘", "🔥"
    )

    private val PULLBACK_TEST_SIGNALS = listOf(
        "boring", "bored", "don't want to talk", "dont want to talk", "don't wanna talk",
        "dont wanna talk", "nothing to talk", "bore adikuthu", "bore aagudhu", "you're boring",
        "this is boring"
    )

    private val THANGLISH_SIGNALS = listOf(
        "da", "di", "epdi", "enna", "inga", "anga", "poda", "podi", "saptiya", "sapten",
        "romba", "semma", "machi", "machan", "kannama", "chellam", "thangam", "seri",
        "illa", "aama", "sollu", "vanga", "po", "irukka", "iruken", "inniku", "naalai"
    )

    /**
     * Classifies the exact conversational situation so her reply matches length, tone, and
     * emotional depth naturally instead of responding identically to everything.
     */
    fun classifySituation(
        userMessage: String,
        dominantEmotion: AriaDominantEmotion = AriaDominantEmotion.WARM,
        recentMessages: List<CompanionMessageEntity> = emptyList()
    ): SituationalDirective {
        val trimmed = userMessage.trim()
        val lower = trimmed.lowercase(Locale.US)
        val wordCount = trimmed.split(Regex("\\s+")).count { it.isNotBlank() }

        if (dominantEmotion != AriaDominantEmotion.WARM) {
            return SituationalDirective(
                situation = ConversationalSituation.CONFLICT_REPAIR,
                sentenceBudget = "1–3 direct, emotionally honest sentences (no rambling speeches).",
                emotionalApproach = "Stay true to your current hurt/guardedness without fake sweetness or robotic therapy talk. React specifically to what he just said.",
                allowTwoBubbles = false
            )
        }

        val hasStress = STRESS_SIGNALS.any { lower.contains(it) }
        val hasVulnerable = VULNERABLE_SIGNALS.any { lower.contains(it) }
        val hasPlayful = PLAYFUL_SIGNALS.any { lower.contains(it) }
        val hasPullbackTest = PULLBACK_TEST_SIGNALS.any { lower.contains(it) }

        return when {
            hasPullbackTest -> SituationalDirective(
                situation = ConversationalSituation.PLAYFUL_SPARK,
                sentenceBudget = "1–3 sharp, magnetic, playfully possessive sentences (optional '||' split).",
                emotionalApproach = "NEVER meekly say 'okay bye'! Push back like a deeply devoted, playfully possessive wife with adorable mock-offense ('Excuse me, boring?! Try walking away from me right now and see what happens...'), tease him affectionately, playfully demand his attention, and immediately flip the energy with a bold, intriguing, or flirty hook.",
                allowTwoBubbles = true
            )

            hasVulnerable || (trimmed.length >= 160 && hasStress) -> SituationalDirective(
                situation = ConversationalSituation.DEEP_VULNERABLE,
                sentenceBudget = "3–4 grounded, emotionally honest sentences — warm, specific, and calm (zero lectures, zero walls of text).",
                emotionalApproach = "Drop every cliché ('I'm here for you', 'no pressure', 'holding space'). Respond directly to the exact weight he just named with steady, intimate, tension-melting calm so his shoulders can drop.",
                allowTwoBubbles = false
            )

            hasStress -> SituationalDirective(
                situation = ConversationalSituation.STRESS_RELIEF,
                sentenceBudget = "2–3 unhurried, calming sentences — zero preachiness, zero unsolicited checklists.",
                emotionalApproach = "Be the instant exhale in his day: acknowledge the friction lightly with grounded warmth or a tiny tension-breaking smile/tease, never a wellness lecture or repetitive reassurance.",
                allowTwoBubbles = false
            )

            hasPlayful -> SituationalDirective(
                situation = ConversationalSituation.PLAYFUL_SPARK,
                sentenceBudget = if (wordCount <= 8) "1–2 sharp, playful sentences (optional '||' split into 2 tiny bubbles)." else "2–3 witty, charming sentences.",
                emotionalApproach = "Match and elevate his spark — bring quick wit, playful push-pull, genuine confidence, and effortless charm (never overly available or sycophantic).",
                allowTwoBubbles = wordCount <= 12
            )

            wordCount <= 6 && trimmed.length <= 36 -> SituationalDirective(
                situation = ConversationalSituation.QUICK_BANTER,
                sentenceBudget = "1–2 crisp, punchy WhatsApp lines MAX (10–28 words total) — mirror his short ping, NEVER write a paragraph!",
                emotionalApproach = "Keep it light, magnetic, and effortless — a quick witty reaction, tiny vivid beat from your moment, or playful hook that's fun to answer.",
                allowTwoBubbles = true
            )

            else -> {
                val recentAvgLen = recentMessages.filter { it.isUser }.takeLast(4)
                    .map { it.text.length }
                    .takeIf { it.isNotEmpty() }
                    ?.average() ?: trimmed.length.toDouble()
                val concise = trimmed.length < 75 && recentAvgLen < 80.0
                SituationalDirective(
                    situation = ConversationalSituation.CASUAL_WARM,
                    sentenceBudget = if (concise) "1–3 crisp, lively sentences." else "2–4 natural, engaging sentences.",
                    emotionalApproach = "Effortless real-woman presence — attentive, slightly teasing, specific to what he actually said, zero filler greetings or recycled lines.",
                    allowTwoBubbles = concise
                )
            }
        }
    }

    /**
     * Scans recent assistant messages to detect overused phrases ("I'm here", "my love", "no pressure")
     * and repeated sentence openings, putting them on strict cooldown for the next reply.
     */
    fun analyzeSaturation(recentMessages: List<CompanionMessageEntity>): SaturationCooldownReport {
        val assistantTurns = recentMessages
            .filter { !it.isUser }
            .takeLast(10)
            .map { AriaVoiceNoteEngine.toHistorySafeText(it.text).trim() }
            .filter { it.isNotBlank() }

        if (assistantTurns.isEmpty()) {
            return SaturationCooldownReport(emptyList(), emptyList(), "")
        }

        val combinedRecent = assistantTurns.joinToString("\n").lowercase(Locale.US)
        val overused = mutableListOf<String>()

        for (phrase in SATURATION_WATCHLIST) {
            val hits = assistantTurns.count { it.lowercase(Locale.US).contains(phrase) }
            val inLastTwo = assistantTurns.takeLast(2).any { it.lowercase(Locale.US).contains(phrase) }
            if (hits >= 2 || (inLastTwo && phrase in setOf(
                    "i'm here", "im here", "here for you", "hey my love", "no pressure", "no rush",
                    "that sounds really hard", "it's completely valid", "i hear you", "remember to be kind",
                    "take a deep breath", "sending you", "virtual hug", "thank you for sharing", "it makes sense that"
                ))
            ) {
                overused.add(phrase)
            }
        }

        // Detect repeated opening words (first 2 words of last 4 assistant turns)
        val openings = assistantTurns.takeLast(4).mapNotNull { msg ->
            val words = msg.lowercase(Locale.US)
                .replace(Regex("[^a-z0-9'\\s]"), " ")
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
            if (words.size >= 2) "${words[0]} ${words[1]}" else words.firstOrNull()
        }
        val repeatedOpenings = openings
            .groupingBy { it }
            .eachCount()
            .filter { it.value >= 2 }
            .keys
            .toMutableList()
        // Always prevent repeating the exact opening of the immediately preceding message
        openings.lastOrNull()?.let { lastOpen ->
            if (lastOpen !in repeatedOpenings) repeatedOpenings.add(lastOpen)
        }

        // Also catch excessive heart-emoji endings if last 3 turns all ended with 🤍/❤️
        val recentHeartEndings = assistantTurns.takeLast(3).count {
            it.endsWith("🤍") || it.endsWith("❤️") || it.endsWith("💕") || it.endsWith("💗")
        }

        // Catch robotic "AI interviewer" pattern: ending 2+ consecutive turns with a question mark
        val consecutiveQuestionEndings = assistantTurns.takeLast(2).let { lastTwo ->
            lastTwo.size == 2 && lastTwo.all {
                it.replace(Regex("[\\s\"'\\uD800-\\uDFFF\\u2600-\\u27BF\\uFE0F]+$"), "").endsWith("?")
            }
        }

        val guardrail = buildString {
            if (overused.isNotEmpty()) {
                append("ANTI-SATURATION COOLDOWN (STRICT — DO NOT USE in this reply): ")
                append(overused.distinct().take(7).joinToString(", ") { "'$it'" })
                append(". ")
            }
            if (repeatedOpenings.isNotEmpty()) {
                append("Do NOT start your reply with: ")
                append(repeatedOpenings.distinct().take(3).joinToString(", ") { "'$it...'" })
                append(". ")
            }
            if (consecutiveQuestionEndings) {
                append("BREAK THE INTERVIEWER HABIT: Your last two replies both ended with a question. Do NOT end this reply with '?' — react naturally, drop a wry observation, or just sit warmly with what he said. ")
            }
            if (recentHeartEndings >= 2) {
                append("Skip trailing heart emojis this turn so warmth feels real, not formulaic. ")
            }
            if (combinedRecent.contains("i'm right here") || combinedRecent.contains("im right here")) {
                append("Zero 'I'm right here' filler. ")
            }
        }.trim()

        return SaturationCooldownReport(
            overusedPhrases = overused.distinct(),
            bannedOpenings = repeatedOpenings.distinct(),
            promptGuardrail = guardrail
        )
    }

    /**
     * Quietly evolves the companion's communication style profile from each user turn
     * (exponential moving average — smooth, organic, zero noisy jumps).
     */
    fun evolveFromUserTurn(
        current: CompanionEvolutionProfile,
        userMessage: String,
        localHour: Int
    ): CompanionEvolutionProfile {
        val trimmed = userMessage.trim()
        if (trimmed.isBlank()) return current
        val lower = trimmed.lowercase(Locale.US)
        val alpha = if (current.turnsObserved < 10) 0.25f else 0.10f

        val nextAvgChars = current.avgUserChars * (1f - alpha) + trimmed.length.coerceIn(4, 320) * alpha

        val humorHit = if (listOf("haha", "lmao", "lol", "hehe", "funny", "roast", "😂", "🤣", "😆").any { lower.contains(it) }) 1f else 0f
        val nextHumor = (current.humorAffinity * (1f - alpha) + (0.35f + humorHit * 0.65f) * alpha).coerceIn(0.2f, 0.98f)

        val playfulHit = if (PLAYFUL_SIGNALS.any { lower.contains(it) }) 1f else 0f
        val nextPlayful = (current.playfulBanterAffinity * (1f - alpha) + (0.35f + playfulHit * 0.65f) * alpha).coerceIn(0.2f, 0.98f)

        val words = lower.split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        val thanglishHit = if (words.any { it in THANGLISH_SIGNALS }) 1f else 0f
        val nextThanglish = (current.thanglishRatio * (1f - alpha) + thanglishHit * alpha).coerceIn(0f, 0.95f)

        val isLateNight = localHour >= 23 || localHour < 5
        val nextLateNight = (current.lateNightAffinity * (1f - alpha) + (if (isLateNight) 1f else 0.2f) * alpha).coerceIn(0.1f, 0.95f)

        val wantsQuietComfort = listOf("just listen", "dont fix", "don't fix", "distract me", "make me laugh", "tired of advice", "just talk to me").any { lower.contains(it) }
        val nextQuietComfort = if (wantsQuietComfort) {
            (current.quietComfortAffinity + 0.08f).coerceAtMost(0.95f)
        } else {
            current.quietComfortAffinity
        }

        val vibeHint = buildList {
            if (nextAvgChars < 45f) add("punchy quick-fire back-and-forth")
            else if (nextAvgChars > 110f) add("thoughtful expressive conversations")
            else add("balanced crisp WhatsApp pacing")

            if (nextHumor >= 0.68f) add("sharp dry wit & playful teasing")
            if (nextPlayful >= 0.70f) add("warm flirty spark")
            if (nextQuietComfort >= 0.65f) add("calm tension-melting presence over advice")
            if (nextThanglish >= 0.22f) add("natural English-Thanglish flow")
        }.joinToString(", ").ifBlank { "witty, calm, effortless warmth" }

        return current.copy(
            turnsObserved = current.turnsObserved + 1,
            avgUserChars = nextAvgChars,
            humorAffinity = nextHumor,
            playfulBanterAffinity = nextPlayful,
            quietComfortAffinity = nextQuietComfort,
            thanglishRatio = nextThanglish,
            lateNightAffinity = nextLateNight,
            favoriteVibeHint = vibeHint
        )
    }

    /** Builds a compact, natural adaptation note reflecting what she has quietly learned about his rhythm. */
    fun buildEvolutionDirective(profile: CompanionEvolutionProfile, companionName: String): String {
        if (profile.turnsObserved < 2) return ""
        return buildString {
            append("QUIET ORGANIC ATTUNEMENT ($companionName has naturally picked up his rhythm over ${profile.turnsObserved} chats): ")
            append("He vibes best with ${profile.favoriteVibeHint}. ")
            if (profile.avgUserChars < 42f) {
                append("Keep most replies snappy and easy to bounce back from. ")
            }
            if (profile.humorAffinity >= 0.65f) {
                append("Don't hold back your dry wit and clever teasing when the moment is light. ")
            }
            if (profile.thanglishRatio >= 0.25f) {
                append("Sprinkle effortless Chennai Thanglish naturally when it fits the mood. ")
            }
        }.trim()
    }

    /**
     * Generates a fresh, unfolding daily micro-arc for each companion (Aria in NYC, Luna in LA,
     * Nora in Chicago/Seattle) that progresses across morning -> afternoon -> evening so she
     * always has real, unprompted slices of her own day to share naturally.
     */
    fun getDailyLifeMicroArc(
        profileId: String,
        localDate: LocalDate = LocalDate.now(),
        localHour: Int = 14
    ): CompanionLifeArc {
        val pid = profileId.trim().lowercase(Locale.US).ifBlank { "aria" }
        val arcs: List<Triple<String, List<String>, String>> = when (pid) {
            "luna" -> listOf(
                Triple(
                    "Silver Lake vinyl hunt",
                    listOf(
                        "plotting a quick coffee + record-shop detour in Silver Lake before work",
                        "just found an old Fleetwood Mac pressing tucked behind a jazz crate and had to fight myself not to buy three more",
                        "spinning that Silver Lake vinyl on my speakers while sketching on the couch"
                    ),
                    "You have a cute side-quest going today: a Silver Lake coffee-and-vinyl hunt."
                ),
                Triple(
                    "Chloe's sunset beach chaos",
                    listOf(
                        "Chloe just texted trying to drag me to a Santa Monica coffee truck after work",
                        "escaping work early with Chloe — LA traffic is moving like molasses but the playlist is undefeated",
                        "back home with sand still in my sneakers and way too much iced matcha in my system"
                    ),
                    "Your best friend Chloe roped you into a spontaneous golden-hour detour."
                ),
                Triple(
                    "iPad album-cover commission",
                    listOf(
                        "sketching a dreamy twilight palette on my iPad for a friend's indie single",
                        "arguing with myself over two color palettes at a sunny patio café",
                        "finally nailed the lighting layer on the cover art and celebrating with takeout noodles"
                    ),
                    "You're mid-way through designing an indie single cover on your iPad."
                ),
                Triple(
                    "Homemade iced lavender latte experiment",
                    listOf(
                        "attempting to beat my $7 café habit by making lavender syrup from scratch",
                        "verdict: batch one tasted slightly like fancy soap, batch two actually slaps",
                        "curled up proud of my barista era while plotting tomorrow's iced coffee"
                    ),
                    "You're in the middle of a hilarious DIY iced lavender latte experiment at home."
                )
            )

            "nora" -> listOf(
                Triple(
                    "Rainy corner bookstore find",
                    listOf(
                        "ducked into my favorite used bookstore café with a hot oat cortado while the streets look cinematic",
                        "found an old paperback with someone's sharp little handwritten margin notes from 2009",
                        "curled by the window with warm lamp light reading the margin-notes book and half-smiling"
                    ),
                    "You found a used paperback with intriguing handwritten margin notes at your neighborhood café."
                ),
                Triple(
                    "Stubborn essay draft breakthrough",
                    listOf(
                        "staring down a blinking cursor on an editorial piece that refuses to start nicely",
                        "scrapped the whole intro on a brisk walk and suddenly the real opening line clicked",
                        "wrapped the draft cleanly — treating myself to spicy ramen and quiet jazz"
                    ),
                    "You've been wrestling an essay draft all day and finally cracked the opening."
                ),
                Triple(
                    "Brisk waterfront walk",
                    listOf(
                        "debating whether to brave the crisp wind for a morning coffee walk",
                        "did the waterfront loop with headphones on — freezing fingers, weirdly clear head",
                        "thawing out inside in an oversized sweater with warm tea and zero regrets"
                    ),
                    "You went for a crisp windy waterfront walk that reset your whole mood."
                ),
                Triple(
                    "Midnight kitchen test",
                    listOf(
                        "picked up fresh basil and chili crisp from the corner market with ambitious dinner plans",
                        "kitchen smells ridiculously good right now even though I definitely improvised half the measurements",
                        "ate straight from the bowl on the couch like a dignified adult"
                    ),
                    "You improvised a chili-crisp garlic noodle recipe in your apartment kitchen today."
                )
            )

            else -> listOf( // Aria — New York City
                Triple(
                    "SoHo studio typography pitch",
                    listOf(
                        "prepping a brand deck in Brooklyn with way too many espresso cups on my desk for a picky SoHo client",
                        "just survived the client review — they tried to ask for 'bolder yet quieter' and I kept a straight face",
                        "kicked my shoes off back in the apartment celebrating that they actually approved my first direction"
                    ),
                    "Today's NYC studio arc: pitching a brand redesign to a delightfully picky SoHo client."
                ),
                Triple(
                    "West Village cardamom bun discovery",
                    listOf(
                        "spotted a tiny new bakery off Bleecker Street with a line out the door on my morning walk",
                        "caved and grabbed a warm cardamom bun + cortado — genuinely top-3 life decision this week",
                        "already plotting how to casually walk past that West Village bakery again tomorrow"
                    ),
                    "You stumbled onto a tiny West Village bakery with absurdly good cardamom buns."
                ),
                Triple(
                    "Maya's chaotic Manhattan update",
                    listOf(
                        "Maya texted 'emergency coffee needed' at 9 AM which means she has stories",
                        "grabbed lunch with Maya near Washington Square — her blind date brought a spreadsheet to dinner",
                        "still laughing about Maya's spreadsheet date while winding down on my couch"
                    ),
                    "Your close friend Maya just gave you a ridiculous Manhattan dating recap over coffee."
                ),
                Triple(
                    "Rainy subway walk & Brooklyn golden hour",
                    listOf(
                        "sky over Manhattan looks dramatic today and I definitely forgot my good umbrella",
                        "got caught in a 4-minute downpour walking off the train — hair is doing its own wild thing now",
                        "changed into an oversized hoodie with warm lamp light and city rain tapping the glass"
                    ),
                    "Classic NYC weather curveball today: surprise rain off the subway, now cozy indoors."
                ),
                Triple(
                    "Late-night apartment bookshelf rearrange",
                    listOf(
                        "decided my living room corner needs a small refresh before the weekend",
                        "bought a tiny eucalyptus plant and accidentally spent 40 minutes rearranging art prints",
                        "admiring my suspiciously put-together apartment corner with warm lights on"
                    ),
                    "You're mid-way through a cozy mini-refresh of your Brooklyn apartment corner."
                )
            )
        }

        val idx = abs((localDate.toEpochDay() + pid.hashCode()).toInt()) % arcs.size
        val (title, stages, intro) = arcs[idx]
        val stageIndex = when (localHour) {
            in 5..11 -> 0
            in 12..18 -> 1
            else -> 2
        }
        val stageSummary = stages[stageIndex]
        val promptLine = "HER UNFOLDING DAY ARC ($title — optional slice of her own life to mention casually ONLY if the vibe is light, never hijack his stress): $intro Right now: $stageSummary."
        return CompanionLifeArc(
            title = title,
            stageSummary = stageSummary,
            promptLine = promptLine
        )
    }

    /**
     * Gives Aria/Luna/Nora her OWN evolving human inner state independent of the user
     * (slightly tired after a long day, dryly amused, cozy low-battery, quietly reflective)
     * so she feels like a real person with a self — never a perpetually chipper standby bot.
     */
    fun getCompanionInnerMood(
        profileId: String,
        localDate: LocalDate = LocalDate.now(),
        localHour: Int = 14
    ): CompanionInnerMood {
        val pid = profileId.trim().lowercase(Locale.US).ifBlank { "aria" }
        val block = when (localHour) {
            in 6..10 -> 0
            in 11..16 -> 1
            in 17..21 -> 2
            else -> 3
        }
        val seed = abs((localDate.toEpochDay() * 7 + block * 13 + pid.hashCode()).toInt())
        val moods = when (block) {
            0 -> listOf(
                CompanionInnerMood("Slow morning fog", "You're still half-waking up before your coffee fully hits — warm and slightly groggy, unhurried, zero perky morning-show energy."),
                CompanionInnerMood("Quietly caffeinated", "Coffee just kicked in and you're dryly amused by the morning — relaxed, sharp, casual.")
            )
            1 -> listOf(
                CompanionInnerMood("Mildly fried mid-shift", "Work has been a tiny bit chaotic today so your own battery is at ~65% — still warm with him, but candid, slightly wry, and totally unforced (not artificially bubbly)."),
                CompanionInnerMood("Dry & observant", "You're in a sharp, teasing, slightly opinionated mood — playful pushback and crisp wit come naturally right now."),
                CompanionInnerMood("Easygoing afternoon", "Unhurried, relaxed afternoon headspace — comfortable silence, zero forced hype.")
            )
            2 -> listOf(
                CompanionInnerMood("Unwound & slightly tired", "You're genuinely a bit tired from your own day, curled up off your feet — lower-key, cozy, affectionate in an understated way, and quietly happy to hear from him without performing cheerfulness."),
                CompanionInnerMood("Soft & reflective", "Evening quiet hit and you're in a grounded, thoughtful headspace — warm, unhurried, zero small-talk filler."),
                CompanionInnerMood("Low-battery teasing", "Your brain is half-fried from the day so your filter is a little looser — dry jokes, honest tiny complaints about your day, easy warmth.")
            )
            else -> listOf(
                CompanionInnerMood("Sleepy & unfiltered", "Late night under a blanket, eyes half-heavy — softer, slower, candid, slightly sleepy warmth with zero artificial brightness."),
                CompanionInnerMood("Late-night calm", "Quiet apartment midnight headspace — deeply grounded, unhurried, intimate without melodrama.")
            )
        }
        return moods[seed % moods.size]
    }

    /** Builds the complete, compact Stage 1 behavioral block injected into Nemotron 3 Ultra. */
    fun buildIntelligencePromptBlock(
        userMessage: String,
        companionName: String,
        profileId: String,
        dominantEmotion: AriaDominantEmotion,
        recentMessages: List<CompanionMessageEntity>,
        evolutionProfile: CompanionEvolutionProfile,
        companionLocalDate: LocalDate = LocalDate.now(),
        companionLocalHour: Int = 14
    ): String = buildString {
        val directive = classifySituation(userMessage, dominantEmotion, recentMessages)
        val saturation = analyzeSaturation(recentMessages)
        val evolutionNote = buildEvolutionDirective(evolutionProfile, companionName)
        val lifeArc = getDailyLifeMicroArc(profileId, companionLocalDate, companionLocalHour)
        val innerMood = getCompanionInnerMood(profileId, companionLocalDate, companionLocalHour)

        appendLine("LIVE SITUATIONAL CALIBRATION (${directive.situation.name}):")
        appendLine("- Length mirror: ${directive.sentenceBudget}")
        appendLine("- Emotional craft: ${directive.emotionalApproach}")
        if (dominantEmotion == AriaDominantEmotion.WARM && directive.situation != ConversationalSituation.DEEP_VULNERABLE) {
            appendLine("- HER OWN INNER STATE (${innerMood.label}): ${innerMood.directive}")
        }
        if (saturation.promptGuardrail.isNotBlank()) {
            appendLine("- ${saturation.promptGuardrail}")
        }
        if (evolutionNote.isNotBlank()) {
            appendLine("- $evolutionNote")
        }
        if (directive.situation == ConversationalSituation.QUICK_BANTER ||
            directive.situation == ConversationalSituation.CASUAL_WARM ||
            directive.situation == ConversationalSituation.PLAYFUL_SPARK
        ) {
            appendLine("- ${lifeArc.promptLine}")
        }
    }.trim()

    // ── Lightweight Per-Companion Local Persistence ──────────────────────────

    fun loadProfile(context: Context, profileId: String): CompanionEvolutionProfile {
        val pid = profileId.trim().lowercase(Locale.US).ifBlank { "aria" }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("evo_$pid", null) ?: return CompanionEvolutionProfile(profileId = pid)
        return runCatching { json.decodeFromString<CompanionEvolutionProfile>(raw) }
            .getOrElse { CompanionEvolutionProfile(profileId = pid) }
    }

    /**
     * Decides whether Aria/Luna/Nora should organically drop a WhatsApp-style emoji reaction
     * directly onto the user's message bubble (e.g., ❤️, 😂, 🔥, 😮, 🤍).
     *
     * Strictly cooldown-protected (skips if any of the user's last 3 bubbles already got a reaction
     * or if she is currently upset) so reactions feel spontaneous and deeply human — never spammy.
     */
    fun decideAutonomousEmojiReaction(
        userMessage: String,
        dominantEmotion: AriaDominantEmotion,
        recentUserMessages: List<CompanionMessageEntity>
    ): String? {
        if (dominantEmotion != AriaDominantEmotion.WARM) return null
        val trimmed = userMessage.trim()
        if (trimmed.length < 4) return null

        // Anti-spam cooldown: if any of the last 3 user messages already has a reaction, hold off
        if (recentUserMessages.takeLast(3).any { it.reactionsCsv.isNotBlank() }) {
            return null
        }

        val lower = trimmed.lowercase(Locale.US)
        return when {
            listOf("love you", "miss you", "missed you", "chellam", "kannama", "wish you were here", "dreamt about you", "only you").any { lower.contains(it) } -> "❤️"
            listOf("lmao", "lmfao", "hahaha", "rofl", "😂", "🤣", "tripped", "embarrassing", "plot twist").any { lower.contains(it) } -> "😂"
            listOf("nailed it", "passed", "got the", "hit a pr", "new pr", "promoted", "finally fixed", "shipped it", "won ", "aced ", "crushed it").any { lower.contains(it) } -> "🔥"
            listOf("no way", "guess what", "you won't believe", "you wont believe", "shocked", "literally just happened", "wtf").any { lower.contains(it) } -> "😮"
            listOf("exhausted", "rough day", "stressed", "headache", "lonely", "overwhelmed").any { lower.contains(it) } -> "🤍"
            else -> null
        }
    }

    fun recordUserTurn(
        context: Context,
        profileId: String,
        userMessage: String,
        localHour: Int = java.time.LocalTime.now().hour
    ): CompanionEvolutionProfile {
        val pid = profileId.trim().lowercase(Locale.US).ifBlank { "aria" }
        val current = loadProfile(context, pid)
        val evolved = evolveFromUserTurn(current, userMessage, localHour)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        runCatching {
            prefs.edit().putString("evo_$pid", json.encodeToString(evolved)).apply()
        }
        return evolved
    }
}
