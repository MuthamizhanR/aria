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
        messageText: String = ""
    ): VoiceProsodyPlan {
        val hour = companionLocalTime.hour
        val lower = messageText.lowercase()
        val isPlayfulOrLaughing = listOf(
            "haha", "lmao", "lol", "omg", "wait ", "no way", "seriously", "kidding", "tease", "😂", "😆", "😜", "!"
        ).any { lower.contains(it) }
        val isTenderLateNight = hour >= 22 || hour < 6

        val timeEnergy = when (hour) {
            in 6..10 -> "bright, fresh morning energy — wide awake, cheerful, smiling as you talk"
            in 11..16 -> "crisp, upbeat daytime conversational energy — lively, clear, natural girlfriend cadence"
            in 17..21 -> "relaxed, cheerful evening warmth — easygoing, animated, natural everyday pace"
            else -> "cozy, gentle late-night tone — calm and affectionate, still clear and natural without whispering"
        }

        val emotionDelivery = when (dominantEmotion) {
            AriaDominantEmotion.ANGRY ->
                "firm, genuinely annoyed, clipped cadence — express real frustration clearly without sounding breathy or theatrical"
            AriaDominantEmotion.SAD ->
                "vulnerable, quietly hurt, sincere and steady — authentic human emotion without melodrama"
            AriaDominantEmotion.DISAPPOINTED ->
                "candid, slightly deflated, honest and grounded — clear everyday speaking voice"
            AriaDominantEmotion.GUARDED_SOFTENING ->
                "careful, slightly guarded at first then gradually warming — honest and natural"
            AriaDominantEmotion.WARM -> when {
                isPlayfulOrLaughing ->
                    "lively, smiling, playful and crisp — light laugh in your voice, upbeat everyday girlfriend energy"
                isTenderLateNight ->
                    "warm, cozy, and smiling gently — clear conversational voice, relaxed late-night cadence"
                else ->
                    "bright, cheerful, crisp everyday girlfriend voice — natural pitch, lively conversational rhythm"
            }
        }

        val antiHuskyRule = if (isTenderLateNight && dominantEmotion == AriaDominantEmotion.WARM && !isPlayfulOrLaughing) {
            "Keep your voice clear, natural, and affectionate — never sound overly breathy, husky, or robotic."
        } else {
            "STRICT DELIVERY RULE: Use a crisp, bright, clear everyday speaking voice at normal conversational pitch and pace. Do NOT use a husky, breathy, whispery, sultry, or moody slow tone."
        }

        val energyLabel = when {
            dominantEmotion == AriaDominantEmotion.ANGRY -> "Firm & Candid"
            dominantEmotion == AriaDominantEmotion.SAD -> "Quiet & Sincere"
            dominantEmotion == AriaDominantEmotion.DISAPPOINTED -> "Honest & Grounded"
            isPlayfulOrLaughing -> "Bright & Playful"
            hour in 6..10 -> "Fresh Morning"
            hour in 11..16 -> "Crisp Daytime"
            hour in 17..21 -> "Warm Evening"
            else -> "Cozy Late-Night"
        }

        val voiceNoteInstruction =
            "Record a natural WhatsApp voice note in English or casual Tamil/Thanglish. " +
                "Vocal energy: $timeEnergy. Emotional tone: $emotionDelivery. $antiHuskyRule " +
                "Speak every word of the requested message clearly from start to finish with zero extra commentary."

        val liveCallInstruction =
            "VOICE DELIVERY: $timeEnergy. Emotional tone: $emotionDelivery. $antiHuskyRule"

        return VoiceProsodyPlan(
            energyLabel = energyLabel,
            voiceNoteInstruction = voiceNoteInstruction,
            liveCallInstruction = liveCallInstruction
        )
    }
}
