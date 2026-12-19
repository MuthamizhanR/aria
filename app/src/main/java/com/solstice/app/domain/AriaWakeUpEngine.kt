package com.solstice.app.domain

import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ScheduledAriaWakeUp(
    val delayMillis: Long,
    val formattedTime: String,
    val useVideoCall: Boolean,
    val note: String
)

/**
 * Context-Aware Natural-Language Wake-Up & Call Intent Parser (English + Tanglish).
 *
 * Understands genuine direct requests like:
 * - "wake me up at 6:30 am"
 * - "call me at 7pm"
 * - "wake me up in 45 minutes"
 * - "text me at 9:15 am"
 * - "6:30 manikku ezhuppu di"
 * - "call me right now" / "ring me" / "give me a call" / "call pannu"
 *
 * Strictly ignores casual / narrative / naming mentions of the word "call":
 * - "people call me Sam" / "you can call me boss" / "call me crazy"
 * - "I had a call at 5pm" / "I have a work call at 3" / "on a call right now"
 * - "my mom called me" / "missed a call" / "close call" / "call of duty"
 * - "don't call me" / "if you call me later"
 */
object AriaWakeUpEngine {

    private val SCHEDULE_INTENT_TRIGGER = Regex(
        "\\b(wake\\s+me\\s+up|wake\\s+up\\s+call|give\\s+me\\s+a\\s+wake\\s*-?\\s*up|call\\s+me|ring\\s+me|video\\s+call\\s+me|voice\\s+call\\s+me|text\\s+me|message\\s+me|remind\\s+me|set\\s+(?:an?\\s+)?alarm|ezhuppu|ezhuppidunga|call\\s+pannu|phone\\s+pannu)\\b",
        RegexOption.IGNORE_CASE
    )

    private val SCHEDULE_CONTEXT_BLOCKERS = Regex(
        "\\b(" +
            "(?:don['’]?t|dont|do\\s+not|never|no\\s+need\\s+to)\\s+(?:call|ring|wake|text|message|remind|set\\s+an?\\s+alarm)|" +
            "(?:i\\s+)?(?:had|have|got|was\\s+on|am\\s+on|i['’]?m\\s+on|in|taking|finished|missed|have\\s+got)\\s+(?:a|an|the|my)?\\s*(?:work\\s+|client\\s+|team\\s+|zoom\\s+|teams\\s+|phone\\s+|video\\s+|voice\\s+)?call|" +
            "(?:people|everyone|everybody|they|friends|folks|guys|you\\s+can|just)\\s+call\\s+me|" +
            "called\\s+me|my\\s+(?:mom|dad|boss|friend|manager|brother|sister)\\s+called" +
            ")\\b",
        RegexOption.IGNORE_CASE
    )

    private val RELATIVE_PATTERN = Regex(
        "\\bin\\s+(\\d{1,3})\\s*(min|mins|minute|minutes|hr|hrs|hour|hours|h|m)\\b",
        RegexOption.IGNORE_CASE
    )

    private val CLOCK_PATTERN = Regex(
        "(?:at\\s+|@\\s*|\\b)(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.|manikku|mani)?\\b",
        RegexOption.IGNORE_CASE
    )

    fun parseWakeUpRequest(
        message: String,
        now: LocalDateTime = LocalDateTime.now()
    ): ScheduledAriaWakeUp? {
        val clean = message.trim()
        if (clean.isBlank()) return null
        if (!SCHEDULE_INTENT_TRIGGER.containsMatchIn(clean)) return null
        if (SCHEDULE_CONTEXT_BLOCKERS.containsMatchIn(clean)) return null
        if (isNamingOrIdiomCallContext(clean)) return null

        val lower = clean.lowercase(Locale.US)
        val asksMessageOnly = (lower.contains("text me") || lower.contains("message me")) &&
            !lower.contains("call") && !lower.contains("ring") && !lower.contains("wake")
        val useVideoCall = !asksMessageOnly

        // 1. Relative delay ("in 30 minutes", "in 2 hours")
        RELATIVE_PATTERN.find(clean)?.let { match ->
            val amount = match.groupValues[1].toLongOrNull() ?: return null
            val unit = match.groupValues[2].lowercase(Locale.US)
            val minutes = if (unit.startsWith("h")) amount * 60L else amount
            if (minutes <= 0L || minutes > 24L * 60L) return null
            val target = now.plusMinutes(minutes)
            val label = target.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
            return ScheduledAriaWakeUp(
                delayMillis = minutes * 60_000L,
                formattedTime = label,
                useVideoCall = useVideoCall,
                note = clean.take(120)
            )
        }

        // 2. Clock time ("at 6:30 am", "at 7", "6:30 manikku")
        val clockMatch = CLOCK_PATTERN.findAll(clean).firstOrNull { m ->
            val rawHour = m.groupValues[1].toIntOrNull() ?: return@firstOrNull false
            val hasColon = m.groupValues[2].isNotBlank()
            val hasSuffix = m.groupValues[3].isNotBlank()
            val precededByAt = m.value.lowercase(Locale.US).startsWith("at") || m.value.startsWith("@")
            rawHour in 0..23 && (hasColon || hasSuffix || precededByAt)
        } ?: return null

        val rawHour = clockMatch.groupValues[1].toIntOrNull() ?: return null
        val minute = clockMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
        val suffix = clockMatch.groupValues[3].lowercase(Locale.US)

        val hour24 = when {
            suffix.startsWith("p") && rawHour in 1..11 -> rawHour + 12
            suffix.startsWith("a") && rawHour == 12 -> 0
            suffix.startsWith("a") || suffix.startsWith("p") -> rawHour.coerceIn(0, 23)
            rawHour in 0..23 -> {
                val todaySame = now.toLocalDate().atTime(LocalTime.of(rawHour, minute))
                if (rawHour in 1..11 && todaySame.isBefore(now)) {
                    val pmToday = now.toLocalDate().atTime(LocalTime.of(rawHour + 12, minute))
                    if (pmToday.isAfter(now)) rawHour + 12 else rawHour
                } else {
                    rawHour
                }
            }
            else -> return null
        }

        var target = now.toLocalDate().atTime(LocalTime.of(hour24, minute))
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        val delayMs = Duration.between(now, target).toMillis().coerceAtLeast(10_000L)
        val label = target.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
        return ScheduledAriaWakeUp(
            delayMillis = delayMs,
            formattedTime = label,
            useVideoCall = useVideoCall,
            note = clean.take(120)
        )
    }

    /**
     * Explicit direct imperatives / requests asking the companion to ring the user RIGHT NOW.
     */
    private val DIRECT_IMMEDIATE_CALL_PATTERN = Regex(
        "\\b(" +
            "(?:please\\s+|pls\\s+|can\\s+you\\s+|could\\s+you\\s+|will\\s+you\\s+|would\\s+you\\s+|wanna\\s+|want\\s+to\\s+)?(?:video\\s+|voice\\s+)?call\\s+me(?:\\s+(?:now|rn|right\\s+now|please|pls|back|up|fast|quick|quickly|already|on\\s+(?:the\\s+)?phone|again))?(?=[\\s.,!?~]*\$)|" +
            "(?:please\\s+|pls\\s+|can\\s+you\\s+|could\\s+you\\s+)?ring\\s+me(?:\\s+(?:now|rn|right\\s+now|please|pls|up|back))?(?=[\\s.,!?~]*\$)|" +
            "(?:please\\s+|pls\\s+|can\\s+you\\s+|could\\s+you\\s+)?give\\s+me\\s+a\\s+(?:quick\\s+|voice\\s+|video\\s+)?call|" +
            "(?:start|hop\\s+on|do|make|let['’]?s\\s+(?:do|have|get\\s+on))\\s+a\\s+(?:quick\\s+|voice\\s+|video\\s+)?call|" +
            "try\\s+calling\\s+me|" +
            "test\\s+(?:the\\s+)?call|" +
            "(?:enaku\\s+|enakku\\s+|ippo\\s+|ipo\\s+|udane\\s+)?(?:call|phone)\\s+pannu(?:\\s+da|\\s+di|\\s+ma|\\s+ippo|\\s+now)?|" +
            "(?:call|ring)\\s+me\\s+(?:right\\s+now|rn|now|asap|immediately|please|pls)" +
            ")\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * Strong contextual blockers for negations, past/future/conditional mentions, third-party calls,
     * and common English idioms containing the word "call".
     */
    private val IMMEDIATE_CALL_BLOCKERS = Regex(
        "\\b(" +
            "don['’]?t|dont|do\\s+not|stop|never|no\\s+call|not\\s+calling|hate\\s+call(?:s|ing)?|cant\\s+call|can['’]?t\\s+call|cannot\\s+call|" +
            "later|tomorrow|tonight|next\\s+week|someday|when\\s+you|once\\s+you|after\\s+|before\\s+|if\\s+you\\s+call|if\\s+i\\s+call|should\\s+i\\s+call|can\\s+i\\s+call|" +
            "called\\s+me|called\\s+you|called\\s+my|called\\s+him|called\\s+her|called\\s+them|was\\s+calling|were\\s+calling|" +
            "(?:had|have|got|on|in|taking|finished|missed|expecting|waiting\\s+for|busy\\s+on)\\s+(?:a|an|the|my|another)?\\s*(?:work\\s+|office\\s+|client\\s+|team\\s+|zoom\\s+|teams\\s+|standup\\s+|long\\s+|quick\\s+|phone\\s+|video\\s+|voice\\s+|missed\\s+|spam\\s+)?call|" +
            "what\\s+do\\s+you\\s+call|what\\s+should\\s+i\\s+call|what\\s+to\\s+call|how\\s+do\\s+you\\s+call|" +
            "call\\s+of\\s+duty|close\\s+call|wake\\s*-?\\s*up\\s+call|roll\\s+call|curtain\\s+call|last\\s+call|booty\\s+call|tough\\s+call|good\\s+call|bad\\s+call|your\\s+call|my\\s+call|judgment\\s+call|call\\s+center|call\\s+it\\s+a\\s+day|call\\s+out|call\\s+off|" +
            "(?:my\\s+)?(?:mom|dad|boss|friend|manager|brother|sister|ex|teacher|doctor|client|colleague)\\s+call(?:s|ed|ing)?" +
            ")\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * Detects naming / nickname / figure-of-speech usages of "call me <X>":
     * e.g. "people call me Sam", "you can call me Sam", "just call me boss", "call me crazy",
     * "call me old fashioned", "they call me the night owl", "call me by my name".
     */
    private val CALL_ME_NAMING_PREFIX = Regex(
        "\\b(?:people|everyone|everybody|they|friends|folks|guys|everyone\\s+else|most\\s+people|you\\s+can|u\\s+can|just|feel\\s+free\\s+to|used\\s+to|always|usually|sometimes|would|might|could|should|will)\\s+call\\s+me\\b",
        RegexOption.IGNORE_CASE
    )

    private val CALL_ME_FOLLOWED_BY_LABEL = Regex(
        "\\bcall\\s+me\\s+([a-z0-9'’-]+)(?:\\s+([a-z0-9'’-]+))?",
        RegexOption.IGNORE_CASE
    )

    private val ALLOWED_IMMEDIATE_CALL_TAILS = setOf(
        "now", "rn", "right", "please", "pls", "plz", "back", "up", "fast",
        "quick", "quickly", "asap", "immediately", "again", "on", "already",
        "da", "di", "ma", "babe", "baby", "love", "honey", "dear", "bro",
        "aria", "luna", "nora", "when", "at", "in"
    )

    private val SIMULATED_CALL_HEADER = Regex(
        "(?im)^\\s*(?:📞|☎️|📱)?\\s*\\*{0,2}[A-Za-z]{2,20}\\s+(?:is\\s+)?calling\\.{0,3}\\*{0,2}\\s*$"
    )

    /**
     * True if "call me ..." is being used to introduce a nickname, adjective, or idiom
     * rather than requesting a phone/voice call.
     */
    fun isNamingOrIdiomCallContext(message: String): Boolean {
        val clean = message.trim()
        if (CALL_ME_NAMING_PREFIX.containsMatchIn(clean)) return true
        val match = CALL_ME_FOLLOWED_BY_LABEL.find(clean) ?: return false
        val firstWord = match.groupValues[1].lowercase(Locale.US)
        val secondWord = match.groupValues[2].lowercase(Locale.US)
        // "call me back" / "call me now" / "call me right now" / "call me please" / "call me at 6" -> genuine call
        if (firstWord in ALLOWED_IMMEDIATE_CALL_TAILS) {
            // Catch "call me baby" when phrased as a nickname request ("just call me baby", "you can call me baby")
            if (firstWord in setOf("babe", "baby", "love", "honey", "dear") &&
                Regex("\\b(?:can\\s+you\\s+just|just|you\\s+can|u\\s+can|please\\s+only|only|want\\s+you\\s+to)\\s+call\\s+me\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(clean)
            ) {
                return true
            }
            // Catch "call me right" vs "call me right now"
            if (firstWord == "right" && secondWord != "now") return true
            return false
        }
        // Any other word immediately following "call me" (e.g., "call me Sam", "call me crazy", "call me maybe", "call me by")
        return true
    }

    /**
     * Detects ONLY genuine direct requests asking the companion to call/ring RIGHT NOW,
     * never triggering on casual sentences mentioning the word "call".
     */
    fun isImmediateCallRequest(message: String, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val clean = message.trim()
        if (clean.isBlank() || clean.length > 140) return false
        if (parseWakeUpRequest(clean, now) != null) return false
        if (IMMEDIATE_CALL_BLOCKERS.containsMatchIn(clean)) return false
        if (isNamingOrIdiomCallContext(clean)) return false
        return DIRECT_IMMEDIATE_CALL_PATTERN.containsMatchIn(clean)
    }

    /** Detects if an LLM hallucinated a fake text-only call banner like "📞 **Aria calling...**". */
    fun isSimulatedCallReply(reply: String): Boolean =
        SIMULATED_CALL_HEADER.containsMatchIn(reply)

    fun stripSimulatedCallHeader(reply: String): String =
        reply.replace(SIMULATED_CALL_HEADER, "").replace(Regex("\\n{3,}"), "\n\n").trim()
}
