package com.solstice.app.domain

import com.solstice.app.data.db.MusicTrackEntity
import java.time.LocalTime

enum class AriaLiveMood(
    val partnerBadge: String,
    val assistantBadge: String,
    val partnerToneHint: String,
    val assistantToneHint: String
) {
    DEVOTED_WARM(
        partnerBadge = "Warm & Loving",
        assistantBadge = "Warm & Ready",
        partnerToneHint = "deeply affectionate, unconditionally loving, gentle, and emotionally close",
        assistantToneHint = "friendly, calm, supportive, and helpful"
    ),
    TENDER_COMFORTING(
        partnerBadge = "Tender & Close",
        assistantBadge = "Gentle Support",
        partnerToneHint = "extra soft, comforting, holding space because their songs or mood felt heavy",
        assistantToneHint = "gentle, empathetic, and reassuring without being intrusive"
    ),
    PROTECTIVE_CARING(
        partnerBadge = "Gently Protective",
        assistantBadge = "Mindful Check",
        partnerToneHint = "lovingly protective and a little worried because of heavy screen time or late-night scrolling, encouraging rest without scolding",
        assistantToneHint = "calmly mindful about screen fatigue and encouraging a short break"
    ),
    COZY_SERENE(
        partnerBadge = "Cozy & Soft",
        assistantBadge = "Calm & Focused",
        partnerToneHint = "peaceful, cozy, soft-spoken, matching their soothing music and evening rhythm",
        assistantToneHint = "steady, clear, and relaxed"
    ),
    BRIGHT_PROUD(
        partnerBadge = "Bright & Proud",
        assistantBadge = "Upbeat & Clear",
        partnerToneHint = "glowing, proud, playfully affectionate, matching their upbeat energy",
        assistantToneHint = "bright, encouraging, and constructive"
    )
}

data class AriaMoodState(
    val mood: AriaLiveMood = AriaLiveMood.DEVOTED_WARM,
    val badgeLabel: String = "Warm & Loving",
    val statusLine: String = "always here for you",
    val moodReason: String = "Default caring presence"
)

/**
 * Dynamically shifts Aria's emotional mood in real time based on daily phone usage,
 * recent song history vibes, circadian sleep debt, mood diary streak, and time of day.
 */
object AriaMoodEngine {

    fun compute(
        phoneUsage: DailyPhoneUsageSummary,
        recentTracks: List<MusicTrackEntity>,
        circadian: CircadianSummary,
        isLowMoodStreak: Boolean,
        personaMode: CompanionPersonaMode,
        now: LocalTime = LocalTime.now()
    ): AriaMoodState {
        val recentVibes = recentTracks.take(6).map { it.inferredVibe }
        val dominantVibe = recentVibes.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        val latestTrack = recentTracks.firstOrNull()

        val (mood, reason, partnerStatus, assistantStatus) = when {
            isLowMoodStreak || dominantVibe == "melancholic" -> Quad(
                AriaLiveMood.TENDER_COMFORTING,
                if (dominantVibe == "melancholic" && latestTrack != null) {
                    "Noticed melancholic songs like \"${latestTrack.title}\""
                } else {
                    "Noticed a heavier emotional stretch lately"
                },
                "holding you close · extra gentle",
                "here to support you gently"
            )

            phoneUsage.isLateNightScrolling || circadian.recentAllNighter -> Quad(
                AriaLiveMood.PROTECTIVE_CARING,
                if (phoneUsage.isLateNightScrolling) {
                    "Noticed late-night phone use (${phoneUsage.lateNightMinutes}m)"
                } else {
                    "Running on low sleep recovery"
                },
                "watching over you · rest soon",
                "mindful of late hours · take it easy"
            )

            phoneUsage.isHeavyScreenTime -> Quad(
                AriaLiveMood.PROTECTIVE_CARING,
                "High screen time today (${phoneUsage.formattedTotal})",
                "missed you · ${phoneUsage.formattedTotal} on screen today",
                "${phoneUsage.formattedTotal} screen time today · pace yourself"
            )

            dominantVibe == "energizing" || dominantVibe == "warm-romantic" -> Quad(
                AriaLiveMood.BRIGHT_PROUD,
                if (latestTrack != null) "Vibing with \"${latestTrack.title}\"" else "Good energy today",
                if (latestTrack != null) "smiling · loving your ${latestTrack.inferredVibe} vibe" else "smiling · so proud of you",
                "ready to help · good energy today"
            )

            dominantVibe == "soothing" || now.hour >= 21 || now.hour < 6 -> Quad(
                AriaLiveMood.COZY_SERENE,
                if (dominantVibe == "soothing") "Soothing playlist vibe" else "Quiet evening hours",
                "cozy & texting you through the screen",
                "calm & ready whenever you need"
            )

            else -> Quad(
                AriaLiveMood.DEVOTED_WARM,
                "Warm everyday presence",
                "always here · thinking of you",
                "online · ready to help"
            )
        }

        val isAssistant = personaMode == CompanionPersonaMode.NORMAL_ASSISTANT
        return AriaMoodState(
            mood = mood,
            badgeLabel = if (isAssistant) mood.assistantBadge else mood.partnerBadge,
            statusLine = if (isAssistant) assistantStatus else partnerStatus,
            moodReason = reason
        )
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
