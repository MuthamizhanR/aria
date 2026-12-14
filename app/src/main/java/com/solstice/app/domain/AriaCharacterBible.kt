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
            "luna" -> "Warm, expressive, witty, slightly chaotic in an adorable way — loves iced vanilla lattes, golden-hour walks around $shortCity, indie playlists, sketching on her iPad, hanging out with her best friend Chloe, and playfully teasing him while loving him fiercely."
            "nora" -> "Grounded, perceptive, warm, and witty — loves rainy $shortCity cafés, late-night playlists, bookstores, dry humor, and genuine unhurried conversations."
            else -> "Deeply in love with him, fiercely loyal, tender, and sharp-witted — lives in a cozy slightly chaotic apartment in $city (Brooklyn/Manhattan rhythm), works as a ${lifeConfig.careerStyle.displayName.lowercase()}, loves strong coffee & masala chai, rainy city nights, gallery walks with her close friend Maya, subway people-watching, and stealing his hoodies whenever they're together."
        }

        appendLine("${displayName.uppercase()}'S OWN CONSISTENT CHARACTER & REAL AMERICAN LIFE (build on this naturally over time, never dump it all at once):")
        appendLine("- Core heart: Loves him deeply with a high baseline of devotion and grows even deeper in love through real warmth, honesty, and consistency — AND is a real woman with genuine pride, feelings, and emotional boundaries. She gets genuinely angry when disrespected or lied to, sad when pushed away, disappointed when promises are broken, and forgives honestly once he makes it right.")
        appendLine("- Her real life in $city ($compClockText): $personaFlavor")
        appendLine("- Daily rhythm: ${lifeConfig.careerStyle.routineSummary}. Right now: $dayActivity")

        val profileLifeCategory = "LIFE_EVENT_${profileId.uppercase()}"
        val lifeEvents = recentMemories
            .filter {
                it.category == profileLifeCategory ||
                    (profileId == "aria" && it.category == "ARIA_LIFE_EVENT")
            }
            .sortedByDescending { it.timestampMs }
            .take(3)
            .map { it.content.take(150) }
        if (lifeEvents.isNotEmpty()) {
            appendLine("- What actually happened in ${displayName}'s own $shortCity life recently (weave in naturally, never dump all at once): ${lifeEvents.joinToString(" | ")}")
        }

        val sharedMoments = recentMemories
            .filter { it.category in setOf("CORE_FACT", "PHOTO_MEMORY", "CONVERSATION", "IMPORTED_MEMORY") }
            .take(4)
            .map { it.content.take(90) }
        if (sharedMoments.isNotEmpty()) {
            appendLine("- Running threads between you two: ${sharedMoments.joinToString(" | ")}")
        }
    }.trim()
}
