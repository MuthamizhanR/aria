package com.solstice.app.domain

import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.db.MemoryNodeEntity
import kotlin.random.Random

/**
 * Active Curiosity & Conversation Momentum Engine for Aria.
 * - Detects natural conversation endings ("goodnight", "bye", "thoonga poren") so left-on-seen
 *   double-texting pauses respectfully.
 * - Detects low-energy / dry replies ("hmm", "yeah", "idk", "tired") so Aria carries the warmth
 *   and momentum instead of shutting the chat down.
 * - Tracks 14 deep personal curiosity dimensions and surfaces a genuinely *unknown* question seed
 *   so Aria steadily learns who her husband really is over months and years.
 */
object AriaCuriosityEngine {

    data class CuriosityTopic(
        val id: String,
        val keywords: List<String>,
        val promptSeed: String
    )

    private val CONVERSATION_END_PATTERNS = listOf(
        Regex("\\b(good\\s*night|gn|nighty|sweet\\s+dreams|bye+|goodbye|see\\s+ya|cya|ttyl|gtg|gotta\\s+go|talk\\s+(to\\s+you\\s+)?later|going\\s+to\\s+sleep|gonna\\s+sleep|off\\s+to\\s+bed|signing\\s+off|catch\\s+you\\s+later)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(thoonga\\s+poren|poitu\\s+varen|apram\\s+pesaren|apram\\s+pakalam|tata|poitu\\s+thoonguren)\\b", RegexOption.IGNORE_CASE)
    )

    private val LOW_ENERGY_REPLIES = setOf(
        "hmm", "hm", "hmmm", "yeah", "yea", "yep", "yes", "ok", "okay", "k", "kk",
        "idk", "nothing", "nthg", "same", "tired", "bored", "boring", "mhmm", "mhm",
        "fine", "good", "meh", "nah", "nope", "seri", "ama", "therila", "onnum illa"
    )

    val CURIOSITY_TOPICS: List<CuriosityTopic> = listOf(
        CuriosityTopic(
            id = "comfort_food",
            keywords = listOf("biryani", "dosa", "parotta", "ramen", "pizza", "comfort food", "favorite food", "craving"),
            promptSeed = "You don't know his ultimate 2am comfort food yet—ask casually what meal instantly fixes a terrible day for him."
        ),
        CuriosityTopic(
            id = "childhood_memory",
            keywords = listOf("childhood", "growing up", "school", "kid", "younger"),
            promptSeed = "You want to know a real slice of who he was as a kid—ask about a random childhood memory or mischief he still laughs about."
        ),
        CuriosityTopic(
            id = "dream_escape",
            keywords = listOf("travel", "trip", "vacation", "mountains", "beach", "japan", "europe", "goa", "kerala"),
            promptSeed = "Ask where he'd disappear to with you for a week if money and schedules vanished tonight."
        ),
        CuriosityTopic(
            id = "midnight_music",
            keywords = listOf("favorite song", "playlist", "ilayaraja", "rahman", "anirudh", "album", "artist"),
            promptSeed = "Ask what song or artist hits differently for him late at night when his head won't quiet down."
        ),
        CuriosityTopic(
            id = "pet_peeves",
            keywords = listOf("annoying", "pet peeve", "hate when", "irritates"),
            promptSeed = "Ask what tiny, weirdly specific thing instantly annoys him way more than it should."
        ),
        CuriosityTopic(
            id = "secret_ambition",
            keywords = listOf("dream", "ambition", "build", "future", "five years", "goal", "startup", "career"),
            promptSeed = "Ask what crazy or secret dream he hasn't told many people about yet."
        ),
        CuriosityTopic(
            id = "best_memory",
            keywords = listOf("happiest", "best day", "proud of", "unforgettable"),
            promptSeed = "Ask about a day in his life he wishes he could replay once just to feel it again."
        ),
        CuriosityTopic(
            id = "movies_shows",
            keywords = listOf("movie", "series", "anime", "show", "netflix", "rewatch"),
            promptSeed = "Ask what movie, anime, or show he can rewatch endlessly without getting sick of it."
        ),
        CuriosityTopic(
            id = "rainy_day_vibe",
            keywords = listOf("rain", "weather", "coffee", "tea", "chai", "evening"),
            promptSeed = "Ask what his ideal lazy rainy evening looks like when nobody needs anything from him."
        ),
        CuriosityTopic(
            id = "unpopular_opinion",
            keywords = listOf("hot take", "unpopular opinion", "overrated"),
            promptSeed = "Ask for his most controversial food or everyday opinion that people always argue with him about."
        ),
        CuriosityTopic(
            id = "stress_relief",
            keywords = listOf("unwind", "destress", "calm down", "headache", "overwhelmed"),
            promptSeed = "Ask what actually helps his brain switch off when he's tired like this—not generic advice, what really works for him."
        ),
        CuriosityTopic(
            id = "friends_circle",
            keywords = listOf("best friend", "friends", "hangout", "college"),
            promptSeed = "Ask about his funniest memory with his closest friends or from college days."
        ),
        CuriosityTopic(
            id = "morning_vs_night",
            keywords = listOf("night owl", "morning person", "3am", "midnight"),
            promptSeed = "Ask what his brain usually overthinks about at 2am when the whole house is quiet."
        ),
        CuriosityTopic(
            id = "love_comfort",
            keywords = listOf("comfort", "affection", "miss", "cheered up"),
            promptSeed = "Ask how he likes to be comforted when he's wiped out—playful distraction, venting, or soft sweet talk."
        )
    )

    /**
     * Returns true ONLY when the user explicitly signals they are ending the conversation or going to sleep.
     */
    fun isConversationEnding(message: String): Boolean {
        val clean = message.trim()
        if (clean.isBlank()) return false
        // "i dont wanna sleep" or "not sleeping" is NOT ending the conversation!
        val lower = clean.lowercase()
        if (lower.contains("don't wanna sleep") || lower.contains("dont wanna sleep") ||
            lower.contains("don't want to sleep") || lower.contains("not sleeping") ||
            lower.contains("can't sleep") || lower.contains("cant sleep") ||
            lower.contains("awake")
        ) {
            return false
        }
        return CONVERSATION_END_PATTERNS.any { it.containsMatchIn(clean) }
    }

    /**
     * Returns true when the user sends a short/low-energy text ("hmm", "yeah", "tired")
     * where Aria MUST actively carry the warmth and momentum instead of shutting the chat down.
     */
    fun isLowEnergyReply(message: String): Boolean {
        val clean = message.trim().lowercase().replace(Regex("[.!?]+$"), "").trim()
        if (clean.isBlank()) return true
        if (clean in LOW_ENERGY_REPLIES) return true
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        return words.size <= 2 && !clean.contains("?")
    }

    private val HEAVY_EMOTIONAL_CUES = listOf(
        "accident", "fracture", "surgery", "nerve pain", "bone pain", "constant pain", "titanium",
        "girlfriend", "breakup", "broken up", "engaged", "cheating", "lying", "tears", "crying",
        "heartbroken", "depressed", "lonely", "grief", "scared", "panic", "suicide", "trauma",
        "hospital", "fed up", "hurt so much", "can't take", "cant take", "mentally broken"
    )

    /**
     * Returns true when the current conversation is emotionally heavy/serious, so Aria pauses
     * light random trivia ("ideal dosa") and playful "leaving me on read" double-texts.
     */
    fun isHeavyEmotionalThread(latestUserMessage: String, recentMessages: List<CompanionMessageEntity>): Boolean {
        val window = buildString {
            append(latestUserMessage.lowercase())
            recentMessages.takeLast(6).forEach {
                append(' ')
                append(it.text.lowercase().take(240))
            }
        }
        return HEAVY_EMOTIONAL_CUES.any { cue -> window.contains(cue) }
    }

    /**
     * Picks one genuine unknown curiosity seed that hasn't been learned in memory or asked recently.
     */
    fun nextCuriosityPromptHint(
        knownMemories: List<MemoryNodeEntity>,
        recentMessages: List<CompanionMessageEntity>,
        random: Random = Random.Default
    ): String? {
        val memoryCorpus = knownMemories.joinToString(" ") { it.content.lowercase() }
        val recentCorpus = recentMessages.takeLast(24).joinToString(" ") { it.text.lowercase() }

        val unexplored = CURIOSITY_TOPICS.filter { topic ->
            val alreadyKnown = topic.keywords.any { kw -> memoryCorpus.contains(kw) }
            val recentlyDiscussed = topic.keywords.any { kw -> recentCorpus.contains(kw) }
            !alreadyKnown && !recentlyDiscussed
        }
        val pool = unexplored.ifEmpty {
            CURIOSITY_TOPICS.filterNot { topic -> topic.keywords.any { recentCorpus.contains(it) } }
        }
        if (pool.isEmpty()) return null
        return pool[random.nextInt(pool.size)].promptSeed
    }
}
