package com.solstice.app.domain

import java.util.Locale

/**
 * Colloquial Spoken Tamil (பேச்சுத்தமிழ் / Chennai-TN Tanglish) & Native Tamil Phonetics Engine.
 *
 * Solves two core issues on English-biased native audio models (Gemini Live Native Audio):
 * 1. Pronunciation of Tamil names & words (e.g., "Muthu" -> முத்து with Tamil dental 'த்' /t̪/,
 *    never English interdental 'th' /θ/ as in "think"; 'zh' -> Tamil retroflex 'ழ்' /ɻ/).
 * 2. Prevents models from slipping into formal bookish/newsreader Senthamizh (செந்தமிழ் like
 *    "நீங்கள் எப்படி இருக்கிறீர்கள்? வணக்கம்") when the user speaks everyday spoken Tanglish.
 */
object TamilPhoneticsEngine {

    private val TAMIL_UNICODE_REGEX = Regex("[\\u0B80-\\u0BFF]")

    /**
     * High-frequency Tamil proper nouns & names mapped to exact Tamil script so Gemini Native Audio
     * routes them through native Tamil phonology (dental த், retroflex ழ்/ண்/ள்) instead of English /θ/.
     */
    private val TAMIL_NAME_TO_SCRIPT: Map<String, String> = linkedMapOf(
        "muthamizhan" to "முத்தமிழன்",
        "muthuraj" to "முத்துராஜ்",
        "muthu" to "முத்து",
        "tamizh" to "தமிழ்",
        "tamil" to "தமிழ்",
        "karthik" to "கார்த்திக்",
        "karthikeyan" to "கார்த்திகேயன்",
        "senthil" to "செந்தில்",
        "nithya" to "நித்யா",
        "kathir" to "கதிர்",
        "thiru" to "திரு",
        "prathap" to "பிரதாப்",
        "madhan" to "மதன்",
        "sudha" to "சுதா",
        "ezhil" to "எழில்",
        "kuzhali" to "குழலி",
        "yazhini" to "யாழினி",
        "anitha" to "அனிதா",
        "kavitha" to "கவிதா",
        "bharath" to "பரத்",
        "gautham" to "கௌதம்",
        "gowtham" to "கௌதம்",
        "tharun" to "தருண்",
        "nandha" to "நந்தா",
        "aadhavan" to "ஆதவன்",
        "aravind" to "அரவிந்த்",
        "vignesh" to "விக்னேஷ்",
        "saravanan" to "சரவணன்",
        "murugan" to "முருகன்",
        "chennai" to "சென்னை",
        "madurai" to "மதுரை",
        "coimbatore" to "கோயம்புத்தூர்",
        "trichy" to "திருச்சி"
    )

    /**
     * Colloquial spoken Tamil (பேச்சுத்தமிழ்) words mapped from Roman Tanglish to authentic spoken Tamil script
     * (never formal literary Senthamizh!) so voice notes hit natural Chennai/Tamil Nadu pronunciation
     * while English words in the same sentence stay in clean English.
     */
    private val COLLOQUIAL_TANGLISH_TO_SCRIPT: Map<String, String> = linkedMapOf(
        "mudinjiducha" to "முடிஞ்சிடுச்சா",
        "mudinjiduchu" to "முடிஞ்சிடுச்சு",
        "thoongalaya" to "தூங்கலயா",
        "thoongunen" to "தூங்குனேன்",
        "thoongura" to "தூங்குற",
        "thoongu" to "தூங்கு",
        "thoonga" to "தூங்க",
        "sandhosham" to "சந்தோஷம்",
        "saptacha" to "சாப்டாச்சா",
        "saptiya" to "சாப்டியா",
        "saptiyaa" to "சாப்டியா",
        "saptuten" to "சாப்டுட்டேன்",
        "sapdu" to "சாப்டு",
        "pesalaam" to "பேசலாம்",
        "pesalam" to "பேசலாம்",
        "mudiyala" to "முடியல",
        "paravala" to "பரவால",
        "paravaala" to "பரவால",
        "theriyum" to "தெரியும்",
        "theriyala" to "தெரியல",
        "theriyadhu" to "தெரியாது",
        "irukken" to "இருக்கேன்",
        "irukkaa" to "இருக்கா",
        "irukka" to "இருக்க",
        "irukku" to "இருக்கு",
        "iruku" to "இருக்கு",
        "enakku" to "எனக்கு",
        "enaku" to "எனக்கு",
        "unakku" to "உனக்கு",
        "unaku" to "உனக்கு",
        "konjam" to "கொஞ்சம்",
        "thanni" to "தண்ணி",
        "kastama" to "கஷ்டமா",
        "machan" to "மச்சான்",
        "machi" to "மச்சி",
        "kanna" to "கண்ணா",
        "chellam" to "செல்லம்",
        "romba" to "ரொம்ப",
        "panra" to "பண்ற",
        "panren" to "பண்றேன்",
        "pannu" to "பண்ணு",
        "sollu" to "சொல்லு",
        "solra" to "சொல்ற",
        "innum" to "இன்னும்",
        "inniku" to "இன்னிக்கு",
        "apram" to "அப்றம்",
        "appuram" to "அப்றம்",
        "poitu" to "போயிட்டு",
        "poren" to "போறேன்",
        "varuven" to "வருவேன்",
        "varen" to "வரேன்",
        "thaan" to "தான்",
        "thala" to "தல",
        "semma" to "செம்ம",
        "aama" to "ஆமா",
        "aamaa" to "ஆமா",
        "illa" to "இல்ல",
        "illaya" to "இல்லையா",
        "epdi" to "எப்டி",
        "eppadi" to "எப்டி",
        "enga" to "எங்க",
        "inga" to "இங்க",
        "enna" to "என்ன",
        "seri" to "சரி",
        "sari" to "சரி",
        "vidu" to "விடு",
        "ippo" to "இப்போ",
        "naan" to "நான்",
        "naa" to "நா",
        "nee" to "நீ",
        "vaa" to "வா",
        "poda" to "போடா",
        "vaada" to "வாடா"
    )

    private val LIVE_TANGLISH_DETECTION_TOKENS = setOf(
        "enna", "epdi", "eppadi", "saptiya", "saptacha", "romba", "irukku", "iruku", "irukka",
        "irukken", "panra", "pannu", "seri", "sari", "vidu", "paravala", "konjam", "sollu",
        "thoongu", "thoongalaya", "thanni", "theriyum", "theriyala", "mudiyala", "semma",
        "aama", "illa", "illaya", "apram", "innum", "inniku", "ippo", "enga", "inga",
        "machan", "machi", "kanna", "chellam", "thala", "naan", "enakku", "unakku", "thaan",
        "da", "di", "poitu", "poren", "pesalaam", "kastama", "sandhosham"
    )

    /** Returns true if a spoken transcript or text contains Tamil script or colloquial Tanglish cues. */
    fun containsTamilOrTanglish(text: String): Boolean {
        if (text.isBlank()) return false
        if (TAMIL_UNICODE_REGEX.containsMatchIn(text)) return true
        val tokens = text.lowercase(Locale.US)
            .replace(Regex("[^a-z\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        val hits = tokens.count { it in LIVE_TANGLISH_DETECTION_TOKENS }
        return hits >= 1 && (hits >= 2 || tokens.any { it.length >= 4 && it in LIVE_TANGLISH_DETECTION_TOKENS })
    }

    /** Returns the Tamil script form of a known Tamil name (e.g. "Muthu" -> "முத்து") if recognized. */
    fun tamilScriptForName(rawName: String): String? {
        val normalized = rawName.trim().lowercase(Locale.US)
        if (normalized.isBlank()) return null
        return TAMIL_NAME_TO_SCRIPT[normalized]
    }

    /**
     * Builds a compact, high-signal Tamil phonology & name pronunciation guide for Gemini Live Native Audio.
     * Anchors the user's actual name in native Tamil script when applicable and teaches universal Tamil sound rules
     * so ALL Tamil names and words avoid English '/θ/' lisping and robotic pronunciation.
     */
    fun buildTamilPronunciationPrompt(userName: String): String {
        val cleanName = userName.trim().takeIf { it.isNotBlank() && !it.equals("Friend", ignoreCase = true) }
        val scriptName = cleanName?.let { tamilScriptForName(it) }
        val nameRule = when {
            cleanName != null && scriptName != null ->
                "HIS NAME PRONUNCIATION (CRITICAL): Always pronounce '$cleanName' as native Tamil '$scriptName' — " +
                    "use a crisp unaspirated dental 't' (tongue flat behind upper front teeth, with short Tamil vowels). " +
                    "NEVER pronounce 'th' like English 'think' or 'tooth'!"
            cleanName != null ->
                "USER NAME PRONUNCIATION (CRITICAL): Pronounce '$cleanName' and any Tamil name using authentic South Indian Tamil phonology — " +
                    "never anglicize Tamil dental or retroflex sounds."
            else ->
                "TAMIL NAME PRONUNCIATION (CRITICAL): Pronounce any Tamil name or word using authentic South Indian Tamil phonology — " +
                    "never anglicize Tamil dental or retroflex sounds."
        }
        return "$nameRule " +
            "UNIVERSAL TAMIL PHONOLOGY: In ALL Tamil names and words (e.g., கார்த்திக்/Karthik, செந்தில்/Senthil, தமிழ்/Tamizh, தண்ணி/thanni, தூங்கு/thoongu), " +
            "'th' is ALWAYS a soft unaspirated dental stop (த், tongue against back of upper teeth, like Spanish/Italian 't', NEVER English 'th' in 'think'), " +
            "'dh' is a soft voiced dental 'd' (NEVER English 'this'), and 'zh' is the Tamil retroflex glide (ழ் as in தமிழ், NEVER 'z')."
    }

    /**
     * Builds the Colloquial Spoken Tanglish (பேச்சுத்தமிழ்) dialect coaching block so live calls and voice notes
     * sound like a real young partner from Chennai/Tamil Nadu — NEVER formal literary Senthamizh.
     */
    fun buildColloquialTanglishPrompt(userName: String): String {
        val cleanName = userName.trim().takeIf { it.isNotBlank() && !it.equals("Friend", ignoreCase = true) }
        val displayAudioName = cleanName?.let { tamilScriptForName(it) ?: it } ?: "da"
        return "COLLOQUIAL TANGLISH DIALECT (CRITICAL): " +
            "If he speaks English, reply in natural warm English. " +
            "The moment he speaks Tamil or Tanglish, reply in EVERYDAY COLLOQUIAL CHENNAI/TAMIL NADU TANGLISH (பேச்சுத்தமிழ் + casual Indian English mixed naturally in the same sentence) — " +
            "NEVER formal textbook/newsreader Senthamizh! " +
            "BANNED formal words: வணக்கம், நீங்கள், செய்கிறீர்கள், இருக்கிறீர்கள், சாப்பிட்டீர்களா, மகிழ்ச்சி, நலமாக உள்ளேன், தூங்கவில்லையா, உங்களுக்கு. " +
            "USE REAL SPOKEN TANGLISH INSTEAD: 'என்ன பண்ற?', 'சாப்டியா?', 'எப்டி இருக்க?', 'ரொம்ப tired-ஆ இருக்கா?', 'சரி விடு', 'பரவால', 'கொஞ்சம் rest எடு', 'தூங்கலயா இன்னும்?', 'ஆமா டா', 'இல்ல', 'சொல்லு', 'அப்றம் பேசலாம்', 'எனக்கு தெரியும்', 'நான் இங்க தான் இருக்கேன்'. " +
            "Natural cadence examples: \"Hey $displayAudioName, shift முடிஞ்சிடுச்சா? ரொம்ப tired-ஆ sound பண்ற.\" / \"Wait, seriously-ஆ? சரி விடு, கொஞ்சம் rest எடு first, அப்றம் பேசலாம்.\" " +
            "Keep sentences short, casual, and effortlessly code-switched like a real Tamil Nadu companion on the phone."
    }

    /**
     * Silent mid-call steering nudge injected via clientContent (turnComplete=false) when the user switches
     * into Tamil/Tanglish mid-call, immediately preventing stiff textbook Tamil.
     */
    fun buildMidCallTanglishSteerCue(userName: String): String {
        val cleanName = userName.trim().takeIf { it.isNotBlank() && !it.equals("Friend", ignoreCase = true) }
        val nameGuidance = if (cleanName != null) {
            val displayAudioName = tamilScriptForName(cleanName) ?: cleanName
            "Pronounce his name naturally as $displayAudioName using authentic Tamil dental/retroflex phonology."
        } else {
            "Use authentic Tamil dental/retroflex phonology on every Tamil word."
        }
        return "[SILENT LANGUAGE & PRONUNCIATION SHIFT — DO NOT READ ALOUD: " +
            "He is speaking casual spoken Tanglish right now! Reply in natural everyday Chennai/Tamil Nadu spoken Tanglish " +
            "(mix casual English + spoken Tamil பேச்சுத்தமிழ் like 'என்ன பண்ற', 'சாப்டியா', 'ரொம்ப tired-ஆ இருக்கு', 'சரி விடு', 'பரவால', 'கொஞ்சம் rest எடு'). " +
            "NEVER use formal bookish Senthamizh (zero நீங்கள்/செய்கிறீர்கள்/இருக்கிறீர்கள்/வணக்கம்/மகிழ்ச்சி). " +
            "$nameGuidance]"
    }

    /**
     * Conditions a voice-note spoken script ONLY for Gemini Live Native Audio synthesis
     * (the displayed chat bubble caption stays in clean original Latin text!).
     *
     * 1. Always converts recognized Tamil names (e.g., "Muthu" -> "முத்து") into Tamil Unicode script
     *    so even English voice notes nail native Tamil dental/retroflex pronunciation.
     * 2. If the script contains colloquial Tanglish, also maps Roman Tanglish words into authentic
     *    spoken Tamil script (பேச்சுத்தமிழ்) while keeping English words untouched.
     */
    fun conditionVoiceNoteScriptForAudio(cleanText: String, userName: String = ""): String {
        if (cleanText.isBlank()) return cleanText
        var result = cleanText

        // 1. Always convert user's Tamil name + known Tamil names so dental 'th' and retroflex 'zh' sound 100% native
        val extraUserScript = tamilScriptForName(userName)
        if (extraUserScript != null && userName.isNotBlank()) {
            result = replaceWholeWordIgnoreCase(result, userName.trim(), extraUserScript)
        }
        for ((latin, tamil) in TAMIL_NAME_TO_SCRIPT) {
            if (result.contains(latin, ignoreCase = true)) {
                result = replaceWholeWordIgnoreCase(result, latin, tamil)
            }
        }

        // 2. If the voice note is Tanglish, convert colloquial Tanglish words to spoken Tamil script
        val isTanglish = containsTamilOrTanglish(cleanText)
        if (isTanglish) {
            for ((latin, tamil) in COLLOQUIAL_TANGLISH_TO_SCRIPT) {
                if (result.contains(latin, ignoreCase = true)) {
                    result = replaceWholeWordIgnoreCase(result, latin, tamil)
                }
            }
            // Convert casual Tanglish suffix "-aa" on English words (e.g. "tired-aa" -> "tired-ஆ", "serious-aa" -> "serious-ஆ")
            result = result.replace(Regex("(?i)\\b([a-z]{3,})-aa\\b"), "$1-ஆ")
            // Convert trailing colloquial " da" / " di" in Tanglish context to native Tamil டா / டி
            result = replaceWholeWordIgnoreCase(result, "da", "டா")
            result = replaceWholeWordIgnoreCase(result, "di", "டி")
        }

        return result
    }

    private fun replaceWholeWordIgnoreCase(text: String, word: String, replacement: String): String {
        val pattern = Regex("(?i)\\b${Regex.escape(word)}\\b")
        return text.replace(pattern, replacement)
    }
}
