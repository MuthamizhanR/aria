package com.solstice.app.domain

import com.solstice.app.data.ai.NvidiaNimClient
import com.solstice.app.data.prefs.UserProfileSettings

data class PersonaContribution(
    val personaName: String,
    val role: String,
    val insight: String
)

/**
 * Pure on-device Inner Care Council — generates tailored local care notes
 * across emotional vibe, rehab/vitality, nutrition, and gentle pacing with zero cloud AI calls.
 */
object CouncilEngine {

    suspend fun consultCouncil(
        userMessage: String,
        liveContext: String,
        settings: UserProfileSettings,
        @Suppress("UNUSED_PARAMETER") nimClient: NvidiaNimClient
    ): List<PersonaContribution> {
        if (!settings.councilModeEnabled) return emptyList()
        val lower = "$userMessage $liveContext".lowercase()

        val kaiNote = when {
            lower.contains("melancholic") || lower.contains("sad") || lower.contains("heavy") ->
                "Your playlist & words feel heavy today—put on a comfort track and breathe for a minute."
            lower.contains("screentime=") && (lower.contains("4h") || lower.contains("5h") || lower.contains("6h")) ->
                "Screen fatigue creeps up quietly; take a 5-minute eyes-off break with some fresh air."
            else ->
                "Steady rhythm—keep what feels comforting close and don't overthink the small stuff."
        }
        val vexNote = when {
            lower.contains("pain") || lower.contains("fracture") || lower.contains("rehab") ->
                "Protect your healing limb: smooth, pain-free glides only and stop immediately if pain spikes."
            lower.contains("allnighter=true") || lower.contains("sleep") ->
                "Switch to 5-minute zero-load posture breathing so your nervous system can recover."
            else ->
                "Unclench your jaw, drop your shoulders, and keep your posture relaxed while you rest."
        }
        val noraNote = when {
            lower.contains("eat") || lower.contains("hungry") || lower.contains("food") ->
                "Pair a quick protein bite with a full glass of water so your energy stays smooth."
            else ->
                "Hydrate with water and grab a simple protein + mineral snack to support recovery."
        }
        val lunaNote = when {
            lower.contains("stressed") || lower.contains("overwhelmed") ->
                "Hey hey, drop everything for two minutes and breathe with me—you're way too cute to be this stressed."
            else ->
                "Save a little playful energy for tonight—you deserve something sweet after working this hard."
        }

        return listOf(
            PersonaContribution("Kai", "Vibe & Music", kaiNote),
            PersonaContribution("Vex", "Rehab & Vitality", vexNote),
            PersonaContribution("Nora", "Nutrition", noraNote),
            PersonaContribution("Luna", "Cute & Playful Heart", lunaNote)
        )
    }

    fun formatForAria(contributions: List<PersonaContribution>): String {
        if (contributions.isEmpty()) return ""
        return contributions.joinToString("\n") { "- ${it.personaName} (${it.role}): ${it.insight}" }
    }

    fun serializeForStorage(contributions: List<PersonaContribution>): String {
        if (contributions.isEmpty()) return ""
        return contributions.joinToString("\n") { "${it.personaName}|${it.role}|${it.insight.replace("|", " ")}" }
    }

    fun parseFromStorage(raw: String): List<PersonaContribution> {
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val parts = line.split("|", limit = 3)
            if (parts.size == 3) {
                PersonaContribution(parts[0].trim(), parts[1].trim(), parts[2].trim())
            } else null
        }
    }
}
