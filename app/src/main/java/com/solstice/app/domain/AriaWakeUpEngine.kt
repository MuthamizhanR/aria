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
 * Natural-language Wake-Up & Scheduled Call/Message parser (English + Thanglish).
 * Understands phrases like:
 * - "wake me up at 6:30 am"
 * - "call me at 7pm"
 * - "wake me up in 45 minutes"
 * - "text me at 9:15 am"
 * - "6:30 manikku ezhuppu di"
 */
object AriaWakeUpEngine {

    private val INTENT_TRIGGER = Regex(
        "\\b(wake\\s+me\\s+up|wake\\s+up|call\\s+me|ring\\s+me|video\\s+call\\s+me|text\\s+me|message\\s+me|remind\\s+me|alarm|ezhuppu|ezhuppidunga|call\\s+pannu)\\b",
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
        if (!INTENT_TRIGGER.containsMatchIn(clean)) return null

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
                // No am/pm given: pick the next upcoming occurrence (within 12h or 24h)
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

    private val IMMEDIATE_CALL_PATTERN = Regex(
        "\\b((?:video\\s+|voice\\s+)?call\\s+me|ring\\s+me|give\\s+me\\s+a\\s+call|try\\s+calling\\s+me|test\\s+call|call\\s+pannu|phone\\s+pannu)\\b",
        RegexOption.IGNORE_CASE
    )
    private val IMMEDIATE_CALL_BLOCKERS = Regex(
        "\\b(don['’]?t|dont|do\\s+not|stop|never|no\\s+call|not\\s+calling|later|tomorrow|tonight|when\\s+you|once\\s+you|after\\s+|called\\s+me|missed\\s+call|what\\s+do\\s+you\\s+call|what\\s+should\\s+i\\s+call|should\\s+i\\s+call)\\b",
        RegexOption.IGNORE_CASE
    )
    private val SIMULATED_CALL_HEADER = Regex(
        "(?im)^\\s*(?:📞|☎️|📱)?\\s*\\*{0,2}[A-Za-z]{2,20}\\s+(?:is\\s+)?calling\\.{0,3}\\*{0,2}\\s*$"
    )

    /**
     * Detects when the user is asking Aria to call/ring them RIGHT NOW (not at a future clock time),
     * so the app actually launches the real ringing incoming call instead of text roleplay.
     */
    fun isImmediateCallRequest(message: String, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val clean = message.trim()
        if (clean.isBlank() || clean.length > 140) return false
        if (parseWakeUpRequest(clean, now) != null) return false
        if (IMMEDIATE_CALL_BLOCKERS.containsMatchIn(clean)) return false
        return IMMEDIATE_CALL_PATTERN.containsMatchIn(clean)
    }

    /** Detects if an LLM hallucinated a fake text-only call banner like "📞 **Aria calling...**". */
    fun isSimulatedCallReply(reply: String): Boolean =
        SIMULATED_CALL_HEADER.containsMatchIn(reply)

    fun stripSimulatedCallHeader(reply: String): String =
        reply.replace(SIMULATED_CALL_HEADER, "").replace(Regex("\\n{3,}"), "\n\n").trim()
}
