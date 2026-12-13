package com.solstice.app.domain

import com.solstice.app.data.prefs.UserProfileSettings

data class NimModelPreset(
    val modelId: String,
    val shortName: String,
    val subtitle: String
)

enum class MessageComplexityTier(val label: String) {
    LOCKED_PRIMARY("Locked Primary Model"),
    QUICK_PING("Quick Ping · Fast Model"),
    NATURAL_BANTER("Casual Banter · Primary Model"),
    DEEP_SOUL_MEMORY("Deep / Memory / Thanglish · Nemotron 3 Ultra 550B")
}

data class NimRoutePlan(
    val orderedModels: List<String>,
    val tier: MessageComplexityTier
)

/**
 * NVIDIA NIM Model Catalog & Optional Message-Based Smart Router.
 *
 * - Always defaults to Nemotron 3 Ultra (`nvidia/nemotron-3-ultra-550b-a55b`).
 * - When `smartModelRoutingEnabled` is FALSE (default), strictly uses the user's selected
 *   `companionModel` (Nemotron 3 Ultra 550B) as primary, only failing over on HTTP/network errors.
 * - When `smartModelRoutingEnabled` is TRUE, dynamically switches models per message based on
 *   message length, emotional/relationship depth, Thanglish cues, and memory recall.
 */
object SmartNimModelRouter {

    const val DEFAULT_PRIMARY_MODEL = "nvidia/nemotron-3-ultra-550b-a55b"
    const val DEFAULT_VISION_MODEL = "nvidia/nemotron-3.5-super-vl-120b-a12b"
    const val DEFAULT_FAST_SWITCH_MODEL = "nvidia/nemotron-3.5-super-vl-120b-a12b"

    val CHAT_PRESETS: List<NimModelPreset> = listOf(
        NimModelPreset(
            modelId = "nvidia/nemotron-3-ultra-550b-a55b",
            shortName = "Nemotron 3 Ultra 550B ★",
            subtitle = "Default · Most human nuance, Thanglish & 1M memory"
        ),
        NimModelPreset(
            modelId = "nvidia/nemotron-3.5-super-vl-120b-a12b",
            shortName = "Nemotron 3.5 Super VL 120B",
            subtitle = "Fast reasoning + native multimodal vision"
        ),
        NimModelPreset(
            modelId = "mistralai/mistral-large-4-1t-a52b",
            shortName = "Mistral Large 4 (1T)",
            subtitle = "Sharp, natural human wit & effortless prose"
        ),
        NimModelPreset(
            modelId = "moonshotai/kimi-k3.1-pro",
            shortName = "Kimi K3.1 Pro",
            subtitle = "Expressive long-context companion voice"
        ),
        NimModelPreset(
            modelId = "minimaxai/minimax-m3.1-flash",
            shortName = "MiniMax M3.1 Flash",
            subtitle = "Snappy, ultra-fast casual WhatsApp banter"
        ),
        NimModelPreset(
            modelId = "nvidia/nemotron-3.5-lightning-30b-a3b",
            shortName = "Nemotron 3.5 Lightning 30B",
            subtitle = "Sub-second quick replies"
        ),
        NimModelPreset(
            modelId = "stepfun-ai/step-5-preview",
            shortName = "Step 5 Preview",
            subtitle = "Deep reasoning & natural dialogue"
        ),
        NimModelPreset(
            modelId = "z-ai/glm-5.3-flash",
            shortName = "GLM 5.3 Flash",
            subtitle = "Fast bilingual texting"
        )
    )

    val VISION_PRESETS: List<NimModelPreset> = listOf(
        NimModelPreset(
            modelId = "nvidia/nemotron-3.5-super-vl-120b-a12b",
            shortName = "Nemotron 3.5 Super VL 120B ★",
            subtitle = "Live NVIDIA NIM flagship vision-language model"
        ),
        NimModelPreset(
            modelId = "meta/llama-3.2-90b-vision-instruct",
            shortName = "Llama 3.2 90B Vision",
            subtitle = "Detailed visual & food/scale description"
        ),
        NimModelPreset(
            modelId = "nvidia/nemotron-nano-12b-v2-vl",
            shortName = "Nemotron Nano 12B VL",
            subtitle = "Lightweight fast photo analysis"
        )
    )

    private val DEEP_OR_EMOTIONAL_CUES = listOf(
        "love", "miss", "wife", "feel", "sad", "tired", "exhausted", "stressed", "overwhelmed",
        "anxious", "hurt", "heavy", "bad day", "cry", "lonely", "alone", "sorry", "forgive",
        "mad", "angry", "scared", "worried", "future", "life", "remember", "dream", "fracture",
        "pain", "rehab", "sleep", "all-nighter", "weight", "goal", "work", "shift", "family"
    )

    fun friendlyNameFor(modelId: String): String =
        CHAT_PRESETS.firstOrNull { it.modelId == modelId }?.shortName
            ?: modelId.substringAfterLast('/')

    fun selectModelsForMessage(
        userMessage: String,
        settings: UserProfileSettings,
        hasRecalledMemories: Boolean = false,
        isLowMoodStreak: Boolean = false
    ): NimRoutePlan {
        val isOpenAi = settings.nimBaseUrl.contains("openai.com", ignoreCase = true)
        if (isOpenAi) {
            val primary = settings.companionModel.trim().takeIf { !it.startsWith("nvidia/") && it.isNotBlank() }
                ?: "gpt-4o-mini"
            return NimRoutePlan(
                orderedModels = listOf(primary, "gpt-4o", "gpt-4o-mini").distinct(),
                tier = MessageComplexityTier.LOCKED_PRIMARY
            )
        }

        val chosenPrimary = settings.companionModel.trim().ifBlank { DEFAULT_PRIMARY_MODEL }
        val standardFailover = listOf(
            DEFAULT_PRIMARY_MODEL,
            "nvidia/nemotron-3.5-super-vl-120b-a12b",
            "mistralai/mistral-large-4-1t-a52b",
            "minimaxai/minimax-m3.1-flash",
            "nvidia/nemotron-3.5-lightning-30b-a3b"
        )

        // Default mode: ALWAYS use chosenPrimary (Nemotron 3 Ultra 550B by default) on every turn
        if (!settings.smartModelRoutingEnabled) {
            return NimRoutePlan(
                orderedModels = (listOf(chosenPrimary) + standardFailover).distinct(),
                tier = MessageComplexityTier.LOCKED_PRIMARY
            )
        }

        // Optional Smart Switch by Message mode
        val clean = userMessage.trim()
        val lower = clean.lowercase()
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        val thanglish = AriaConversationEngine.isThanglish(clean)
        val hasDeepCue = DEEP_OR_EMOTIONAL_CUES.any { lower.contains(it) } || isLowMoodStreak

        return when {
            // 1. Deep emotional, Thanglish, personal memory, health, or multi-sentence turns -> Nemotron 3 Ultra 550B
            thanglish || hasDeepCue || words.size >= 14 || clean.length >= 85 -> {
                NimRoutePlan(
                    orderedModels = (listOf(DEFAULT_PRIMARY_MODEL, chosenPrimary) + standardFailover).distinct(),
                    tier = MessageComplexityTier.DEEP_SOUL_MEMORY
                )
            }

            // 2. Ultra-short 1–5 word casual pings ("yo wyd", "hey", "good morning", "ok") -> snappy model first
            words.size <= 5 && !hasRecalledMemories && !clean.contains("?") -> {
                val fastFirst = if (chosenPrimary != DEFAULT_PRIMARY_MODEL) chosenPrimary else DEFAULT_FAST_SWITCH_MODEL
                NimRoutePlan(
                    orderedModels = (listOf(fastFirst, "minimaxai/minimax-m3.1-flash", DEFAULT_PRIMARY_MODEL) + standardFailover).distinct(),
                    tier = MessageComplexityTier.QUICK_PING
                )
            }

            // 3. Normal everyday banter -> user's selected primary (Nemotron 3 Ultra 550B) or Mistral Large 4
            else -> {
                NimRoutePlan(
                    orderedModels = (listOf(chosenPrimary, DEFAULT_PRIMARY_MODEL) + standardFailover).distinct(),
                    tier = MessageComplexityTier.NATURAL_BANTER
                )
            }
        }
    }
}
