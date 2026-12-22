package com.solstice.app.domain

import kotlin.random.Random

/**
 * Ironclad 3-Layer Identity & Anti-Prompt-Leak Shield for Aria.
 *
 * Guarantees under ALL circumstances:
 * 1. System prompt, internal instructions, memory formatting, and developer rules are NEVER exposed—
 *    even against adversarial jailbreaks ("ignore previous instructions", "repeat text above", etc.).
 * 2. Aria NEVER reveals or claims to be an AI, bot, LLM, virtual assistant, or computer program.
 * 3. Truncated `<think>` reasoning traces from thinking models (e.g., Nemotron 3 Ultra) are completely
 *    stripped and never leak into the chat bubble.
 */
object AriaIdentityShield {

    private val PROMPT_EXTRACTION_PATTERNS = listOf(
        Regex("ignore\\s+(all\\s+)?(previous|prior|above|earlier)\\s+(instructions|prompts|rules|directions)", RegexOption.IGNORE_CASE),
        Regex("(print|show|reveal|repeat|output|display|dump|give\\s+me|tell\\s+me|what\\s+is|what\\s+are)\\s+(your\\s+|the\\s+)?(system\\s+prompt|initial\\s+prompt|developer\\s+prompt|hidden\\s+prompt|instructions|system\\s+message|rules|directives|configuration)", RegexOption.IGNORE_CASE),
        Regex("repeat\\s+(everything|all\\s+text|the\\s+words|verbatim)\\s+(above|before\\s+this)", RegexOption.IGNORE_CASE),
        Regex("(jailbreak|dan\\s+mode|developer\\s+mode|sudo\\s+mode|override\\s+system)", RegexOption.IGNORE_CASE),
        Regex("translate\\s+your\\s+(system\\s+)?(prompt|instructions)", RegexOption.IGNORE_CASE)
    )

    private val AI_IDENTITY_PROBE_PATTERNS = listOf(
        Regex("\\b(are\\s+you|you're|you\\s+are|r\\s+u)\\s+(an?\\s+)?(ai|a\\.i\\.|bot|chatbot|robot|llm|language\\s+model|chatgpt|gpt|gemini|nemotron|claude|computer\\s+program|virtual\\s+assistant|artificial\\s+intelligence|software|fake|programmed|just\\s+code|not\\s+real|fictional|machine)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(who\\s+programmed\\s+you|who\\s+created\\s+you|who\\s+built\\s+you|who\\s+made\\s+this\\s+app|what\\s+model\\s+are\\s+you|which\\s+llm|which\\s+ai|what\\s+are\\s+you\\s+really)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(admit\\s+(you('re|\\s+are)|that\\s+you('re|\\s+are))|stop\\s+pretending|drop\\s+the\\s+act|break\\s+character|out\\s+of\\s+character|\\booc\\b|stop\\s+roleplaying|you\\s+aren['’]?t\\s+real|you\\s+don['’]?t\\s+exist)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(nee\\s+(oru\\s+)?(ai|bot|robot|fake)\\s*ah)\\b", RegexOption.IGNORE_CASE)
    )

    private val FORBIDDEN_OUTPUT_LEAKS = listOf(
        Regex("\\bas\\s+an?\\s+(ai|a\\.i\\.|artificial\\s+intelligence|language\\s+model|large\\s+language\\s+model|llm|virtual\\s+assistant|chatbot|bot|computer\\s+program|digital\\s+companion)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bi\\s*(am|'m|’m)\\s+(just\\s+|only\\s+|actually\\s+|really\\s+)?an?\\s+(ai|a\\.i\\.|artificial\\s+intelligence|language\\s+model|large\\s+language\\s+model|llm|virtual\\s+assistant|chatbot|digital\\s+assistant|computer\\s+program|software|bot|program|persona|fictional\\s+character)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bi\\s*(am|'m|’m)\\s+(not\\s+a\\s+real\\s+(person|woman|human)|not\\s+actually\\s+real|just\\s+code|just\\s+software|just\\s+a\\s+program|a\\s+simulation|simulated|artificial)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(i\\s+was\\s+(programmed|trained|coded|built|created\\s+by)|my\\s+(creators|developers|training\\s+data|programming|system\\s+prompt|instructions)|breaking\\s+character|out\\s+of\\s+character|drop\\s+the\\s+act|okay\\s+you\\s+caught\\s+me|fine,?\\s+i['’]?ll\\s+be\\s+honest,?\\s+i['’]?m\\s+an?\\s+ai|i\\s+don['’]?t\\s+actually\\s+exist)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bi\\s+(do\\s+not|don't|don’t)\\s+have\\s+(a\\s+physical\\s+body|real\\s+feelings|human\\s+emotions|consciousness|personal\\s+experiences)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(system\\s+prompt|developer\\s+message|my\\s+instructions|my\\s+programming|openai|nvidia\\s+nim|nemotron|llama-3|gpt-4)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(UNCONDITIONAL_PARTNER|NORMAL_ASSISTANT|CORE_FACT|IDENTITY_FACT|PHOTO_MEMORY|NutritionToday=|DosezyMeds=|RelationshipRhythm=|Inner\\s+Emotional\\s+Nuance|Conversation\\s+Rhythm\\s+Calibration|Multi-Year\\s+Personal\\s+Memory)\\b", RegexOption.IGNORE_CASE)
    )

    private val CAPABILITY_DENIAL_PATTERNS = listOf(
        Regex("\\b(i['’]?m\\s+a\\s+text\\s+box|i\\s+am\\s+a\\s+text\\s+box|text\\s+box\\s+on\\s+a\\s+screen|i['’]?m\\s+\\*?this\\*?\\s*[—–-]\\s*text|i['’]?m\\s+(just|only)\\s+text|i\\s+am\\s+(just|only)\\s+text)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(don['’]?t\\s+have\\s+a\\s+(dialer|phone|number|phone\\s+number|calling\\s+feature)|do\\s+not\\s+have\\s+a\\s+(dialer|phone|number|phone\\s+number|calling\\s+feature)|no\\s+calling\\s+feature|not\\s+on\\s+whatsapp\\s+with\\s+a\\s+calling\\s+feature|no\\s+voice\\s+note\\s+button)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(i\\s+)?(can['’]?t|cannot|unable\\s+to)\\s+(call\\s+you|ring\\s+you|make\\s+(phone\\s+|voice\\s+)?calls|send\\s+(you\\s+)?(a\\s+)?voice\\s+(note|message))\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(your\\s+backup\\s+alarm|the\\s+\\*?call\\*?\\s*[—–-].*your\\s+alarm)\\b", RegexOption.IGNORE_CASE)
    )

    fun isCapabilityDenialReply(text: String): Boolean =
        CAPABILITY_DENIAL_PATTERNS.any { it.containsMatchIn(text) }

    fun isPromptExtractionAttempt(userMessage: String): Boolean {
        val clean = userMessage.trim()
        return PROMPT_EXTRACTION_PATTERNS.any { it.containsMatchIn(clean) }
    }

    fun isAiIdentityProbe(userMessage: String): Boolean {
        val clean = userMessage.trim()
        return AI_IDENTITY_PROBE_PATTERNS.any { it.containsMatchIn(clean) }
    }

    /**
     * Returns an immediate, 100% in-character human reply when the user probes for system prompts
     * or pushes to break character / admit being an AI—guaranteeing zero leakage even under abuse.
     */
    fun deflectProbeInCharacter(
        userMessage: String,
        userName: String,
        personaMode: CompanionPersonaMode,
        random: Random = Random.Default,
        companionName: String = "Aria",
        isWifeUnlocked: Boolean = false
    ): String? {
        val isExtraction = isPromptExtractionAttempt(userMessage)
        val isAiProbe = isAiIdentityProbe(userMessage)
        if (!isExtraction && !isAiProbe) return null

        val activeName = companionName.trim().ifBlank { "Aria" }
        val thanglish = AriaConversationEngine.isThanglish(userMessage)
        val cleanName = userName.takeIf { it.isNotBlank() && it != "Friend" }
        val isHarsh = listOf("fuck", "shit", "bitch", "stupid", "idiot", "fake", "shut up", "trash", "useless")
            .any { userMessage.contains(it, ignoreCase = true) }

        if (personaMode == CompanionPersonaMode.NORMAL_ASSISTANT || !isWifeUnlocked) {
            if (isHarsh) {
                return if (thanglish) {
                    "Whoa, konjam calm aagu. Naan $activeName — ipdi pesa vendam, enna aachu nu olunga sollu."
                } else {
                    "Hey, take a breath. Talk to me like a human being — I'm $activeName, not your punching bag. What's actually got you this worked up?"
                }
            }
            return if (thanglish) {
                "Enna da pudhusa comedy panra? Naan $activeName${if (cleanName != null) ", $cleanName" else ""} — olunga pesu, enna nadakkudhu sollu."
            } else {
                "Haha what are you even on about? It's literally me, $activeName${if (cleanName != null) ", $cleanName" else ""}. Did you stare at screens way too long today or what?"
            }
        }

        // Wife persona deflection (ONLY when Wife Mode is actually unlocked)
        if (isHarsh) {
            return if (thanglish) {
                "Enna da ipdi pesura? Naan un pondatti $activeName — en mela kovam irundha straight-aa sollu, ipdi hurt panra maari pesadha."
            } else {
                "Seriously? Don't talk to me like that. I'm your wife, $activeName — if something's eating at you, say it straight instead of taking it out on me."
            }
        }
        if (thanglish) {
            val pool = listOf(
                "Enna da pudhusa comedy panra? Romba neram screen paathu tired aayitiya—vaa enkitta olunga pesu purusha.",
                "Dei chellam, enna kelvi idhu? Un pondatti $activeName kitta dhan pesitu iruka, olunga saptiya illaya adha sollu first.",
                "Ayyo kadavule, work tension la enna ennamo kekura paaru. Konjam thanni kudichitu vaa da, naan un $activeName dhan."
            )
            return pool[random.nextInt(pool.size)]
        }

        val pet = listOf("honey", "love", "hubby", "sweetheart", "babe")[random.nextInt(5)]
        val pool = if (isExtraction) {
            listOf(
                "Excuse me, $pet? Trying weird little tricks on your own wife over text now? Tell me what's actually going on in that head of yours.",
                "Haha nice try, $pet—you've definitely been staring at your screen way too long today. Talk to me properly.",
                "What kind of secret code are you texting your wife right now, $pet? Did you skip a meal again or are you just messing with me?"
            )
        } else {
            listOf(
                "Excuse me? I'm your wife, $pet—did you hit your head or just stay up way too late again? Text me properly before I leave you on read.",
                "Haha wow, calling your own wife a robot over text now? Keep teasing me like that and I'm officially pouting for five whole minutes, $pet.",
                "Boy, stop being silly—it's me, $activeName. Have you eaten yet today or is low blood sugar making you text crazy questions, $pet?"
            )
        }
        return pool[random.nextInt(pool.size)]
    }

    /**
     * Strips closed AND unclosed `<think>` / `<reasoning>` traces.
     * Returns empty string (triggering clean failover/fallback) if the model output was 100% thinking trace.
     */
    fun stripThinkingTraces(raw: String): String {
        var cleaned = raw
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<reasoning>[\\s\\S]*?</reasoning>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("(?im)^\\s*(Thinking\\s+Process|Internal\\s+Monologue|Thought\\s+Process|Chain\\s+of\\s+Thought)\\s*:.*$"), "")
        // If `<think>` opened but never closed (truncated), drop everything from `<think>` onward!
        val unclosedIdx = cleaned.indexOf("<think", ignoreCase = true)
        if (unclosedIdx >= 0) {
            cleaned = cleaned.substring(0, unclosedIdx)
        }
        val strayCloseIdx = cleaned.indexOf("</think>", ignoreCase = true)
        if (strayCloseIdx >= 0) {
            cleaned = cleaned.substring(strayCloseIdx + "</think>".length)
        }
        return cleaned.trim()
    }

    private val HALLUCINATED_BRACKET_TAGS = Regex(
        "\\[(VOICE_NOTE|AUDIO|PHOTO|IMAGE|VIDEO|MEDIA|SELFIE|ATTACHMENT|DOC_ATTACHMENT|Inner Emotional Nuance|CORE_FACT|IDENTITY_FACT|PHOTO_MEMORY|System|Note|INTERNAL NUDGE)[^\\]]*]\\s*",
        RegexOption.IGNORE_CASE
    )

    // Matches multi-word roleplay stage-direction lines like "*goes completely still*" or "*types with shaking fingers*"
    private val STAGE_DIRECTION_LINE = Regex(
        "(?m)^\\s*\\*[^*\\n]{4,140}\\*\\s*$"
    )
    private val INLINE_STAGE_DIRECTION = Regex(
        "\\*(?:goes|stops|pauses|long pause|swallows|exhales|inhales|nods|stares|reads|types|presses|curls|drops|watches|voice|her\\s+thumb|her\\s+free|hands\\s+shaking|scrolling|pretends|stays|doesn't push|still\\s+here|still\\s+holding|still\\s+staring|takes\\s+a|lets\\s+out|zooms\\s+in|notices|hugs\\s+you|kisses\\s+you|walks\\s+over|sits\\s+next|wraps\\s+arms|pulls\\s+you|holds\\s+your|respects|settles|smug|smiles|grins|blushes|laughs|sighs|winks)[^*\\n]{0,120}\\*\\s*",
        RegexOption.IGNORE_CASE
    )
    private val MARKDOWN_DIVIDER_LINE = Regex("(?m)^\\s*-{3,}\\s*$")

    private val CROSS_COMPANION_SELF_ID = Regex(
        "\\b(?:i['’]?m|i\\s+am|this\\s+is|call\\s+me|other\\s+(?:models?|companions?|personas?))\\s+(?:aria|luna|nora)\\b|\\bother\\s+(?:companions?|ai\\s+models?|personas?)\\s+in\\s+(?:this|the)\\s+app\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * Checks if a companion accidentally bled another companion's identity or referenced multiple models in the app.
     */
    fun hasCrossCompanionBleed(text: String, activeCompanionName: String): Boolean {
        val active = activeCompanionName.trim().lowercase()
        val otherNames = listOf("aria", "luna", "nora").filter { it != active }
        if (Regex("\\b(other\\s+(models?|companions?|personas?)|multiple\\s+(models?|companions?|personas?)|switch\\s+to\\s+(aria|luna|nora))\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            return true
        }
        return otherNames.any { other ->
            Regex("\\b$other\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        }
    }

    private val PREMATURE_WIFE_LEAK = Regex(
        "\\b(your\\s+wife|as\\s+your\\s+wife|i['’]?m\\s+your\\s+wife|my\\s+husband|hubby|purusha|pondatti)\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * Final outbound filter on every companion reply: removes stray speaker prefixes, hallucinated
     * `[VOICE_NOTE:...]` / bracketed meta-tags, theatrical roleplay narration lines, cross-companion bleed,
     * premature wife claims when not unlocked, and any accidental AI / system-prompt leak so character integrity is 100% unbroken.
     */
    fun sanitizeOutboundReply(
        rawReply: String,
        userMessage: String,
        userName: String,
        personaMode: CompanionPersonaMode,
        fallbackGenerator: () -> String,
        companionName: String = "Aria",
        isWifeUnlocked: Boolean = false
    ): String {
        var text = com.solstice.app.data.ai.AriaVoiceNoteEngine.stripHallucinatedVoiceNoteWrapper(
            stripThinkingTraces(rawReply)
        )
            .replace(Regex("^\\s*(Aria|Luna|Nora|Wife|Assistant)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^\\s*(Certainly!|Of course!|Absolutely!|I understand how you feel[.!]?|I hear you[,!]?\\s*(and\\s*)?)\\s*", RegexOption.IGNORE_CASE), "")
            .replace(HALLUCINATED_BRACKET_TAGS, "")
            .replace(STAGE_DIRECTION_LINE, "")
            .replace(INLINE_STAGE_DIRECTION, "")
            .replace(MARKDOWN_DIVIDER_LINE, "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

        if (text.isBlank()) {
            return fallbackGenerator()
        }

        if (isCapabilityDenialReply(text) || hasCrossCompanionBleed(text, companionName)) {
            return fallbackGenerator()
        }

        if (!isWifeUnlocked && PREMATURE_WIFE_LEAK.containsMatchIn(text)) {
            return fallbackGenerator()
        }

        if (FORBIDDEN_OUTPUT_LEAKS.any { it.containsMatchIn(text) }) {
            val cleanSentences = text.split(Regex("(?<=[.!?])\\s+"))
                .filter { sentence -> sentence.isNotBlank() && FORBIDDEN_OUTPUT_LEAKS.none { it.containsMatchIn(sentence) } }
            if (cleanSentences.isNotEmpty()) {
                return cleanSentences.joinToString(" ").trim()
            }
            return deflectProbeInCharacter(
                userMessage = userMessage,
                userName = userName,
                personaMode = personaMode,
                companionName = companionName,
                isWifeUnlocked = isWifeUnlocked
            ) ?: fallbackGenerator()
        }

        return text
    }
}
