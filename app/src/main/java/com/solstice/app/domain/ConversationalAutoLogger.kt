package com.solstice.app.domain

import com.solstice.app.data.db.BodyMeasurementEntity
import com.solstice.app.data.db.MealLogEntity
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.MoodDiaryEntryEntity
import com.solstice.app.data.db.SleepLogEntity
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

data class AutoLogExtractionResult(
    val bodyMeasurement: BodyMeasurementEntity? = null,
    val mealLog: MealLogEntity? = null,
    val sleepLog: SleepLogEntity? = null,
    val moodDiaryEntry: MoodDiaryEntryEntity? = null,
    val coreFacts: List<MemoryNodeEntity> = emptyList(),
    val summaryNotes: List<String> = emptyList()
) {
    val hasAnything: Boolean
        get() = bodyMeasurement != null || mealLog != null || sleepLog != null ||
            moodDiaryEntry != null || coreFacts.isNotEmpty()
}

/**
 * Conversational Auto-Logger ("Talk-to-Log"):
 * Quietly extracts real health metrics (weight, meals, water, sleep), rich Moodiary reflections,
 * and permanent personal life facts straight from natural conversation with Aria—100% on-device.
 */
object ConversationalAutoLogger {

    private val WEIGHT_KG_REGEX = Regex(
        """(?i)(?:weigh(?:ed|ing|s)?|weight\s*(?:is|was|at|:)?|scale\s*(?:said|shows|is|at)?|i['’]?m\s*(?:at|down to|up to))\s*(\d{2,3}(?:\.\d{1,2})?)\s*(kg|kilos?|kilograms?)?\b"""
    )
    private val WEIGHT_LBS_REGEX = Regex(
        """(?i)(?:weigh(?:ed|ing|s)?|weight\s*(?:is|was|at|:)?|scale\s*(?:said|shows|is|at)?|i['’]?m\s*(?:at|down to|up to))\s*(\d{2,3}(?:\.\d{1,2})?)\s*(lbs?|pounds?)\b"""
    )
    private val SLEEP_HOURS_REGEX = Regex(
        """(?i)(?:slept|sleep(?:ing)?|got|thoongunen|thoongiten)\s*(?:about|around|only|for)?\s*(\d{1,2}(?:\.\d)?)\s*(?:hrs?|hours?|mani)?(?:\s*of\s*sleep)?"""
    )
    private val THANGLISH_SLEEP_HOURS_REGEX = Regex(
        """(?i)(\d{1,2}(?:\.\d)?)\s*(?:hrs?|hours?|mani(?:\s*neram)?)\s*(?:dhan\s+|than\s+)?(?:thoongunen|thoongiten|thoonginen)"""
    )
    private val WATER_ML_REGEX = Regex("""(?i)(?:drank|had|drinking|kudichen)\s*(\d{3,4})\s*ml\s*(?:of\s*)?(?:water|thanni)""")
    private val WATER_GLASSES_REGEX = Regex("""(?i)(?:drank|had|kudichen)\s*(\d{1,2})\s*(?:glasses?|cups?|bottles?|tumbler)\s*(?:of\s*)?(?:water|thanni)""")
    private val THANGLISH_WATER_REGEX = Regex("""(?i)(?:(\d{1,2})\s*(?:glass(?:es)?|cups?|bottles?|tumbler)\s*)?thanni\s+(?:kudichen|kudichuten|kudichachu)""")
    private val CALORIES_REGEX = Regex("""(?i)(\d{2,4})\s*(?:kcal|cals?|calories)""")
    private val MEAL_REGEX = Regex(
        """(?i)(?:i\s+(?:just\s+)?(?:ate|had|finished|grabbed)|for\s+(?:breakfast|lunch|dinner|snack)\s+(?:i\s+had)?|naan\s+ippo|ippo\s+than)\s+([a-zA-Z0-9 ,&+'-]{3,48})"""
    )
    private val THANGLISH_MEAL_REGEX = Regex(
        """(?i)([a-zA-Z0-9 ,&+'-]{3,40})\s+(?:saptuten|sapten|saptachu|saptutu)"""
    )

    private val POSITIVE_MOOD_WORDS = listOf(
        "happy", "excited", "grateful", "proud", "relieved", "amazing", "great day",
        "peaceful", "calm", "energized", "loved", "blessed", "awesome", "good mood",
        "sandhosham", "santhosham", "semma", "super", "jolly"
    )
    private val LOW_MOOD_WORDS = listOf(
        "sad", "stressed", "anxious", "overwhelmed", "exhausted", "tired", "lonely",
        "depressed", "burnt out", "burnout", "crying", "heartbroken", "frustrated",
        "angry", "upset", "rough day", "terrible day", "bad day", "worried", "hurting", "drained",
        "kaduppa", "kashtama", "sogama", "tension", "bore", "valikuthu"
    )
    private val CORE_FACT_PATTERNS = listOf(
        Regex("""(?i)\bmy birthday is\s+([^.!?\n]{3,50})"""),
        Regex("""(?i)\bmy (?:goal|target|dream) is\s+(?:to\s+)?([^.!?\n]{4,80})"""),
        Regex("""(?i)\bi want to\s+((?:lose|gain|build|learn|finish|become|move|start|heal)[^.!?\n]{3,70})"""),
        Regex("""(?i)\bmy favorite\s+([a-z ]{2,20}\s+is\s+[^.!?\n]{2,50})"""),
        Regex("""(?i)\bi (?:work as|am studying|study|live in)\s+([^.!?\n]{3,60})"""),
        Regex("""(?i)\bi (?:really love|adore|can't stand|hate|am allergic to)\s+([^.!?\n]{3,60})"""),
        Regex("""(?i)\bcall me\s+([a-zA-Z ]{2,24})""")
    )

    fun extractFromUserMessage(
        message: String,
        heightCm: Float,
        nowMs: Long = System.currentTimeMillis(),
        todayKey: String = LocalDate.now().toString(),
        nowTime: LocalTime = LocalTime.now()
    ): AutoLogExtractionResult {
        val text = message.trim()
        if (text.length < 4) return AutoLogExtractionResult()
        val lower = text.lowercase()
        val notes = mutableListOf<String>()

        // 1. Body Weight extraction
        val bodyMeasurement = extractWeight(text, heightCm, todayKey, nowMs)?.also {
            notes += "Logged ${"%.1f".format(it.weightKg)} kg to Body Scale"
        }

        // 2. Meal / Water extraction
        val mealLog = extractMealOrWater(text, lower, todayKey, nowMs, nowTime)?.also {
            if (it.calories > 0) notes += "Logged ${it.foodName} (~${it.calories} kcal)"
            else if (it.waterMl > 0) notes += "Logged ${it.waterMl}ml water"
        }

        // 3. Sleep extraction
        val sleepLog = extractSleep(text, lower, todayKey, nowMs)?.also {
            notes += if (it.isAllNighter) "Logged all-nighter to Sleep" else "Logged ${"%.1f".format(it.hoursSlept)}h sleep"
        }

        // 4. Auto-Diary Moodiary entry when user shares emotions or meaningful reflections
        val moodEntry = extractMoodDiary(text, lower, todayKey, nowMs)?.also {
            notes += "Saved reflection to Moodiary (${it.moodLabel})"
        }

        // 5. Permanent Core Life Facts (for multi-year memory)
        val coreFacts = extractCoreFacts(text, nowMs)
        if (coreFacts.isNotEmpty()) {
            notes += "Saved ${coreFacts.size} lasting memory fact(s)"
        }

        return AutoLogExtractionResult(
            bodyMeasurement = bodyMeasurement,
            mealLog = mealLog,
            sleepLog = sleepLog,
            moodDiaryEntry = moodEntry,
            coreFacts = coreFacts,
            summaryNotes = notes
        )
    }

    private fun extractWeight(text: String, heightCm: Float, todayKey: String, nowMs: Long): BodyMeasurementEntity? {
        val lbsMatch = WEIGHT_LBS_REGEX.find(text)
        val kgValue = if (lbsMatch != null) {
            val lbs = lbsMatch.groupValues[1].toFloatOrNull() ?: return null
            if (lbs !in 70f..480f) return null
            ((lbs * 0.453592f) * 10f).roundToInt() / 10f
        } else {
            val kgMatch = WEIGHT_KG_REGEX.find(text) ?: return null
            val raw = kgMatch.groupValues[1].toFloatOrNull() ?: return null
            val unit = kgMatch.groupValues[2]
            if (unit.isBlank() && !text.lowercase().contains("weigh") && !text.lowercase().contains("scale")) return null
            if (raw !in 30f..240f) return null
            raw
        }
        val bmi = WellnessSummariesEngine.computeBmi(kgValue, heightCm)
        return BodyMeasurementEntity(
            dateKey = todayKey,
            timestampMs = nowMs,
            weightKg = kgValue,
            heightCm = heightCm,
            bmi = bmi,
            source = "aria_chat",
            notes = "Auto-logged from chat"
        )
    }

    private fun extractMealOrWater(
        text: String,
        lower: String,
        todayKey: String,
        nowMs: Long,
        nowTime: LocalTime
    ): MealLogEntity? {
        val waterMlMatch = WATER_ML_REGEX.find(text)
        val waterGlassMatch = WATER_GLASSES_REGEX.find(text)
        val thanglishWaterMatch = THANGLISH_WATER_REGEX.find(text)
        val extractedWater = when {
            waterMlMatch != null -> waterMlMatch.groupValues[1].toIntOrNull()?.coerceIn(50, 3000) ?: 0
            waterGlassMatch != null -> (waterGlassMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 12) ?: 1) * 250
            thanglishWaterMatch != null -> (thanglishWaterMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 12) ?: 1) * 250
            else -> 0
        }

        val mealMatch = MEAL_REGEX.find(text) ?: THANGLISH_MEAL_REGEX.find(text)
        if (mealMatch != null) {
            val rawFood = mealMatch.groupValues[1]
                .substringBefore(" and i ")
                .substringBefore(" because ")
                .substringBefore(" today")
                .substringAfterLast("naan ")
                .substringAfterLast("ippo ")
                .trim(' ', '.', ',', '!', '?')
            if (rawFood.length >= 3 && !listOf("a bad", "a rough", "a long", "a good", "a great", "no idea", "some time").any { rawFood.lowercase().startsWith(it) }) {
                val preset = WellnessSummariesEngine.REGIONAL_MEAL_PRESETS.firstOrNull { p ->
                    val words = p.name.lowercase().split(" ", "&", ",").filter { it.length >= 4 }
                    words.any { rawFood.lowercase().contains(it) }
                }
                val explicitCal = CALORIES_REGEX.find(text)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(30, 3000)
                val estCal = explicitCal ?: preset?.calories ?: estimateMealCalories(rawFood.lowercase())
                val estProtein = preset?.proteinG ?: (estCal * 0.06f).roundToInt().coerceIn(4, 60)
                val estCarbs = preset?.carbsG ?: (estCal * 0.11f).roundToInt().coerceIn(5, 110)
                val estFat = preset?.fatG ?: (estCal * 0.03f).roundToInt().coerceIn(2, 45)
                val mealType = when {
                    lower.contains("breakfast") || lower.contains("morning") -> "Breakfast"
                    lower.contains("lunch") || lower.contains("afternoon") -> "Lunch"
                    lower.contains("dinner") || lower.contains("night") -> "Dinner"
                    lower.contains("snack") -> "Snack"
                    nowTime.hour in 5..10 -> "Breakfast"
                    nowTime.hour in 11..15 -> "Lunch"
                    nowTime.hour in 16..18 -> "Snack"
                    else -> "Dinner"
                }
                return MealLogEntity(
                    dateKey = todayKey,
                    timestampMs = nowMs,
                    mealType = mealType,
                    foodName = rawFood.replaceFirstChar { it.uppercase() },
                    calories = estCal,
                    proteinG = estProtein,
                    carbsG = estCarbs,
                    fatG = estFat,
                    waterMl = extractedWater,
                    notes = "Auto-logged from chat"
                )
            }
        }

        if (extractedWater > 0) {
            return MealLogEntity(
                dateKey = todayKey,
                timestampMs = nowMs,
                mealType = "Water",
                foodName = "Water (${extractedWater}ml)",
                calories = 0,
                waterMl = extractedWater,
                notes = "Auto-logged from chat"
            )
        }
        return null
    }

    private fun estimateMealCalories(foodLower: String): Int = when {
        listOf("biryani", "pizza", "burger", "parotta", "pasta", "fries").any { foodLower.contains(it) } -> 650
        listOf("chicken", "paneer", "rice", "dosa", "roti", "chapati", "curry", "dal", "sandwich", "wrap").any { foodLower.contains(it) } -> 460
        listOf("idli", "oats", "eggs", "egg", "toast", "pongal", "upma", "salad", "noodles").any { foodLower.contains(it) } -> 340
        listOf("fruit", "apple", "banana", "yogurt", "coffee", "tea", "nuts", "snack", "protein shake").any { foodLower.contains(it) } -> 190
        else -> 380
    }

    private fun extractSleep(text: String, lower: String, todayKey: String, nowMs: Long): SleepLogEntity? {
        if (lower.contains("all-nighter") || lower.contains("all nighter") || lower.contains("didn't sleep at all") || lower.contains("full night thoongala")) {
            return SleepLogEntity(
                dateKey = todayKey,
                timestampMs = nowMs,
                hoursSlept = 0f,
                isAllNighter = true,
                lastCaffeineHour = 16,
                nsdrCompleted = false,
                sunsetLightMinutes = 0,
                notes = "Auto-logged from chat"
            )
        }
        val match = SLEEP_HOURS_REGEX.find(text) ?: THANGLISH_SLEEP_HOURS_REGEX.find(text) ?: return null
        val hrs = match.groupValues[1].toFloatOrNull()?.coerceIn(0.5f, 16f) ?: return null
        return SleepLogEntity(
            dateKey = todayKey,
            timestampMs = nowMs,
            hoursSlept = hrs,
            isAllNighter = false,
            lastCaffeineHour = 14,
            nsdrCompleted = false,
            sunsetLightMinutes = 0,
            notes = "Auto-logged from chat"
        )
    }

    private fun extractMoodDiary(text: String, lower: String, todayKey: String, nowMs: Long): MoodDiaryEntryEntity? {
        val posHits = POSITIVE_MOOD_WORDS.filter { lower.contains(it) }
        val lowHits = LOW_MOOD_WORDS.filter { lower.contains(it) }
        val hasPersonalDiaryIntent = listOf("today i ", "feeling ", "i feel ", "my day was", "honestly ", "i'm so ", "i am so ").any { lower.contains(it) }
        if (posHits.isEmpty() && lowHits.isEmpty() && !(hasPersonalDiaryIntent && text.length >= 42)) {
            return null
        }

        val score = when {
            posHits.size > lowHits.size -> (7 + posHits.size).coerceAtMost(10)
            lowHits.size > posHits.size -> (5 - lowHits.size).coerceAtLeast(2)
            posHits.isNotEmpty() -> 6
            else -> 6
        }
        val label = when {
            score >= 9 -> "Radiant"
            score >= 7 -> "Good"
            score >= 5 -> "Steady"
            score >= 4 -> "Tender"
            else -> "Heavy"
        }
        val energy = when {
            listOf("exhausted", "tired", "drained", "burnt out").any { lower.contains(it) } -> 3
            listOf("energized", "awesome", "excited", "great").any { lower.contains(it) } -> 8
            else -> score.coerceIn(3, 8)
        }
        val tags = (posHits + lowHits).take(3).joinToString(", ").ifBlank { "reflection" }
        return MoodDiaryEntryEntity(
            timestampMs = nowMs,
            dateKey = todayKey,
            moodScore = score,
            moodLabel = label,
            diaryText = text.take(400),
            tags = tags,
            energyScore = energy,
            sourceApp = "Aria Auto-Diary"
        )
    }

    private fun extractCoreFacts(text: String, nowMs: Long): List<MemoryNodeEntity> {
        val results = mutableListOf<MemoryNodeEntity>()
        for (pattern in CORE_FACT_PATTERNS) {
            val match = pattern.find(text) ?: continue
            val fullPhrase = match.value.trim().trimEnd('.', '!', '?')
            if (fullPhrase.length >= 8) {
                results += MemoryNodeEntity(
                    timestampMs = nowMs,
                    category = "CORE_FACT",
                    content = fullPhrase.replaceFirstChar { it.uppercase() },
                    tags = "core_identity,long_term",
                    importance = 10
                )
            }
        }
        return results.distinctBy { it.content.lowercase() }
    }
}
