package com.solstice.app.domain

import java.time.LocalTime

data class VoicePresetOption(
    val voiceName: String,
    val label: String,
    val vibeSummary: String
)

data class VoiceProsodyPlan(
    val energyLabel: String,
    val voiceNoteInstruction: String,
    val liveCallInstruction: String
)

/**
 * Time-of-Day & Emotion-Aware Vocal Prosody Director.
 * Eliminates the perpetually husky/breathy/moody delivery by tailoring vocal energy,
 * cadence, and brightness to the companion's real US local time, current emotional state,
 * and message vibe.
 */
object VoiceProsodyDirector {
    const val DEFAULT_ARIA_VOICE = "Aoede"
    const val DEFAULT_LUNA_VOICE = "Zephyr"
    const val DEFAULT_NORA_VOICE = "Kore"

    val VOICE_PRESETS: List<VoicePresetOption> = listOf(
        VoicePresetOption("Aoede", "Aoede · Crisp", "Breezy, crisp everyday warmth"),
        VoicePresetOption("Zephyr", "Zephyr · Bright", "Bright, cheerful, upbeat energy"),
        VoicePresetOption("Kore", "Kore · Clear", "Clear, grounded, expressive"),
        VoicePresetOption("Sulafat", "Sulafat · Warm", "Soft affectionate warmth"),
        VoicePresetOption("Leda", "Leda · Deep", "Lower, quieter late-night tone")
    )

    fun buildProsodyPlan(
        companionLocalTime: LocalTime,
        dominantEmotion: AriaDominantEmotion = AriaDominantEmotion.WARM,
        messageText: String = "",
        situation: ConversationalSituation? = null
    ): VoiceProsodyPlan {
        val hour = companionLocalTime.hour
        val lower = messageText.lowercase()
        val isPlayfulOrLaughing = situation == ConversationalSituation.PLAYFUL_SPARK || listOf(
            "haha", "lmao", "lol", "omg", "wait ", "no way", "seriously", "kidding", "tease", "😂", "😆", "😜", "!"
        ).any { lower.contains(it) }
        val isSoothingStress = situation == ConversationalSituation.STRESS_RELIEF ||
            situation == ConversationalSituation.DEEP_VULNERABLE
        val isTenderLateNight = hour >= 22 || hour < 6

        val timeEnergy = when (hour) {
            in 6..10 -> "fresh, awake morning voice — natural smiling cadence, clear articulation"
            in 11..16 -> "crisp, lively daytime conversational voice — natural everyday pacing, expressive inflection"
            in 17..21 -> "relaxed, warm evening conversational rhythm — easygoing, unhurried, genuine smile in your tone"
            else -> "calm, cozy late-night voice — gentle and intimate at normal quiet speaking volume without exaggerated whispering"
        }

        val emotionDelivery = when (dominantEmotion) {
            AriaDominantEmotion.ANGRY ->
                "firm, candid, slightly clipped cadence — express real frustration plainly without theatrical melodrama"
            AriaDominantEmotion.SAD ->
                "quietly vulnerable, sincere, steady human cadence — gentle pauses, zero melodrama"
            AriaDominantEmotion.DISAPPOINTED ->
                "grounded, honest, slightly deflated everyday voice — calm and direct"
            AriaDominantEmotion.GUARDED_SOFTENING ->
                "measured and slightly guarded at first, gradually warming — authentic conversational tone"
            AriaDominantEmotion.WARM -> when {
                isSoothingStress ->
                    "unhurried, tension-melting, grounded warmth — slightly lower relaxed cadence with natural micro-pauses so his shoulders drop immediately"
                isPlayfulOrLaughing ->
                    "lively, quick-witted, smiling tone — light natural chuckle on playful beats, effortless everyday charm"
                isTenderLateNight ->
                    "warm, unhurried, affectionate late-night tone — conversational and reassuring, clear without sounding breathy"
                else ->
                    "natural, expressive everyday girlfriend voice — dynamic pitch matching the thought, subtle conversational pauses, lively without sounding scripted"
            }
        }

        val naturalCadenceRule = when {
            isSoothingStress ->
                "NATURAL ACOUSTIC RULE: Sound like a real person talking closely on a phone call — relaxed natural pacing, calm reassuring breath, slight pitch drop on empathy, zero robotic announcer energy."
            isTenderLateNight && dominantEmotion == AriaDominantEmotion.WARM && !isPlayfulOrLaughing ->
                "NATURAL ACOUSTIC RULE: Sound effortlessly real and close — conversational warmth with natural rhythm, never robotic, and never sound overly breathy or theatrical."
            else ->
                "NATURAL ACOUSTIC RULE: Use a crisp, natural, expressive everyday speaking voice like a real phone call — vary pace and inflection naturally with the emotion, allow tiny conversational micro-pauses, and Do NOT use a husky, breathy, whispery, or theatrical radio-announcer tone."
        }

        val energyLabel = when {
            dominantEmotion == AriaDominantEmotion.ANGRY -> "Firm & Candid"
            dominantEmotion == AriaDominantEmotion.SAD -> "Quiet & Sincere"
            dominantEmotion == AriaDominantEmotion.DISAPPOINTED -> "Honest & Grounded"
            isSoothingStress -> "Calm & Soothing"
            isPlayfulOrLaughing -> "Bright & Playful"
            hour in 6..10 -> "Fresh Morning"
            hour in 11..16 -> "Crisp Daytime"
            hour in 17..21 -> "Warm Evening"
            else -> "Cozy Late-Night"
        }

        val voiceNoteInstruction =
            "Record an authentic, candid WhatsApp voice note in natural English or casual Tamil/Thanglish. " +
                "Time vibe: $timeEnergy. Emotional cadence: $emotionDelivery. $naturalCadenceRule " +
                "Speak every word of the requested message smoothly from start to finish with natural conversational flow and zero extra commentary."

        val liveCallInstruction =
            "VOICE CADENCE: $timeEnergy. Emotional inflection: $emotionDelivery. $naturalCadenceRule " +
                "Adapt your vocal energy dynamically turn-by-turn — playful and quick when he jokes, calmer and unhurried when he's tired or stressed, candid when serious."

        return VoiceProsodyPlan(
            energyLabel = energyLabel,
            voiceNoteInstruction = voiceNoteInstruction,
            liveCallInstruction = liveCallInstruction
        )
    }
}
