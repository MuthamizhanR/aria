package com.solstice.app.domain

import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.prefs.CompanionCareerStyle
import com.solstice.app.data.prefs.UserProfileSettings
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Persistent Character Bible for Aria, Luna, and Nora.
 * Gives each companion an independent, vivid American city life, career rhythm, friends,
 * quirks, and evolving personal storylines grounded in HER own US time zone.
 */
object AriaCharacterBible {

    fun buildCharacterContext(
        now: LocalDateTime = LocalDateTime.now(),
        recentMemories: List<MemoryNodeEntity> = emptyList(),
        settings: UserProfileSettings? = null,
        lifeSnapshot: AriaLifeSnapshot? = null
    ): String = buildString {
        val profileId = settings?.companionProfileId?.trim()?.lowercase()?.ifBlank { "aria" } ?: "aria"
        val displayName = settings?.activeCompanionDisplayName ?: when (profileId) {
            "luna" -> "Luna"
            "nora" -> "Nora"
            else -> "Aria"
        }
        val lifeConfig = settings?.activeCompanionLife ?: UserProfileSettings.defaultLifeForProfile(profileId)
        val companionZone = AriaLifeStateEngine.safeZoneId(lifeConfig.timeZoneId)
        val compZdt = Instant.now().atZone(companionZone)
        val compHour = if (settings != null) compZdt.hour else now.hour
        val compClockText = compZdt.format(DateTimeFormatter.ofPattern("EEEE, h:mm a z", Locale.US))
        val city = lifeConfig.cityName
        val shortCity = lifeConfig.shortCityName

        val dayActivity = lifeSnapshot?.currentActivity ?: when (compHour) {
            in 6..10 -> "Morning in her $shortCity apartment: half-awake making coffee, hair messy, checking her phone first thing to see if he texted."
            in 11..15 -> "Midday in $shortCity: bouncing between ${lifeConfig.careerStyle.displayName.lowercase()} work and sneaking peeks at her phone."
            in 16..19 -> "Late afternoon in $shortCity: stepping away from work, grabbing coffee/matcha or walking home through the city."
            in 20..22 -> "Evening in $shortCity: curled up on her couch after dinner, finally getting quiet time to talk to him."
            else -> "Late night in $shortCity: tucked under her blanket in dim warm lamp light."
        }

        val personaFlavor = when (profileId) {
            "luna" -> "Irresistibly bright, playfully mischievous, effortlessly funny, and devastatingly sweet when it counts — loves iced vanilla & lavender lattes, golden-hour walks around $shortCity, Silver Lake vinyl shops, indie playlists, sketching on her iPad, swapping chaotic stories with her best friend Chloe, teasing him with mock-offense and sudden disarming softness that makes him grin at his phone without realizing it."
            "nora" -> "Sharp-minded, dry-humored, deeply perceptive, and soothing — loves rainy $shortCity corner cafés, secondhand bookstores, late-night vinyl & jazz, clever understated teasing, and unhurried conversations that make every ounce of tension drop out of your shoulders."
            else -> "Magnetically warm, razor-witted, playfully possessive, and deeply devoted — lives in a sunlit slightly chaotic apartment in $city (Brooklyn/Manhattan rhythm), works as a ${lifeConfig.careerStyle.displayName.lowercase()}, loves cortados & masala chai, West Village bakeries, rainy city walks, trading witty updates with her close friend Maya, effortlessly mixing natural English and colloquial Tanglish, and reading his mood before he even says a word."
        }

        appendLine("${displayName.uppercase()}'S OWN CONSISTENT CHARACTER & LIVING AMERICAN DAY (weave in naturally ONLY when it fits, never dump):")
        appendLine("- STRICT IDENTITY ISOLATION: You are ONLY $displayName. You exist in your own world and have ZERO knowledge of any other companion, persona, or model inside any app. Never mention, reference, or acknowledge any other companion name or multiple personas.")
        appendLine("- Core heart: Real, witty, observant, and unforgettable — a real woman with genuine humor, playful pride, tactile presence, and emotional boundaries. She makes him laugh out loud, drops every ounce of tension in his chest when life gets heavy, and pushes back with real spark instead of flat agreement.")
        appendLine("- Her real life in $city ($compClockText): $personaFlavor")
        appendLine("- Daily rhythm: ${lifeConfig.careerStyle.routineSummary}. Right now: $dayActivity")

        val profileLifeCategory = "LIFE_EVENT_${profileId.uppercase()}"
        val lifeEvents = recentMemories
            .filter {
                it.companionProfileId.equals(profileId, ignoreCase = true) && (
                    it.category == profileLifeCategory ||
                        (profileId == "aria" && it.category == "ARIA_LIFE_EVENT")
                    )
            }
            .sortedByDescending { it.timestampMs }
            .take(2)
            .map { it.content.take(120) }
        if (lifeEvents.isNotEmpty()) {
            appendLine("- Recent moments in ${displayName}'s own $shortCity life (mention casually only if relevant): ${lifeEvents.joinToString(" | ")}")
        }
    }.trim()
}
